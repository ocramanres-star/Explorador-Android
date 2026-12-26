package app.explorador

import android.app.AlertDialog
import android.app.Dialog
import android.os.Bundle
import android.os.SystemClock
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import java.util.concurrent.Executors

/** Qué ocupa el espacio de una carpeta: por carpetas, los archivos más grandes y los que están repetidos. */
class PanelEspacio(
    private val ventana: MainActivity, private val piezas: Piezas, private val carpeta: Elemento, private val unidad: Unidad,
    private val eliminar: (List<Elemento>, (Set<String>) -> Unit) -> Unit, private val abrirUbicacion: (Elemento) -> Unit,
) : Dialog(ventana) {
    enum class Modo(val titulo: String) { CARPETAS("Por carpetas"), GRANDES("Archivos más grandes"), REPETIDOS("Repetidos") }

    private sealed interface Linea {
        class De(val peso: Peso, val total: Long, val conSitio: Boolean, val marcable: Iguales? = null) : Linea
        class Titulo(val texto: String) : Linea
    }

    private val tema = piezas.tema
    private val dp = piezas::dp
    private val trabajo = Executors.newSingleThreadExecutor()

    @Volatile private var cerrado = false
    private var modo = Modo.CARPETAS
    private var raiz: Peso? = null

    /** La carpeta que se está mirando. */
    private var aqui: Peso? = null
    private var iguales: List<Iguales>? = null
    private var buscando = false
    private val marcados = LinkedHashSet<String>()
    private var lineas = emptyList<Linea>()
    private val donde = piezas.texto()
    private val subir = piezas.botonIcono(R.drawable.ic_subir, "Subir") { alSubir() }
    private val estado = piezas.texto(color = tema.textoSecundario).apply { maxLines = 3 }
    private val espera = ProgressBar(ventana, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true }
    private val pestanas = Modo.entries.associateWith { suyo -> piezas.boton(suyo.titulo) { ponerModo(suyo) } }
    private val sobrantes: Button = piezas.boton("Marcar las que sobran") { marcarSobrantes() }
    private val borrar: Button = piezas.boton("Eliminar", R.drawable.ic_papelera) { eliminarMarcados() }
    private val pie = piezas.fila().apply {
        setPadding(dp(8), dp(4), dp(8), dp(4))
        addView(sobrantes)
        addView(View(ventana), LinearLayout.LayoutParams(0, 1, 1f))
        addView(borrar)
    }

    private val filas = object : BaseAdapter() {
        override fun getCount() = lineas.size
        override fun getItem(i: Int) = lineas[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(i: Int) = if (lineas[i] is Linea.Titulo) 1 else 0
        override fun isEnabled(i: Int) = lineas[i] is Linea.De
        override fun getView(i: Int, usada: View?, padre: ViewGroup): View = when (val linea = lineas[i]) {
            is Linea.Titulo -> (usada as? TextView ?: piezas.texto(color = tema.acento).apply { setPadding(dp(16), dp(14), dp(16), dp(4)) }).apply { text = linea.texto }
            is Linea.De -> (usada as? FilaPeso ?: FilaPeso()).apply { poner(linea) }
        }
    }
    private val lista = ListView(ventana).apply {
        adapter = filas
        divider = null
        contentDescription = "Lo que ocupa el espacio"
        setOnItemClickListener { _, vista, i, _ -> (lineas[i] as? Linea.De)?.let { alTocar(vista, it) } }
        setOnItemLongClickListener { _, vista, i, _ -> (lineas[i] as? Linea.De)?.let { menuDe(vista, it.peso) } != null }
    }

    private inner class FilaPeso : Horizontal(ventana) {
        private val marca = CheckBox(ventana).apply {
            isClickable = false
            isFocusable = false
        }
        private val icono = ImageView(ventana)
        private val nombre = piezas.texto()
        private val sitio = piezas.texto(tamano = tema.tamanoSecundario, color = tema.textoSecundario).apply { ellipsize = android.text.TextUtils.TruncateAt.START }
        private val barra = ProgressBar(ventana, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressTintList = android.content.res.ColorStateList.valueOf(tema.acento)
        }
        private val cuanto = piezas.texto(tamano = tema.tamanoSecundario).apply { gravity = android.view.Gravity.END }
        private var suyo: Peso? = null

        init {
            gravity = android.view.Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(12), dp(4), dp(4), dp(4))
            addView(marca)
            addView(icono, dp(24), dp(24))
            addView(piezas.columna().apply {
                setPadding(dp(12), 0, dp(8), 0)
                addView(nombre)
                addView(sitio)
                addView(barra, MATCH_PARENT, dp(6))
            }, LayoutParams(0, WRAP_CONTENT, 1f))
            addView(cuanto, dp(96), WRAP_CONTENT)
            addView(piezas.botonIcono(R.drawable.ic_menu, "Más acciones") { vista -> suyo?.let { menuDe(vista, it) } }.apply { isFocusable = false })
        }

        fun poner(linea: Linea.De) {
            val peso = linea.peso
            suyo = peso
            nombre.text = peso.elemento.nombre
            icono.setImageDrawable(null)
            if (peso.elemento.esCarpeta) with(piezas) { icono.tenir(R.drawable.ic_carpeta, tema.acento) } else {
                icono.imageTintList = null
                icono.setImageDrawable(IconoArchivo(peso.elemento.nombre, tema))
            }
            sitio.text = if (peso.cerrada) "Android no deja mirar dentro" else if (linea.conSitio) sitioDe(peso) else ""
            sitio.visibility = if (sitio.text.isEmpty()) View.GONE else View.VISIBLE
            barra.visibility = if (linea.total > 0) View.VISIBLE else View.GONE
            if (linea.total > 0) barra.progress = (peso.bytes * 1000 / linea.total).toInt()
            val parte = if (linea.total > 0) "\n${(peso.bytes * 100 / linea.total)} %" else ""
            cuanto.maxLines = 2
            cuanto.text = tamano(peso.bytes) + parte
            marca.visibility = if (linea.marcable == null) View.GONE else View.VISIBLE
            marca.isChecked = peso.elemento.id in marcados
            contentDescription = "${peso.elemento.nombre}, ${tamano(peso.bytes)}"
        }
    }

    override fun onCreate(guardado: Bundle?) {
        super.onCreate(guardado)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(piezas.columna().apply {
            setBackgroundColor(tema.fondoPanel)
            addView(piezas.fila().apply {
                setPadding(dp(16), dp(4), dp(4), dp(4))
                addView(piezas.texto(TITULO, tema.tamanoTexto * 1.2f), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(piezas.botonIcono(R.drawable.ic_cerrar, "Cerrar") { dismiss() })
            }, MATCH_PARENT, WRAP_CONTENT)
            addView(android.widget.HorizontalScrollView(ventana).apply {
                isHorizontalScrollBarEnabled = false
                addView(piezas.fila().apply {
                    setPadding(dp(8), 0, dp(8), 0)
                    pestanas.values.forEach { addView(it) }
                })
            }, MATCH_PARENT, WRAP_CONTENT)
            addView(piezas.linea(), MATCH_PARENT, dp(1))
            addView(piezas.fila().apply {
                setPadding(dp(4), 0, dp(16), 0)
                minimumHeight = dp(44)
                addView(subir)
                addView(donde, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
            }, MATCH_PARENT, WRAP_CONTENT)
            addView(estado.apply { setPadding(dp(16), 0, dp(16), dp(6)) }, MATCH_PARENT, WRAP_CONTENT)
            addView(espera, MATCH_PARENT, dp(6))
            addView(lista.apply { setBackgroundColor(tema.fondoLista) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(pie, MATCH_PARENT, WRAP_CONTENT)
        })
        setOnDismissListener {
            cerrado = true
            trabajo.shutdown()
        }
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::atras)
        medidas()
        ponerModo(Modo.CARPETAS)
        medir()
    }

    /** Casi toda la ventana, sin pasar de lo que se lee bien en una tablet. */
    private fun medidas() {
        val todo = ventana.windowManager.currentWindowMetrics.bounds
        window?.setLayout(minOf(todo.width() - dp(24), dp(760)), minOf(todo.height() - dp(72), dp(900)))
    }

    /** Antes de cerrar, sube. */
    private fun atras() {
        if (modo == Modo.CARPETAS && aqui?.padre != null) alSubir() else dismiss()
    }

    private fun tamano(bytes: Long): String = Formatter.formatShortFileSize(ventana, bytes)

    private fun sitioDe(peso: Peso) = generateSequence(peso.padre) { it.padre }.map { it.elemento.nombre }.toList().asReversed().joinToString(" > ")

    private fun espacio(contando: (Int, Long) -> String): Espacio {
        var ultimo = 0L
        return Espacio({ cerrado }) { archivos, bytes ->
            val ahora = SystemClock.uptimeMillis()
            if (ahora - ultimo < CADA) return@Espacio
            ultimo = ahora
            ventana.runOnUiThread { if (!cerrado) estado.text = contando(archivos, bytes) }
        }
    }

    private fun medir() {
        buscando = true
        trabajo.execute {
            val medida = espacio { archivos, bytes -> "Contando: $archivos archivos, ${tamano(bytes)}" }.medir(unidad, carpeta) ?: return@execute
            ventana.runOnUiThread {
                if (cerrado) return@runOnUiThread
                buscando = false
                raiz = medida
                aqui = medida
                mostrar()
            }
        }
    }

    private fun buscarRepetidos() {
        val todo = raiz ?: return
        if (buscando || unidad !is UnidadLocal) return
        buscando = true
        trabajo.execute {
            val hallados = espacio { _, bytes -> "Comparando los archivos: ${tamano(bytes)} leídos" }.repetidos(todo) ?: return@execute
            ventana.runOnUiThread {
                if (cerrado) return@runOnUiThread
                buscando = false
                iguales = hallados
                mostrar()
            }
        }
    }

    private fun ponerModo(nuevo: Modo) {
        modo = nuevo
        pestanas.forEach { (suyo, boton) ->
            boton.background = piezas.pulsable(suyo == nuevo)
            boton.isSelected = suyo == nuevo
        }
        if (nuevo == Modo.REPETIDOS && iguales == null) buscarRepetidos()
        mostrar()
        lista.setSelection(0)
    }

    private fun mostrar() {
        val todo = raiz
        val vista = aqui
        espera.visibility = if (buscando) View.VISIBLE else View.GONE
        subir.isEnabled = modo == Modo.CARPETAS && vista?.padre != null
        donde.text = if (modo == Modo.CARPETAS && vista != null) listOfNotNull(sitioDe(vista).ifEmpty { null }, vista.elemento.nombre).joinToString(" > ") else carpeta.nombre
        pie.visibility = if (modo == Modo.REPETIDOS && !iguales.isNullOrEmpty()) View.VISIBLE else View.GONE
        lineas = when {
            todo == null || vista == null -> emptyList()
            modo == Modo.CARPETAS -> vista.hijos.map { Linea.De(it, vista.bytes, conSitio = false) }
            modo == Modo.GRANDES -> todo.todos().sortedByDescending(Peso::bytes).take(MAXIMO).map { Linea.De(it, 0, conSitio = true) }.toList()
            else -> iguales.orEmpty().take(MAXIMO).flatMap { grupo ->
                listOf(Linea.Titulo("${grupo.copias.size} iguales de ${tamano(grupo.copias.first().bytes)}: sobran ${tamano(grupo.sobra)}")) +
                    grupo.copias.map { Linea.De(it, 0, conSitio = true, marcable = grupo) }
            }
        }
        if (!buscando && vista != null) estado.text = when (modo) {
            Modo.CARPETAS -> "${tamano(vista.bytes)} en ${vista.archivos} archivos. La papelera no se cuenta."
            Modo.GRANDES -> "Los $MAXIMO que más ocupan, estén donde estén."
            Modo.REPETIDOS -> when {
                unidad !is UnidadLocal -> "Fuera del dispositivo no se pueden comparar: habría que descargarlo todo."
                iguales.isNullOrEmpty() -> "No hay archivos repetidos."
                else -> "Tienen el mismo contenido, aunque se llamen distinto. Eliminando las copias se liberan ${tamano(iguales!!.sumOf(Iguales::sobra))}."
            }
        }
        val suman = marcados.size
        borrar.text = if (suman == 0) "Eliminar" else "Eliminar $suman (${tamano(iguales.orEmpty().flatMap { it.copias }.filter { it.elemento.id in marcados }.sumOf(Peso::bytes))})"
        borrar.isEnabled = suman > 0
        filas.notifyDataSetChanged()
    }

    private fun alSubir() {
        aqui = aqui?.padre ?: return
        mostrar()
    }

    private fun alTocar(vista: View, linea: Linea.De) {
        val id = linea.peso.elemento.id
        when {
            linea.marcable != null -> {
                if (!marcados.remove(id)) {
                    if (linea.marcable.copias.all { it === linea.peso || it.elemento.id in marcados }) {
                        return Aviso.mostrar(ventana, "Tiene que quedar una copia, por lo menos")
                    }
                    marcados += id
                }
                mostrar()
            }
            linea.peso.elemento.esCarpeta -> {
                aqui = linea.peso
                mostrar()
                lista.setSelection(0)
            }
            else -> menuDe(vista, linea.peso)
        }
    }

    private fun menuDe(vista: View, peso: Peso) = ventana.menu(vista) {
        orden(this, "Abrir la ubicación") {
            dismiss()
            abrirUbicacion(peso.elemento)
        }
        orden(this, "Eliminar") { confirmar(listOf(peso)) }
    }

    /** Se queda la más antigua, que suele ser el original. */
    private fun marcarSobrantes() {
        marcados.clear()
        iguales.orEmpty().take(MAXIMO).forEach { grupo -> marcados += grupo.copias.drop(1).map { it.elemento.id } }
        mostrar()
    }

    private fun eliminarMarcados() = confirmar(iguales.orEmpty().flatMap { it.copias }.filter { it.elemento.id in marcados })

    private fun confirmar(pesos: List<Peso>) {
        if (pesos.isEmpty()) return
        // Entonces pregunta quien lo elimina.
        if (!unidad.conPapelera) return eliminar(pesos.map(Peso::elemento), ::alEliminar)
        val que = pesos.singleOrNull()?.let { "«${it.elemento.nombre}»" } ?: Operaciones.contar(pesos.size)
        AlertDialog.Builder(ventana)
            .setTitle("Eliminar $que")
            .setMessage("Va a la papelera, y el espacio se libera al vaciarla: ${tamano(pesos.sumOf(Peso::bytes))}.")
            .setPositiveButton("Eliminar") { _, _ -> eliminar(pesos.map(Peso::elemento), ::alEliminar) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun alEliminar(ids: Set<String>) {
        if (cerrado) return
        raiz?.quitar(ids)
        marcados -= ids
        // Lo que estaba dentro de una carpeta eliminada tampoco está ya.
        val quedan = raiz?.todos()?.map { it.elemento.id }?.toSet().orEmpty()
        iguales = iguales?.map { Iguales(it.copias.filter { copia -> copia.elemento.id in quedan }) }?.filter { it.copias.size > 1 }
        marcados.retainAll(quedan)
        mostrar()
    }

    companion object {
        const val TITULO = "Análisis del espacio"
        private const val MAXIMO = 200
        private const val CADA = 200L
    }
}
