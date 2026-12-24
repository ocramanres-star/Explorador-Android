package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.text.TextUtils
import android.view.DragEvent
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.hypot

/** Pestaña que se está arrastrando. No sale de la app. */
class ArrastrePestana(val pestana: Pestana, val ventana: MainActivity, val puntero: Puntero) {
    companion object {
        const val MIME = "application/vnd.app.explorador.pestana"
        var actual: ArrastrePestana? = null
    }
}

/** Las pestañas de una vista, en horizontal o en vertical. No decide qué hace cada gesto. */
@SuppressLint("ViewConstructor")
class BarraPestanas(contexto: Context, private val piezas: Piezas, private val oyente: Oyente) : FrameLayout(contexto) {
    interface Oyente {
        fun elegir(pestana: Pestana)
        fun cerrar(pestana: Pestana)
        fun nueva()
        fun menu(pestana: Pestana, ancla: View)
        fun arrastrar(pestana: Pestana, vista: View, puntero: Puntero)

        /** Archivos arrastrados sobre una pestaña. */
        fun archivosSobre(pestana: Pestana, vista: View, evento: DragEvent, resaltar: (Boolean) -> Unit): Boolean

        /** Una pestaña soltada en el hueco [indice]. */
        fun soltar(arrastre: ArrastrePestana, indice: Int)
    }

    private val tema = piezas.tema
    private val fichas = LinkedHashMap<Pestana, Ficha>()
    private val fila = LinearLayout(contexto).apply { isMotionEventSplittingEnabled = false }
    private val mas = piezas.botonIcono(R.drawable.ic_mas, "Pestaña nueva") { oyente.nueva() }
    private var forma: Any? = null
    private var vertical = false

    init {
        setBackgroundColor(tema.fondoVentana)
        contentDescription = "Pestañas"
        isMotionEventSplittingEnabled = false
        setOnDragListener { _, evento -> recibirPestana(evento) }
    }

    /** [compacta]: solo iconos, para barras laterales sin sitio. */
    fun mostrar(grupo: Grupo, conFoco: Boolean, lado: Lado, compacta: Boolean, ancho: Int) {
        val nueva = listOf(grupo.pestanas.toList(), lado, compacta, ancho)
        // Volver a montarla interrumpiría el toque o el arrastre que haya en marcha.
        if (nueva != forma) {
            forma = nueva
            montar(grupo.pestanas, lado, compacta, ancho)
        }
        fichas.values.forEach { it.actualizar(it.pestana === grupo.activa, conFoco) }
        val activa = fichas[grupo.activa] ?: return
        post { activa.requestRectangleOnScreen(android.graphics.Rect(0, 0, activa.width, activa.height)) }
    }

    private fun montar(pestanas: List<Pestana>, lado: Lado, compacta: Boolean, ancho: Int) {
        vertical = lado == Lado.IZQUIERDA || lado == Lado.DERECHA
        (fila.parent as? android.view.ViewGroup)?.removeView(fila)
        removeAllViews()
        fila.removeAllViews()
        fichas.clear()
        fila.orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        fila.setPadding(piezas.dp(4), piezas.dp(4), piezas.dp(4), if (lado == Lado.ARRIBA) 0 else piezas.dp(4))
        pestanas.forEach { pestana ->
            val ficha = Ficha(pestana, compacta).also { fichas[pestana] = it }
            val medida = if (vertical) MATCH_PARENT else ancho
            fila.addView(ficha, LinearLayout.LayoutParams(medida, piezas.dp(40)).apply {
                if (vertical) bottomMargin = piezas.dp(4) else marginEnd = piezas.dp(4)
            })
        }
        fila.addView(mas, piezas.dp(40), piezas.dp(40))
        if (vertical) {
            addView(ScrollView(context).apply { addView(fila, MATCH_PARENT, WRAP_CONTENT) }, MATCH_PARENT, MATCH_PARENT)
        } else {
            addView(
                HorizontalScrollView(context).apply {
                    isHorizontalScrollBarEnabled = false
                    isHorizontalFadingEdgeEnabled = true
                    addView(fila, WRAP_CONTENT, WRAP_CONTENT)
                },
                MATCH_PARENT, WRAP_CONTENT,
            )
        }
    }

    // ---- Pestañas arrastradas ----

    private fun recibirPestana(evento: DragEvent): Boolean {
        val arrastre = ArrastrePestana.actual ?: return false
        when (evento.action) {
            DragEvent.ACTION_DRAG_STARTED -> return evento.clipDescription?.hasMimeType(ArrastrePestana.MIME) == true
            DragEvent.ACTION_DRAG_ENTERED -> setBackgroundColor(tema.destino)
            DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> setBackgroundColor(tema.fondoVentana)
            DragEvent.ACTION_DROP -> {
                setBackgroundColor(tema.fondoVentana)
                val donde = posicion(evento)
                val debajo = fichas.values.firstOrNull { donde >= inicio(it) && donde < fin(it) }
                // Con el dedo, mantener pulsada una pestaña y soltarla sin moverla es pedir su menú.
                if (debajo?.pestana === arrastre.pestana) {
                    if (arrastre.puntero != Puntero.RATON) oyente.menu(arrastre.pestana, debajo)
                } else {
                    oyente.soltar(arrastre, fichas.values.count { (inicio(it) + fin(it)) / 2f < donde })
                }
            }
        }
        return true
    }

