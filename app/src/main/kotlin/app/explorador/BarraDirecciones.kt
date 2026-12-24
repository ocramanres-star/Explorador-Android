package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView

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
        setPadding(piezas.dp(4), 0, piezas.dp(40), 0)
        setOnClickListener { editar() }
    }
    private val desplazable = HorizontalScrollView(contexto).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        addView(tramos, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }
    private val campo = EditText(contexto).apply {
        background = null
        setPadding(piezas.dp(12), 0, piezas.dp(12), 0)
        textSize = piezas.tema.tamanoTexto
        typeface = piezas.tema.tipografia
        setTextColor(piezas.tema.texto)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        contentDescription = "Escribir la dirección"
    }
    private var ruta: List<Elemento> = emptyList()

    val editando get() = campo.visibility == View.VISIBLE

    init {
        background = piezas.fondo(piezas.tema.fondoCampo, radio = 6, conBorde = true)
        contentDescription = "Barra de direcciones"
        addView(desplazable, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        addView(campo, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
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
                else -> false
            }
        }
        campo.setOnFocusChangeListener { _, conFoco ->
            if (!conFoco && editando) {
                Pruebas.anotar("dirección: ha perdido el foco")
                cerrar()
            }
        }
    }

    fun mostrar(nueva: List<Elemento>) {
        ruta = nueva
        tramos.removeAllViews()
        nueva.forEachIndexed { i, elemento ->
            if (i > 0) {
                tramos.addView(piezas.icono(R.drawable.ic_flecha, piezas.tema.textoSecundario), piezas.dp(16), piezas.dp(16))
            }
            val tramo = piezas.texto(elemento.nombre).apply {
                background = piezas.pulsable()
                gravity = Gravity.CENTER_VERTICAL
                minHeight = piezas.dp(36)
                setPadding(piezas.dp(8), 0, piezas.dp(8), 0)
                setOnClickListener { alElegir(elemento) }
            }
            admitirArrastre(tramo, elemento)
            tramos.addView(tramo)
        }
        // Lo último de la ruta es lo que más interesa ver.
        desplazable.post { desplazable.fullScroll(View.FOCUS_RIGHT) }
    }

    fun editar() {
        if (ruta.isEmpty()) return
        campo.setText(ruta.joinToString("/") { it.nombre })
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
        cerrar()
        alEscribir(escrito)
    }

    fun cerrar() {
        if (!editando) return
        teclado.hideSoftInputFromWindow(windowToken, 0)
        campo.visibility = View.GONE
        desplazable.visibility = View.VISIBLE
    }

    private val teclado get() = context.getSystemService(InputMethodManager::class.java)
}
