package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.GridView
import kotlin.math.hypot

/**
 * La zona de archivos. Reconoce los gestos que no pertenecen a un solo elemento: los de los otros botones
 * del ratón o del lápiz, tocar con dos dedos, pulsar en un hueco vacío y seleccionar con un recuadro.
 */
@SuppressLint("ViewConstructor")
class Cuadricula(contexto: Context, private val piezas: Piezas, private val oyente: Oyente) : GridView(contexto) {
    interface Oyente {
        fun gesto(accion: AccionGesto, puntos: List<Pair<Float, Float>>)
        fun pulsarHueco()

        /** Arrastrar lo que hay en [vista] con el botón del lápiz. */
        fun arrastrar(vista: View)
        fun empezarRecuadro()
        fun recuadro(posiciones: Set<Int>)
    }

    /** Intro abre lo elegido, y eso lo decide la ventana: Android lo tomaría como un clic en ningún sitio. */
    override fun onKeyDown(codigo: Int, evento: KeyEvent) =
        if (codigo == KeyEvent.KEYCODE_ENTER || codigo == KeyEvent.KEYCODE_NUMPAD_ENTER) false else super.onKeyDown(codigo, evento)

    private enum class Gesto(val propio: Boolean) {
        NINGUNO(false), HUECO(false), DOS_DEDOS(true), SECUNDARIO(true), CENTRAL(true), RECUADRO(true), DESCARTADO(true)
    }

    private var gesto = Gesto.NINGUNO
    private var gestos = Opciones.gestos(Puntero.DEDO)
    private var puntero = Puntero.DEDO
    private var puntos = emptyList<Pair<Float, Float>>()
    private var inicio = 0L
    private val margen = ViewConfiguration.get(contexto).scaledTouchSlop * 2

    private var recuadro: Rect? = null
    private var dentro: Set<Int>? = null
    private val pincel = Paint()

    @SuppressLint("ClickableViewAccessibility")
    override fun dispatchTouchEvent(evento: MotionEvent): Boolean {
        Teclas.registrar(evento)
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                puntero = Puntero.de(evento)
                gestos = Opciones.gestos(puntero)
                empezar(
                    evento,
                    when {
                        Puntero.conSecundario(evento) -> Gesto.SECUNDARIO
                        evento.buttonState and MotionEvent.BUTTON_TERTIARY != 0 -> Gesto.CENTRAL
                        pointToPosition(evento.x.toInt(), evento.y.toInt()) == INVALID_POSITION -> Gesto.HUECO
                        else -> Gesto.NINGUNO
                    },
                )
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (gesto != Gesto.SECUNDARIO && gesto != Gesto.RECUADRO) {
                // El primer dedo deja de contar como toque o pulsación larga sobre su elemento.
                if (!gesto.propio) anular(evento)
                empezar(evento, if (evento.pointerCount == 2) Gesto.DOS_DEDOS else Gesto.DESCARTADO)
            }
            MotionEvent.ACTION_MOVE -> mover(evento)
            MotionEvent.ACTION_UP -> {
                val hecho = gesto
                gesto = Gesto.NINGUNO
                val corto = evento.eventTime - inicio < DURACION_MAXIMA
                when (hecho) {
                    Gesto.HUECO -> if (corto) oyente.pulsarHueco()
                    Gesto.SECUNDARIO -> oyente.gesto(gestos.secundario, puntos)
                    Gesto.DOS_DEDOS -> if (corto) oyente.gesto(gestos.secundario, puntos)
                    Gesto.CENTRAL -> oyente.gesto(gestos.central, puntos)
                    Gesto.RECUADRO -> quitarRecuadro()
                    Gesto.NINGUNO, Gesto.DESCARTADO -> Unit
                }
                if (hecho.propio) return true
            }
            MotionEvent.ACTION_CANCEL -> {
                val propio = gesto.propio
                gesto = Gesto.NINGUNO
                quitarRecuadro()
                if (propio) return true
            }
        }
        return if (gesto.propio) true else super.dispatchTouchEvent(evento)
    }

    private fun mover(evento: MotionEvent) {
        if (gesto == Gesto.RECUADRO) return marcar(evento)
        if (!seHaMovido(evento)) return
        when (gesto) {
            Gesto.HUECO -> if (gestos.comoRaton) {
                anular(evento)
                empezarRecuadro(evento)
            } else {
                gesto = Gesto.NINGUNO
            }
            Gesto.DOS_DEDOS -> gesto = Gesto.DESCARTADO
            Gesto.SECUNDARIO -> if (puntero == Puntero.S_PEN) {
                val vista = getChildAt(pointToPosition(puntos[0].first.toInt(), puntos[0].second.toInt()) - firstVisiblePosition)
                if (gestos.conBoton == AccionGesto.RECUADRO || vista == null) {
                    empezarRecuadro(evento)
                } else {
                    gesto = Gesto.DESCARTADO
                    oyente.arrastrar(vista)
                }
            }
            else -> Unit
        }
    }

    private fun anular(evento: MotionEvent) {
        val anulado = MotionEvent.obtain(evento).apply { action = MotionEvent.ACTION_CANCEL }
        super.dispatchTouchEvent(anulado)
        anulado.recycle()
    }

    private fun empezar(evento: MotionEvent, nuevo: Gesto) {
        gesto = nuevo
        inicio = evento.eventTime
        puntos = (0 until evento.pointerCount).map { evento.getX(it) to evento.getY(it) }
    }

    private fun seHaMovido(evento: MotionEvent) = (0 until minOf(evento.pointerCount, puntos.size)).any {
        hypot(evento.getX(it) - puntos[it].first, evento.getY(it) - puntos[it].second) > margen
    }

    // ---- Recuadro ----

    private fun empezarRecuadro(evento: MotionEvent) {
        gesto = Gesto.RECUADRO
        parent.requestDisallowInterceptTouchEvent(true)
        dentro = null
        oyente.empezarRecuadro()
        marcar(evento)
    }

    private fun marcar(evento: MotionEvent) {
        val (x0, y0) = puntos[0]
        val zona = Rect(minOf(x0, evento.x).toInt(), minOf(y0, evento.y).toInt(), maxOf(x0, evento.x).toInt(), maxOf(y0, evento.y).toInt())
        recuadro = zona
        invalidate()
        val sitio = Rect()
        val tocados = (0 until childCount).filter {
            getChildAt(it).getHitRect(sitio)
            if (Opciones.encerrar) zona.contains(sitio) else Rect.intersects(zona, sitio)
        }.map { it + firstVisiblePosition }.toSet()
        if (tocados != dentro) {
            dentro = tocados
            oyente.recuadro(tocados)
        }
    }

    private fun quitarRecuadro() {
        if (recuadro == null) return
        recuadro = null
        invalidate()
    }

    override fun dispatchDraw(lienzo: Canvas) {
        super.dispatchDraw(lienzo)
        val zona = recuadro ?: return
        pincel.style = Paint.Style.FILL
        pincel.color = piezas.tema.acento and 0x00FFFFFF or 0x30000000
        lienzo.drawRect(zona, pincel)
        pincel.style = Paint.Style.STROKE
        pincel.strokeWidth = piezas.dp(1).toFloat()
        pincel.color = piezas.tema.acento
        lienzo.drawRect(zona, pincel)
    }

    private companion object {
        const val DURACION_MAXIMA = 700L
    }
}
