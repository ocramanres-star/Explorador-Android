package app.explorador

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import java.lang.ref.WeakReference

/**
 * Estado de Ctrl y Mayús para toda la app. Android no lo incluye en los eventos de arrastre, pero
 * las teclas siguen llegando a la ventana que tiene el foco, normalmente la de origen. Como todas
 * las ventanas comparten proceso, la de destino puede consultarlo aquí.
 */
object Teclas {
    private var meta = 0
    val ctrl get() = meta and KeyEvent.META_CTRL_ON != 0
    val mayus get() = meta and KeyEvent.META_SHIFT_ON != 0

    fun registrar(evento: KeyEvent) {
        meta = evento.metaState
        if (evento.action == KeyEvent.ACTION_UP && evento.isCanceled) {
            // La ventana perdió el foco con la tecla pulsada: no darla por mantenida.
            when (evento.keyCode) {
                KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT ->
                    meta = meta and KeyEvent.META_CTRL_MASK.inv()
                KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT ->
                    meta = meta and KeyEvent.META_SHIFT_MASK.inv()
            }
        }
    }

    fun registrar(evento: MotionEvent) {
        meta = evento.metaState
    }

    override fun toString() = listOfNotNull("Ctrl".takeIf { ctrl }, "Mayús".takeIf { mayus })
        .joinToString("+").ifEmpty { "ninguna" }
}

enum class Puntero { RATON, DEDO, S_PEN }

/** Arrastre en curso. Los archivos se quedan dentro de la app: no viajan en los datos del sistema. */
class Arrastre(
    val archivos: List<Elemento>,
    val puntero: Puntero,
    val ventanaOrigen: Int,
    val carpetaOrigen: Elemento,
    vista: View,
) {
    val vistaOrigen = WeakReference(vista)
    var etiqueta = ""

    companion object {
        const val MIME = "application/vnd.app.explorador.archivos"
        var actual: Arrastre? = null
    }
}

/** Lo cortado o copiado, común a todas las ventanas. */
object Portapapeles {
    var archivos: List<Elemento> = emptyList()
        private set
    var cortado = false
        private set

    fun poner(nuevos: List<Elemento>, cortar: Boolean) {
        archivos = nuevos
        cortado = cortar
    }

    fun vaciar() = poner(emptyList(), cortar = false)
}
