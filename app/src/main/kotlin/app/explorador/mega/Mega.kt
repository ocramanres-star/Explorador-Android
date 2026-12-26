package app.explorador.mega

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import app.explorador.nube.SinConexion
import app.explorador.nube.UnidadConCopias
import nz.mega.sdk.MegaApiAndroid
import nz.mega.sdk.MegaApiJava
import nz.mega.sdk.MegaContactRequest
import nz.mega.sdk.MegaError
import nz.mega.sdk.MegaEvent
import nz.mega.sdk.MegaGlobalListenerInterface
import nz.mega.sdk.MegaNode
import nz.mega.sdk.MegaRequest
import nz.mega.sdk.MegaRequestListenerInterface
import nz.mega.sdk.MegaSet
import nz.mega.sdk.MegaSetElement
import nz.mega.sdk.MegaUser
import nz.mega.sdk.MegaUserAlert
import java.io.File
import java.util.concurrent.Executors

/**
 * La cuenta de MEGA, común a todas las ventanas. La contraseña no se guarda: solo la sesión que
 * devuelve MEGA, cifrada, que deja de valer al cerrarla aquí o desde la web de MEGA.
 * Salvo que se diga lo contrario, se usa desde el hilo principal.
 */
object Mega {
    sealed interface Estado {
        data object Desconectada : Estado
        data class Conectando(val detalle: String) : Estado
        data class Conectada(val correo: String) : Estado

        /** Hay sesión guardada, pero no se ha podido abrir. */
        data class Fallo(val motivo: String) : Estado
    }

    enum class Rechazo(val mensaje: String) {
        CREDENCIALES("El correo o la contraseña no son correctos."),
        FALTA_CODIGO("Escribe el código de tu aplicación de verificación en dos pasos."),
        CODIGO("El código no es correcto o ha caducado."),
        SIN_CONFIRMAR("La cuenta está sin confirmar. Abre el enlace que MEGA te envió por correo."),
        DEMASIADOS("Demasiados intentos. MEGA pide esperar alrededor de una hora."),
        BLOQUEADA("MEGA ha bloqueado esta cuenta. Entra en mega.io para ver el motivo."),
        OTRO("MEGA no ha aceptado la conexión."),
    }

    data class Espacio(val usado: Long, val total: Long)

    @Volatile var estado: Estado = Estado.Desconectada
        private set

    @Volatile var espacio: Espacio? = null
        private set

    /** Avisa de que ha cambiado el estado (false) o los archivos (true). */
    var alCambiar: (archivos: Boolean) -> Unit = {}

    private lateinit var contexto: Context
    private lateinit var caja: CajaFuerte
    private val principal = Handler(Looper.getMainLooper())
    private val hilo = Executors.newSingleThreadExecutor()

    // Se crea con el primer uso, siempre desde [hilo]: carga la biblioteca y abre la caché.
    private val api: MegaApiAndroid by lazy(::crearApi)

    val unidad = UnidadConCopias(
        UnidadMega({ api }, { estado is Estado.Conectada }, { espacio?.let { (it.total - it.usado).coerceAtLeast(0) } }),
        { SinConexion.copias(SERVICIO) }, { estado is Estado.Conectada },
        { estado is Estado.Conectada && SinConexion.hayRed }, SinConexion::repasar,
    )

    /** Hay una sesión guardada y todavía no se ha empezado a abrir. */
    private var porConectar = false

    /** Mira si hay una sesión guardada, que se abre con [conectar]. Se puede llamar desde cada ventana. */
    fun iniciar(contextoCualquiera: Context) {
        if (::contexto.isInitialized) return
        contexto = contextoCualquiera.applicationContext
        caja = CajaFuerte(contexto)
        SinConexion.iniciar(contexto)
        if (!caja.contiene(SESION)) return
        estado = Estado.Conectando("Conectando con MEGA…")
        porConectar = true
        principal.postDelayed(::conectar, ESPERA)
    }

