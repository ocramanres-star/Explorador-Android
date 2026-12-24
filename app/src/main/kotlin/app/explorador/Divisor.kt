package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View

/** La separación entre las dos vistas. Se arrastra para dar más sitio a una; un doble toque las iguala. */
@SuppressLint("ViewConstructor")
class Divisor(contexto: Context, private val piezas: Piezas, private val alMover: (Float) -> Unit) : View(contexto) {
    /** Una vista encima de la otra: el divisor va de lado a lado. */
    var vertical = false
        set(valor) {
            field = valor
            val forma = if (valor) PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW else PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW
            pointerIcon = PointerIcon.getSystemIcon(context, forma)
            invalidate()
        }
    private var ultimoToque = 0L
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        setBackgroundColor(piezas.tema.fondoPanel)
        contentDescription = "Divisor de las vistas"
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(evento: MotionEvent): Boolean {
        val padre = parent as? View ?: return false
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                if (evento.eventTime - ultimoToque < 300) alMover(0.5f)
                ultimoToque = evento.eventTime
            }
            MotionEvent.ACTION_MOVE -> {
                val sitio = if (vertical) (y + evento.y) / padre.height else (x + evento.x) / padre.width
                if (evento.eventTime - ultimoToque > 100) alMover(sitio.coerceIn(0.2f, 0.8f))
            }
        }
        return true
    }

    override fun onDraw(lienzo: Canvas) {
        // Un tirador en el centro: indica que se puede arrastrar.
        val (largo, grueso) = piezas.dp(36) / 2f to piezas.dp(4) / 2f
        val (medioX, medioY) = width / 2f to height / 2f
        pincel.color = piezas.tema.textoSecundario
        val (dx, dy) = if (vertical) largo to grueso else grueso to largo
        lienzo.drawRoundRect(medioX - dx, medioY - dy, medioX + dx, medioY + dy, grueso, grueso, pincel)
    }

    companion object {
        const val GROSOR = 16
    }
}
