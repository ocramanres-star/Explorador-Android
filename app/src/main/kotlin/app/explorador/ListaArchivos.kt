package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import kotlin.math.hypot

/** Filas de la carpeta: selección y arrastre con ratón, dedo y S Pen. */
class ListaArchivos(
    private val contexto: Context,
    private val tema: Tema,
    private val alAbrir: (File) -> Unit,
    private val alSeleccionar: () -> Unit,
    private val alArrastrar: (View, List<File>, Puntero) -> Unit,
) : BaseAdapter() {
    var archivos: List<File> = emptyList()
        private set
    val seleccion = linkedSetOf<File>()
    var destino: File? = null
        set(valor) {
            if (field != valor) {
                field = valor
                notifyDataSetChanged()
            }
        }

    private var ancla: File? = null
    private var ultimoClic: File? = null
    private var horaUltimoClic = 0L
    private var ultimoPuntero = Puntero.DEDO

    fun mostrar(nuevos: List<File>) {
        archivos = nuevos
        seleccion.retainAll(nuevos.toSet())
        notifyDataSetChanged()
        alSeleccionar()
    }

    override fun getCount() = archivos.size
    override fun getItem(posicion: Int) = archivos[posicion]
    override fun getItemId(posicion: Int) = posicion.toLong()

    override fun getView(posicion: Int, reciclada: View?, padre: ViewGroup): View {
        val fila = reciclada as? Fila ?: Fila()
        fila.enlazar(archivos[posicion])
        return fila
    }

    private fun seleccionar(archivo: File, ctrl: Boolean, mayus: Boolean) {
        val desde = archivos.indexOf(ancla)
        val hasta = archivos.indexOf(archivo)
        if (mayus && desde >= 0) {
            if (!ctrl) seleccion.clear()
            seleccion += archivos.subList(minOf(desde, hasta), maxOf(desde, hasta) + 1)
        } else {
            if (!ctrl) {
                seleccion.clear()
                seleccion += archivo
            } else if (!seleccion.remove(archivo)) {
                seleccion += archivo
            }
            ancla = archivo
        }
        notifyDataSetChanged()
        alSeleccionar()
    }

    private fun arrastrar(fila: Fila, puntero: Puntero) {
        if (fila.archivo !in seleccion) seleccionar(fila.archivo, ctrl = false, mayus = false)
        alArrastrar(fila, seleccion.toList(), puntero)
    }

    @SuppressLint("ViewConstructor")
    private inner class Fila : LinearLayout(contexto) {
        lateinit var archivo: File
        private val icono = ImageView(contexto)
        private val nombre = texto(tema.tamanoTexto, tema.texto)
        private val fecha = texto(tema.tamanoSecundario, tema.textoSecundario)
        private val tamano = texto(tema.tamanoSecundario, tema.textoSecundario)
        private var x0 = 0f
        private var y0 = 0f
        private var pulsado = false

        init {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = contexto.dp(48)
            setPadding(contexto.dp(12), 0, contexto.dp(12), 0)
            addView(icono, LayoutParams(contexto.dp(26), contexto.dp(26)))
            addView(nombre, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = contexto.dp(12) })
            addView(fecha, LayoutParams(contexto.dp(96), LayoutParams.WRAP_CONTENT))
            addView(tamano, LayoutParams(contexto.dp(72), LayoutParams.WRAP_CONTENT))
            tamano.gravity = Gravity.END

            // Dedo y S Pen: toque para abrir o marcar; pulsación larga para arrastrar.
            setOnClickListener {
                if (archivo.isDirectory) alAbrir(archivo) else seleccionar(archivo, ctrl = true, mayus = false)
            }
            setOnLongClickListener {
                arrastrar(this, ultimoPuntero)
                true
            }
        }

        private fun texto(tamano: Float, color: Int) = TextView(contexto).apply {
            textSize = tamano
            setTextColor(color)
            typeface = tema.fuente
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }

        fun enlazar(nuevo: File) {
            archivo = nuevo
            contentDescription = nuevo.name
            icono.setImageResource(if (nuevo.isDirectory) R.drawable.ic_carpeta else R.drawable.ic_archivo)
            nombre.text = nuevo.name
            fecha.text = DateUtils.formatDateTime(
                contexto, nuevo.lastModified(), DateUtils.FORMAT_NUMERIC_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_DATE,
            )
            tamano.text = if (nuevo.isDirectory) "" else Formatter.formatShortFileSize(contexto, nuevo.length())
            setBackgroundColor(
                when (nuevo) {
                    destino -> tema.destino
                    in seleccion -> tema.seleccion
                    else -> tema.fondoLista
                },
            )
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(evento: MotionEvent): Boolean {
            Teclas.registrar(evento)
            if (!evento.isFromSource(InputDevice.SOURCE_MOUSE) ||
                evento.getToolType(0) != MotionEvent.TOOL_TYPE_MOUSE
            ) {
                ultimoPuntero = if (evento.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) Puntero.S_PEN else Puntero.DEDO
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
                        arrastrar(this, Puntero.RATON)
                    }
                MotionEvent.ACTION_UP -> if (pulsado) {
                    pulsado = false
                    clic(evento.eventTime)
                }
                MotionEvent.ACTION_CANCEL -> pulsado = false
            }
            return true
        }

        private fun clic(hora: Long) {
            val doble = ultimoClic == archivo && hora - horaUltimoClic < ViewConfiguration.getDoubleTapTimeout()
            ultimoClic = if (doble) null else archivo
            horaUltimoClic = hora
            if (doble) alAbrir(archivo) else seleccionar(archivo, Teclas.ctrl, Teclas.mayus)
        }
    }
}

fun Context.dp(valor: Int) = (valor * resources.displayMetrics.density).toInt()