    /** Cargar el SDK ocupa mucho al procesador: la ventana avisa cuando ya ha enseñado los archivos. */
    fun conectar() {
        if (!porConectar) return
        porConectar = false
        reanudar()
    }

    fun reanudar() {
        cambiar(Estado.Conectando("Conectando con MEGA…"))
        hilo.execute {
            val sesion = caja.leer(SESION)
            if (sesion == null) {
                principal.post(::olvidar)
                return@execute
            }
            val alEntrar = Oyente { _, error ->
                when (error.errorCode) {
                    MegaError.API_OK -> cargar {}
                    MegaError.API_ESID, MegaError.API_ENOENT, MegaError.API_EARGS -> olvidar()
                    else -> cambiar(Estado.Fallo(UnidadMega.mensaje(error)))
                }
            }
            // Tras un fallo al cargar, la sesión puede seguir abierta: no se entra dos veces.
            if (api.isLoggedIn != 0) principal.post { cargar {} } else api.fastLogin(sesion, alEntrar)
        }
    }

    /** [alTerminar] recibe null si ha entrado. La contraseña solo se entrega al SDK. */
    fun entrar(correo: String, clave: String, codigo: String?, alTerminar: (Rechazo?) -> Unit) {
        cambiar(Estado.Conectando("Entrando en MEGA…"))
        val alEntrar = Oyente { _, error ->
            val rechazo = rechazo(error.errorCode, conCodigo = codigo != null)
            if (rechazo != null) {
                cambiar(Estado.Desconectada)
                alTerminar(rechazo)
            } else {
                hilo.execute {
                    api.dumpSession()?.let { caja.guardar(SESION, it) }
                    principal.post { cargar { alTerminar(null) } }
                }
            }
        }
        hilo.execute {
            if (codigo == null) api.login(correo, clave, alEntrar) else api.multiFactorAuthLogin(correo, clave, codigo, alEntrar)
        }
    }

    /** Cierra la sesión también en los servidores de MEGA. */
    fun salir() {
        hilo.execute { api.logout() }
        SinConexion.olvidarCuenta(SERVICIO)
        olvidar()
    }

    fun actualizarEspacio() {
        if (estado !is Estado.Conectada) return
        hilo.execute {
            api.getSpecificAccountDetails(
                true, false, false,
                AlTerminar { peticion, error ->
                    if (error.errorCode == MegaError.API_OK) {
                        espacio = peticion.megaAccountDetails?.let { Espacio(it.storageUsed, it.storageMax) }
                        alCambiar(false)
                    }
                },
            )
        }
    }

    internal fun rechazo(codigo: Int, conCodigo: Boolean): Rechazo? = when (codigo) {
        MegaError.API_OK -> null
        MegaError.API_ENOENT -> Rechazo.CREDENCIALES
        MegaError.API_EMFAREQUIRED -> Rechazo.FALTA_CODIGO
        MegaError.API_EFAILED, MegaError.API_EEXPIRED -> if (conCodigo) Rechazo.CODIGO else Rechazo.OTRO
        MegaError.API_EINCOMPLETE -> Rechazo.SIN_CONFIRMAR
        MegaError.API_ETOOMANY -> Rechazo.DEMASIADOS
        MegaError.API_EBLOCKED -> Rechazo.BLOQUEADA
        else -> Rechazo.OTRO
    }

    private fun cargar(alTerminar: () -> Unit) {
        val alCargar = Oyente { _, error ->
            if (error.errorCode == MegaError.API_OK) {
                hilo.execute {
                    val correo = api.myEmail.orEmpty()
                    principal.post {
                        SinConexion.ponerCuenta(SERVICIO, correo)
                        cambiar(Estado.Conectada(correo), archivos = true)
                        SinConexion.repasar(yaMismo = true)
                        actualizarEspacio()
                        alTerminar()
                    }
                }
            } else {
                cambiar(Estado.Fallo(UnidadMega.mensaje(error)))
                alTerminar()
            }
        }
        cambiar(Estado.Conectando("Leyendo tus archivos de MEGA…"))
        hilo.execute { api.fetchNodes(alCargar) }
    }