    private fun posicion(evento: DragEvent): Float {
        val contenedor = getChildAt(0) ?: return 0f
        return if (vertical) evento.y + contenedor.scrollY else evento.x + contenedor.scrollX
    }

    private fun inicio(ficha: View) = if (vertical) ficha.top else ficha.left
    private fun fin(ficha: View) = if (vertical) ficha.bottom else ficha.right

    // ---- Una pestaña ----

    @SuppressLint("ViewConstructor")
    private inner class Ficha(val pestana: Pestana, private val compacta: Boolean) : LinearLayout(context) {
        private val icono = ImageView(context)
        private val titulo = piezas.texto()
        private var puntero = Puntero.DEDO
        private var x0 = 0f
        private var y0 = 0f
        private var pulsada = false
        private var dosDedos = 0L

        init {
            gravity = Gravity.CENTER_VERTICAL
            titulo.ellipsize = TextUtils.TruncateAt.MIDDLE
            val margen = piezas.dp(if (compacta) 6 else 10)
            setPadding(margen, 0, 0, 0)
            addView(icono, piezas.dp(20), piezas.dp(20))
            if (!compacta) {
                addView(titulo, LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = piezas.dp(8) })
                val cerrar = piezas.botonIcono(R.drawable.ic_cerrar, "Cerrar pestaña") { oyente.cerrar(pestana) }
                cerrar.setPadding(piezas.dp(9), piezas.dp(9), piezas.dp(9), piezas.dp(9))
                cerrar.scaleType = ImageView.ScaleType.FIT_CENTER
                addView(cerrar, piezas.dp(36), piezas.dp(40))
            }
            setOnClickListener { oyente.elegir(pestana) }
            setOnLongClickListener {
                oyente.arrastrar(pestana, this, puntero)
                true
            }
            setOnDragListener { _, evento ->
                // Las pestañas arrastradas las recibe la barra, que sabe entre cuáles caen.
                ArrastrePestana.actual == null && oyente.archivosSobre(pestana, this, evento, ::resaltar)
            }
        }

        private var activa = false
        private var conFoco = false

        fun actualizar(esActiva: Boolean, foco: Boolean) {
            activa = esActiva
            conFoco = foco
            val nombre = pestana.carpeta.nombre
            titulo.text = nombre
            tooltipText = nombre
            contentDescription = "Pestaña $nombre"
            isSelected = esActiva
            val dibujo = when {
                pestana.carpeta == UnidadPapelera.RAIZ -> R.drawable.ic_papelera
                pestana.carpeta.id.startsWith("/") -> R.drawable.ic_carpeta
                else -> R.drawable.ic_nube
            }
            icono.setImageResource(dibujo)
            icono.imageTintList =
                if (dibujo == R.drawable.ic_carpeta) null else android.content.res.ColorStateList.valueOf(tema.acento)
            titulo.setTextColor(if (esActiva && foco) tema.acento else tema.texto)
            resaltar(false)
        }

        private fun resaltar(destino: Boolean) {
            background = when {
                destino -> piezas.fondo(tema.destino, radio = 8)
                activa -> piezas.fondo(tema.fondoPanel, radio = 8, conBorde = conFoco)
                isHovered -> piezas.fondo(tema.sobre, radio = 8)
                else -> null
            }
        }

        override fun onHoverChanged(encima: Boolean) {
            super.onHoverChanged(encima)
            resaltar(false)
        }

        // El segundo dedo puede caer sobre la X: se mira antes de repartir el toque.
        override fun onInterceptTouchEvent(evento: MotionEvent) = evento.pointerCount > 1

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(evento: MotionEvent): Boolean {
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
                    if (evento.eventTime - dosDedos < 700) oyente.menu(pestana, this)
                    dosDedos = 0
                    return true
                }
            }
            return if (evento.pointerCount > 1 || dosDedos > 0) true else super.onTouchEvent(evento)
        }

        private fun conRaton(evento: MotionEvent): Boolean {
            when (evento.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent.requestDisallowInterceptTouchEvent(true)
                    pulsada = evento.buttonState and MotionEvent.BUTTON_PRIMARY != 0
                    x0 = evento.x
                    y0 = evento.y
                    if (evento.buttonState and MotionEvent.BUTTON_SECONDARY != 0) oyente.menu(pestana, this)
                    if (evento.buttonState and MotionEvent.BUTTON_TERTIARY != 0) post { oyente.cerrar(pestana) }
                }
                MotionEvent.ACTION_MOVE ->
                    if (pulsada && hypot(evento.x - x0, evento.y - y0) > ViewConfiguration.get(context).scaledTouchSlop) {
                        pulsada = false
                        oyente.arrastrar(pestana, this, Puntero.RATON)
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
}
