package app.explorador

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow

/**
 * Las fotos y los vídeos de una carpeta, uno detrás de otro, y los gestos sobre ellos. Solo hay tres hojas:
 * la que se ve y las de los lados.
 */
@SuppressLint("ViewConstructor")
class LienzoVisor(contexto: Context, piezas: Piezas, private val oyente: Oyente) : FrameLayout(contexto) {
    interface Oyente {
        /** Hay que leer lo que lleva la hoja, si lleva algo. */
        fun cargar(hoja: HojaVisor)

        /** La hoja que se ve es otra. */
        fun alCambiar()

        /** Un solo toque, o un clic. */
        fun alTocar(puntero: Puntero)

        /** Dos toques, si se ha elegido que paren y sigan el vídeo. */
        fun alAlternar()

        /** El dedo se deja quieto sobre un vídeo, si se ha elegido que vaya más rápido, y cuando se levanta. */
        fun alMantener(puesto: Boolean)

        /** Dos toques o más en un lado de un vídeo: 1 hacia delante, -1 hacia atrás. */
        fun alSaltar(sentido: Int)

        /** El dedo está a [distancia] de donde se puso; null cuando se levanta. */
        fun alDeslizar(distancia: Float?)
        fun alAmpliar(hoja: HojaVisor)
    }

    private enum class Modo { NADA, OTRO, PAGINA, DESLIZAR, MOVER, AMPLIAR, LUPA, RAPIDO }

    private val hojas = List(3) { HojaVisor(contexto, piezas) }
    private var base = 1
    private var elementos = emptyList<Elemento>()
    var indice = 0
        private set
    val total get() = elementos.size
    val actual get() = hoja(0)
    val vecinas get() = listOf(hoja(1), hoja(-1))

    private val separacion = piezas.dp(24)
    private var desplazada = 0f
    private var animacion: ValueAnimator? = null
    private var alLlegar: (() -> Unit)? = null

    private val margen = ViewConfiguration.get(contexto).scaledTouchSlop
    private val espera = Handler(Looper.getMainLooper())
    private val toques = Toques()
    private var modo = Modo.NADA
    private val alQuedarse = Runnable {
        if (modo != Modo.NADA) return@Runnable
        modo = when (Opciones.mantenerVisor) {
            MantenerVisor.AMPLIAR -> Modo.LUPA
            MantenerVisor.RAPIDO -> if (actual.esVideo) Modo.RAPIDO else return@Runnable
            MantenerVisor.NADA -> return@Runnable
        }
        toques.olvidar()
        espera.removeCallbacksAndMessages(null)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        antesY = ultimaY
        if (modo == Modo.RAPIDO) oyente.alMantener(true)
    }
    private var ultimaY = 0f
    private var velocidad: VelocityTracker? = null
    private var inicioX = 0f
    private var inicioY = 0f
    private var antesX = 0f
    private var antesY = 0f
    private var antesSeparados = 0f
    private var ultimaRueda = 0L

    init {
        hojas.forEach { addView(it, MATCH_PARENT, MATCH_PARENT) }
        clipChildren = true
    }

    private fun hoja(lado: Int) = hojas[Math.floorMod(base + lado, 3)]

    fun poner(lista: List<Elemento>, cual: Int) {
        elementos = lista
        indice = cual
        for (lado in listOf(0, 1, -1)) {
            hoja(lado).poner(lista.getOrNull(cual + lado))
            oyente.cargar(hoja(lado))
        }
        colocar(0f)
        oyente.alCambiar()
    }

    /** Más o menos archivos alrededor, sin tocar el que se está viendo. */
    fun completar(lista: List<Elemento>, cual: Int) {
        elementos = lista
        indice = cual
        for (lado in listOf(1, -1)) {
            hoja(lado).poner(lista.getOrNull(cual + lado))
            oyente.cargar(hoja(lado))
        }
        oyente.alCambiar()
    }

    fun puede(sentido: Int) = indice + sentido in elementos.indices

    /** Al siguiente con 1 y al anterior con -1. Devuelve si había. */
    fun pasar(sentido: Int): Boolean {
        terminarAnimacion()
        if (!puede(sentido)) return false
        val destino = -sentido * (width + separacion).toFloat()
        animar(destino) { llegar(sentido) }
        return true
    }

    fun irA(cual: Int) {
        terminarAnimacion()
        if (cual != indice && cual in elementos.indices) poner(elementos, cual)
    }

    private fun llegar(sentido: Int) {
        base = Math.floorMod(base + sentido, 3)
        indice += sentido
        // La que ya no está al lado pasa a ser la siguiente de la nueva.
        val nueva = hoja(sentido)
        nueva.poner(elementos.getOrNull(indice + sentido))
        colocar(0f)
        val dejada = hoja(-sentido)
        dejada.encuadre.entero()
        dejada.recolocar()
        oyente.alCambiar()
        oyente.cargar(nueva)
    }

