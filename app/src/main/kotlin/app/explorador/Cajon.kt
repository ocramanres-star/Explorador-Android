package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.DragEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout

/**
 * Decide cuándo se ve lo que solo aparece al pasar el cursor. Con el ratón se esconde al apartarlo; abierto
 * con el dedo, al tocar en otro sitio. Los eventos se los pasa la ventana, que ve también los de los botones.
 */
class Asomo(private val vista: View, private val zona: () -> View, private val ocupado: () -> Boolean, private val alCambiar: (Boolean) -> Unit) {
    /** Falso si está siempre visible o siempre oculto; aun así se puede pedir que se vea un rato. */
    var alPasar = false
    var abierto = false
        private set
    private var encima = false
    private var tocado = false
    private var programado = false
    private val esconder = Runnable {
        programado = false
        when {
            encima || tocado -> Unit
            ocupado() -> programar()
            else -> poner(false)
        }
    }

    fun abrir(conDedo: Boolean = false) {
        tocado = conDedo
        poner(true)
        if (!conDedo) programar()
    }

    fun cerrar() {
        tocado = false
        encima = false
        poner(false)
    }

    private fun poner(valor: Boolean) {
        if (abierto == valor) return
        abierto = valor
        alCambiar(valor)
    }

    private fun programar() {
        if (programado) return
        programado = true
        vista.postDelayed(esconder, ESPERA)
    }

    fun evento(evento: MotionEvent) {
        if (!abierto && !alPasar) return
        val dentro = contiene(evento)
        val puntero = Puntero.de(evento)
        val esCursor = puntero == Puntero.RATON || puntero == Puntero.S_PEN && evento.actionMasked in HOVER
        if (esCursor) {
            encima = dentro && evento.actionMasked != MotionEvent.ACTION_HOVER_EXIT
            if (encima && !abierto && evento.actionMasked != MotionEvent.ACTION_MOVE) poner(true)
            if (abierto && !encima && !tocado) programar()
        } else if (evento.actionMasked == MotionEvent.ACTION_DOWN && abierto) {
            encima = false
            tocado = dentro
            if (!dentro) programar()
        }
    }

    private fun contiene(evento: MotionEvent): Boolean {
        val lugar = zona()
        if (!lugar.isShown) return false
        val (izquierda, arriba) = IntArray(2).also(lugar::getLocationInWindow)
        return evento.x >= izquierda && evento.x < izquierda + lugar.width && evento.y >= arriba && evento.y < arriba + lugar.height
    }

    private companion object {
        /** Más que un doble toque: al esconderse, la lista se mueve. */
        const val ESPERA = 600L
        val HOVER = listOf(MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_HOVER_EXIT)
    }
}

/** La marca que queda en el borde en lugar de una barra escondida. */
@SuppressLint("ViewConstructor")
class Tirador(contexto: Context, private val piezas: Piezas, nombre: String, alAbrir: (conDedo: Boolean) -> Unit) : View(contexto) {
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        setBackgroundColor(piezas.tema.fondoPanel)
        contentDescription = "Mostrar: $nombre"
        setOnClickListener { alAbrir(true) }
        // También se abre para soltar algo dentro.
        setOnDragListener { _, evento ->
            if (evento.action == DragEvent.ACTION_DRAG_ENTERED) alAbrir(false)
            Arrastre.actual != null || ArrastrePestana.actual != null
        }
    }

    override fun onDraw(lienzo: Canvas) {
        val (largo, grueso) = piezas.dp(40) / 2f to piezas.dp(4) / 2f
        val (dx, dy) = if (width > height) largo to grueso else grueso to largo
        pincel.color = piezas.tema.textoSecundario
        lienzo.drawRoundRect(width / 2f - dx, height / 2f - dy, width / 2f + dx, height / 2f + dy, grueso, grueso, pincel)
    }

    companion object {
        const val GROSOR = 18
    }
}

/** El sitio de una barra: le da su grosor y la muestra, la esconde o deja solo un tirador. */
@SuppressLint("ViewConstructor")
class Cajon(private val ventana: MainActivity, piezas: Piezas, val barra: Barra, private val contenido: View) : FrameLayout(ventana) {
    private val asomo = Asomo(this, { this }, ::ocupado) { mostrar() }
    private val tirador = Tirador(ventana, piezas, barra.titulo) { asomo.abrir(it) }
    private var visibilidad = Visibilidad.FIJA

    init {
        addView(contenido)
        addView(tirador)
    }

    /** [grosor] en píxeles. */
    fun ajustar(ajuste: Ajuste, grosor: Int) {
        if (visibilidad != ajuste.visibilidad) asomo.cerrar()
        visibilidad = ajuste.visibilidad
        asomo.alPasar = visibilidad == Visibilidad.AL_PASAR
        medir(contenido, ajuste.lateral, grosor)
        medir(tirador, ajuste.lateral, context.dp(Tirador.GROSOR))
        mostrar()
    }

    private fun medir(vista: View, lateral: Boolean, grosor: Int) {
        val (ancho, alto) = if (lateral) grosor to MATCH_PARENT else MATCH_PARENT to grosor
        if (vista.layoutParams.width != ancho || vista.layoutParams.height != alto) vista.layoutParams = LayoutParams(ancho, alto)
    }

    fun evento(evento: MotionEvent) = asomo.evento(evento)

    /** La muestra aunque esté oculta, mientras se use. */
    fun asomar() {
        if (visibilidad != Visibilidad.FIJA) asomo.abrir()
    }

    private fun ocupado() = hasFocus() || hayMenu || Arrastre.actual != null || ArrastrePestana.actual != null

    private fun mostrar() {
        val completa = visibilidad == Visibilidad.FIJA || asomo.abierto
        contenido.visibility = if (completa) View.VISIBLE else View.GONE
        tirador.visibility = if (completa) View.GONE else View.VISIBLE
        visibility = if (completa || visibilidad == Visibilidad.AL_PASAR) View.VISIBLE else View.GONE
    }

    companion object {
        /** Lo que ocupa en una fila o columna: su grosor en un sentido y todo el sitio en el otro. */
        fun medidas(lateral: Boolean) = if (lateral) WRAP_CONTENT to MATCH_PARENT else MATCH_PARENT to WRAP_CONTENT
    }
}
