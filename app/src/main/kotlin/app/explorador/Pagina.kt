package app.explorador

import android.content.ClipData
import android.graphics.Typeface
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.SeekBar

/** Un apartado de las opciones, en el que cada cambio se aplica al momento. */
abstract class Pagina(protected val panel: PanelOpciones, val nombre: String) {
    protected val ventana = panel.ventana
    protected val piezas = panel.piezas
    protected val tema = piezas.tema
    protected val dp = piezas::dp
    val columna = piezas.columna().apply { setPadding(dp(16), dp(4), dp(16), dp(24)) }

    /** Los apartados que cuelgan de este, por su título. */
    val hijas = LinkedHashMap<String, () -> Pagina>()

    /** Se vuelve a rellenar cuando algo cambia fuera de las opciones. */
    open val atenta get() = false

    open val restablecer: (() -> Unit)? get() = null

    fun volverARellenar() {
        columna.removeAllViews()
        hijas.clear()
        rellenar()
    }

    protected abstract fun rellenar()

    // ---- Piezas ----

    protected fun titulo(contenido: String) = columna.addView(
        piezas.texto(contenido, color = tema.acento).apply {
            maxLines = 2
            setPadding(0, dp(14), 0, dp(4))
        },
    )

    protected fun explicacion(contenido: String) = columna.addView(
        piezas.texto(contenido, tema.tamanoSecundario, tema.textoSecundario).apply {
            maxLines = 8
            setPadding(0, dp(4), 0, dp(4))
        },
    )

    protected fun boton(contenido: String, icono: Int? = null, accion: () -> Unit) =
        columna.addView(piezas.boton(contenido, icono) { accion() }, WRAP_CONTENT, WRAP_CONTENT)

    /** Lleva a otro apartado. */
    protected fun enlace(contenido: String, detalle: String? = null, pagina: () -> Pagina) {
        hijas[contenido] = pagina
        fila(contenido, detalle, R.drawable.ic_flecha) { panel.entrar(pagina()) }
    }

    protected fun fila(contenido: String, detalle: String? = null, icono: Int? = null, accion: () -> Unit) {
        val linea = piezas.fila().apply {
            minimumHeight = dp(52)
            setPadding(dp(4), dp(6), dp(4), dp(6))
            background = piezas.pulsable()
            val textos = piezas.columna().apply {
                addView(piezas.texto(contenido).apply { maxLines = 2 })
                if (detalle != null) addView(piezas.texto(detalle, tema.tamanoSecundario, tema.textoSecundario).apply { maxLines = 3 })
            }
            addView(textos, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (icono != null) addView(piezas.icono(icono, tema.textoSecundario), dp(20), dp(20))
            setOnClickListener { accion() }
        }
        columna.addView(linea, MATCH_PARENT, WRAP_CONTENT)
    }

    protected fun <T> elegir(
        valores: List<T>, actual: T, porFila: Int, titulo: (T) -> String, letra: (T) -> Typeface = { tema.tipografia }, accion: (T) -> Unit,
    ) = valores.chunked(porFila).forEach { linea ->
        val fila = piezas.fila()
        linea.forEach { valor ->
            val opcion = piezas.texto(titulo(valor)).apply {
                typeface = letra(valor)
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(44)
                maxLines = 2
                setPadding(dp(12), dp(4), dp(12), dp(4))
                background = piezas.fondo(if (valor == actual) tema.seleccion else tema.fondoCampo, radio = 6, conBorde = true)
                isSelected = valor == actual
                setOnClickListener {
                    accion(valor)
                    volverARellenar()
                }
            }
            fila.addView(opcion, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
        }
        columna.addView(fila, MATCH_PARENT, WRAP_CONTENT)
    }

    /** Con [alSoltar], el valor solo se aplica al terminar de mover el deslizador. */
    protected fun medida(
        titulo: String, valores: IntRange, actual: Int, unidad: String = "", alSoltar: Boolean = false, accion: (Int) -> Unit,
    ) {
        val rotulo = piezas.texto("$titulo: $actual$unidad", color = tema.acento).apply { setPadding(0, dp(14), 0, 0) }
        columna.addView(rotulo)
        val deslizador = SeekBar(ventana).apply {
            contentDescription = titulo
            min = valores.first
            max = valores.last
            progress = actual
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                private var moviendo = false

                override fun onProgressChanged(barra: SeekBar, valor: Int, porUsuario: Boolean) {
                    if (!porUsuario) return
                    rotulo.text = "$titulo: $valor$unidad"
                    // Con el teclado no se suelta nada.
                    if (!alSoltar || !moviendo) accion(valor)
                }

                override fun onStartTrackingTouch(barra: SeekBar) {
                    moviendo = true
                }

                override fun onStopTrackingTouch(barra: SeekBar) {
                    moviendo = false
                    if (alSoltar) accion(barra.progress)
                    // Una medida puede haber cambiado otra.
                    volverARellenar()
                }
            })
        }
        columna.addView(deslizador, MATCH_PARENT, dp(44))
    }

