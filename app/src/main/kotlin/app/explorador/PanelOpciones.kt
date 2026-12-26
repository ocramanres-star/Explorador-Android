package app.explorador

import android.annotation.SuppressLint
import android.app.Dialog
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.window.OnBackInvokedDispatcher
import kotlin.math.hypot

/**
 * Las opciones, en un panel al lado de la ventana. No oscurece lo demás: cada cambio se ve al momento.
 * Atrás sube un nivel y, en el primero, lo cierra. Tocar fuera también lo cierra, salvo que esté fijado: entonces se
 * puede usar el explorador con el panel abierto. Se mueve por la cabecera y recuerda dónde se deja.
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
    private val fijar = piezas.botonIcono(R.drawable.ic_fijar, "Fijar las opciones") { alternarFijo() }
    private val reducir = piezas.botonIcono(R.drawable.ic_reducir, REDUCIR) { alternarReducido() }
    private lateinit var resto: View
    private var reducido = false

    /** Los títulos de las páginas abiertas, sin la primera, para volver a ellas si la ventana se vuelve a crear. */
    val ruta get() = pila.drop(1).map { it.pagina.nombre }

    /** Por dónde va la página que se ve. */
    val desplazado get() = pila.lastOrNull()?.desplazable?.scrollY ?: 0

    override fun onCreate(guardado: Bundle?) {
        super.onCreate(guardado)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        val dp = piezas::dp
        val cabecera = piezas.fila().apply {
            setPadding(dp(8), dp(4), dp(4), dp(4))
            addView(subir, dp(44), dp(44))
            addView(titulo, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
            addView(fijar, dp(44), dp(44))
            addView(reducir, dp(44), dp(44))
            addView(piezas.botonIcono(R.drawable.ic_cerrar, "Cerrar las opciones") { dismiss() }, dp(44), dp(44))
        }
        cabecera.setOnTouchListener(Mudanza())
        resto = piezas.columna().apply {
            addView(piezas.linea(), MATCH_PARENT, dp(1))
            addView(cuerpo, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(restablecer, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.END })
        }
        val todo = piezas.columna().apply {
            setBackgroundColor(piezas.tema.fondoPanel)
            addView(cabecera, MATCH_PARENT, dp(ALTO_CABECERA))
            addView(resto, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        setContentView(todo)
        window!!.run {
            setBackgroundDrawable(piezas.fondo(piezas.tema.fondoPanel, radio = 0, conBorde = true))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        aplicarFijo()
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::atras)
    }

    // ---- Sitio ----

    private val fijo get() = Opciones.opcionesFijas

    /** Sin moverlo ocupa un lado de la ventana: el contrario al del panel de navegación. Fijado o movido, deja sitio para ver lo demás. */
    fun medir() {
        val marco = window ?: return
        val limites = ventana.windowManager.currentWindowMetrics.bounds
        val ancho = minOf(piezas.dp(400), limites.width() * 92 / 100)
        val derecha = Opciones.ajuste(Barra.PANEL).lado != Lado.DERECHA
        val sitio = Opciones.sitioOpciones
        if (sitio == null && !reducido && !(fijo && limites.width() < piezas.dp(ANCHO_HOLGADO))) {
            marco.setGravity(Gravity.FILL_VERTICAL or if (derecha) Gravity.RIGHT else Gravity.LEFT)
            marco.attributes = marco.attributes.apply { x = 0; y = 0 }
            marco.setLayout(ancho, MATCH_PARENT)
            return
        }
        val alto = if (reducido) piezas.dp(ALTO_CABECERA) else (limites.height() * 6 / 10).coerceAtLeast(minOf(piezas.dp(320), limites.height()))
        // En una ventana estrecha, si no se ha movido, va abajo.
        val (parteX, parteY) = sitio ?: ((if (derecha) 1f else 0f) to if (limites.width() < piezas.dp(ANCHO_HOLGADO)) 1f else 0f)
        marco.setGravity(Gravity.TOP or Gravity.LEFT)
        marco.attributes = marco.attributes.apply {
            x = ((limites.width() - ancho) * parteX).toInt()
            y = ((altoUtil() - alto).coerceAtLeast(0) * parteY).toInt()
        }
        marco.setLayout(ancho, alto)
    }

    /** Lo que mide la ventana sin las barras de Android. */
    private fun altoUtil(): Int {
        val medidas = ventana.windowManager.currentWindowMetrics
        val barras = medidas.windowInsets.getInsets(WindowInsets.Type.systemBars())
        return medidas.bounds.height() - barras.top - barras.bottom
    }

    /** Llevar el panel por su cabecera. Dos toques en ella lo devuelven a su lado. */
    private inner class Mudanza : View.OnTouchListener {
        private var desde = 0f to 0f
        private var origen = 0 to 0
        private var moviendo = false
        private val toques = DosToques()

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(vista: View, evento: MotionEvent): Boolean {
            val marco = window ?: return false
            when (evento.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    desde = evento.rawX to evento.rawY
                    moviendo = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val (dx, dy) = evento.rawX - desde.first to evento.rawY - desde.second
                    if (!moviendo && hypot(dx, dy) > ViewConfiguration.get(ventana).scaledTouchSlop) {
                        moviendo = true
                        origen = dondeEsta()
                    }
                    if (moviendo) mover(marco, origen.first + dx.toInt(), origen.second + dy.toInt())
                }
                MotionEvent.ACTION_UP ->
                    if (!moviendo && toques.esElSegundo(vista, evento.downTime, evento.eventTime, Opciones.gestos(Puntero.de(evento)).tiempoDoble)) {
                        Opciones.sitioOpciones = null
                        medir()
                    }
            }
            return true
        }

        private fun dondeEsta(): Pair<Int, Int> {
            val (x, y) = IntArray(2).also(window!!.decorView::getLocationOnScreen)
            val limites = ventana.windowManager.currentWindowMetrics
            return x - limites.bounds.left to y - limites.bounds.top - limites.windowInsets.getInsets(WindowInsets.Type.systemBars()).top
        }

        /** Se guarda en proporción: vale para la tablet girada y para ventanas de otro tamaño. */
        private fun mover(marco: Window, x: Int, y: Int) {
            val limites = ventana.windowManager.currentWindowMetrics.bounds
            if (Opciones.sitioOpciones == null) {
                // Deja de ocupar todo el alto; a partir de ahí se sabe cuánto se puede mover.
                Opciones.sitioOpciones = 0f to 0f
                medir()
            }
            val huecoX = (limites.width() - marco.attributes.width).coerceAtLeast(1)
            val huecoY = (altoUtil() - marco.attributes.height).coerceAtLeast(1)
            Opciones.sitioOpciones = (x.toFloat() / huecoX).coerceIn(0f, 1f) to (y.toFloat() / huecoY).coerceIn(0f, 1f)
            medir()
        }
    }

    // ---- Fijar y reducir ----

    private fun alternarFijo() {
        Opciones.opcionesFijas = !fijo
        if (!fijo && reducido) alternarReducido()
        aplicarFijo()
    }

    private fun aplicarFijo() {
        setCanceledOnTouchOutside(!fijo)
        val nombre = if (fijo) "Dejar de fijar las opciones" else "Fijar las opciones"
        fijar.contentDescription = nombre
        fijar.tooltipText = nombre
        fijar.background = piezas.pulsable(fijo)
        reducir.visibility = if (fijo) View.VISIBLE else View.GONE
        window?.run {
            // Lo que se pulsa fuera le llega al explorador, y aquí un aviso de que se ha pulsado.
            val suyas = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            if (fijo) addFlags(suyas) else clearFlags(suyas or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        }
        medir()
    }

    /** Solo la cabecera, para ver lo que hay detrás sin cerrar nada. */
    private fun alternarReducido() {
        reducido = !reducido
        resto.visibility = if (reducido) View.GONE else View.VISIBLE
        val nombre = if (reducido) "Desplegar las opciones" else REDUCIR
        reducir.setImageResource(if (reducido) R.drawable.ic_desplegar else R.drawable.ic_reducir)
        reducir.contentDescription = nombre
        reducir.tooltipText = nombre
        medir()
    }

    /** Fijado, el teclado y el gesto de Atrás son de lo último que se haya pulsado: el panel o el explorador. */
    override fun dispatchTouchEvent(evento: MotionEvent): Boolean {
        if (fijo) when (evento.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            MotionEvent.ACTION_DOWN -> window?.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        }
        return super.dispatchTouchEvent(evento)
    }

    // ---- Páginas ----

    /** Muestra las opciones, entrando en los apartados de [ruta]. */
    fun abrir(ruta: List<String>, desplazado: Int = 0) {
        entrar(PaginaOpciones(this))
        for (nombre in ruta) entrar(pila.last().pagina.hijas[nombre]?.invoke() ?: break)
        show()
        if (desplazado > 0) pila.last().desplazable.run { post { scrollTo(0, desplazado) } }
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
        if (reducido) alternarReducido()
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

    private companion object {
        const val REDUCIR = "Reducir las opciones"
        const val ALTO_CABECERA = 56

        /** Ancho de la ventana, en dp, desde el que el panel cabe a un lado sin tapar casi todo. */
        const val ANCHO_HOLGADO = 700
    }
}
