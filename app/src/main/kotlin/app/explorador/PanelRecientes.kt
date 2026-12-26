package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import java.util.concurrent.Executor

/** Los archivos abiertos hace poco, en un panel que se acopla a cualquier lado. */
@SuppressLint("ViewConstructor")
class PanelRecientes(
    contexto: Context, private val piezas: Piezas, private val oyente: Oyente, private val hilo: Executor,
) : LinearLayout(contexto) {
    interface Oyente {
        fun abrir(reciente: Elemento)
        fun menu(reciente: Elemento, ancla: View)
        fun quitar(reciente: Elemento)
        fun limpiar()
    }

    private var archivos = emptyList<Elemento>()
    private var turno = 0
    private val vacio = piezas.texto(SIN_NADA, piezas.tema.tamanoSecundario, piezas.tema.textoSecundario).apply {
        maxLines = 6
        setPadding(piezas.dp(12), piezas.dp(8), piezas.dp(12), piezas.dp(8))
    }
    private val filas = object : BaseAdapter() {
        override fun getCount() = archivos.size
        override fun getItem(posicion: Int) = archivos[posicion]
        override fun getItemId(posicion: Int) = posicion.toLong()
        override fun getView(posicion: Int, reciclada: View?, padre: ViewGroup) = fila(context, piezas, archivos[posicion], oyente)
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(piezas.tema.fondoPanel)
        contentDescription = Barra.RECIENTES.titulo
        val cabecera = piezas.fila().apply {
            setPadding(piezas.dp(12), 0, piezas.dp(4), 0)
            addView(piezas.texto(Partes.RECIENTES), LayoutParams(0, WRAP_CONTENT, 1f))
            addView(piezas.boton("Limpiar") { oyente.limpiar() })
        }
        addView(cabecera, MATCH_PARENT, WRAP_CONTENT)
        addView(vacio, MATCH_PARENT, WRAP_CONTENT)
        val lista = ListView(contexto).apply {
            adapter = filas
            divider = null
            selector = piezas.transparente
        }
        addView(lista, LayoutParams(MATCH_PARENT, 0, 1f))
    }

    override fun onVisibilityAggregated(visible: Boolean) {
        super.onVisibilityAggregated(visible)
        if (visible) refrescar()
    }

    fun refrescar() {
        if (!isShown) return
        val mio = ++turno
        hilo.execute {
            val nuevos = Recientes.disponibles().map(Recientes::elemento)
            post {
                if (mio != turno) return@post
                archivos = nuevos
                vacio.visibility = if (nuevos.isEmpty()) View.VISIBLE else View.GONE
                filas.notifyDataSetChanged()
            }
        }
    }

    companion object {
        const val SIN_NADA = "Aquí verás los archivos que abras desde PiExplorer."

        /** Un archivo del historial, con su X. También se usa en la página de inicio. */
        fun fila(contexto: Context, piezas: Piezas, archivo: Elemento, oyente: Oyente) = Movible(contexto).apply {
            val tema = piezas.tema
            val icono = piezas.dp(Opciones.ajuste(Barra.RECIENTES).iconos)
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = piezas.dp(52)
            setPadding(piezas.dp(10), 0, 0, 0)
            contentDescription = archivo.nombre
            background = piezas.pulsable()
            val dibujo = ImageView(contexto)
            // La miniatura es la de su fecha de verdad, para que no se repita en cada apertura.
            val real = Recientes.real(archivo)
            val miniatura = Miniaturas.pedir(real, icono, { true }) { dibujo.setImageBitmap(it) }
            if (miniatura != null) dibujo.setImageBitmap(miniatura) else dibujo.setImageDrawable(IconoArchivo(archivo.nombre, tema))
            addView(dibujo, icono, icono)
            val textos = piezas.columna().apply {
                addView(piezas.texto(archivo.nombre).apply { ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
                val cuando = DateUtils.getRelativeTimeSpanString(archivo.modificado, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                addView(piezas.texto(cuando.toString(), tema.tamanoSecundario, tema.textoSecundario))
            }
            addView(textos, LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = piezas.dp(12) })
            addView(piezas.botonIcono(R.drawable.ic_cerrar, "Quitar ${archivo.nombre} del historial") { oyente.quitar(archivo) }, piezas.dp(44), piezas.dp(44))
            Descripcion.poner(this, piezas) { Descripcion.de(contexto, real) }
            setOnClickListener { oyente.abrir(archivo) }
            alPedirMenu = { oyente.menu(archivo, this) }
        }
    }
}
