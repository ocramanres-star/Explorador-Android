package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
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
    private val columna = piezas.columna().apply { setPadding(piezas.dp(6), piezas.dp(4), piezas.dp(6), piezas.dp(12)) }

    init {
        setBackgroundColor(tema.fondoPanel)
        contentDescription = "Panel de navegación"
        orientation = VERTICAL
        addView(ScrollView(contexto).apply { addView(columna, MATCH_PARENT, WRAP_CONTENT) }, LayoutParams(MATCH_PARENT, 0, 1f))
        // Fuera de lo que se desplaza: siempre a la vista.
        addView(piezas.linea(), MATCH_PARENT, piezas.dp(1))
        val opciones = piezas.boton("Opciones", R.drawable.ic_opciones) { alAbrirOpciones() }
        piezas.medir(opciones, 20, 48)
        opciones.setPadding(piezas.dp(16), 0, piezas.dp(10), 0)
        addView(opciones, MATCH_PARENT, piezas.dp(48))
    }

    fun rellenar(unidades: List<Unidad>, actual: Elemento) {
        columna.removeAllViews()
        Opciones.ajuste(Barra.PANEL).visibles.forEach { apartado ->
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
        gravity = android.view.Gravity.BOTTOM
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
