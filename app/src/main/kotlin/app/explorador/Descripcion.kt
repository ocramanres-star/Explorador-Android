package app.explorador

import android.content.Context
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.PopupWindow
import app.explorador.nube.SinConexion
import kotlin.math.hypot

/**
 * La descripción que sale al dejar quieto el ratón o el lápiz encima de algo, como en Windows. La de Android no sirve
 * para los archivos: corta los textos largos y también sale al mantener pulsado.
 */
object Descripcion {
    private const val ESPERA = 600L
    private const val DURACION = 12_000L

    /** Lo que se está describiendo, y lo que hay que hacer para que deje de verse. */
    private var sobre: View? = null
    private var pendiente: Runnable? = null
    private var abierta: PopupWindow? = null
    private var vez = 0
    private var x = 0f
    private var y = 0f

    /** [texto] se pide fuera del hilo principal, porque puede haber que preguntar por la ruta. Si es nulo, no sale nada. */
    fun poner(vista: View, piezas: Piezas, texto: () -> String?) {
        vista.setOnHoverListener { _, evento ->
            when (evento.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> pasar(vista, piezas, evento, texto)
                MotionEvent.ACTION_HOVER_EXIT -> if (sobre === vista) quitar()
            }
            false
        }
        vista.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                if (sobre === vista) quitar()
            }
        })
    }

    private fun pasar(vista: View, piezas: Piezas, evento: MotionEvent, texto: () -> String?) {
        val quieto = hypot(evento.rawX - x, evento.rawY - y) <= ViewConfiguration.get(vista.context).scaledTouchSlop
        if (sobre === vista && (abierta != null || quieto)) return
        quitar()
        // Al arrastrar algo ya se dice qué pasará.
        if (Arrastre.actual != null) return
        sobre = vista
        x = evento.rawX
        y = evento.rawY
        val mia = vez
        pendiente = Runnable {
            MainActivity.lector.execute {
                val leido = runCatching(texto).getOrNull()?.takeIf { it.isNotBlank() } ?: return@execute
                vista.post { if (mia == vez && vista.isShown && vista.hasWindowFocus()) mostrar(vista, piezas, leido) }
            }
        }.also { vista.postDelayed(it, ESPERA) }
    }

    /** Desaparece al salir, al pulsar y cuando cambia lo que hay debajo. */
    fun quitar() {
        vez++
        pendiente?.let { sobre?.removeCallbacks(it) }
        pendiente = null
        sobre = null
        abierta?.let { runCatching(it::dismiss) }
        abierta = null
    }

    /** Lo que se ve de [vista] ha cambiado. */
    fun haCambiado(vista: View) {
        if (sobre === vista) quitar()
    }

    private fun mostrar(vista: View, piezas: Piezas, texto: String) {
        val dp = piezas::dp
        val raiz = vista.rootView
        val letrero = piezas.texto(texto, piezas.tema.tamanoSecundario).apply {
            maxLines = 12
            maxWidth = minOf(dp(420), raiz.width - dp(16))
            background = piezas.fondo(piezas.tema.fondoCampo, radio = 4, conBorde = true)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        }
        val (izquierda, arriba) = IntArray(2).also(raiz::getLocationOnScreen)
        val enX = (x - izquierda).toInt().coerceAtMost(raiz.width - letrero.measuredWidth - dp(4)).coerceAtLeast(dp(4))
        // Debajo del puntero o, si no cabe, encima.
        val debajo = (y - arriba).toInt() + dp(22)
        val enY = if (debajo + letrero.measuredHeight <= raiz.height - dp(4)) debajo else (y - arriba).toInt() - letrero.measuredHeight - dp(10)
        abierta = PopupWindow(letrero, WRAP_CONTENT, WRAP_CONTENT, false).apply {
            isTouchable = false
            elevation = dp(4).toFloat()
            showAtLocation(vista, Gravity.TOP or Gravity.LEFT, enX, enY.coerceAtLeast(0))
        }
        val mia = vez
        vista.postDelayed({ if (mia == vez) quitar() }, DURACION)
    }

    /** El nombre de un botón y, si las tiene, sus teclas. Se mira al pasar por encima: las teclas se pueden cambiar. */
    fun ponerAtajo(boton: View, titulo: String, accion: AccionTecla?) {
        fun completo() = listOfNotNull(titulo, accion?.let { Opciones.atajos.de(it).firstOrNull() }?.let { "(${it.nombre})" }).joinToString(" ")
        boton.tooltipText = completo()
        if (accion != null) boton.setOnHoverListener { _, evento ->
            if (evento.actionMasked == MotionEvent.ACTION_HOVER_ENTER) boton.tooltipText = completo()
            false
        }
    }

    /** Nombre completo, tipo, tamaño y fecha. */
    fun de(contexto: Context, archivo: Elemento, sitio: String? = null) = listOfNotNull(
        archivo.nombre,
        "Tipo: ${Tipos.descripcion(archivo)}",
        lleva(archivo),
        "Tamaño: ${Formatter.formatFileSize(contexto, archivo.tamano)}".takeIf { !archivo.esCarpeta },
        "Modificado: ${fecha(contexto, archivo.modificado)}".takeIf { archivo.modificado > 0 },
        SinConexion.estado(archivo.id)?.titulo,
        sitio?.takeIf { it.isNotEmpty() }?.let { "En: $it" },
    ).joinToString("\n")

    /** A dónde lleva un acceso directo, si ya se ha leído. Las rutas de la nube no dicen nada: solo el nombre. */
    fun lleva(archivo: Elemento) = Acceso.conocido(archivo)?.let { "Destino: ${if (it.id.startsWith("/")) it.id else it.nombre}" }

    private fun fecha(contexto: Context, cuando: Long) = DateUtils.formatDateTime(
        contexto, cuando,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME,
    )

    /** Dónde está una carpeta, desde su unidad. */
    fun ruta(unidades: List<Unidad>, carpeta: Elemento) =
        Unidades.de(unidades, carpeta.id)?.let { Unidades.ruta(it, carpeta).joinToString(" › ") } ?: carpeta.nombre
}
