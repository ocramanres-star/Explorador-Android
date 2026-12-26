package app.explorador

import android.app.Dialog
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.window.OnBackInvokedDispatcher

/**
 * Las opciones, en un panel al lado de la ventana. No oscurece lo demás: cada cambio se ve al momento.
 * Atrás sube un nivel y, en el primero, lo cierra; tocar fuera lo cierra siempre.
 */
class PanelOpciones(val ventana: MainActivity, val piezas: Piezas) : Dialog(ventana) {
    private class Abierta(val pagina: Pagina, val desplazable: ScrollView)

    private val pila = ArrayList<Abierta>()
    private val subir = piezas.botonIcono(R.drawable.ic_atras, "Subir un nivel en las opciones") { atras() }
    private val titulo = piezas.texto(tamano = piezas.tema.tamanoTexto * 1.2f).apply { maxLines = 2 }
    private val restablecer = piezas.boton("Restablecer") {
        val pagina = pila.last().pagina
        pagina.restablecer?.invoke()
        pagina.volverARellenar()
    }
    private val cuerpo = android.widget.FrameLayout(ventana)

    /** Los títulos de las páginas abiertas, sin la primera, para volver a ellas si la ventana se vuelve a crear. */
    val ruta get() = pila.drop(1).map { it.pagina.nombre }

    override fun onCreate(guardado: Bundle?) {
        super.onCreate(guardado)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        val dp = piezas::dp
        val cabecera = piezas.fila().apply {
            setPadding(dp(8), dp(4), dp(4), dp(4))
            addView(subir, dp(44), dp(44))
            addView(titulo, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
            addView(restablecer)
            addView(piezas.botonIcono(R.drawable.ic_cerrar, "Cerrar las opciones") { dismiss() }, dp(44), dp(44))
        }
        val todo = piezas.columna().apply {
            setBackgroundColor(piezas.tema.fondoPanel)
            addView(cabecera, MATCH_PARENT, dp(56))
            addView(piezas.linea(), MATCH_PARENT, dp(1))
            addView(cuerpo, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        setContentView(todo)
        setCanceledOnTouchOutside(true)
        window!!.run {
            setBackgroundDrawable(piezas.fondo(piezas.tema.fondoPanel, radio = 0, conBorde = true))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        medir()
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::atras)
    }

    /** Ocupa un lado de la ventana: el contrario al del panel de navegación. */
    fun medir() = window?.run {
        val derecha = Opciones.ajuste(Barra.PANEL).lado != Lado.DERECHA
        setGravity(Gravity.FILL_VERTICAL or if (derecha) Gravity.RIGHT else Gravity.LEFT)
        val sitio = ventana.windowManager.currentWindowMetrics.bounds.width()
        setLayout(minOf(piezas.dp(400), sitio * 92 / 100), MATCH_PARENT)
    }

    /** Muestra las opciones, entrando en los apartados de [ruta]. */
    fun abrir(ruta: List<String>) {
        entrar(PaginaOpciones(this))
        for (nombre in ruta) entrar(pila.last().pagina.hijas[nombre]?.invoke() ?: break)
        show()
    }

    fun entrar(pagina: Pagina) {
        val desplazable = ScrollView(ventana).apply { addView(pagina.columna, MATCH_PARENT, WRAP_CONTENT) }
        pila += Abierta(pagina, desplazable)
        mostrar()
    }

    fun atras() {
        if (pila.size <= 1) return dismiss()
        pila.removeAt(pila.lastIndex)
        mostrar()
    }

    private fun mostrar() {
        val actual = pila.last()
        actual.pagina.volverARellenar()
        titulo.text = actual.pagina.nombre
        subir.visibility = if (pila.size > 1) View.VISIBLE else View.GONE
        restablecer.visibility = if (actual.pagina.restablecer == null) View.GONE else View.VISIBLE
        cuerpo.removeAllViews()
        cuerpo.addView(actual.desplazable, MATCH_PARENT, MATCH_PARENT)
    }

    /** Ha cambiado algo desde otro sitio, como el estado de una cuenta. */
    fun alCambiarFuera() {
        pila.lastOrNull()?.pagina?.takeIf { it.atenta }?.volverARellenar()
    }

    override fun dispatchKeyEvent(evento: KeyEvent): Boolean {
        if (evento.keyCode != KeyEvent.KEYCODE_ESCAPE) return super.dispatchKeyEvent(evento)
        if (evento.action == KeyEvent.ACTION_UP) atras()
        return true
    }
}
