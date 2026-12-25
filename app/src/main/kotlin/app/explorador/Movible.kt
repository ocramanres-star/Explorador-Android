package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.hypot

/**
 * Algo que se pulsa, tiene menú y se puede llevar a otro sitio: con el ratón, arrastrando y con el botón
 * derecho; con el dedo o el lápiz, manteniendo pulsado y con dos dedos.
 */
@SuppressLint("ViewConstructor")
open class Movible(contexto: Context) : Horizontal(contexto) {
    var alPedirMenu: () -> Unit = {}
    var alCentral: () -> Unit = {}

    /** Sin esto, mantener pulsado abre el menú. */
    var alArrastrar: ((Puntero) -> Unit)? = null

    /** Con qué se ha tocado la última vez. */
    var puntero = Puntero.DEDO
        private set
    private var horas: Pair<Long, Long>? = null
    private var x0 = 0f
    private var y0 = 0f
    private var pulsada = false
    private var dosDedos = 0L

    init {
        setOnLongClickListener {
            alArrastrar?.invoke(puntero) ?: alPedirMenu()
            true
        }
    }

    /** Cuándo bajó y se levantó en el toque que ha hecho clic. Sin toque, viene de una herramienta de accesibilidad. */
    protected fun horasDelToque(): Pair<Long, Long> {
        val hechas = horas ?: SystemClock.uptimeMillis().let { it to it }
        horas = null
        return hechas
    }

    // El segundo dedo puede caer sobre un botón de dentro: se mira antes de repartir el toque.
    override fun onInterceptTouchEvent(evento: MotionEvent) = evento.pointerCount > 1

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(evento: MotionEvent): Boolean {
        if (evento.actionMasked == MotionEvent.ACTION_UP) horas = evento.downTime to evento.eventTime
        if (evento.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE) return conRaton(evento)
        puntero = if (evento.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) Puntero.S_PEN else Puntero.DEDO
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN -> dosDedos = 0
            MotionEvent.ACTION_POINTER_DOWN -> {
                dosDedos = if (evento.pointerCount == 2) evento.eventTime else 0
                // Deja de ser un toque o una pulsación larga de un solo dedo.
                val anular = MotionEvent.obtain(evento).apply { action = MotionEvent.ACTION_CANCEL }
                super.onTouchEvent(anular)
                anular.recycle()
                return true
            }
            MotionEvent.ACTION_UP -> if (dosDedos > 0) {
                if (evento.eventTime - dosDedos < 700) alPedirMenu()
                dosDedos = 0
                return true
            }
        }
        return if (evento.pointerCount > 1 || dosDedos > 0) true else super.onTouchEvent(evento)
    }

    private fun conRaton(evento: MotionEvent): Boolean {
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                puntero = Puntero.RATON
                parent.requestDisallowInterceptTouchEvent(true)
                pulsada = evento.buttonState and MotionEvent.BUTTON_PRIMARY != 0
                x0 = evento.x
                y0 = evento.y
                if (evento.buttonState and MotionEvent.BUTTON_SECONDARY != 0) alPedirMenu()
                if (evento.buttonState and MotionEvent.BUTTON_TERTIARY != 0) post { alCentral() }
            }
            MotionEvent.ACTION_MOVE ->
                if (pulsada && hypot(evento.x - x0, evento.y - y0) > ViewConfiguration.get(context).scaledTouchSlop) {
                    val arrastrar = alArrastrar
                    if (arrastrar != null) {
                        pulsada = false
                        arrastrar(Puntero.RATON)
                    }
                }
            MotionEvent.ACTION_UP -> if (pulsada) {
                pulsada = false
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> pulsada = false
        }
        return true
    }
}
