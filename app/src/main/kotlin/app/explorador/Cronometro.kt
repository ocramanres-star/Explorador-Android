package app.explorador

import android.app.Activity
import android.os.Process
import android.os.SystemClock
import android.util.Log

/** Cuánto tarda la aplicación en abrirse cuando no estaba en memoria, contado desde que Android recibe el toque. */
object Cronometro {
    private var terminado = false

    fun marcar(paso: String) {
        if (!terminado) Log.i(ETIQUETA, "${ahora()} ms: $paso")
    }

    /** Ya se ven los archivos. Solo cuenta la primera ventana. */
    fun terminar(ventana: Activity) {
        if (terminado) return
        marcar("contenido")
        terminado = true
        Pruebas.anotar("abierta en ${ahora()} ms")
        ventana.reportFullyDrawn()
    }

    private fun ahora() = SystemClock.elapsedRealtime() - Process.getStartRequestedElapsedRealtime()

    private const val ETIQUETA = "Arranque"
}
