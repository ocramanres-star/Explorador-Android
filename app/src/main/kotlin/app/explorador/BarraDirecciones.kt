package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView

/** La ruta en tramos que se pueden pulsar. Al pulsar en el hueco se puede escribir, como en Windows. */
@SuppressLint("ViewConstructor")
class BarraDirecciones(
    contexto: Context,
    private val piezas: Piezas,
    private val alElegir: (Elemento) -> Unit,
    private val alEscribir: (String) -> Unit,
    /** Permite soltar archivos sobre cada tramo. */
    private val admitirArrastre: (View, Elemento) -> Unit,
) : FrameLayout(contexto) {
    private val tramos = piezas.fila().apply {
        setOnClickListener { editar() }
    }
    private var desplazable = FrameLayout(contexto)

    /** A un lado de la ventana, cada tramo va en su línea, debajo de la carpeta que lo contiene. */
    private var vertical = false
    private var ruta: List<Elemento> = emptyList()
    private val campo = EditText(contexto).apply {
        background = null
        setPadding(piezas.dp(12), 0, piezas.dp(12), 0)
        textSize = piezas.tema.tamanoTexto
        typeface = piezas.tema.tipografia
        setTextColor(piezas.tema.texto)
        setHintTextColor(piezas.tema.textoSecundario)
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
    }

    /** Si no es nulo, lo que se escribe es lo que se busca. */
    private var alBuscar: ((String) -> Unit)? = null

    private val historial by lazy {
        ListaBusquedas(this, piezas) { elegida ->
            campo.setText(elegida)
            aceptar()
        }
    }

    /** Al recorrer el historial con las flechas cambia el texto, pero no la lista. */
    private var recorriendo = false

    val editando get() = campo.visibility == View.VISIBLE

    init {
        background = piezas.fondo(piezas.tema.fondoCampo, radio = 6, conBorde = true)
        contentDescription = "Barra de direcciones"
        addView(campo, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        orientar(false)
        campo.setOnEditorActionListener { _, _, _ ->
            aceptar()
            true
        }
        campo.setOnKeyListener { _, codigo, evento ->
            when (codigo) {
                // Se atiende antes que el campo: si el teclado en pantalla se queda con la pulsación y aquí solo
                // llega el final, el campo pasaría el foco a otro sitio sin abrir la carpeta.
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    aceptar()
                    true
                }
                KeyEvent.KEYCODE_ESCAPE -> {
                    if (evento.action == KeyEvent.ACTION_UP) cerrar()
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP -> alBuscar != null && recorrer(evento)
                else -> false
            }
        }
        campo.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(texto: CharSequence?, desde: Int, antes: Int, ahora: Int) = Unit
            override fun onTextChanged(texto: CharSequence?, desde: Int, antes: Int, ahora: Int) = Unit
            override fun afterTextChanged(texto: Editable?) {
                if (alBuscar != null && editando && !recorriendo) historial.mostrar(texto.toString())
            }
        })
        campo.setOnFocusChangeListener { _, conFoco ->
            if (!conFoco && editando) {
                Pruebas.anotar("dirección: ha perdido el foco")
                cerrar()
            }
        }
    }

    fun orientar(enVertical: Boolean) {
        if (enVertical == vertical && desplazable.childCount > 0) return
        vertical = enVertical
        desplazable.removeAllViews()
        removeView(desplazable)
        tramos.orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        tramos.gravity = if (vertical) Gravity.TOP else Gravity.CENTER_VERTICAL
        // El hueco del final es donde se pulsa para escribir.
        tramos.setPadding(piezas.dp(4), 0, if (vertical) piezas.dp(4) else piezas.dp(40), if (vertical) piezas.dp(40) else 0)
        desplazable = if (vertical) {
            ScrollView(context).apply {
                isFillViewport = true
                addView(tramos, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            }
        } else {
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                isFillViewport = true
                addView(tramos, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
            }
        }
        if (editando) desplazable.visibility = View.INVISIBLE
        addView(desplazable, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        campo.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, if (vertical) piezas.dp(44) else LayoutParams.MATCH_PARENT)
        mostrar(ruta)
    }

    fun mostrar(nueva: List<Elemento>) {
        ruta = nueva
        tramos.removeAllViews()
        nueva.forEachIndexed { i, elemento ->
            if (i > 0 && !vertical) {
                tramos.addView(piezas.icono(R.drawable.ic_flecha, piezas.tema.textoSecundario), piezas.dp(16), piezas.dp(16))
            }
            val tramo = piezas.texto(elemento.nombre).apply {
                background = piezas.pulsable()
                gravity = Gravity.CENTER_VERTICAL
                if (vertical) minHeight = piezas.dp(40)
                setPadding(piezas.dp(8), 0, piezas.dp(8), 0)
                setOnClickListener { alElegir(elemento) }
            }
            admitirArrastre(tramo, elemento)
            if (vertical) {
                val sangria = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
                tramos.addView(tramo, sangria.apply { marginStart = piezas.dp(8 * minOf(i, 6)) })
            } else {
                tramos.addView(tramo, LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
            }
        }
        // Lo último de la ruta es lo que más interesa ver.
        when (val vista = desplazable) {
            is ScrollView -> vista.post { vista.fullScroll(View.FOCUS_DOWN) }
            is HorizontalScrollView -> vista.post { vista.fullScroll(View.FOCUS_RIGHT) }
        }
    }

    fun editar() {
        if (ruta.isEmpty()) return
        alBuscar = null
        escribir(ruta.filter { !it.id.startsWith(Consulta.PREFIJO) }.joinToString("/") { it.nombre }, "Escribir la dirección", InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_GO)
    }

    /** Usa el mismo sitio para escribir qué se busca. */
    fun buscar(antes: String, pista: String, accion: (String) -> Unit) {
        // Con algo ya escrito, volver a pulsar la lupa es buscarlo; sin nada, seguir escribiendo.
        if (editando && alBuscar != null) {
            if (campo.text.isNotBlank()) return aceptar()
            campo.requestFocus()
            teclado.showSoftInput(campo, 0)
            return
        }
        cerrar()
        alBuscar = accion
        escribir(antes, pista, InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, EditorInfo.IME_ACTION_SEARCH)
        // Se ven todas hasta que se escribe algo distinto de lo que ya había.
        post { if (editando && alBuscar != null) historial.mostrar("") }
    }

    private fun recorrer(evento: KeyEvent): Boolean {
        if (evento.action != KeyEvent.ACTION_DOWN) return true
        val texto = historial.mover(if (evento.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1) ?: return false
        recorriendo = true
        campo.setText(texto)
        campo.setSelection(texto.length)
        recorriendo = false
        return true
    }

    private fun escribir(antes: String, pista: String, clase: Int, accion: Int) {
        campo.inputType = InputType.TYPE_CLASS_TEXT or clase
        campo.imeOptions = accion or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        campo.hint = pista
        campo.contentDescription = pista
        campo.typeface = piezas.tema.tipografia
        campo.setText(antes)
        desplazable.visibility = View.INVISIBLE
        campo.visibility = View.VISIBLE
        campo.requestFocus()
        campo.selectAll()
        teclado.showSoftInput(campo, 0)
    }

    /** Intro puede avisar varias veces: solo cuenta la primera. */
    private fun aceptar() {
        if (!editando) return
        val escrito = campo.text.toString()
        Pruebas.anotar("dirección: Intro")
        val accion = alBuscar ?: alEscribir
        cerrar()
        accion(escrito)
    }

    fun cerrar() {
        if (!editando) return
        if (alBuscar != null) historial.quitar()
        teclado.hideSoftInputFromWindow(windowToken, 0)
        campo.visibility = View.GONE
        desplazable.visibility = View.VISIBLE
    }

    private val teclado get() = context.getSystemService(InputMethodManager::class.java)

    override fun onDetachedFromWindow() {
        if (alBuscar != null) historial.quitar()
        super.onDetachedFromWindow()
    }
}