    private fun olvidar() {
        caja.borrar(SESION)
        espacio = null
        cambiar(Estado.Desconectada, archivos = true)
    }

    private fun cambiar(nuevo: Estado, archivos: Boolean = false) {
        estado = nuevo
        alCambiar(archivos)
    }

    private fun crearApi(): MegaApiAndroid {
        val cache = File(contexto.filesDir, "mega").apply { mkdirs() }
        // El SDK ya no usa la clave de aplicación que pide el primer parámetro.
        val nueva = MegaApiAndroid(null, "ExploradorAndroid", cache.path + "/")
        nueva.addGlobalListener(CambiosDeArchivos)
        nueva.addRequestListener(
            AlTerminar { peticion, _ ->
                // Sesión cerrada desde otro sitio, por ejemplo la web de MEGA. Al salir desde aquí ya no hay sesión guardada.
                if (peticion.type == MegaRequest.TYPE_LOGOUT && caja.contiene(SESION)) olvidar()
            },
        )
        contexto.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(red: Network) = hilo.execute { nueva.retryPendingConnections() }
            },
        )
        return nueva
    }

    /** Como [AlTerminar], pero además cuenta en pantalla si se está esperando a la red. */
    private class Oyente(private val accion: (MegaRequest, MegaError) -> Unit) : MegaRequestListenerInterface {
        override fun onRequestStart(api: MegaApiJava, request: MegaRequest) = Unit

        override fun onRequestUpdate(api: MegaApiJava, request: MegaRequest) {
            if (request.totalBytes > 0 && estado is Estado.Conectando) {
                val porcentaje = (request.transferredBytes * 100 / request.totalBytes).coerceIn(0, 100)
                cambiar(Estado.Conectando("Leyendo tus archivos de MEGA… $porcentaje %"))
            }
        }

        override fun onRequestTemporaryError(api: MegaApiJava, request: MegaRequest, e: MegaError) {
            if (estado is Estado.Conectando) cambiar(Estado.Conectando("MEGA no responde. Reintentando…"))
        }

        override fun onRequestFinish(api: MegaApiJava, request: MegaRequest, e: MegaError) = accion(request, e)
    }

    private object CambiosDeArchivos : MegaGlobalListenerInterface {
        private val avisar = Runnable {
            if (estado !is Estado.Conectada) return@Runnable
            alCambiar(true)
            SinConexion.repasar()
        }

        override fun onNodesUpdate(api: MegaApiJava, nodeList: ArrayList<MegaNode>?) {
            // Una subida grande avisa por cada archivo: basta con refrescar de vez en cuando.
            if (!principal.hasCallbacks(avisar)) principal.postDelayed(avisar, 500)
        }

        override fun onUsersUpdate(api: MegaApiJava, users: ArrayList<MegaUser>?) = Unit
        override fun onUserAlertsUpdate(api: MegaApiJava, userAlerts: ArrayList<MegaUserAlert>?) = Unit
        override fun onAccountUpdate(api: MegaApiJava) = Unit
        override fun onContactRequestsUpdate(api: MegaApiJava, requests: ArrayList<MegaContactRequest>?) = Unit
        override fun onEvent(api: MegaApiJava, event: MegaEvent?) = Unit
        override fun onSetsUpdate(api: MegaApiJava, sets: ArrayList<MegaSet>?) = Unit
        override fun onSetElementsUpdate(api: MegaApiJava, elements: ArrayList<MegaSetElement>?) = Unit
        override fun onGlobalSyncStateChanged(api: MegaApiJava) = Unit
    }

    private const val SESION = "mega-sesion"
    private const val SERVICIO = "mega"
    private const val ESPERA = 3000L
}
