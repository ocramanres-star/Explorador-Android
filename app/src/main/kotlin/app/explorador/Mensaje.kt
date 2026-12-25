package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout

/** Aviso breve de lo que se acaba de hacer, con la posibilidad de deshacerlo. Se quita solo. */
@SuppressLint("ViewConstructor")
class Mensaje(contexto: Context, piezas: Piezas) : LinearLayout(contexto) {
    private val texto = piezas.texto().apply { maxLines = 2 }
    private val boton = piezas.boton("Deshacer") {
        ocultar()
        accion()
    }
    private var accion: () -> Unit = {}
    private val quitar = Runnable(::ocultar)

    init {
        gravity = android.view.Gravity.CENTER_VERTICAL
        background = piezas.fondo(piezas.tema.fondoPanel, radio = 8, conBorde = true)
        elevation = piezas.dp(6).toFloat()
        minimumHeight = piezas.dp(48)
        setPadding(piezas.dp(16), 0, piezas.dp(6), 0)
        addView(texto, LayoutParams(0, WRAP_CONTENT, 1f))
        addView(boton)
        visibility = View.GONE
        // Que un toque en el aviso no llegue al archivo que tiene debajo.
        isClickable = true
    }

    fun mostrar(contenido: String, alDeshacer: (() -> Unit)?) {
        mostrar(contenido, alDeshacer, if (alDeshacer == null) 3000 else 7000)
    }

    /** Al abrir la ventana, parte del tiempo se va en abrirla. */
    fun mostrarAlAbrir(contenido: String) = mostrar(contenido, null, 8000)

    private fun mostrar(contenido: String, alDeshacer: (() -> Unit)?, milisegundos: Long) {
        texto.text = contenido
        accion = alDeshacer ?: {}
        boton.visibility = if (alDeshacer == null) View.GONE else View.VISIBLE
        visibility = View.VISIBLE
        removeCallbacks(quitar)
        postDelayed(quitar, milisegundos)
    }

    fun ocultar() {
        removeCallbacks(quitar)
        visibility = View.GONE
    }
}
