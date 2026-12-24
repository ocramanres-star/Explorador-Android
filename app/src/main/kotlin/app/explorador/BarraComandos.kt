package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.HorizontalScrollView
import android.widget.LinearLayout

/**
 * Algo que se puede hacer desde la barra de comandos. [disponible] se consulta cada vez que cambia la
 * selección; si [visible] es falso, el botón no ocupa sitio.
 */
class Comando(
    val titulo: String,
    val icono: Int,
    val conTexto: Boolean = false,
    /** Empieza un grupo: lleva una línea delante. */
    val separado: Boolean = false,
    val visible: () -> Boolean = { true },
    val disponible: () -> Boolean = { true },
    val accion: (View) -> Unit,
)

/** La barra de comandos. No sabe qué hace cada botón ni dónde está puesta la barra. */
@SuppressLint("ViewConstructor")
class BarraComandos(
    contexto: Context, piezas: Piezas, comandos: List<Comando>, private val alFinal: View,
) : LinearLayout(contexto) {
    private class Puesto(val comando: Comando, val boton: View, val linea: View?)

    private val puestos: List<Puesto>

    init {
        setBackgroundColor(piezas.tema.fondoPanel)
        gravity = android.view.Gravity.CENTER_VERTICAL
        val fila = piezas.fila().apply { setPadding(piezas.dp(4), 0, piezas.dp(4), piezas.dp(2)) }
        puestos = comandos.map { comando ->
            val linea = if (comando.separado) piezas.separadorVertical().also(fila::addView) else null
            val boton = if (comando.conTexto) {
                piezas.boton(comando.titulo, comando.icono, comando.accion).also { fila.addView(it) }
            } else {
                piezas.botonIcono(comando.icono, comando.titulo, comando.accion).also { fila.addView(it, piezas.dp(44), piezas.dp(44)) }
            }
            Puesto(comando, boton, linea)
        }
        val desplazable = HorizontalScrollView(contexto).apply {
            isHorizontalScrollBarEnabled = false
            isHorizontalFadingEdgeEnabled = true
            addView(fila)
        }
        addView(desplazable, LayoutParams(0, WRAP_CONTENT, 1f))
        addView(alFinal, piezas.dp(44), piezas.dp(44))
    }

    fun actualizar() = puestos.forEach {
        val visible = if (it.comando.visible()) View.VISIBLE else View.GONE
        it.boton.visibility = visible
        it.linea?.visibility = visible
        it.boton.isEnabled = it.comando.disponible()
    }
}
