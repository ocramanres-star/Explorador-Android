package app.explorador

import android.app.Activity
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import kotlin.concurrent.thread

/** Cuánto tarda la aplicación en abrirse cuando no estaba en memoria, contado desde que Android recibe el toque. */
object Cronometro {
    @Volatile private var terminado = false
    private val pasos = mutableListOf<String>()

    fun marcar(paso: String) {
        if (terminado) return
        if (pasos.isEmpty() && Log.isLoggable(MUESTRAS, Log.DEBUG)) tomarMuestras()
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

    /**
     * Mira cada poco qué está haciendo el hilo principal y, al terminar, escribe en qué se ha ido el tiempo.
     * Solo para medir: se activa con `adb shell setprop log.tag.ArranqueMuestras DEBUG`.
     */
    private fun tomarMuestras() = thread(name = MUESTRAS) {
        val principal = Looper.getMainLooper().thread
        val muestras = mutableListOf<Array<StackTraceElement>>()
        while (!terminado) {
            muestras += principal.stackTrace
            SystemClock.sleep(2)
        }
        fun escribir(iguales: List<Array<StackTraceElement>>, nivel: Int) {
            iguales.filter { it.size > nivel }.groupBy { it[it.size - 1 - nivel].run { "$className.$methodName" } }
                .entries.sortedByDescending { it.value.size }
                .forEach { (metodo, suyas) ->
                    if (suyas.size * 100 < muestras.size * 2) return@forEach
                    Log.d(MUESTRAS, "${" ".repeat(nivel)}${suyas.size * 100 / muestras.size} % ${metodo.substringAfterLast("widget.").removePrefix("app.explorador.")}")
                    escribir(suyas, nivel + 1)
                }
        }
        Log.d(MUESTRAS, "${muestras.size} muestras")
        escribir(muestras, 0)
    }

    private fun ahora() = SystemClock.elapsedRealtime() - Process.getStartRequestedElapsedRealtime()

    private const val ETIQUETA = "Arranque"
    private const val MUESTRAS = "ArranqueMuestras"
}
