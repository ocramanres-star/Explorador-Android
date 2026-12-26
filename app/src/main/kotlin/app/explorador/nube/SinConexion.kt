package app.explorador.nube

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.explorador.Control
import app.explorador.Elemento
import app.explorador.Fallo
import app.explorador.Opciones
import app.explorador.Operaciones
import app.explorador.Resultado
import app.explorador.Tarea
import app.explorador.mega.Mega
import app.explorador.motivo
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Los archivos de la nube que se mantienen en este dispositivo, de todas las cuentas. Los pone al día cuando hay
 * conexión, cuando cambia algo en la nube y cuando otra aplicación guarda cambios en uno. Salvo que se diga lo
 * contrario, se usa desde el hilo principal.
 */
object SinConexion {
    private enum class Red { NINGUNA, MEDIDA, LIBRE }

    private lateinit var app: Context
    private val principal = Handler(Looper.getMainLooper())
    private val hilo = Executors.newSingleThreadExecutor()
    private val abiertas = HashMap<String, Copias>()

    @Volatile private var red = Red.LIBRE
    val hayRed get() = red != Red.NINGUNA

    /** Avisa de que hay que volver a leer las carpetas (true) o solo repintar las marcas (false). */
    var alCambiar: (archivos: Boolean) -> Unit = {}

    /** Avisa de algo que hay que contar. */
    var alContar: (String) -> Unit = {}

    /** Las nubes que hay ahora. En las pruebas se añade una de mentira. */
    val unidades: List<UnidadConCopias> get() = listOf(Mega.unidad) + Cuentas.unidades

