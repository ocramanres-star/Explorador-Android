package app.explorador.nube

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import java.io.File
import kotlin.concurrent.thread

/** Las cuentas de los servicios en la nube, salvo MEGA, que lleva la suya. Solo se cambia desde el hilo principal. */
object Cuentas {
    private lateinit var datos: SharedPreferences
    private lateinit var app: Context

    // Cargar lo de Google tarda: no se hace al abrir la app, sino cuando se usa.
    private val google by lazy { LlaveGoogle(app) { correoDrive } }
    private val drive by lazy { UnidadServicio(Drive(google::dar)) { File(app.cacheDir, "convertidos") } }
    private val principal = Handler(Looper.getMainLooper())
    private var esperando: ((String?) -> Unit)? = null

    var alCambiar: () -> Unit = {}

    /** El correo de la cuenta de Google que se ha añadido, o null. */
    val correoDrive: String? get() = datos.getString(DRIVE, null)

    /** Solo las que se han añadido. */
    val unidades: List<UnidadServicio> get() = if (correoDrive == null) emptyList() else listOf(drive)

    fun iniciar(contexto: Context) {
        if (::datos.isInitialized) return
        app = contexto.applicationContext
        datos = app.getSharedPreferences("cuentas", Context.MODE_PRIVATE)
    }

    /** Abre la pantalla de Google para elegir la cuenta. [alAcabar] recibe la unidad, o por qué no se ha podido; nada si se cancela. */
    fun anadirDrive(actividad: Activity, alAcabar: (UnidadServicio?, String?) -> Unit) {
        val seguir = { fallo: String? ->
            if (fallo != null) {
                if (fallo != LlaveGoogle.CANCELADO) alAcabar(null, fallo)
            } else {
                thread(name = "cuenta de Google") {
                    val correo = runCatching { (drive.servicio as Drive).correo() }
                    principal.post {
                        correo.onSuccess {
                            datos.edit().putString(DRIVE, it).apply()
                            alCambiar()
                            alAcabar(drive, null)
                        }.onFailure { alAcabar(null, it.message ?: "Google no responde") }
                    }
                }
                Unit
            }
        }
        google.pedir(
            actividad,
            preguntar = {
                esperando = seguir
                actividad.startIntentSenderForResult(it.intentSender, PEDIDO, null, 0, 0, 0)
            },
            alAcabar = seguir,
        )
    }

    /** Lo llama la ventana al volver de la pantalla de Google. */
    fun alVolver(pedido: Int, resultado: Int, respuesta: Intent?) {
        if (pedido != PEDIDO) return
        val seguir = esperando ?: return
        esperando = null
        seguir(if (resultado == Activity.RESULT_OK) google.leer(respuesta) else LlaveGoogle.CANCELADO)
    }

    fun quitarDrive() {
        google.retirar()
        datos.edit().remove(DRIVE).apply()
        alCambiar()
    }

    private const val DRIVE = "drive"
    private const val PEDIDO = 7301
}
