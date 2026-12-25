package app.explorador

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout

/** Un texto breve encima de la ventana, que se cierra al tocarlo. Los de Android no se pueden tocar. */
object Aviso {
    private const val ETIQUETA = "aviso"

    fun mostrar(actividad: Activity, texto: String, milisegundos: Int = 3000) {
        val ventana = actividad.findViewById<ViewGroup>(android.R.id.content) ?: return
        fun quitar(aviso: View) = (aviso.parent as? ViewGroup)?.removeView(aviso)
        ventana.findViewWithTag<View>(ETIQUETA)?.let(::quitar)
        val piezas = Piezas(actividad, Tema.actual(actividad))
        val margenes = ventana.rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
        val aviso = piezas.texto(texto).apply {
            tag = ETIQUETA
            maxLines = 4
            background = piezas.fondo(piezas.tema.fondoPanel, radio = 8, conBorde = true)
            elevation = piezas.dp(8).toFloat()
            minHeight = piezas.dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(piezas.dp(16), piezas.dp(8), piezas.dp(16), piezas.dp(8))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            isFocusable = false
            setOnClickListener(::quitar)
        }
        val medidas = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        // Por encima del aviso que ofrece deshacer.
        medidas.setMargins(piezas.dp(24), 0, piezas.dp(24), piezas.dp(120) + (margenes?.bottom ?: 0))
        ventana.addView(aviso, medidas)
        val espera = actividad.getSystemService(AccessibilityManager::class.java)
            .getRecommendedTimeoutMillis(milisegundos, AccessibilityManager.FLAG_CONTENT_TEXT)
        aviso.postDelayed({ quitar(aviso) }, espera.toLong())
    }
}
