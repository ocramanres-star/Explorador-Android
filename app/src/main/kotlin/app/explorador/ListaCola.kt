package app.explorador

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Context
import android.view.DragEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

/** Las canciones de la cola: se tocan para oírlas, se arrastran por el tirador y se quitan con el aspa. */
@SuppressLint("ViewConstructor")
class ListaCola(contexto: Context, private val piezas: Piezas) : ListView(contexto) {
    private class Fila(val nombre: TextView, val puesto: TextView)

    private var canciones = emptyList<Cancion>()
    private var suena: Cancion? = null

    /** Donde quedaría la que se está arrastrando. */
    private var sitio = -1

    private val filas = object : BaseAdapter() {
        override fun getCount() = canciones.size
        override fun getItem(i: Int) = canciones[i]
        override fun getItemId(i: Int) = canciones[i].numero
        override fun hasStableIds() = true
        override fun getView(i: Int, usada: View?, padre: ViewGroup): View {
            val vista = usada ?: hacerFila()
            val cancion = canciones[i]
            val (nombre, puesto) = (vista.tag as Fila).let { it.nombre to it.puesto }
            val esta = cancion === suena
            nombre.text = Tipos.nombreVisible(cancion.elemento, conExtension = false)
            nombre.setTextColor(if (esta) piezas.tema.acento else piezas.tema.texto)
            puesto.text = "${i + 1}"
            vista.setBackgroundColor(
                when {
                    i == sitio -> piezas.tema.destino
                    esta -> piezas.tema.seleccion
                    else -> piezas.tema.fondoLista
                },
            )
            vista.contentDescription = "${nombre.text}${if (esta) ", suena ahora" else ""}"
            return vista
        }
    }

    init {
        adapter = filas
        divider = null
        contentDescription = "Cola de reproducción"
        setBackgroundColor(piezas.tema.fondoLista)
        setOnItemClickListener { _, _, i, _ -> Audio.irA(canciones[i]) }
        setOnItemLongClickListener { _, vista, i, _ ->
            menuDe(vista, i)
            true
        }
        setOnDragListener(::alArrastrar)
    }

    fun mostrar(cola: Cola) {
        if (canciones === cola.canciones && suena === cola.actual) return
        val otra = suena !== cola.actual
        canciones = cola.canciones
        suena = cola.actual
        filas.notifyDataSetChanged()
        val i = cola.indice
        // Que se vea la que suena, sin mover la lista si ya se veía.
        if (otra && i >= 0) post { if (i !in firstVisiblePosition..lastVisiblePosition) setSelection((i - 1).coerceAtLeast(0)) }
    }

    private fun en(vista: View) = getPositionForView(vista).takeIf { it != INVALID_POSITION }?.let(canciones::getOrNull)

    @SuppressLint("ClickableViewAccessibility") // Con el lector de pantalla se mueven desde el menú.
    private fun hacerFila(): View {
        val puesto = piezas.texto(tamano = piezas.tema.tamanoSecundario, color = piezas.tema.textoSecundario).apply { minWidth = piezas.dp(28) }
        val nombre = piezas.texto()
        return piezas.fila().apply {
            tag = Fila(nombre, puesto)
            minimumHeight = piezas.dp(48)
            layoutParams = AbsListView.LayoutParams(LayoutParams.MATCH_PARENT, WRAP_CONTENT)
            setPadding(piezas.dp(12), 0, 0, 0)
            addView(puesto)
            addView(nombre, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            val fila = this
            addView(piezas.botonIcono(R.drawable.ic_menu, "Mover") { vista -> en(fila)?.let { menuDe(vista, canciones.indexOf(it)) } }.apply {
                setOnTouchListener { _, evento ->
                    if (evento.actionMasked == MotionEvent.ACTION_MOVE && evento.eventTime - evento.downTime > ESPERA) en(fila)?.let { arrastrar(fila, it) } == true else false
                }
            })
            addView(piezas.botonIcono(R.drawable.ic_cerrar, "Quitar de la cola") { en(fila)?.let(Audio::quitar) })
            setOnContextClickListener {
                en(fila)?.let { menuDe(fila, canciones.indexOf(it)) }
                true
            }
        }
    }

    private fun arrastrar(fila: View, cancion: Cancion) =
        fila.startDragAndDrop(ClipData.newPlainText("", ""), DragShadowBuilder(fila), cancion, 0)

    private fun menuDe(vista: View, i: Int) = context.menu(vista) {
        val cancion = canciones.getOrNull(i) ?: return@menu
        orden(this, "Reproducir") { Audio.irA(cancion) }
        if (i > 0) orden(this, "Subir") { Audio.mover(cancion, i - 1) }
        if (i < canciones.lastIndex) orden(this, "Bajar") { Audio.mover(cancion, i + 1) }
        orden(this, "Quitar de la cola") { Audio.quitar(cancion) }
    }

    private fun alArrastrar(vista: View, evento: DragEvent): Boolean {
        val cancion = evento.localState as? Cancion ?: return false
        when (evento.action) {
            DragEvent.ACTION_DRAG_LOCATION -> {
                val i = pointToPosition(width / 2, evento.y.toInt())
                senalar(if (i == INVALID_POSITION) canciones.lastIndex else i)
                // Cerca del borde, la lista se desplaza.
                val borde = piezas.dp(48)
                if (evento.y < borde) smoothScrollBy(-borde, 80) else if (evento.y > height - borde) smoothScrollBy(borde, 80)
            }
            DragEvent.ACTION_DROP -> if (sitio >= 0) Audio.mover(cancion, sitio)
            DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> senalar(-1)
        }
        return true
    }

    private fun senalar(nuevo: Int) {
        if (nuevo == sitio) return
        sitio = nuevo
        filas.notifyDataSetChanged()
    }

    private companion object {
        /** Milisegundos con el dedo en el tirador antes de arrastrar: un toque abre su menú. */
        const val ESPERA = 120L
    }
}
