package app.explorador

import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import java.io.File

/** Avisa cuando cambia el contenido de una carpeta del dispositivo, aunque lo cambie otra aplicación. */
class Vigilante(private val alCambiar: () -> Unit) {
    private val principal = Handler(Looper.getMainLooper())
    private var observador: FileObserver? = null
    private var vigilada: String? = null

    fun vigilar(carpeta: String?) {
        if (carpeta == vigilada) return
        observador?.stopWatching()
        principal.removeCallbacksAndMessages(null)
        vigilada = carpeta
        observador = carpeta?.let(::observar)
    }

    private fun observar(carpeta: String) = object : FileObserver(File(carpeta), CAMBIOS) {
        override fun onEvent(suceso: Int, nombre: String?) {
            // Agrupa los cambios seguidos, como al copiar muchos archivos.
            principal.removeCallbacksAndMessages(null)
            principal.postDelayed({ if (vigilada == carpeta) alCambiar() }, 400)
        }
    }.apply { startWatching() }

    private companion object {
        const val CAMBIOS = FileObserver.CREATE or FileObserver.DELETE or FileObserver.CLOSE_WRITE or
            FileObserver.MOVED_FROM or FileObserver.MOVED_TO
    }
}