    /** Se puede llamar desde cada ventana. */
    fun iniciar(contexto: Context) {
        if (::app.isInitialized) return
        app = contexto.applicationContext
        val redes = app.getSystemService(ConnectivityManager::class.java)
        red = leer(redes.getNetworkCapabilities(redes.activeNetwork))
        redes.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(cual: Network, puede: NetworkCapabilities) = poner(leer(puede))
                override fun onLost(cual: Network) = poner(Red.NINGUNA)
            },
        )
    }

    private fun leer(puede: NetworkCapabilities?) = when {
        puede?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true -> Red.NINGUNA
        puede.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) -> Red.LIBRE
        else -> Red.MEDIDA
    }

    private fun poner(nueva: Red) {
        if (nueva == red) return
        val volvia = red == Red.NINGUNA
        red = nueva
        principal.post {
            alCambiar(volvia || nueva == Red.NINGUNA)
            if (nueva != Red.NINGUNA) repasar(yaMismo = true)
        }
    }

    // ---- Las copias de cada cuenta ----

    private fun raiz(contexto: Context) = File(contexto.noBackupFilesDir, "sin-conexion")

    private val datos get() = app.getSharedPreferences("sin-conexion", Context.MODE_PRIVATE)

    /** Desde cualquier hilo. Las de la última cuenta que se abrió en ese servicio, aunque ahora no haya conexión. */
    internal fun copias(servicio: String): Copias {
        val cuenta = datos.getString(servicio, null).orEmpty()
        val nombre = "$servicio-" + MessageDigest.getInstance("SHA-1").digest(cuenta.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
        return synchronized(abiertas) { abiertas.getOrPut(nombre) { Copias(File(raiz(app), nombre)) } }
    }

    fun ponerCuenta(servicio: String, correo: String) {
        if (datos.getString(servicio, null) != correo) datos.edit().putString(servicio, correo).apply()
    }

    /** Se ha cerrado la sesión: sus copias se borran, salvo las que tienen cambios, que se subirán si se vuelve a entrar en la misma cuenta. */
    fun olvidarCuenta(servicio: String) {
        val suyas = copias(servicio)
        hilo.execute {
            suyas.noMantenerNada()
            runCatching(suyas::guardarIndice)
        }
    }

    fun de(id: String): UnidadConCopias? = if (id.startsWith("/")) null else unidades.firstOrNull { it.contiene(id) }

    /** Null si no está en una nube de estas. */
    fun estado(id: String): EstadoNube? = if (::app.isInitialized) de(id)?.copias?.estado(id) else null

    /** Desde cualquier hilo: la copia de [elemento] que se puede usar en lugar de descargarlo, o null. */
    fun archivo(elemento: Elemento): File? {
        if (!::app.isInitialized) return null
        val unidad = de(elemento.id) ?: return null
        return unidad.copias.paraUsar(elemento, cualquiera = !unidad.conectada)
    }

    fun sePuedeCambiar(elemento: Elemento, archivo: File) = esCopia(app, archivo) && de(elemento.id)?.copias?.sePuedeCambiar(elemento) == true

    fun esCopia(contexto: Context, archivo: File) = archivo.startsWith(raiz(contexto))

    // ---- Elegir ----

    fun mantener(elementos: List<Elemento>) {
        val unidad = de(elementos.firstOrNull()?.id ?: return) ?: return
        elementos.forEach(unidad.copias::mantener)
        parada -= unidad.nombre
        guardar(unidad.copias)
        alCambiar(false)
        repasar(yaMismo = true)
    }

    fun noMantener(elementos: List<Elemento>) {
        val unidad = de(elementos.firstOrNull()?.id ?: return) ?: return
        hilo.execute {
            elementos.forEach { unidad.copias.noMantener(it.id) }
            guardar(unidad.copias)
            principal.post { alCambiar(false) }
        }
    }

    /** De todas las cuentas. [alAcabar] recibe cuántos se quedan porque tienen cambios sin subir. */
    fun borrarTodo(alAcabar: (Int) -> Unit) = hilo.execute {
        val suyas = unidades.map { it.copias }
        suyas.forEach(Copias::noMantenerNada)
        suyas.forEach(::guardar)
        // Las de otras cuentas que se abrieron antes.
        val enUso = synchronized(abiertas) { abiertas.keys.toSet() }
        raiz(app).listFiles().orEmpty().filter { it.name !in enUso }.forEach { it.deleteRecursively() }
        principal.post {
            alCambiar(false)
            alAcabar(suyas.sumOf { it.faltan().second })
        }
    }

    /** Lee el disco. */
    fun ocupan(): Long = raiz(app).walk().filter { it.isFile }.sumOf { it.length() }

    private fun guardar(copias: Copias) = hilo.execute { runCatching(copias::guardarIndice) }

    // ---- Ponerlas al día ----

    private val porHacer = Runnable(::empezar)
    private var mirando = 0
    private val enMarcha = HashMap<String, Tarea>()

    /** Las que se han parado a mano: esperan a que se pida otra cosa o a que se vuelva a abrir la aplicación. */
    private val parada = HashSet<String>()
    private val ultimaVez = HashMap<String, Long>()
    private val fallos = HashMap<String, String>()

    /** Las que se han pedido con «Sincronizar ahora»: al terminar se dice cómo ha ido. */
    private val aMano = HashSet<String>()

    /** Mira y pone al día [cuales] en este momento. Devuelve qué decir. */
    fun sincronizarAhora(cuales: List<UnidadConCopias> = unidades): String {
        val suyas = cuales.filter { it.copias.hayAlgo && !(it === Mega.unidad && Mega.estado is Mega.Estado.Desconectada) }
        if (suyas.isEmpty()) return "No hay nada que sincronizar"
        val nombres = suyas.map { it.nombre }
        parada -= nombres.toSet()
        if (!hayRed) return "No hay conexión. Se sincronizará cuando vuelva."
        aMano += nombres
        if (Mega.unidad in suyas && Mega.estado is Mega.Estado.Fallo) Mega.reanudar()
        repasar(yaMismo = true)
        return "Sincronizando con ${nombres.joinToString(" y ")}…"
    }

    private fun contar(nombre: String, que: String) {
        if (aMano.remove(nombre)) alContar(que)
    }

    /** Por qué no está al día la nube de [id], o null. */
    fun problema(id: String): String? {
        val unidad = de(id) ?: return null
        val (bajan, suben) = unidad.copias.faltan()
        return when {
            bajan + suben == 0 -> fallos[unidad.nombre]
            !unidad.conectada -> "Espera a que haya conexión con ${unidad.nombre}"
            !sePuede() -> "Espera a que haya wifi"
            unidad.nombre in parada -> "Lo has parado; vuelve a elegir «Mantener» para seguir"
            else -> fallos[unidad.nombre]
        }
    }

    private fun sePuede() = red == Red.LIBRE || red == Red.MEDIDA && !Opciones.soloWifi

    /**
     * Mira si falta algo por descargar o por subir. Se puede pedir muchas veces seguidas. A los servicios que no avisan
     * de sus cambios se les pregunta de vez en cuando; con [yaMismo], ahora.
     */
    fun repasar(yaMismo: Boolean = false) {
        if (!::app.isInitialized) return
        if (yaMismo) ultimaVez.clear()
        principal.removeCallbacks(porHacer)
        principal.postDelayed(porHacer, if (yaMismo) 300 else 2000)
    }

    private fun empezar() = unidades.filter { it.copias.hayAlgo }.forEach { unidad ->
        val nombre = unidad.nombre
        if (nombre in enMarcha) return@forEach
        if (!unidad.conectada) {
            val esperando = unidad === Mega.unidad && Mega.estado is Mega.Estado.Conectando
            if (!esperando) contar(nombre, "No hay conexión con $nombre. Se sincronizará cuando vuelva.")
            return@forEach
        }
        val ahora = SystemClock.elapsedRealtime()
        if (unidad !== Mega.unidad && ultimaVez[nombre].let { it != null && ahora - it < CADA_CUANTO }) return@forEach
        ultimaVez[nombre] = ahora
        mirando++
        val copias = unidad.copias
        hilo.execute {
            val fallo = runCatching { Repaso(unidad.base, copias).mirar() }.exceptionOrNull()
            principal.post {
                mirando--
                fallos.remove(nombre)
                if (fallo != null) fallos[nombre] = "No se ha podido mirar qué hay en $nombre: ${motivo(fallo)}"
                val (bajan, suben) = copias.faltan()
                if (bajan + suben == 0) {
                    if (fallo == null) copias.estaAlDia(System.currentTimeMillis())
                    guardar(copias)
                    alCambiar(false)
                    contar(nombre, fallos[nombre] ?: "Todo al día con $nombre")
                    return@post programar()
                }
                alCambiar(false)
                if (nombre in enMarcha) return@post
                if (sePuede() && nombre !in parada) return@post transferir(unidad, copias, bajan, suben)
                contar(nombre, "Faltan ${Operaciones.contar(bajan + suben)} por sincronizar con $nombre. ${problema(unidad.raiz.id).orEmpty()}")
                programar()
            }
        }
    }

    private fun transferir(unidad: UnidadConCopias, copias: Copias, bajan: Int, suben: Int) {
        val nombre = unidad.nombre
        val titulo = when {
            suben == 0 -> "Guardando ${Operaciones.contar(bajan)} de $nombre en este dispositivo"
            bajan == 0 -> "Subiendo los cambios de ${Operaciones.contar(suben)} a $nombre"
            else -> "Poniendo al día ${Operaciones.contar(bajan + suben)} con $nombre"
        }
        val tarea = Tarea(titulo, conDatos = true, nube = unidad)
        enMarcha[nombre] = tarea
        var hecho: Repaso.Hecho? = null
        Operaciones.lanzar(
            app, tarea,
            {
                var pintado = 0L
                hecho = Repaso(unidad.base, copias).transferir(object : Control {
                    // Si se pierde el wifi, se deja para cuando vuelva.
                    override val cancelado get() = tarea.cancelado || !sePuede()
                    override fun avance(bytes: Long) = Unit
                }) { llevado, total ->
                    tarea.progreso(llevado, total)
                    val ahora = SystemClock.elapsedRealtime()
                    if (ahora - pintado > 1000) {
                        pintado = ahora
                        principal.post { alCambiar(false) }
                    }
                }
                Resultado()
            },
        ) { resultado ->
            enMarcha -= nombre
            if (tarea.parada) parada += nombre
            val suyo = hecho
            fallos.remove(nombre)
            val motivo = suyo?.fallos?.firstOrNull()?.let { (cual, porQue) -> "«$cual»: $porQue" }
                ?: resultado.fallos.firstOrNull()?.takeIf { suyo == null && !tarea.parada && sePuede() }?.let(Fallo::motivo)
            if (motivo != null) fallos[nombre] = motivo
            suyo?.avisos?.forEach { alContar(it) }
            if (tarea.parada) aMano -= nombre
            if (motivo != null) contar(nombre, "No se ha podido sincronizar todo con $nombre. $motivo")
            alCambiar(suben > 0)
            // Mientras tanto ha podido cambiar algo más. Si algo ha fallado, se espera al siguiente aviso para no insistir sin parar.
            if (motivo == null && !tarea.parada) repasar(yaMismo = true) else programar()
        }
    }

    // ---- Sin ninguna ventana ----

    /** Otra aplicación ha terminado de escribir en una copia. */
    fun cambiada(contexto: Context) {
        iniciar(contexto)
        Mega.iniciar(contexto)
        Cuentas.iniciar(contexto)
        parada.clear()
        hilo.execute {
            unidades.forEach { it.copias.revisar() }
            principal.post {
                alCambiar(true)
                programar()
                repasar(yaMismo = true)
            }
        }
    }

    /** Si falta algo, Android despierta a la aplicación cuando haya conexión, aunque esté cerrada. */
    private fun programar() {
        val trabajos = app.getSystemService(JobScheduler::class.java)
        val falta = unidades.any { it.nombre !in parada && it.copias.faltan() != 0 to 0 }
        if (!falta) return trabajos.cancel(TRABAJO)
        if (trabajos.getPendingJob(TRABAJO) != null) return
        trabajos.schedule(
            JobInfo.Builder(TRABAJO, ComponentName(app, TrabajoSinConexion::class.java))
                .setRequiredNetworkType(if (Opciones.soloWifi) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(ESPERA_TRABAJO)
                .build(),
        )
    }

    fun haCambiadoLaOpcion() {
        app.getSystemService(JobScheduler::class.java).cancel(TRABAJO)
        repasar(yaMismo = true)
    }

    /** Si todavía queda algo que se pueda hacer ahora. */
    internal val ocupada get() = mirando > 0 || enMarcha.isNotEmpty() || principal.hasCallbacks(porHacer) ||
        Mega.estado is Mega.Estado.Conectando && Mega.unidad.copias.hayAlgo

    private const val TRABAJO = 71
    private const val CADA_CUANTO = 5 * 60 * 1000L
    private const val ESPERA_TRABAJO = 60_000L
}

/** Android lo arranca cuando hay conexión y quedó algo por subir o por descargar. */
class TrabajoSinConexion : JobService() {
    private val principal = Handler(Looper.getMainLooper())

    override fun onStartJob(datos: JobParameters): Boolean {
        Opciones.iniciar(this)
        SinConexion.iniciar(this)
        Mega.iniciar(this)
        Cuentas.iniciar(this)
        Mega.conectar()
        SinConexion.repasar(yaMismo = true)
        fun mirar() {
            principal.postDelayed({ if (SinConexion.ocupada) mirar() else jobFinished(datos, false) }, CADA)
        }
        mirar()
        return true
    }

    /** Se le ha acabado el tiempo o la conexión: que lo vuelva a intentar. */
    override fun onStopJob(datos: JobParameters): Boolean {
        principal.removeCallbacksAndMessages(null)
        return true
    }

    private companion object {
        const val CADA = 5000L
    }
}
