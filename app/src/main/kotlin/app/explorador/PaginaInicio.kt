package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.text.format.Formatter
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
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
    private val abrirUnidad: (Unidad) -> Zona,
    private val alPersonalizar: () -> Unit,
) : ScrollView(contexto) {
    private val tema = piezas.tema
    private val columna = piezas.columna().apply { setPadding(piezas.dp(16), piezas.dp(4), piezas.dp(16), piezas.dp(16)) }
    private var unidades = emptyList<Unidad>()
    private var porFila = 0

    /** El sitio de cada parte de la página. */
    private val bloques = LinkedHashMap<String, LinearLayout>()

    /** Con qué se rellenó el de las unidades abiertas. */
    private var puestas: Any? = null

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
        val visibles = Opciones.ajuste(Barra.INICIO).visibles
        if (visibles != bloques.keys.toList()) {
            olvidarUnidades()
            columna.removeAllViews()
            bloques.clear()
            visibles.forEach { parte -> bloques[parte] = piezas.columna().also { columna.addView(it, MATCH_PARENT, WRAP_CONTENT) } }
            val personalizar = piezas.boton("Personalizar esta página") { alPersonalizar() }
            columna.addView(personalizar, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = piezas.dp(16) })
        }
        bloques.forEach { (parte, bloque) ->
            when (parte) {
                Partes.FAVORITOS -> bloque.rellenar {
                    titulo(Partes.FAVORITOS)
                    tarjetas(Entrada.favoritos(), "Todavía no hay favoritos. Añádelos desde el menú contextual de una carpeta.")
                }
                Partes.DISPOSITIVO -> bloque.rellenar {
                    titulo(Entrada.tituloDispositivo(context))
                    tarjetas(Entrada.dispositivo(unidades), "")
                }
                Partes.EXTERNO -> bloque.rellenar {
                    titulo(Partes.EXTERNO)
                    tarjetas(Entrada.externo(), "Todavía no has añadido ninguno.")
                    addView(piezas.boton("Añadir…", R.drawable.ic_mas) { oyente.anadirAlmacenamiento() }, WRAP_CONTENT, WRAP_CONTENT)
                }
                Partes.RECIENTES -> ponerRecientes(bloque)
                Partes.UNIDAD -> ponerUnidades(bloque)
            }
        }
    }

    private fun LinearLayout.rellenar(contenido: LinearLayout.() -> Unit) {
        removeAllViews()
        contenido()
    }

    /** Hay que mirar cuáles siguen en su sitio: se rellena en cuanto se sabe. */
    private fun ponerRecientes(bloque: LinearLayout) {
        val letra = piezas.para(Barra.RECIENTES)
        hilo.execute {
            val todos = Recientes.disponibles()
            post {
                bloque.rellenar {
                    titulo(Partes.RECIENTES)
                    todos.take(Opciones.recientesEnInicio).forEach {
                        addView(PanelRecientes.fila(context, letra, Recientes.elemento(it), oyenteRecientes), MATCH_PARENT, WRAP_CONTENT)
                    }
                    if (todos.isEmpty()) addView(nada(PanelRecientes.SIN_NADA))
                    if (todos.size > Opciones.recientesEnInicio) {
                        addView(piezas.boton("Ver todo el historial") { oyente.abrir(Entrada.recientes) }, WRAP_CONTENT, WRAP_CONTENT)
                    }
                }
            }
        }
    }

    /** Las listas abiertas no se tocan si no han cambiado: puede haber algo elegido o a medio arrastrar. */
    private fun ponerUnidades(bloque: LinearLayout) {
        val elegidas = Opciones.unidadesInicio.map { it to unidades.firstOrNull { unidad -> unidad.raiz.id == it.id } }
        val nuevas = Triple(elegidas.map { (elegida, unidad) -> elegida to (unidad != null) }, Opciones.altoUnidades, tema)
        if (nuevas == puestas) return
        puestas = nuevas
        bloque.rellenar {
            if (elegidas.isEmpty()) {
                titulo(Partes.UNIDAD)
                addView(nada("Elige cuál quieres ver aquí en «Personalizar esta página»."))
            }
            elegidas.forEach { (elegida, unidad) ->
                titulo(elegida.nombre)
                if (unidad == null) addView(nada("No está disponible. Si es una tarjeta o una memoria USB, vuelve a conectarla.")) else ponerUnidad(unidad)
            }
        }
    }

    private fun LinearLayout.ponerUnidad(unidad: Unidad) {
        val cuerpo = abrirUnidad(unidad).cuerpo
        (cuerpo.parent as? ViewGroup)?.removeView(cuerpo)
        val marco = FrameLayout(context).apply {
            contentDescription = "Unidad abierta: ${unidad.nombre}"
            background = piezas.fondo(tema.fondoCampo, conBorde = true)
            val borde = piezas.dp(1)
            setPadding(borde, borde, borde, borde)
            addView(cuerpo, MATCH_PARENT, MATCH_PARENT)
        }
        addView(marco, MATCH_PARENT, piezas.dp(Opciones.altoUnidades))
    }

    /** La próxima vez se vuelven a pedir. */
    fun olvidarUnidades() {
        puestas = null
        bloques[Partes.UNIDAD]?.removeAllViews()
    }

    private fun nada(texto: String) = piezas.texto(texto, tema.tamanoSecundario, tema.textoSecundario).apply {
        maxLines = 4
        setPadding(piezas.dp(4), 0, 0, piezas.dp(6))
    }

    private fun LinearLayout.titulo(contenido: String) = addView(
        piezas.texto(contenido, tema.tamanoTexto * 1.2f).apply { setPadding(piezas.dp(4), piezas.dp(16), 0, piezas.dp(6)) },
    )

    private fun LinearLayout.tarjetas(entradas: List<Entrada>, siNoHay: String) {
        if (entradas.isEmpty()) addView(nada(siNoHay))
        entradas.chunked(porFila).forEach { linea ->
            val fila = LinearLayout(context)
            for (i in 0 until porFila) {
                val medidas = LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { setMargins(piezas.dp(4), piezas.dp(4), piezas.dp(4), piezas.dp(4)) }
                // Los huecos del final mantienen el ancho de las demás.
                fila.addView(linea.getOrNull(i)?.let(::tarjeta) ?: LinearLayout(context), medidas)
            }
            addView(fila, MATCH_PARENT, WRAP_CONTENT)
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
