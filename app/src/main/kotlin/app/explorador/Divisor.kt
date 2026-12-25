package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.hypot

/**
 * La separación entre las dos vistas. Se arrastra para dar más sitio a una y un doble toque las iguala. Su botón
 * central, o el botón central del ratón, ofrece cambiar cómo están puestas o quedarse con una sola.
 */
@SuppressLint("ViewConstructor")
class Divisor(
    contexto: Context, private val piezas: Piezas, private val alPulsar: () -> Unit, private val alMover: (Float) -> Unit,
) : View(contexto) {
    /** Una vista encima de la otra: el divisor va de lado a lado. */
    var vertical = false
        set(valor) {
            field = valor
            val forma = if (valor) PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW else PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW
            pointerIcon = PointerIcon.getSystemIcon(context, forma)
            icono = context.getDrawable(if (valor) R.drawable.ic_vista_pila else R.drawable.ic_vista_doble)!!.mutate().apply { setTint(piezas.tema.texto) }
            invalidate()
        }
    private var icono: Drawable? = null
    private var ultimoToque = 0L

    /** Se ha pulsado en el botón y todavía no se ha movido. */
    private var enBoton = false
    private var movido = false
    private var x0 = 0f
    private var y0 = 0f
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        setBackgroundColor(piezas.tema.fondoPanel)
        contentDescription = "Opciones de la vista doble"
        // Así también lo puede pulsar un lector de pantalla.
        setOnClickListener { alPulsar() }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(evento: MotionEvent): Boolean {
        val padre = parent as? View ?: return false
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                movido = false
                x0 = evento.rawX
                y0 = evento.rawY
                val desde = if (vertical) evento.x - width / 2f else evento.y - height / 2f
                enBoton = abs(desde) <= piezas.dp(LARGO) / 2f || evento.buttonState and MotionEvent.BUTTON_TERTIARY != 0
                if (enBoton) return true
                if (evento.eventTime - ultimoToque < Opciones.gestos(Puntero.de(evento)).tiempoDoble) alMover(0.5f)
            }
            MotionEvent.ACTION_MOVE -> {
                val sitio = if (vertical) (y + evento.y) / padre.height else (x + evento.x) / padre.width
                if (hypot(evento.rawX - x0, evento.rawY - y0) > ViewConfiguration.get(context).scaledTouchSlop) movido = true
                if (movido) alMover(sitio.coerceIn(0.2f, 0.8f))
            }
            MotionEvent.ACTION_UP -> if (!movido) {
                if (enBoton) performClick() else ultimoToque = evento.eventTime
            }
        }
        return true
    }

    override fun onDraw(lienzo: Canvas) {
        val (medioX, medioY) = width / 2f to height / 2f
        val (largo, grueso) = piezas.dp(LARGO) / 2f to piezas.dp(GROSOR - 4) / 2f
        val (dx, dy) = if (vertical) largo to grueso else grueso to largo
        pincel.color = piezas.tema.seleccion
        lienzo.drawRoundRect(medioX - dx, medioY - dy, medioX + dx, medioY + dy, grueso, grueso, pincel)
        val medio = piezas.dp(16) / 2
        icono?.setBounds(medioX.toInt() - medio, medioY.toInt() - medio, medioX.toInt() + medio, medioY.toInt() + medio)
        icono?.draw(lienzo)
    }

    companion object {
        const val GROSOR = 24
        private const val LARGO = 48
    }
}
