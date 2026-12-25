package app.explorador

import android.app.Activity
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver

/** Cuánto tarda la aplicación en abrirse cuando no estaba en memoria, contado desde que Android recibe el toque. */
object Cronometro {
    private var terminado = false
    private val pasos = mutableListOf<String>()

    fun marcar(paso: String) {
        if (terminado) return
        val hora = ahora()
        pasos += "$paso $hora"
        Log.i(ETIQUETA, "$hora ms: $paso")
    }

    /** Las vistas ya tienen su tamaño y se van a dibujar por primera vez. */
    fun marcarAlDibujar(vista: View) {
        if (terminado) return
        vista.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                vista.viewTreeObserver.removeOnPreDrawListener(this)
                marcar("primer dibujo")
                return true
            }
        })
    }

    /** Ya se ven los archivos. Solo cuenta la primera ventana. */
    fun terminar(ventana: Activity) {
        if (terminado) return
        marcar("contenido")
        terminado = true
        Pruebas.anotar("abierta en ${ahora()} ms (${pasos.joinToString()})")
        ventana.reportFullyDrawn()
    }

    private fun ahora() = SystemClock.elapsedRealtime() - Process.getStartRequestedElapsedRealtime()

    private const val ETIQUETA = "Arranque"
}
