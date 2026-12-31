package app.explorador

import android.app.Activity
import android.app.AlertDialog
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Las preguntas que hacen las operaciones con archivos. */
class Dialogos(private val actividad: Activity, private val piezas: Piezas) {
    private val tema = piezas.tema

    /**
     * Pide un nombre, con [propuesto] escrito y seleccionado hasta la extensión. [ocupado] dice si ya lo tiene
     * otro. El botón solo funciona con un nombre válido, y debajo se explica qué falla.
     */
    fun nombre(
        titulo: String, boton: String, propuesto: String, esCarpeta: Boolean, ocupado: (String) -> Boolean,
        extension: CampoExtension? = null, alPedirMas: (() -> Unit)? = null, alAceptar: (String) -> Unit,
    ) {
        val campo = EditText(actividad).apply {
            setText(propuesto)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            contentDescription = "Nombre"
        }
        val problema = piezas.texto(tamano = tema.tamanoSecundario).apply { maxLines = 2 }
        val dialogo = AlertDialog.Builder(actividad)
            .setTitle(titulo)
            .setView(margen(piezas.columna().apply {
                addView(campo, MATCH_PARENT, WRAP_CONTENT)
                extension?.let { addView(it.vista, MATCH_PARENT, WRAP_CONTENT) }
                addView(problema)
            }))
            .setPositiveButton(boton, null)
            .setNegativeButton("Cancelar", null)
            .apply { alPedirMas?.let { mas -> setNeutralButton(MAS) { _, _ -> mas() } } }
            .create()
        // Un espacio al final casi siempre es del teclado en pantalla, no una intención.
        fun escrito() = campo.text.toString().trim()
        fun fallo() = problemaDelNombre(escrito()).takeIf { extension?.valor == null || escrito().isNotEmpty() } ?: extension?.valor?.let(::problemaDeLaExtension) ?: "Ya hay un elemento con ese nombre".takeIf { ocupado(escrito()) }
        fun aceptar() {
            if (!dialogo.isShowing || fallo() != null) return
            dialogo.dismiss()
            alAceptar(escrito())
        }
        campo.setOnEditorActionListener { _, _, evento ->
            if (evento == null || evento.action == KeyEvent.ACTION_DOWN) aceptar()
            true
        }
        // El teclado en pantalla puede quedarse con la pulsación de Intro y dejar pasar solo el final. Ese final no
        // cuenta si es de una pulsación anterior al diálogo, como la que lo ha abierto desde un menú.
        val abierto = SystemClock.uptimeMillis()
        campo.setOnKeyListener { _, codigo, evento ->
            val esIntro = codigo == KeyEvent.KEYCODE_ENTER || codigo == KeyEvent.KEYCODE_NUMPAD_ENTER
            if (esIntro && evento.downTime >= abierto) aceptar()
            esIntro
        }
        fun revisar() {
            problema.text = fallo().orEmpty()
            dialogo.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = fallo() == null
        }
        campo.addTextChangedListener(AlEscribir(::revisar))
        extension?.alCambiar = {
            campo.hint = if (extension?.valor == null) null else "Vacío: cada uno conserva su nombre"
            revisar()
        }
        dialogo.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialogo.show()
        // Aquí y no en el constructor del diálogo: así un nombre incorrecto no lo cierra.
        dialogo.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { aceptar() }
        campo.requestFocus()
        campo.setSelection(0, partir(propuesto, esCarpeta).first.length)
    }

    class AlEscribir(private val hacer: () -> Unit) : TextWatcher {
        override fun beforeTextChanged(texto: CharSequence?, inicio: Int, antes: Int, despues: Int) = Unit
        override fun onTextChanged(texto: CharSequence?, inicio: Int, antes: Int, despues: Int) = Unit
        override fun afterTextChanged(texto: Editable?) = hacer()
    }

    /** Al cambiar el nombre a varios, para ponerles a todos la misma extensión. Hasta que se marca, no hace nada. */
    inner class CampoExtension(propuesta: String) {
        var alCambiar: () -> Unit = {}
        private val campo = EditText(actividad).apply {
            setText(propuesta)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            contentDescription = "Extensión"
            hint = "Extensión, por ejemplo jpg"
            visibility = View.GONE
            addTextChangedListener(AlEscribir { alCambiar() })
        }
        private val nota = piezas.texto("Solo cambia el nombre: el archivo no se convierte a otro formato.", tema.tamanoSecundario, tema.textoSecundario).apply {
            maxLines = 3
            visibility = View.GONE
        }
        private val marca = CheckBox(actividad).apply {
            text = "Cambiar también la extensión"
            textSize = tema.tamanoTexto
            setTextColor(tema.texto)
            minHeight = piezas.dp(48)
            setOnCheckedChangeListener { _, puesta ->
                listOf(campo, nota).forEach { it.visibility = if (puesta) View.VISIBLE else View.GONE }
                if (puesta) {
                    campo.requestFocus()
                    campo.selectAll()
                }
                alCambiar()
            }
        }
        val vista: View = piezas.columna().apply {
            addView(marca)
            addView(campo, MATCH_PARENT, WRAP_CONTENT)
            addView(nota)
        }

        /** Sin el punto, o null si se dejan las que tienen. */
        val valor get() = if (marca.isChecked) campo.text.toString().trim().trimStart('.') else null
    }