    /** Un botón más en cada fila de una lista ordenable. */
    protected class Extra<T>(val icono: Int, val descripcion: (T) -> String, val sePuede: (T) -> Boolean = { true }, val accion: (T) -> Unit)

    /** Los elementos se cambian de sitio con las flechas, o manteniendo pulsado y arrastrando. */
    protected fun <T : Any> ordenar(valores: List<T>, nombre: (T) -> String, extras: List<Extra<T>>, mover: (T, Int) -> Unit) {
        fun llevar(valor: T, indice: Int) {
            mover(valor, indice)
            volverARellenar()
        }
        valores.forEachIndexed { i, valor ->
            val titulo = nombre(valor)
            val fila = piezas.fila().apply {
                setPadding(dp(8), 0, 0, 0)
                background = piezas.pulsable()
                addView(piezas.texto(titulo).apply { maxLines = 2 }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                extras.filter { it.sePuede(valor) }.forEach { extra ->
                    addView(piezas.botonIcono(extra.icono, "${extra.descripcion(valor)} $titulo") { extra.accion(valor) }, dp(44), dp(44))
                }
                addView(flecha(R.drawable.ic_orden_sube, "Adelantar $titulo", i > 0) { llevar(valor, i - 1) }, dp(44), dp(44))
                addView(flecha(R.drawable.ic_orden_baja, "Retrasar $titulo", i < valores.lastIndex) { llevar(valor, i + 1) }, dp(44), dp(44))
                setOnLongClickListener {
                    it.startDragAndDrop(ClipData.newPlainText(nombre(valor), titulo), View.DragShadowBuilder(it), valor, 0)
                }
                setOnDragListener { vista, evento ->
                    val traido = valores.firstOrNull { it === evento.localState } ?: return@setOnDragListener false
                    when (evento.action) {
                        DragEvent.ACTION_DRAG_ENTERED -> vista.background = piezas.fondo(tema.destino)
                        DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> vista.background = piezas.pulsable()
                        // Después del evento: al volver a montar la lista desaparece la vista que lo recibe.
                        DragEvent.ACTION_DROP -> columna.post { llevar(traido, i) }
                    }
                    true
                }
            }
            columna.addView(fila, MATCH_PARENT, WRAP_CONTENT)
        }
    }

    /** Una lista ordenable de la que se quitan elementos y, debajo, los que se pueden volver a poner. */
    protected fun <T : Any> conjunto(
        puestos: List<T>, quitados: List<T>, nombre: (T) -> String, sePuedeQuitar: (T) -> Boolean, mover: (T, Int) -> Unit, quitar: (T) -> Unit, poner: (T) -> Unit,
    ) {
        val aspa = Extra<T>(R.drawable.ic_cerrar, { "Quitar" }, sePuedeQuitar) {
            quitar(it)
            volverARellenar()
        }
        ordenar(puestos, nombre, listOf(aspa), mover)
        if (quitados.isEmpty()) return
        explicacion("Se pueden añadir:")
        quitados.forEach { valor ->
            val fila = piezas.fila().apply {
                setPadding(dp(8), 0, 0, 0)
                addView(piezas.texto(nombre(valor), color = tema.textoSecundario).apply { maxLines = 2 }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                val mas = piezas.botonIcono(R.drawable.ic_mas, "Añadir ${nombre(valor)}") {
                    poner(valor)
                    volverARellenar()
                }
                addView(mas, dp(44), dp(44))
            }
            columna.addView(fila, MATCH_PARENT, WRAP_CONTENT)
        }
    }

    private fun flecha(icono: Int, descripcion: String, activa: Boolean, accion: () -> Unit) =
        piezas.botonIcono(icono, descripcion) { accion() }.apply { isEnabled = activa }
}
