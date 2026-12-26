package app.explorador

import android.app.AlertDialog
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar

/** Cuándo se usa el tema claro o el oscuro, cuál es cada uno, y los hechos por quien usa la aplicación. */
class PaginaTema(panel: PanelOpciones) : Pagina(panel, TITULO) {
    override fun rellenar() {
        titulo("Claro u oscuro")
        elegir(Tema.Modo.entries, Opciones.tema, 1, { it.titulo }) { Tema.elegir(ventana, it) }
        for (oscuro in listOf(tema.oscuro, !tema.oscuro)) {
            titulo(if (oscuro) "Tema oscuro" else "Tema claro")
            val nombres = listOf(Temas.NORMAL) + (Temas.incluidos + Opciones.temasPropios).filter { it.tema.oscuro == oscuro }.map { it.nombre }
            val elegido = Opciones.temaElegido(oscuro)?.takeIf { it in nombres } ?: Temas.NORMAL
            elegir(nombres, elegido, 2, { it }) {
                Opciones.elegirTema(oscuro, it.takeIf { nombre -> nombre != Temas.NORMAL })
                if (oscuro == tema.oscuro) MainActivity.repintarTodas()
            }
        }
        titulo("Temas propios")
        Opciones.temasPropios.forEach { propio -> enlace(propio.nombre, if (propio.tema.oscuro) "Oscuro" else "Claro") { PaginaEditorTema(panel, propio.nombre) } }
        boton("Crear uno a partir del de ahora", R.drawable.ic_mas) {
            val nombre = nombreLibre("Mi tema", esCarpeta = true) { ocupado(it) }
            Opciones.temasPropios += TemaConNombre(nombre, tema)
            Opciones.elegirTema(tema.oscuro, nombre)
            volverARellenar()
            panel.entrar(PaginaEditorTema(panel, nombre))
        }
        explicacion("La letra de cada barra se elige en «${PaginaInterfaz.TITULO}».")
    }

    companion object {
        const val TITULO = "Tema"

        fun ocupado(nombre: String) = nombre == Temas.NORMAL || (Temas.incluidos + Opciones.temasPropios).any { it.nombre == nombre }
    }
}

/** Los colores de un tema propio. Si es el que se está usando, cada cambio se ve al momento en todas las ventanas. */
class PaginaEditorTema(panel: PanelOpciones, private val cual: String) : Pagina(panel, cual) {
    private val propio get() = Opciones.temasPropios.firstOrNull { it.nombre == cual }

