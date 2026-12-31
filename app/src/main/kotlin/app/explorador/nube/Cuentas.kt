package app.explorador.nube

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import app.explorador.Unidad
import java.io.File
import kotlin.concurrent.thread

/** Las cuentas de los servicios en la nube, salvo MEGA, que lleva la suya. Solo se cambia desde el hilo principal. */
object Cuentas {
    private lateinit var datos: SharedPreferences
    private lateinit var app: Context

    // Cargar lo de Google tarda: no se hace al abrir la app, sino cuando se usa.
    private val google by lazy { LlaveGoogle(app) { correoDrive } }
    private val servicioDrive by lazy { UnidadServicio(Drive(google::dar)) { convertidos } }
    private val drive by lazy { UnidadConCopias(servicioDrive, { SinConexion.copias(DRIVE) }, { SinConexion.hayRed }, alTocar = SinConexion::repasar) }
    private val convertidos get() = File(app.cacheDir, "convertidos")
    private val principal = Handler(Looper.getMainLooper())

    /** Si al terminar de elegir la cuenta hay que ir a ella. */
    var abrirAlEntrar = false
        private set

    var alCambiar: () -> Unit = {}

    /** El correo de la cuenta de Google que se ha añadido, o null. */
    val correoDrive: String? get() = datos.getString(DRIVE, null)

    /** Google Drive, si se ha añadido. */
    val suDrive: UnidadConCopias? get() = if (correoDrive == null) null else drive

    /** Solo las que se han añadido. */
    val unidades: List<UnidadConCopias> get() = if (!::datos.isInitialized) emptyList() else listOfNotNull(suDrive) + Nubes.todas.map { it.unidad } + listOfNotNull(dePrueba)

    /** Las pruebas ponen aquí un servicio de mentira. */
    internal var dePrueba: UnidadConCopias? = null

    fun iniciar(contexto: Context) {
        if (::datos.isInitialized) return
        app = contexto.applicationContext
        Nubes.iniciar(app)
        datos = app.getSharedPreferences("cuentas", Context.MODE_PRIVATE)
        SinConexion.iniciar(app)
        correoDrive?.let { SinConexion.ponerCuenta(DRIVE, it) }
    }

    /**
     * Abre la pantalla de Google para elegir la cuenta. [alAcabar] recibe la unidad, o por qué no se ha podido.
     * Si hay que elegir cuenta, la respuesta llega a [alVolver], porque Android puede haber rehecho la ventana mientras tanto.
     */
    fun anadirDrive(actividad: Activity, abrirla: Boolean, alAcabar: (Unidad?, String?) -> Unit) = google.pedir(
        actividad,
        preguntar = {
            abrirAlEntrar = abrirla
            try {
                actividad.startIntentSenderForResult(it.intentSender, PEDIDO, null, 0, 0, 0)
            } catch (e: IntentSender.SendIntentException) {
                alAcabar(null, "no se puede abrir la pantalla de Google")
            }
        },
        alAcabar = { terminar(it, alAcabar) },
    )

    /** Lo llama la ventana al volver de la pantalla de Google. Devuelve false si la respuesta no es de aquí. */
    fun alVolver(pedido: Int, respuesta: Intent?, alAcabar: (Unidad?, String?) -> Unit): Boolean {
        if (pedido != PEDIDO) return false
        terminar(google.leer(respuesta), alAcabar)
        return true
    }

    private fun terminar(fallo: String?, alAcabar: (Unidad?, String?) -> Unit) {
        if (fallo != null) return alAcabar(null, fallo)
        thread(name = "cuenta de Google") {
            val correo = runCatching { (servicioDrive.servicio as Drive).correo() }
            principal.post {
                correo.onSuccess {
                    datos.edit().putString(DRIVE, it).apply()
                    SinConexion.ponerCuenta(DRIVE, it)
                    alCambiar()
                    alAcabar(drive, null)
                }.onFailure { alAcabar(null, it.message ?: "Google no responde") }
            }
        }
    }

    fun ocupanConvertidos(): Long = convertidos.walk().filter { it.isFile }.sumOf { it.length() }

    /** Los documentos de Google convertidos. Los de hace un momento pueden estar aún copiándose. */
    fun borrarConvertidos() {
        val limite = System.currentTimeMillis() - 5 * 60 * 1000
        convertidos.walkBottomUp().filter { it != convertidos && it.lastModified() < limite }.forEach { it.delete() }
    }

    fun quitarDrive() {
        google.retirar()
        SinConexion.olvidarCuenta(DRIVE)
        datos.edit().remove(DRIVE).apply()
        alCambiar()
    }

    private const val DRIVE = "drive"
    private const val PEDIDO = 7301
}
