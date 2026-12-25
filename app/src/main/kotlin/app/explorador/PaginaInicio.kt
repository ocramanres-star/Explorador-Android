package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.text.format.Formatter
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executor

/** La página de inicio, que ocupa el sitio de la lista de archivos. Lleva lo que se elija en las opciones. */
@SuppressLint("ViewConstructor")
class PaginaInicio(
    contexto: Context,
    private val piezas: Piezas,
    private val oyente: Entrada.Oyente,
    private val oyenteRecientes: PanelRecientes.Oyente,
    /** Para lo que puede tardar. */
    private val hilo: Executor,
    private val alPersonalizar: () -> Unit,
) : ScrollView(contexto) {
    private val tema = piezas.tema
    private val columna = piezas.columna().apply { setPadding(piezas.dp(16), piezas.dp(4), piezas.dp(16), piezas.dp(16)) }
    private var unidades = emptyList<Unidad>()
    private var porFila = 0

    init {
        contentDescription = "Página de inicio"
        setBackgroundColor(tema.fondoLista)
        addView(columna, MATCH_PARENT, WRAP_CONTENT)
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (caben() != porFila) post { mostrar(unidades) } }
    }

    private fun caben() = (width / piezas.dp((230 * tema.escala).toInt())).coerceIn(1, 6)

    fun mostrar(actuales: List<Unidad>) {
        unidades = actuales
        porFila = caben()
        columna.removeAllViews()
        val visibles = Opciones.ajuste(Barra.INICIO).visibles
        visibles.forEach { parte ->
            when (parte) {
                Partes.FAVORITOS -> {
                    titulo(Partes.FAVORITOS)
                    tarjetas(Entrada.favoritos(), "Todavía no hay favoritos. Añádelos desde el menú contextual de una carpeta.")
                }
                Partes.DISPOSITIVO -> {
                    titulo(Entrada.tituloDispositivo(context))
                    tarjetas(Entrada.dispositivo(unidades), "")
                }
                Partes.EXTERNO -> {
                    titulo(Partes.EXTERNO)
                    tarjetas(Entrada.externo(), "Todavía no has añadido ninguno.")
                    columna.addView(piezas.boton("Añadir…", R.drawable.ic_mas) { oyente.anadirAlmacenamiento() }, WRAP_CONTENT, WRAP_CONTENT)
                }
                Partes.RECIENTES -> ponerRecientes()
            }
        }
        val personalizar = piezas.boton("Personalizar esta página") { alPersonalizar() }
        columna.addView(personalizar, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = piezas.dp(16) })
    }

    /** Hay que mirar cuáles siguen en su sitio: se rellena en cuanto se sabe. */
    private fun ponerRecientes() {
        titulo(Partes.RECIENTES)
        val sitio = piezas.columna()
        columna.addView(sitio, MATCH_PARENT, WRAP_CONTENT)
        val letra = piezas.para(Barra.RECIENTES)
        hilo.execute {
            val todos = Recientes.disponibles()
            post {
                todos.take(Opciones.recientesEnInicio).forEach {
                    sitio.addView(PanelRecientes.fila(context, letra, Recientes.elemento(it), oyenteRecientes), MATCH_PARENT, WRAP_CONTENT)
                }
                if (todos.isEmpty()) sitio.addView(nada(PanelRecientes.SIN_NADA))
                if (todos.size > Opciones.recientesEnInicio) {
                    sitio.addView(piezas.boton("Ver todo el historial") { oyente.abrir(Entrada.recientes) }, WRAP_CONTENT, WRAP_CONTENT)
                }
            }
        }
    }

    private fun nada(texto: String) = piezas.texto(texto, tema.tamanoSecundario, tema.textoSecundario).apply {
        maxLines = 4
        setPadding(piezas.dp(4), 0, 0, piezas.dp(6))
    }

    private fun titulo(contenido: String) = columna.addView(
        piezas.texto(contenido, tema.tamanoTexto * 1.2f).apply { setPadding(piezas.dp(4), piezas.dp(16), 0, piezas.dp(6)) },
    )

    private fun tarjetas(entradas: List<Entrada>, siNoHay: String) {
        if (entradas.isEmpty()) columna.addView(nada(siNoHay))
        entradas.chunked(porFila).forEach { linea ->
            val fila = LinearLayout(context)
            for (i in 0 until porFila) {
                val medidas = LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { setMargins(piezas.dp(4), piezas.dp(4), piezas.dp(4), piezas.dp(4)) }
                // Los huecos del final mantienen el ancho de las demás.
                fila.addView(linea.getOrNull(i)?.let(::tarjeta) ?: LinearLayout(context), medidas)
            }
            columna.addView(fila, MATCH_PARENT, WRAP_CONTENT)
        }
    }

    private fun tarjeta(entrada: Entrada): Movible {
        val unidad = unidades.firstOrNull { it.raiz == entrada.destino && it is UnidadLocal }
        val espacio = unidad?.let { piezas.texto(tamano = tema.tamanoSecundario, color = tema.textoSecundario).apply { medirEspacio(this, it) } }
        return Entrada.vista(context, piezas, entrada, Opciones.ajuste(Barra.INICIO).iconos, oyente, espacio) {
            piezas.fondo(tema.fondoCampo, radio = 8, conBorde = true)
        }.apply { setPadding(piezas.dp(12), piezas.dp(8), piezas.dp(8), piezas.dp(8)) }
    }

    private fun medirEspacio(texto: TextView, unidad: Unidad) = hilo.execute {
        val libre = unidad.libre(unidad.raiz) ?: return@execute
        val total = File(unidad.raiz.id).totalSpace
        post { texto.text = "${Formatter.formatShortFileSize(context, libre)} libres de ${Formatter.formatShortFileSize(context, total)}" }
    }
}
