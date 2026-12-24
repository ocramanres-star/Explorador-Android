package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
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
    private var ultimaPulsada: Pestana? = null
    private var horaPulsada = 0L
    private var vertical = false

    init {
        setBackgroundColor(tema.fondoVentana)
        contentDescription = "Pestañas"
        isMotionEventSplittingEnabled = false
        setOnDragListener { _, evento -> recibirPestana(evento) }
    }

    /** [grosor] de la barra y [ancho] de cada pestaña, en dp y en píxeles. */
    fun mostrar(grupo: Grupo, conFoco: Boolean, ajuste: Ajuste, grosor: Int, ancho: Int) {
        val nueva = listOf(grupo.pestanas.toList(), ajuste, grosor, ancho)
        // Volver a montarla interrumpiría el toque o el arrastre que haya en marcha.
        if (nueva != forma) {
            forma = nueva
            montar(grupo.pestanas, ajuste, grosor, ancho)
        }
        fichas.values.forEach { it.actualizar(it.pestana === grupo.activa, conFoco) }
        val activa = fichas[grupo.activa] ?: return
        post { activa.requestRectangleOnScreen(android.graphics.Rect(0, 0, activa.width, activa.height)) }
    }

    private fun montar(pestanas: List<Pestana>, ajuste: Ajuste, grosor: Int, ancho: Int) {
        val lado = ajuste.lado
        vertical = ajuste.lateral
        // A un lado y sin sitio para el nombre, solo el icono.
        val compacta = vertical && grosor < 110
        val icono = ajuste.icono(grosor)
        val alto = if (vertical) maxOf(40, icono + 16) else grosor - if (lado == Lado.ARRIBA) 4 else 8
        (fila.parent as? android.view.ViewGroup)?.removeView(fila)
        removeAllViews()
        fila.removeAllViews()
        fichas.clear()
        fila.orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        fila.setPadding(piezas.dp(4), piezas.dp(4), piezas.dp(4), if (lado == Lado.ARRIBA) 0 else piezas.dp(4))
        val nuevaPrimero = ajuste.partes(ajuste.barra.grupos[0]).first() == Partes.PESTANA_NUEVA
        val ladoMas = if (vertical) minOf(maxOf(40, icono + 16), grosor - 8) else maxOf(40, icono + 16)
        piezas.medir(mas, icono, ladoMas, alto)
        fun ponerMas() = fila.addView(mas, piezas.dp(ladoMas), piezas.dp(alto))
        if (nuevaPrimero) ponerMas()
        pestanas.forEach { pestana ->
            val ficha = Ficha(pestana, compacta, icono, alto, ajuste.partes(ajuste.barra.grupos[1])).also { fichas[pestana] = it }
            val medida = if (vertical) MATCH_PARENT else ancho
            fila.addView(ficha, LinearLayout.LayoutParams(medida, piezas.dp(alto)).apply {
                if (vertical) bottomMargin = piezas.dp(4) else marginEnd = piezas.dp(4)
            })
        }
        if (!nuevaPrimero) ponerMas()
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
    private inner class Ficha(
        val pestana: Pestana, compacta: Boolean, tamanoIcono: Int, alto: Int, partes: List<String>,
    ) : LinearLayout(context) {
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
            val visibles = if (compacta) listOf(Partes.ICONO) else partes
            // El botón de cerrar ya trae su propio margen.
            setPadding(if (visibles.first() == Partes.CERRAR) 0 else margen, 0, if (visibles.last() == Partes.CERRAR) 0 else margen, 0)
            visibles.forEachIndexed { i, parte ->
                val separacion = if (i == 0) 0 else piezas.dp(8)
                when (parte) {
                    Partes.ICONO -> addView(
                        icono, LayoutParams(piezas.dp(tamanoIcono), piezas.dp(tamanoIcono)).apply { marginStart = separacion },
                    )
                    Partes.NOMBRE -> addView(titulo, LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = separacion })
                    Partes.CERRAR -> {
                        val aspa = tamanoIcono * 9 / 10
                        val cerrar = piezas.botonIcono(R.drawable.ic_cerrar, "Cerrar pestaña") { oyente.cerrar(pestana) }
                        piezas.medir(cerrar, aspa, aspa + 18, alto)
                        addView(cerrar, piezas.dp(aspa + 18), piezas.dp(alto))
                    }
                }
            }
            // El primer clic la activa; el segundo, si llega enseguida, la cierra.
            setOnClickListener {
                val ahora = SystemClock.uptimeMillis()
                val doble = ultimaPulsada === pestana && ahora - horaPulsada < Opciones.gestos(puntero).tiempoDoble
                ultimaPulsada = if (doble) null else pestana
                horaPulsada = ahora
                if (doble) oyente.cerrar(pestana) else oyente.elegir(pestana)
            }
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
                    puntero = Puntero.RATON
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