    private fun animar(hasta: Float, hacer: () -> Unit) {
        // En el dispositivo se pueden haber quitado las animaciones.
        if (!ValueAnimator.areAnimatorsEnabled()) {
            colocar(hasta)
            return hacer()
        }
        alLlegar = hacer
        val nueva = ValueAnimator.ofFloat(desplazada, hasta)
        animacion = nueva
        nueva.duration = 180
        nueva.addUpdateListener { if (animacion === nueva) colocar(it.animatedValue as Float) }
        nueva.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(acabada: Animator) {
                if (animacion === acabada) terminarAnimacion()
            }
        })
        nueva.start()
    }

    /** Si aún se está pasando a otro, se da por hecho. */
    private fun terminarAnimacion() {
        val (enCurso, hacer) = animacion to alLlegar
        animacion = null
        alLlegar = null
        enCurso?.cancel()
        hacer?.invoke()
    }

    private fun colocar(cuanto: Float) {
        desplazada = cuanto
        for (lado in -1..1) hoja(lado).translationX = lado * (width + separacion) + cuanto
    }

    override fun onSizeChanged(w: Int, h: Int, antesW: Int, antesH: Int) {
        super.onSizeChanged(w, h, antesW, antesH)
        colocar(0f)
    }

    // ---- Ampliar ----

    /** En un punto de la vista; sin decirlo, en el centro. */
    fun ampliar(factor: Float, x: Float = width / 2f, y: Float = height / 2f) {
        actual.encuadre.ampliar(factor, x - width / 2f, y - height / 2f)
        encuadrado()
    }

    fun verEntero() {
        actual.encuadre.entero()
        encuadrado()
    }

    private fun encuadrado() {
        actual.recolocar()
        oyente.alAmpliar(actual)
    }

    // ---- Dedo, lápiz y botón del ratón ----

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(evento: MotionEvent): Boolean {
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                terminarAnimacion()
                modo = if (Puntero.conSecundario(evento)) Modo.OTRO else Modo.NADA
                inicioX = evento.x
                inicioY = evento.y
                antesX = evento.x
                antesY = evento.y
                velocidad = VelocityTracker.obtain()
                velocidad?.addMovement(evento)
                ultimaY = evento.y
                removeCallbacks(alQuedarse)
                if (modo == Modo.NADA && Puntero.de(evento) != Puntero.RATON) postDelayed(alQuedarse, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                dejar()
                modo = Modo.AMPLIAR
                medirDedos(evento)
            }
            MotionEvent.ACTION_MOVE -> {
                velocidad?.addMovement(evento)
                mover(evento)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // Con el dedo que queda se puede seguir moviendo lo ampliado.
                val queda = (0 until evento.pointerCount).first { it != evento.actionIndex }
                antesX = evento.getX(queda)
                antesY = evento.getY(queda)
                modo = if (evento.pointerCount > 2) Modo.OTRO else Modo.MOVER
            }
            MotionEvent.ACTION_UP -> soltar(evento)
            MotionEvent.ACTION_CANCEL -> {
                dejar()
                terminar()
            }
        }
        return true
    }

    private fun mover(evento: MotionEvent) {
        val (dx, dy) = evento.x - inicioX to evento.y - inicioY
        ultimaY = evento.y
        if (modo == Modo.NADA && hypot(dx, dy) > margen) {
            modo = when {
                actual.encuadre.ampliado -> Modo.MOVER
                abs(dy) > abs(dx) -> Modo.OTRO
                actual.esVideo && Opciones.deslizarAvanza -> Modo.DESLIZAR
                else -> Modo.PAGINA
            }
            if (modo != Modo.DESLIZAR) {
                // Que no dé un salto por lo recorrido hasta aquí.
                inicioX = evento.x
                antesX = evento.x
                antesY = evento.y
                return
            }
        }
        when (modo) {
            // Al llegar al final se nota que no hay más.
            Modo.PAGINA -> colocar(if (puede(if (dx < 0) 1 else -1)) dx else dx / 4)
            Modo.DESLIZAR -> oyente.alDeslizar(dx)
            Modo.MOVER -> {
                actual.encuadre.mover(evento.x - antesX, evento.y - antesY)
                antesX = evento.x
                antesY = evento.y
                actual.recolocar()
            }
            Modo.AMPLIAR -> if (evento.pointerCount >= 2) {
                val (x, y, separados) = Triple(antesX, antesY, antesSeparados)
                medirDedos(evento)
                actual.encuadre.mover(antesX - x, antesY - y)
                if (separados > 0) ampliar(antesSeparados / separados, antesX, antesY)
            }
            // Alrededor del punto en el que se puso el dedo.
            Modo.LUPA -> {
                ampliar(exp((antesY - evento.y) / (LUPA * resources.displayMetrics.density)), inicioX, inicioY)
                antesY = evento.y
            }
            Modo.NADA, Modo.OTRO, Modo.RAPIDO -> Unit
        }
    }

    private fun medirDedos(evento: MotionEvent) {
        antesX = (evento.getX(0) + evento.getX(1)) / 2
        antesY = (evento.getY(0) + evento.getY(1)) / 2
        antesSeparados = hypot(evento.getX(0) - evento.getX(1), evento.getY(0) - evento.getY(1))
    }

    private fun soltar(evento: MotionEvent) {
        when (modo) {
            Modo.NADA -> toque(evento)
            Modo.DESLIZAR -> oyente.alDeslizar(null)
            Modo.RAPIDO -> oyente.alMantener(false)
            Modo.PAGINA -> {
                velocidad?.computeCurrentVelocity(1000)
                val rapidez = velocidad?.xVelocity ?: 0f
                val sentido = if (desplazada < 0) 1 else -1
                val lanzada = abs(rapidez) > RAPIDEZ * resources.displayMetrics.density && (rapidez < 0) == (sentido == 1)
                if (!(lanzada || abs(desplazada) > width / 3) || !pasar(sentido)) animar(0f) {}
            }
            else -> Unit
        }
        terminar()
    }

    /** Se abandona lo que se estuviera haciendo con un dedo. */
    private fun dejar() {
        removeCallbacks(alQuedarse)
        when (modo) {
            Modo.PAGINA -> colocar(0f)
            Modo.DESLIZAR -> oyente.alDeslizar(null)
            Modo.RAPIDO -> oyente.alMantener(false)
            else -> Unit
        }
    }

    private fun terminar() {
        removeCallbacks(alQuedarse)
        modo = Modo.NADA
        velocidad?.recycle()
        velocidad = null
    }

    private fun toque(evento: MotionEvent) {
        val video = actual.esVideo
        val puntero = Puntero.de(evento)
        // En los bordes, un toque cambia de archivo; ahí no hay que esperar a si llega otro.
        val borde = (width * BORDE).coerceIn(BORDE_MENOR * resources.displayMetrics.density, BORDE_MAYOR * resources.displayMetrics.density)
        val sentido = if (evento.x < width / 2f) -1 else 1
        if (Opciones.bordesPasan && !actual.encuadre.ampliado && (evento.x < borde || evento.x > width - borde)) {
            toques.olvidar()
            espera.removeCallbacksAndMessages(null)
            if (!pasar(sentido)) oyente.alTocar(puntero)
            return
        }
        if (puntero == Puntero.RATON && video) return oyente.alTocar(puntero)
        val doble = (if (video) Opciones.dobleVideo else Opciones.dobleFoto).takeIf { it != DobleVisor.SALTAR || Opciones.saltoVideo > 0 }
        // Si no hay nada que esperar, los controles salen al momento.
        if (doble == null || doble == DobleVisor.NADA) return oyente.alTocar(puntero)
        val tiempo = Opciones.gestos(puntero).tiempoDoble
        val cuantos = toques.otro(actual.turno to if (doble == DobleVisor.SALTAR) sentido else 0, evento.downTime, evento.eventTime, tiempo)
        espera.removeCallbacksAndMessages(null)
        when {
            cuantos == 1 -> espera.postAtTime({ oyente.alTocar(puntero) }, evento.eventTime + tiempo)
            doble == DobleVisor.SALTAR -> oyente.alSaltar(sentido)
            doble == DobleVisor.PAUSA -> {
                toques.olvidar()
                oyente.alAlternar()
            }
            else -> {
                toques.olvidar()
                if (actual.encuadre.ampliado) verEntero() else ampliar(DOBLE, evento.x, evento.y)
            }
        }
    }

    // ---- Rueda ----

    override fun onGenericMotionEvent(evento: MotionEvent): Boolean {
        if (evento.actionMasked != MotionEvent.ACTION_SCROLL) return super.onGenericMotionEvent(evento)
        val cuanto = evento.getAxisValue(MotionEvent.AXIS_VSCROLL)
        if (cuanto == 0f) return false
        if (evento.metaState and KeyEvent.META_CTRL_ON != 0) {
            ampliar(PASO.pow(cuanto), evento.x, evento.y)
        } else if (evento.eventTime - ultimaRueda > ENTRE_RUEDAS) {
            // Una rueda suave manda muchos avisos seguidos.
            ultimaRueda = evento.eventTime
            pasar(if (cuanto < 0) 1 else -1)
        }
        return true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        espera.removeCallbacksAndMessages(null)
        removeCallbacks(alQuedarse)
    }

    companion object {
        /** La franja de cada lado, en parte del ancho y con sus límites en dp. */
        const val BORDE = 0.12f
        private const val BORDE_MENOR = 48f
        private const val BORDE_MAYOR = 120f
        private const val RAPIDEZ = 400
        private const val DOBLE = 2.5f

        /** Los dp que hay que mover el dedo para que se vea unas 2,7 veces más grande. */
        private const val LUPA = 110f
        const val PASO = 1.25f
        private const val ENTRE_RUEDAS = 120L
    }
}