    fun confirmarBorrado(que: String, nube: String? = null, alAceptar: () -> Unit) {
        AlertDialog.Builder(actividad)
            .setTitle("¿Borrar para siempre?")
            .setMessage(if (nube == null) "$que no se podrá recuperar." else "$que no se podrá recuperar desde PiExplorer. Si $nube tiene papelera, lo encontrarás en su web.")
            .setPositiveButton("Borrar") { _, _ -> alAceptar() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /** Devuelve el diálogo para poder cerrarlo si la ventana desaparece antes de que se responda. */
    fun conflicto(pregunta: Pregunta): AlertDialog {
        val conflicto = pregunta.conflicto
        val todos = CheckBox(actividad).apply {
            text = "Hacer lo mismo con los demás"
            textSize = tema.tamanoTexto
            setTextColor(tema.texto)
            minHeight = piezas.dp(48)
        }
        val contenido = piezas.columna().apply {
            addView(ficha("El que llega", conflicto.origen))
            addView(ficha("El que ya está", conflicto.existente))
            addView(todos)
        }
        fun responder(decision: Decision) = pregunta.responder(Respuesta(decision, todos.isChecked))
        val constructor = AlertDialog.Builder(actividad)
            .setTitle("Ya existe «${conflicto.existente.nombre}»")
            .setView(margen(contenido))
            .setPositiveButton("Conservar ambos") { _, _ -> responder(Decision.CONSERVAR) }
            .setNeutralButton("Omitir") { _, _ -> responder(Decision.OMITIR) }
            .setOnCancelListener { pregunta.responder(Respuesta(Decision.CANCELAR, paraTodos = false)) }
        conflicto.alternativa?.let { alternativa ->
            val titulo = if (alternativa == Decision.COMBINAR) "Combinar" else "Reemplazar"
            constructor.setNegativeButton(titulo) { _, _ -> responder(alternativa) }
        }
        // Tocar fuera sin querer no debe cancelar una copia; el botón Atrás, sí.
        return constructor.show().apply { setCanceledOnTouchOutside(false) }
    }

    private fun ficha(titulo: String, elemento: Elemento): View {
        val fecha = if (elemento.modificado == 0L) null else DateUtils.formatDateTime(
            actividad, elemento.modificado,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_NUMERIC_DATE or DateUtils.FORMAT_SHOW_TIME,
        )
        val tamano = if (elemento.esCarpeta) "Carpeta" else Formatter.formatFileSize(actividad, elemento.tamano)
        return piezas.columna().apply {
            background = piezas.fondo(tema.sobre, radio = 6)
            setPadding(piezas.dp(12), piezas.dp(8), piezas.dp(12), piezas.dp(8))
            addView(piezas.texto(titulo))
            addView(piezas.texto(listOfNotNull(tamano, fecha).joinToString(" · "), tema.tamanoSecundario, tema.textoSecundario))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = piezas.dp(8) }
        }
    }

    /** Al terminar, lo que ha fallado. Con [alReintentar], ofrece volver a probar solo con eso; con [alDescartar], también dejarlo para luego. */
    fun fallos(titulo: String, fallos: List<Fallo>, alReintentar: (() -> Unit)?, alDescartar: (() -> Unit)? = null) {
        val lineas = fallos.take(MAXIMO_FALLOS).joinToString("\n") { it.toString() }
        val resto = if (fallos.size > MAXIMO_FALLOS) "\n…y ${fallos.size - MAXIMO_FALLOS} más" else ""
        AlertDialog.Builder(actividad)
            .setTitle(titulo)
            .setMessage(lineas + resto)
            .setNegativeButton(if (alDescartar == null) "Cerrar" else "Más tarde", null)
            .apply { if (alReintentar != null) setPositiveButton("Reintentar") { _, _ -> alReintentar() } }
            .apply { if (alDescartar != null) setNeutralButton("Descartar") { _, _ -> alDescartar() } }
            .show()
    }

    private fun margen(vista: View) = FrameLayout(actividad).apply {
        setPadding(piezas.dp(24), piezas.dp(8), piezas.dp(24), 0)
        addView(vista, MATCH_PARENT, WRAP_CONTENT)
    }

    companion object {
        const val CREAR = "Crear"
        const val MAS = "Más opciones"
        const val RENOMBRAR = "Cambiar"
        private const val MAXIMO_FALLOS = 20
    }
}
