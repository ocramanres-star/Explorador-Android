package app.explorador

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.concurrent.thread

/** Una pregunta que espera a que alguien elija. La ventana que la enseña es [ventana]. */
class Pregunta(val conflicto: Conflicto) {
    private val respuesta = ArrayBlockingQueue<Respuesta>(1)
    var ventana: Any? = null

    fun responder(elegida: Respuesta) {
        respuesta.offer(elegida)
    }

    fun esperar(seguir: () -> Boolean): Respuesta {
        while (seguir()) respuesta.poll(200, TimeUnit.MILLISECONDS)?.let { return it }
        return Respuesta(Decision.CANCELAR, paraTodos = false)
    }
}

/** Una operación en marcha o en cola. [conDatos] indica si lee y escribe archivos enteros. */
class Tarea(
    val titulo: String, val conDatos: Boolean, private val nube: UnidadNube? = null,
    /** No espera a las demás ni las hace esperar. */
    val aparte: Boolean = false,
) : Guia {
    private val cerrojo = ReentrantLock()
    private val reanudada = cerrojo.newCondition()

    @Volatile var parada = false
        private set

    @Volatile var enPausa = false
        private set

    // Lo que sigue solo se cambia desde el hilo principal.
    var empezada = false

    /** Número de la ventana que la pidió: es la primera candidata para preguntar algo. */
    var ventana = 0
    var hecho = 0L
        private set
    var total = 0L
        private set
    var pregunta: Pregunta? = null
        private set

    /** Bytes por segundo en los últimos momentos, o 0 si aún no se sabe. */
    var velocidad = 0.0
        private set
    private var horaMedida = 0L
    private var bytesMedidos = 0L

    private var ultimoAviso = 0L

    override val cancelado: Boolean
        get() {
            cerrojo.withLock { while (enPausa && !parada) reanudada.await() }
            return parada
        }

    override fun progreso(hecho: Long, total: Long) {
        val ahora = SystemClock.uptimeMillis()
        if (ahora - ultimoAviso < 100 && hecho > 0) return
        ultimoAviso = ahora
        Operaciones.enPrincipal {
            medir(ahora, hecho)
            this.hecho = hecho
            this.total = total
        }
    }

    override fun preguntar(conflicto: Conflicto): Respuesta {
        val nueva = Pregunta(conflicto)
        Operaciones.enPrincipal { pregunta = nueva }
        return nueva.esperar { !parada }.also {
            Operaciones.enPrincipal {
                pregunta = null
                horaMedida = 0
            }
        }
    }

    fun pausar(pausa: Boolean) {
        cerrojo.withLock {
            enPausa = pausa
            reanudada.signalAll()
        }
        horaMedida = 0
        velocidad = 0.0
        moverNube(pausa)
        Operaciones.enPrincipal {}
    }

    fun cancelar() {
        val estabaEnPausa = enPausa
        cerrojo.withLock {
            parada = true
            enPausa = false
            reanudada.signalAll()
        }
        if (estabaEnPausa) moverNube(false)
        Operaciones.enPrincipal {}
    }

    private fun moverNube(pausa: Boolean) {
        nube?.let { Operaciones.aparte { runCatching { it.pausar(pausa) } } }
    }

    private fun medir(ahora: Long, bytes: Long) {
        if (horaMedida == 0L || bytes < bytesMedidos) {
            horaMedida = ahora
            bytesMedidos = bytes
        } else if (ahora - horaMedida >= 1000) {
            val actual = (bytes - bytesMedidos) * 1000.0 / (ahora - horaMedida)
            velocidad = if (velocidad == 0.0) actual else velocidad * 0.7 + actual * 0.3
            horaMedida = ahora
            bytesMedidos = bytes
        }
    }

    /** Segundos que faltan, o null si no se puede calcular. */
    val faltan: Long? get() = if (velocidad < 1 || total <= 0 || enPausa) null else ((total - hecho) / velocidad).toLong()

    val porcentaje: Int? get() = if (total > 0) (hecho * 100 / total).toInt().coerceIn(0, 100) else null
}

/**
 * Las operaciones de todas las ventanas: siguen aunque se cierre la que las inició. Las copias van de una
 * en una; lo que es inmediato, como cambiar un nombre, no espera a que terminen.
 */
object Operaciones {
    private val copias = Executors.newSingleThreadExecutor()
    private val inmediatas = Executors.newSingleThreadExecutor()
    private val auxiliar = Executors.newSingleThreadExecutor()
    private val principal = Handler(Looper.getMainLooper())

    /** En marcha y en cola; solo se usa desde el hilo principal. */
    val tareas = mutableListOf<Tarea>()

    /** Se llama en el hilo principal cada vez que cambia algo de una tarea. */
    var alCambiar: () -> Unit = {}

    fun lanzar(contexto: Context, tarea: Tarea, trabajo: (Tarea) -> Resultado, alTerminar: (Resultado) -> Unit) {
        tareas += tarea
        if (tarea.conDatos) ServicioTransferencias.iniciar(contexto)
        avisar()
        (if (tarea.aparte) Executor { thread(name = tarea.titulo, block = it::run) } else if (tarea.conDatos) copias else inmediatas).execute {
            enPrincipal { tarea.empezada = true }
            val resultado = runCatching { trabajo(tarea) }.getOrElse {
                Resultado(fallos = listOf(Fallo(Elemento("", tarea.titulo, esCarpeta = false), motivo(it))))
            }
            principal.post {
                tareas -= tarea
                avisar()
                alTerminar(resultado)
            }
        }
    }

    /** Espera a que no haya ninguna copia en marcha. */
    fun entreCopias(accion: () -> Unit) = copias.execute(accion)

    internal fun enPrincipal(accion: () -> Unit) {
        principal.post {
            accion()
            avisar()
        }
    }

    internal fun aparte(accion: () -> Unit) = auxiliar.execute(accion)

    private fun avisar() {
        ServicioTransferencias.actualizar()
        alCambiar()
    }

    fun contar(n: Int) = if (n == 1) "1 elemento" else "$n elementos"
}
