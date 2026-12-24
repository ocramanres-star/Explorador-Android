package app.explorador

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Cola de copias común a todas las ventanas: sigue aunque se cierre la que la inició. */
object Operaciones {
    data class Estado(val titulo: String, val hecho: Long = 0, val total: Long = 0)

    private val hilo = Executors.newSingleThreadExecutor()
    private val principal = Handler(Looper.getMainLooper())
    private val cancelar = AtomicBoolean()

    var estado: Estado? = null
        private set

    /** Operaciones en curso o en cola; solo se usa desde el hilo principal. */
    var pendientes = 0
        private set

    fun cancelar() = cancelar.set(true)

    fun lanzar(
        contexto: Context,
        archivos: List<Elemento>,
        desde: Unidad,
        destino: Elemento,
        hacia: Unidad,
        mover: Boolean,
        alCambiar: () -> Unit,
        alTerminar: (Resultado) -> Unit,
    ) {
        val titulo = (if (mover) "Moviendo " else "Copiando ") + contar(archivos.size)
        pendientes++
        ServicioTransferencias.iniciar(contexto)
        hilo.execute {
            cancelar.set(false)
            publicar(Estado(titulo), alCambiar)
            var ultimo = 0L
            val resultado = Traslado(cancelar::get) { hecho, total ->
                val ahora = System.currentTimeMillis()
                if (ahora - ultimo > 100) {
                    ultimo = ahora
                    publicar(Estado(titulo, hecho, total), alCambiar)
                }
            }.transferir(archivos, desde, destino, hacia, mover)
            principal.post {
                estado = null
                pendientes--
                ServicioTransferencias.actualizar()
                alCambiar()
                alTerminar(resultado)
            }
        }
    }

    private fun publicar(nuevo: Estado, alCambiar: () -> Unit) {
        principal.post {
            estado = nuevo
            ServicioTransferencias.actualizar()
            alCambiar()
        }
    }

    fun contar(n: Int) = if (n == 1) "1 elemento" else "$n elementos"
}
