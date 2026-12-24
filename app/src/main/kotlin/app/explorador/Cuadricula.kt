package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.GridView
import kotlin.math.hypot

/**
 * La zona de archivos. Reconoce los gestos que no pertenecen a un solo elemento: el menú contextual
 * (clic derecho, o toque con dos dedos) y pulsar en un hueco vacío.
 */
@SuppressLint("ViewConstructor")
class Cuadricula(
    contexto: Context,
    private val alPedirMenu: (puntos: List<Pair<Float, Float>>) -> Unit,
    private val alPulsarHueco: () -> Unit,
) : GridView(contexto) {
    /** Intro abre lo elegido, y eso lo decide la ventana: Android lo tomaría como un clic en ningún sitio. */
    override fun onKeyDown(codigo: Int, evento: KeyEvent) =
        if (codigo == KeyEvent.KEYCODE_ENTER || codigo == KeyEvent.KEYCODE_NUMPAD_ENTER) false else super.onKeyDown(codigo, evento)

    private enum class Gesto { NINGUNO, DOS_DEDOS, BOTON_DERECHO, HUECO, DESCARTADO }

    private var gesto = Gesto.NINGUNO
    private var puntos = emptyList<Pair<Float, Float>>()
    private var inicio = 0L
    private val margen = ViewConfiguration.get(contexto).scaledTouchSlop * 2

    @SuppressLint("ClickableViewAccessibility")
    override fun dispatchTouchEvent(evento: MotionEvent): Boolean {
        Teclas.registrar(evento)
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val derecho = evento.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE &&
                    evento.buttonState and MotionEvent.BUTTON_SECONDARY != 0
                empezar(
                    evento,
                    when {
                        derecho -> Gesto.BOTON_DERECHO
                        pointToPosition(evento.x.toInt(), evento.y.toInt()) == INVALID_POSITION -> Gesto.HUECO
                        else -> Gesto.NINGUNO
                    },
                )
                if (derecho) return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (gesto != Gesto.BOTON_DERECHO) {
                // El primer dedo deja de contar como toque o pulsación larga sobre su elemento.
                if (gesto != Gesto.DOS_DEDOS && gesto != Gesto.DESCARTADO) {
                    val anular = MotionEvent.obtain(evento).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(anular)
                    anular.recycle()
                }
                empezar(evento, if (evento.pointerCount == 2) Gesto.DOS_DEDOS else Gesto.DESCARTADO)
                return true
            }
            MotionEvent.ACTION_MOVE -> if (seHaMovido(evento)) {
                if (gesto == Gesto.HUECO) gesto = Gesto.NINGUNO
                if (gesto == Gesto.DOS_DEDOS) gesto = Gesto.DESCARTADO
            }
            MotionEvent.ACTION_UP -> {
                val hecho = gesto
                gesto = Gesto.NINGUNO
                val corto = evento.eventTime - inicio < DURACION_MAXIMA
                if (hecho == Gesto.HUECO && corto) alPulsarHueco()
                if (hecho == Gesto.BOTON_DERECHO || hecho == Gesto.DOS_DEDOS && corto) alPedirMenu(puntos)
                if (hecho != Gesto.HUECO && hecho != Gesto.NINGUNO) return true
            }
            MotionEvent.ACTION_CANCEL -> gesto = Gesto.NINGUNO
        }
        if (gesto == Gesto.BOTON_DERECHO || gesto == Gesto.DOS_DEDOS || gesto == Gesto.DESCARTADO) return true
        return super.dispatchTouchEvent(evento)
    }

    private fun empezar(evento: MotionEvent, nuevo: Gesto) {
        gesto = nuevo
        inicio = evento.eventTime
        puntos = (0 until evento.pointerCount).map { evento.getX(it) to evento.getY(it) }
    }

    private fun seHaMovido(evento: MotionEvent) = (0 until minOf(evento.pointerCount, puntos.size)).any {
        hypot(evento.getX(it) - puntos[it].first, evento.getY(it) - puntos[it].second) > margen
    }

    private companion object {
        const val DURACION_MAXIMA = 700L
    }
}
