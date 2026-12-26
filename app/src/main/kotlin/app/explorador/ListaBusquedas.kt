package app.explorador

import android.annotation.SuppressLint
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView

/** El historial de búsquedas, debajo de donde se escribe. No se queda con el teclado. */
@SuppressLint("ViewConstructor")
class ListaBusquedas(private val ancla: View, private val piezas: Piezas, private val alElegir: (String) -> Unit) {
    private val columna = piezas.columna()
    private val ventana = PopupWindow(ScrollView(ancla.context).apply { addView(columna) }, MATCH_PARENT, WRAP_CONTENT, false).apply {
        inputMethodMode = PopupWindow.INPUT_METHOD_NEEDED
        setBackgroundDrawable(piezas.fondo(piezas.tema.fondoCampo, radio = 6, conBorde = true))
        elevation = piezas.dp(6).toFloat()
    }
    private var vistas = emptyList<String>()
    private var escrito = ""

    /** Al salir el teclado en pantalla queda menos sitio. */
    private val visible = Rect()
    private val alColocar = ViewTreeObserver.OnGlobalLayoutListener {
        val ahora = Rect().also(ancla::getWindowVisibleDisplayFrame)
        if (ventana.isShowing && ahora != visible) mostrar(escrito)
    }

    /** La señalada con las flechas del teclado, o -1. */
    private var senalada = -1

    fun mostrar(texto: String) {
        escrito = texto
        senalada = -1
        vistas = Busquedas.parecidas(Opciones.busquedas, texto).take(MAXIMO)
        if (vistas.isEmpty() || !ancla.isAttachedToWindow) return quitar()
        columna.removeAllViews()
        vistas.forEachIndexed { i, una -> columna.addView(fila(i, una), MATCH_PARENT, piezas.dp(ALTO)) }
        columna.addView(piezas.linea(), MATCH_PARENT, piezas.dp(1))
        columna.addView(piezas.boton("Borrar el historial de búsquedas") { borrar(emptyList()) }, MATCH_PARENT, piezas.dp(ALTO))
        val ancho = maxOf(ancla.width, minOf(piezas.dp(300), ancla.rootView.width - piezas.dp(16)))
        val pedido = piezas.dp((vistas.size + 1) * ALTO + 1)
        val alto = minOf(pedido, ventana.getMaxAvailableHeight(ancla).coerceAtLeast(piezas.dp(2 * ALTO)))
        ancla.getWindowVisibleDisplayFrame(visible)
        if (ventana.isShowing) {
            ventana.update(ancla, ancho, alto)
        } else {
            ventana.width = ancho
            ventana.height = alto
            ventana.showAsDropDown(ancla, 0, piezas.dp(2))
            ancla.viewTreeObserver.addOnGlobalLayoutListener(alColocar)
        }
    }

    fun quitar() {
        senalada = -1
        if (!ventana.isShowing) return
        ventana.dismiss()
        ancla.viewTreeObserver.removeOnGlobalLayoutListener(alColocar)
    }

    /** Con las flechas del teclado. Devuelve lo que hay que escribir en el campo, o null si no hay lista. */
    fun mover(sentido: Int): String? {
        if (!ventana.isShowing) return null
        // Pasada la última se vuelve a lo que se había escrito.
        senalada = Math.floorMod(senalada + 1 + sentido, vistas.size + 1) - 1
        vistas.indices.forEach { columna.getChildAt(it).background = piezas.pulsable(it == senalada) }
        return vistas.getOrNull(senalada) ?: escrito
    }

    private fun fila(indice: Int, una: String) = piezas.fila().apply {
        background = piezas.pulsable(indice == senalada)
        contentDescription = "Buscar «$una»"
        setPadding(piezas.dp(12), 0, 0, 0)
        setOnClickListener { alElegir(una) }
        addView(piezas.icono(R.drawable.ic_recientes, piezas.tema.textoSecundario), piezas.dp(18), piezas.dp(18))
        addView(piezas.texto(una).apply { gravity = Gravity.CENTER_VERTICAL }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { marginStart = piezas.dp(12) })
        addView(piezas.botonIcono(R.drawable.ic_cerrar, "Quitar «$una» del historial") { borrar(Busquedas.sin(Opciones.busquedas, una)) }, piezas.dp(ALTO), piezas.dp(ALTO))
    }

    private fun borrar(quedan: List<String>) {
        Opciones.busquedas = quedan
        mostrar(escrito)
    }

    private companion object {
        const val MAXIMO = 10
        const val ALTO = 44
    }
}