    override fun rellenar() {
        val suyo = propio ?: return explicacion("Este tema ya no existe.")
        val enUso = Opciones.temaElegido(suyo.tema.oscuro) == cual
        if (!enUso || suyo.tema.oscuro != tema.oscuro) {
            explicacion("Ahora no se está usando: los cambios se verán cuando lo elijas" + if (suyo.tema.oscuro != tema.oscuro) " y esté puesto el modo ${if (suyo.tema.oscuro) "oscuro" else "claro"}." else ".")
        }
        titulo("Colores")
        ColorTema.entries.forEach { color ->
            val actual = color.de(suyo.tema)
            val muestra = View(ventana).apply { background = piezas.fondo(actual, radio = 6, conBorde = true) }
            val linea = piezas.fila().apply {
                minimumHeight = dp(52)
                setPadding(dp(4), dp(6), dp(4), dp(6))
                background = piezas.pulsable()
                contentDescription = "${color.titulo}: ${Temas.hexadecimal(actual)}"
                addView(piezas.columna().apply {
                    addView(piezas.texto(color.titulo))
                    if (color.donde.isNotEmpty()) addView(piezas.texto(color.donde, tema.tamanoSecundario, tema.textoSecundario).apply { maxLines = 2 })
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(muestra, dp(44), dp(28))
                setOnClickListener { DialogoColor.abrir(ventana, piezas, color.titulo, actual) { cambiar(TemaConNombre(cual, color.con(suyo.tema, it))) } }
            }
            columna.addView(linea, MATCH_PARENT, WRAP_CONTENT)
        }
        avisos(suyo.tema).forEach(::explicacion)
        titulo("Este tema")
        boton("Cambiar el nombre", R.drawable.ic_renombrar) { pedirNombre() }
        boton("Duplicar", R.drawable.ic_copiar) {
            val nombre = nombreLibre(cual, esCarpeta = true) { PaginaTema.ocupado(it) }
            Opciones.temasPropios += TemaConNombre(nombre, suyo.tema)
            panel.atras()
        }
        boton("Eliminar", R.drawable.ic_papelera) {
            AlertDialog.Builder(ventana)
                .setTitle("¿Eliminar el tema «$cual»?")
                .setPositiveButton("Eliminar") { _, _ ->
                    Opciones.temasPropios = Opciones.temasPropios.filter { it.nombre != cual }
                    panel.atras()
                    if (enUso) {
                        Opciones.elegirTema(suyo.tema.oscuro, null)
                        MainActivity.repintarTodas()
                    }
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }
    }

    private fun cambiar(nuevo: TemaConNombre) {
        Opciones.temasPropios = Opciones.temasPropios.map { if (it.nombre == cual) nuevo else it }
        if (Opciones.temaElegido(nuevo.tema.oscuro) == nuevo.nombre && nuevo.tema.oscuro == tema.oscuro) MainActivity.repintarTodas() else volverARellenar()
    }

    private fun pedirNombre() {
        val campo = EditText(ventana).apply {
            setText(cual)
            isSingleLine = true
            contentDescription = "Nombre del tema"
        }
        AlertDialog.Builder(ventana)
            .setTitle("Nombre del tema")
            .setView(piezas.columna().apply {
                setPadding(dp(20), dp(8), dp(20), 0)
                addView(campo, MATCH_PARENT, WRAP_CONTENT)
            })
            .setPositiveButton("Aceptar") { _, _ ->
                val nombre = campo.text.toString().trim()
                val suyo = propio
                when {
                    nombre == cual || suyo == null -> Unit
                    nombre.isEmpty() || PaginaTema.ocupado(nombre) -> ventana.avisar(if (nombre.isEmpty()) "El tema necesita un nombre" else "Ya hay un tema con ese nombre")
                    else -> {
                        val enUso = Opciones.temaElegido(suyo.tema.oscuro) == cual
                        Opciones.temasPropios = Opciones.temasPropios.map { if (it.nombre == cual) it.copy(nombre = nombre) else it }
                        if (enUso) Opciones.elegirTema(suyo.tema.oscuro, nombre)
                        panel.atras()
                        panel.entrar(PaginaEditorTema(panel, nombre))
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun avisos(tema: Tema) = listOf(
        Triple("El texto", tema.texto, listOf(tema.fondoLista to "los archivos", tema.fondoPanel to "las barras", tema.seleccion to "la selección")),
        Triple("El texto secundario", tema.textoSecundario, listOf(tema.fondoLista to "los archivos", tema.fondoPanel to "las barras")),
        Triple("El color destacado", tema.acento, listOf(tema.fondoPanel to "las barras")),
    ).flatMap { (que, color, fondos) ->
        fondos.filter { Temas.contraste(color, it.first) < 4.5 }.map { "⚠ $que se lee mal sobre el fondo de ${it.second}." }
    }
}

/** Elegir un color con tres deslizadores o escribiendo su código. */
object DialogoColor {
    fun abrir(ventana: MainActivity, piezas: Piezas, titulo: String, antes: Int, alAceptar: (Int) -> Unit) {
        val dp = piezas::dp
        val partes = FloatArray(3).also { Color.colorToHSV(antes, it) }
        var elegido = antes
        var escribiendo = false
        val muestra = View(ventana)
        val codigo = EditText(ventana).apply {
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            contentDescription = "Código del color"
        }
        fun pintar(conCodigo: Boolean) {
            muestra.background = piezas.fondo(elegido, radio = 8, conBorde = true)
            if (!conCodigo) return
            escribiendo = true
            codigo.setText(Temas.hexadecimal(elegido))
            escribiendo = false
        }
        val deslizadores = listOf("Tono" to 360, "Intensidad" to 100, "Luz" to 100).mapIndexed { i, (nombre, maximo) ->
            SeekBar(ventana).apply {
                contentDescription = nombre
                max = maximo
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(barra: SeekBar, valor: Int, porUsuario: Boolean) {
                        if (!porUsuario) return
                        partes[i] = if (i == 0) valor.toFloat() else valor / 100f
                        elegido = Color.HSVToColor(partes)
                        pintar(conCodigo = true)
                    }

                    override fun onStartTrackingTouch(barra: SeekBar) = Unit
                    override fun onStopTrackingTouch(barra: SeekBar) = Unit
                })
            } to nombre
        }
        fun colocar() = deslizadores.forEachIndexed { i, (barra, _) -> barra.progress = (if (i == 0) partes[0] else partes[i] * 100).toInt() }
        codigo.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(texto: CharSequence?, inicio: Int, antes: Int, despues: Int) = Unit
            override fun onTextChanged(texto: CharSequence?, inicio: Int, antes: Int, despues: Int) = Unit
            override fun afterTextChanged(texto: Editable?) {
                if (escribiendo) return
                elegido = Temas.leerColor(texto.toString()) ?: return
                Color.colorToHSV(elegido, partes)
                colocar()
                pintar(conCodigo = false)
            }
        })
        colocar()
        pintar(conCodigo = true)
        val contenido = piezas.columna().apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(muestra, MATCH_PARENT, dp(56))
            deslizadores.forEach { (barra, nombre) ->
                addView(piezas.texto(nombre))
                addView(barra, MATCH_PARENT, dp(44))
            }
            addView(piezas.texto("Código"))
            addView(codigo, MATCH_PARENT, WRAP_CONTENT)
        }
        AlertDialog.Builder(ventana)
            .setTitle(titulo)
            .setView(ScrollView(ventana).apply { addView(contenido) })
            .setPositiveButton("Aceptar") { _, _ -> if (elegido != antes) alAceptar(elegido) }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
