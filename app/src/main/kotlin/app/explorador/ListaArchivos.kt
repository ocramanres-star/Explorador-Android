package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.text.TextUtils
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.hypot

/** Qué columnas caben en la vista de detalles. */
enum class Columnas { SOLO_NOMBRE, SIN_TIPO, TODAS }

/** Los elementos de la carpeta: su aspecto en cada vista y los gestos sobre cada uno. */
class ListaArchivos(
    private val contexto: Context,
    private val piezas: Piezas,
    private val alAbrir: (Elemento) -> Unit,
    private val alSeleccionar: () -> Unit,
    private val alArrastrar: (View, List<Elemento>, Puntero) -> Unit,
) : BaseAdapter() {
    private val tema = piezas.tema
    var archivos: List<Elemento> = emptyList()
        private set
    val seleccion = Seleccion<Elemento>()
    var destino: Elemento? = null
        set(valor) = cambiar(field != valor) { field = valor }
    var vista = Vista.DETALLES
        set(valor) = cambiar(field != valor) { field = valor }
    var columnas = Columnas.TODAS
        set(valor) = cambiar(field != valor) { field = valor }
    var extensiones = true
        set(valor) = cambiar(field != valor) { field = valor }

    private var ultimoClic: Elemento? = null
    private var horaUltimoClic = 0L
    private var ultimoPuntero = Puntero.DEDO

    /** Cuándo se levantó el dedo: si la app va lenta, el aviso del toque llega más tarde. */
    private var horaUltimoToque = 0L

    private inline fun cambiar(distinto: Boolean, accion: () -> Unit) {
        if (!distinto) return
        accion()
        notifyDataSetChanged()
    }

    fun mostrar(nuevos: List<Elemento>) {
        archivos = nuevos
        seleccion.conservar(nuevos)
        avisarSeleccion()
    }

    fun avisarSeleccion() {
        notifyDataSetChanged()
        alSeleccionar()
    }

    override fun getCount() = archivos.size
    override fun getItem(posicion: Int) = archivos[posicion]
    override fun getItemId(posicion: Int) = posicion.toLong()

    override fun getView(posicion: Int, reciclada: View?, padre: ViewGroup): View {
        val casilla = (reciclada as? Casilla)?.takeIf { it.formato == vista to columnas } ?: Casilla(vista to columnas)
        casilla.enlazar(archivos[posicion])
        return casilla
    }

    /** Clic de ratón o toque: dos seguidos en el mismo elemento lo abren. */
    private fun pulsar(archivo: Elemento, conRaton: Boolean, hora: Long) {
        val doble = ultimoClic == archivo && hora - horaUltimoClic < ViewConfiguration.getDoubleTapTimeout()
        ultimoClic = if (doble) null else archivo
        horaUltimoClic = hora
        when {
            doble -> {
                seleccion.solo(archivo)
                avisarSeleccion()
                alAbrir(archivo)
                return
            }
            conRaton -> seleccion.clic(archivo, archivos, Teclas.ctrl, Teclas.mayus)
            else -> seleccion.toque(archivo)
        }
        avisarSeleccion()
    }

    @SuppressLint("ViewConstructor")
    private inner class Casilla(val formato: Pair<Vista, Columnas>) : LinearLayout(contexto) {
        lateinit var archivo: Elemento
        private val icono = ImageView(contexto)
        private val nombre = piezas.texto()
        private val segunda = piezas.texto(tamano = tema.tamanoSecundario, color = tema.textoSecundario)
        private val fecha = piezas.texto(tamano = tema.tamanoSecundario, color = tema.textoSecundario)
        private val tipo = piezas.texto(tamano = tema.tamanoSecundario, color = tema.textoSecundario)
        private val tamano = piezas.texto(tamano = tema.tamanoSecundario, color = tema.textoSecundario)
        private val ladoIcono = piezas.dp(if (formato.first == Vista.ICONOS) 72 else 28)
        private var x0 = 0f
        private var y0 = 0f
        private var pulsado = false

        init {
            nombre.ellipsize = TextUtils.TruncateAt.MIDDLE
            if (formato.first == Vista.ICONOS) ponerIcono() else ponerFila()
            setOnClickListener {
                // Sin toque previo, el clic viene de una herramienta de accesibilidad.
                val tocado = horaUltimoToque.takeIf { it > 0 } ?: SystemClock.uptimeMillis()
                horaUltimoToque = 0
                pulsar(archivo, conRaton = false, hora = tocado)
            }
            setOnLongClickListener {
                val arrastrar = seleccion.pulsacionLarga(archivo, archivos)
                avisarSeleccion()
                if (arrastrar) alArrastrar(this, seleccion.elementos, ultimoPuntero)
                true
            }
        }

        private fun ponerIcono() {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(piezas.dp(4), piezas.dp(8), piezas.dp(4), piezas.dp(4))
            addView(icono, ladoIcono, ladoIcono)
            nombre.maxLines = 2
            nombre.setLines(2)
            // Con varias líneas, Android solo permite recortar por el final.
            nombre.ellipsize = TextUtils.TruncateAt.END
            nombre.textSize = tema.tamanoSecundario
            nombre.gravity = Gravity.CENTER_HORIZONTAL
            addView(nombre, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = piezas.dp(6) })
        }

        private fun ponerFila() {
            val compacta = formato.first == Vista.DETALLES && formato.second == Columnas.SOLO_NOMBRE
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = piezas.dp(if (compacta) 60 else 44)
            setPadding(piezas.dp(12), 0, piezas.dp(12), 0)
            addView(icono, ladoIcono, ladoIcono)
            val textos = piezas.columna().apply {
                addView(nombre)
                if (compacta) addView(segunda)
            }
            addView(textos, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = piezas.dp(12) })
            if (formato.first == Vista.LISTA || compacta) return
            addView(fecha, piezas.dp(ANCHO_FECHA), LayoutParams.WRAP_CONTENT)
            if (formato.second == Columnas.TODAS) addView(tipo, piezas.dp(ANCHO_TIPO), LayoutParams.WRAP_CONTENT)
            tamano.gravity = Gravity.END
            addView(tamano, piezas.dp(ANCHO_TAMANO), LayoutParams.WRAP_CONTENT)
        }

        fun enlazar(nuevo: Elemento) {
            archivo = nuevo
            contentDescription = nuevo.nombre
            nombre.text = Tipos.nombreVisible(nuevo, extensiones)
            val cuando = if (nuevo.modificado == 0L) "" else DateUtils.formatDateTime(
                contexto, nuevo.modificado,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_NUMERIC_DATE or DateUtils.FORMAT_SHOW_TIME,
            )
            val cuanto = if (nuevo.esCarpeta) "" else Formatter.formatShortFileSize(contexto, nuevo.tamano)
            fecha.text = cuando
            tamano.text = cuanto
            tipo.text = Tipos.descripcion(nuevo)
            segunda.text = listOf(cuando, cuanto).filter { it.isNotEmpty() }.joinToString("  ·  ")
            ponerDibujo(nuevo)
            pintarFondo()
        }

        private fun ponerDibujo(nuevo: Elemento) {
            icono.scaleType = ImageView.ScaleType.FIT_CENTER
            if (nuevo.esCarpeta) {
                icono.setImageResource(R.drawable.ic_carpeta)
                return
            }
            val miniatura = Miniaturas.pedir(nuevo, ladoIcono, { archivo == nuevo }) { icono.setImageBitmap(it) }
            if (miniatura != null) icono.setImageBitmap(miniatura) else icono.setImageDrawable(IconoArchivo(nuevo.nombre, tema))
        }

        private fun pintarFondo() {
            isActivated = archivo in seleccion
            background = when {
                archivo == destino -> piezas.fondo(tema.destino)
                isActivated -> piezas.fondo(tema.seleccion)
                isHovered -> piezas.fondo(tema.sobre)
                else -> null
            }
        }

        override fun onHoverChanged(encima: Boolean) {
            super.onHoverChanged(encima)
            pintarFondo()
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(evento: MotionEvent): Boolean {
            if (evento.getToolType(0) != MotionEvent.TOOL_TYPE_MOUSE) {
                ultimoPuntero = if (evento.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) Puntero.S_PEN else Puntero.DEDO
                if (evento.actionMasked == MotionEvent.ACTION_UP) horaUltimoToque = evento.eventTime
                return super.onTouchEvent(evento)
            }
            when (evento.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // El ratón arrastra archivos; la lista se desplaza con la rueda.
                    parent.requestDisallowInterceptTouchEvent(true)
                    pulsado = evento.buttonState and MotionEvent.BUTTON_PRIMARY != 0
                    x0 = evento.x
                    y0 = evento.y
                }
                MotionEvent.ACTION_MOVE ->
                    if (pulsado && hypot(evento.x - x0, evento.y - y0) > ViewConfiguration.get(contexto).scaledTouchSlop) {
                        pulsado = false
                        if (archivo !in seleccion) seleccion.solo(archivo)
                        avisarSeleccion()
                        alArrastrar(this, seleccion.elementos, Puntero.RATON)
                    }
                MotionEvent.ACTION_UP -> if (pulsado) {
                    pulsado = false
                    pulsar(archivo, conRaton = true, hora = evento.eventTime)
                }
                MotionEvent.ACTION_CANCEL -> pulsado = false
            }
            return true
        }
    }

    companion object {
        const val ANCHO_FECHA = 136
        const val ANCHO_TIPO = 150
        const val ANCHO_TAMANO = 84
    }
}
