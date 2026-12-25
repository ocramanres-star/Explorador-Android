package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView

/** El panel de navegación: página de inicio, historial, favoritos, unidades del dispositivo y almacenamiento externo. */
@SuppressLint("ViewConstructor")
class PanelNavegacion(
    contexto: Context,
    private val piezas: Piezas,
    private val oyente: Entrada.Oyente,
    alAbrirOpciones: () -> Unit,
) : LinearLayout(contexto) {
    private val tema = piezas.tema
    private val contenido = LinearLayout(contexto)
    private val opciones = piezas.boton("Opciones", R.drawable.ic_opciones) { alAbrirOpciones() }.apply {
        piezas.medir(this, 20, 48)
        setPadding(piezas.dp(16), 0, piezas.dp(10), 0)
    }

    /** Con qué se rellenó la última vez. */
    private var puesto: Any? = null

    /** Nulo hasta que se monta. */
    private var lateral: Boolean? = null

    /** Donde se va poniendo cada cosa: a un lado siempre es la misma; arriba o abajo, una por apartado. */
    private lateinit var columna: LinearLayout

    init {
        setBackgroundColor(tema.fondoPanel)
        contentDescription = "Panel de navegación"
    }

    private fun montar(alLado: Boolean) {
        lateral = alLado
        removeAllViews()
        (contenido.parent as? ViewGroup)?.removeView(contenido)
        val desplazable = ScrollView(context)
        if (alLado) {
            orientation = VERTICAL
            desplazable.addView(contenido, MATCH_PARENT, WRAP_CONTENT)
            addView(desplazable, LayoutParams(MATCH_PARENT, 0, 1f))
            // Fuera de lo que se desplaza: siempre a la vista.
            addView(piezas.linea(), MATCH_PARENT, piezas.dp(1))
            addView(opciones, LayoutParams(MATCH_PARENT, piezas.dp(48)))
        } else {
            orientation = HORIZONTAL
            // Los apartados van uno al lado del otro y se reparten el ancho, si caben.
            val aLoAncho = HorizontalScrollView(context).apply {
                isFillViewport = true
                addView(contenido, MATCH_PARENT, WRAP_CONTENT)
            }
            desplazable.addView(aLoAncho, MATCH_PARENT, WRAP_CONTENT)
            addView(desplazable, LayoutParams(0, MATCH_PARENT, 1f))
            addView(opciones, LayoutParams(WRAP_CONTENT, piezas.dp(48)).apply { gravity = Gravity.BOTTOM })
        }
    }

    private fun nuevaColumna() {
        columna = piezas.columna().apply { setPadding(piezas.dp(6), piezas.dp(4), piezas.dp(6), piezas.dp(12)) }
        val medidas = if (lateral == true) LayoutParams(0, WRAP_CONTENT, 1f) else LayoutParams(piezas.dp((190 * tema.escala).toInt()), WRAP_CONTENT, 1f)
        contenido.addView(columna, medidas)
    }

    fun rellenar(unidades: List<Unidad>, actual: Elemento) {
        val ajuste = Opciones.ajuste(Barra.PANEL)
        val nuevo = listOf(ajuste, Opciones.favoritos, unidades.map { it.raiz.id to it.nombre }, Entrada.externo().map { it.nombre to it.admiteArrastre }, actual.id)
        if (nuevo == puesto) return
        puesto = nuevo
        if (lateral != ajuste.lateral) montar(ajuste.lateral)
        contenido.removeAllViews()
        var sueltas = false
        ajuste.visibles.forEachIndexed { i, apartado ->
            // Los que no llevan título comparten columna.
            val suelta = apartado == Partes.INICIO || apartado == Partes.RECIENTES
            if (i == 0 || !ajuste.lateral && !(suelta && sueltas)) nuevaColumna()
            sueltas = suelta
            when (apartado) {
                Partes.INICIO -> poner(Entrada.inicio, actual)
                Partes.RECIENTES -> poner(Entrada.recientes, actual)
                Partes.FAVORITOS -> {
                    val titulo = titulo(Partes.FAVORITOS)
                    titulo.setOnDragListener { vista, evento ->
                        oyente.recibirFavoritos(vista, evento) { vista.background = if (it) piezas.fondo(tema.destino) else null }
                    }
                    Entrada.favoritos().forEach { poner(it, actual) }
                }
                Partes.DISPOSITIVO -> {
                    titulo(Entrada.tituloDispositivo(context))
                    Entrada.dispositivo(unidades).forEach { poner(it, actual) }
                }
                Partes.EXTERNO -> {
                    titulo(Partes.EXTERNO)
                    Entrada.externo().forEach { poner(it, actual) }
                    columna.addView(piezas.boton("Añadir…", R.drawable.ic_mas) { oyente.anadirAlmacenamiento() }, WRAP_CONTENT, WRAP_CONTENT)
                }
            }
        }
    }

    private fun titulo(contenido: String): View = piezas.texto(contenido, tema.tamanoSecundario, tema.textoSecundario).apply {
        minHeight = piezas.dp(36)
        gravity = Gravity.BOTTOM
        setPadding(piezas.dp(10), piezas.dp(8), piezas.dp(4), piezas.dp(4))
        columna.addView(this, MATCH_PARENT, WRAP_CONTENT)
    }

    private fun poner(entrada: Entrada, actual: Elemento) {
        val icono = Opciones.ajuste(Barra.PANEL).iconos
        val vista = Entrada.vista(context, piezas, entrada, icono, oyente) {
            if (entrada.destino == actual) piezas.fondo(tema.seleccion) else piezas.pulsable()
        }
        columna.addView(vista, MATCH_PARENT, WRAP_CONTENT)
    }
}
