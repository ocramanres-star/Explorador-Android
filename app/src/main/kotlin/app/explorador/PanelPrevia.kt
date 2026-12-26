package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import java.io.File
import java.util.concurrent.Executors

/** Muestra lo elegido sin abrirlo, o los datos de la carpeta si no hay nada elegido. */
@SuppressLint("ViewConstructor")
class PanelPrevia(
    contexto: Context, private val piezas: Piezas, private val alImprimir: (List<Elemento>) -> Unit, private val alAbrir: (Elemento) -> Unit,
) : Horizontal(contexto) {
    private val tema = piezas.tema
    private val imagen = ImageView(contexto).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = "Vista previa de la imagen"
    }
    private val texto = piezas.texto(tamano = tema.tamanoSecundario).apply {
        maxLines = Int.MAX_VALUE
        ellipsize = null
        setTextIsSelectable(true)
        setPadding(piezas.dp(8), piezas.dp(8), piezas.dp(8), piezas.dp(8))
    }
    private val desplazable = ScrollView(contexto).apply {
        background = piezas.fondo(tema.fondoCampo, radio = 6, conBorde = true)
        addView(texto, MATCH_PARENT, WRAP_CONTENT)
    }
    private val aviso = piezas.texto(tamano = tema.tamanoSecundario, color = tema.textoSecundario).apply {
        maxLines = 4
        gravity = Gravity.CENTER
    }
    private val muestra = FrameLayout(contexto).apply {
        addView(imagen, MATCH_PARENT, MATCH_PARENT)
        addView(desplazable, MATCH_PARENT, MATCH_PARENT)
        addView(aviso, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
    }
    private val nombre = piezas.texto(tamano = tema.tamanoTexto * 1.1f).apply { maxLines = 3 }
    private val datos = piezas.texto(tamano = tema.tamanoSecundario, color = tema.textoSecundario).apply { maxLines = 12 }
    private val abrir = piezas.boton("Abrir") { visto?.let(alAbrir) }
    private val imprimir = piezas.boton("Imprimir") { alImprimir(pedido) }

    /** Lo que hay que enseñar; se lee cuando el panel se ve. */
    private var pedido: List<Elemento> = emptyList()
    private var visto: Elemento? = null
    private var mostrado: Any? = null
    @Volatile private var turno = 0
    private val leer = Runnable(::empezar)

    init {
        setBackgroundColor(tema.fondoPanel)
        contentDescription = Barra.PREVIA.titulo
        setPadding(piezas.dp(12), piezas.dp(12), piezas.dp(12), piezas.dp(12))
    }

    /** A un lado, todo en columna; arriba o abajo, la imagen al lado de los datos. */
    fun colocar(ajuste: Ajuste) {
        removeAllViews()
        for (vista in listOf(muestra, nombre, datos, abrir, imprimir)) (vista.parent as? ViewGroup)?.removeView(vista)
        orientation = if (ajuste.lateral) VERTICAL else HORIZONTAL
        val partes = ajuste.visibles
        val vistas = mapOf(Partes.MUESTRA to muestra, Partes.NOMBRE_ARCHIVO to nombre, Partes.DATOS to datos, Partes.ABRIR to abrir, Partes.IMPRIMIR_PREVIA to imprimir)
        fun margenes(medidas: LayoutParams) = medidas.apply { setMargins(piezas.dp(2), piezas.dp(4), piezas.dp(2), piezas.dp(4)) }
        if (ajuste.lateral) {
            partes.forEach {
                addView(vistas.getValue(it), margenes(if (it == Partes.MUESTRA) LayoutParams(MATCH_PARENT, 0, 1f) else LayoutParams(MATCH_PARENT, WRAP_CONTENT)))
            }
            return
        }
        val columna = piezas.columna()
        val otras = partes - Partes.MUESTRA
        otras.forEach { columna.addView(vistas.getValue(it), margenes(LayoutParams(MATCH_PARENT, WRAP_CONTENT))) }
        val conDesplazamiento = ScrollView(context).apply { addView(columna, MATCH_PARENT, WRAP_CONTENT) }
        if (otras.isNotEmpty()) addView(conDesplazamiento, LayoutParams(0, MATCH_PARENT, 1f).apply { marginStart = piezas.dp(12) })
        if (Partes.MUESTRA in partes) addView(muestra, if (partes.first() == Partes.MUESTRA) 0 else -1, LayoutParams(0, MATCH_PARENT, 1.5f))
    }

    override fun onVisibilityAggregated(visible: Boolean) {
        super.onVisibilityAggregated(visible)
        if (visible) pedir(pedido)
    }

    /** Lo elegido; si no hay nada, la carpeta. */
    fun pedir(elementos: List<Elemento>) {
        pedido = elementos
        if (!isShown) return
        removeCallbacks(leer)
        // Al recorrer la lista con las flechas no se lee cada archivo por el que se pasa.
        if (clave(elementos) != mostrado) postDelayed(leer, ESPERA)
    }

    private fun clave(elementos: List<Elemento>) = elementos.map { Triple(it.id, it.modificado, it.tamano) }

    private fun empezar() {
        val elementos = pedido
        mostrado = clave(elementos)
        val mio = ++turno
        val unico = elementos.singleOrNull()
        visto = unico
        nombre.text = unico?.nombre ?: Operaciones.contar(elementos.size)
        abrir.visibility = if (unico == null || unico.esCarpeta && unico.id.endsWith(":")) View.GONE else View.VISIBLE
        imprimir.visibility = if (Impresion.de(elementos) != null && Impresion.disponible(context)) View.VISIBLE else View.GONE
        datos.text = if (unico != null) resumen(unico) else varios(elementos)
        ponerDibujo(unico)
        aviso.text = ""
        desplazable.visibility = View.GONE
        if (unico == null) return
        val lado = maxOf(muestra.width, muestra.height, piezas.dp(320)).coerceAtMost(MAYOR)
        hilo.execute {
            if (mio != turno) return@execute
            val cuantos = if (unico.esCarpeta && unico.id.startsWith("/")) File(unico.id).list()?.size else null
            val previa = if (unico.esCarpeta) Previa(detalle = cuantos?.let(Operaciones::contar)) else Previa.de(unico, lado)
            post { if (mio == turno) mostrarPrevia(unico, previa) }
        }
    }

    private fun mostrarPrevia(elemento: Elemento, previa: Previa) {
        if (previa.imagen != null) {
            imagen.imageTintList = null
            imagen.setPadding(0, 0, 0, 0)
            imagen.setImageBitmap(previa.imagen)
        }
        if (previa.texto != null) {
            imagen.visibility = View.INVISIBLE
            desplazable.visibility = View.VISIBLE
            desplazable.scrollTo(0, 0)
            texto.text = previa.texto
        }
        aviso.text = previa.aviso
        datos.text = listOf(resumen(elemento), previa.detalle.orEmpty()).filter { it.isNotEmpty() }.joinToString("\n")
    }

    /** Mientras se lee, y si no hay nada que enseñar, su icono. */
    private fun ponerDibujo(elemento: Elemento?) {
        imagen.visibility = View.VISIBLE
        val margen = piezas.dp(24)
        imagen.setPadding(margen, margen, margen, margen)
        if (elemento == null || elemento.esCarpeta) IconoCarpeta.poner(imagen, elemento?.id.orEmpty())
        else imagen.setImageDrawable(if (Acceso.es(elemento)) IconoAcceso(context, tema, Acceso.conocido(elemento)) else IconoArchivo(elemento.nombre, tema))
    }

    private fun resumen(elemento: Elemento) = listOfNotNull(
        Tipos.descripcion(elemento),
        Formatter.formatFileSize(context, elemento.tamano).takeIf { !elemento.esCarpeta },
        fecha(elemento.modificado).takeIf { elemento.modificado > 0 }?.let { "Modificado: $it" },
        File(elemento.id).parentFile?.name?.takeIf { elemento.id.startsWith("/") && it.isNotEmpty() && !elemento.esCarpeta }?.let { "En la carpeta «$it»" },
    ).joinToString("\n")

    private fun varios(elementos: List<Elemento>): String {
        val archivos = elementos.filter { !it.esCarpeta }
        if (archivos.isEmpty()) return ""
        val total = Formatter.formatFileSize(context, archivos.sumOf { it.tamano })
        return if (archivos.size == elementos.size) total else "$total, sin contar lo que hay en las carpetas"
    }

    private fun fecha(cuando: Long) =
        DateUtils.formatDateTime(context, cuando, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME)

    private companion object {
        const val ESPERA = 120L
        const val MAYOR = 1600

        /** Uno solo: lo último que se elige espera a que acabe lo anterior, y lo que ya no interesa se salta. */
        val hilo = Executors.newSingleThreadExecutor()
    }
}
