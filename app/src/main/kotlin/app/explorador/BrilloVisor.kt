package app.explorador

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.roundToInt

/** Aclara u oscurece lo que se ve en el visor. El archivo no cambia, y al cerrar el visor todo vuelve a como estaba. */
@SuppressLint("ViewConstructor")
class BrilloVisor(private val ventana: Activity, private val piezas: Piezas, private val imagen: View, private val alUsar: () -> Unit) : LinearLayout(ventana) {
    private var deImagen = 0

    /** Nulo mientras sea el del dispositivo. */
    private var dePantalla: Int? = null
    private val textoImagen = piezas.texto(tamano = piezas.tema.tamanoSecundario)
    private val textoPantalla = piezas.texto(tamano = piezas.tema.tamanoSecundario)
    private val barraImagen = barra("Brillo de la imagen", 200) { deImagen = it - 100 }
    private val barraPantalla = barra("Brillo de la pantalla", 100) { dePantalla = it }

    init {
        orientation = VERTICAL
        background = piezas.fondo(0xE0202020.toInt(), radio = 8)
        piezas.dp(16).let { setPadding(it, piezas.dp(12), it, piezas.dp(4)) }
        isClickable = true
        listOf(textoImagen to barraImagen, textoPantalla to barraPantalla).forEach { (texto: TextView, barra: SeekBar) ->
            addView(texto)
            addView(barra, LayoutParams.MATCH_PARENT, piezas.dp(44))
        }
        addView(piezas.boton("Restablecer") {
            deImagen = 0
            dePantalla = null
            aplicar()
        })
        visibility = View.GONE
        aplicar()
    }

    val abierto get() = visibility == View.VISIBLE

    fun alternar() {
        visibility = if (abierto) View.GONE else View.VISIBLE
        alUsar()
    }

    fun cambiar(cuanto: Int) {
        deImagen = (deImagen + cuanto).coerceIn(-100, 100)
        aplicar()
    }

    private fun barra(nombre: String, maximo: Int, alMover: (Int) -> Unit) = SeekBar(ventana).apply {
        contentDescription = nombre
        max = maximo
        isFocusable = false
        progressTintList = ColorStateList.valueOf(piezas.tema.acento)
        thumbTintList = ColorStateList.valueOf(piezas.tema.acento)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(barra: SeekBar, valor: Int, porUsuario: Boolean) {
                if (!porUsuario) return
                alMover(valor)
                aplicar()
            }

            override fun onStartTrackingTouch(barra: SeekBar) = alUsar()
            override fun onStopTrackingTouch(barra: SeekBar) = alUsar()
        })
    }

    private fun aplicar() {
        imagen.setRenderEffect(if (deImagen == 0) null else RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(ColorMatrix(matriz(deImagen)))))
        ventana.window.attributes = ventana.window.attributes.apply {
            screenBrightness = dePantalla?.let { (it / 100f).coerceAtLeast(0.01f) } ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        barraImagen.progress = deImagen + 100
        barraPantalla.progress = dePantalla ?: 50
        textoImagen.text = "Imagen: ${if (deImagen > 0) "+" else ""}$deImagen %"
        textoPantalla.text = "Pantalla: ${dePantalla?.let { "$it %" } ?: "la del dispositivo"}"
    }

    companion object {
        /** De -100, casi negro, a 100. Al aclarar se multiplica, que saca lo que hay en las sombras, y se suma un poco. */
        fun matriz(brillo: Int): FloatArray {
            val b = brillo.coerceIn(-100, 100) / 100f
            val (por, mas) = if (b < 0) 1 + b * 0.9f to 0f else 1 + b * 1.2f to (b * 40).roundToInt().toFloat()
            return floatArrayOf(por, 0f, 0f, 0f, mas, 0f, por, 0f, 0f, mas, 0f, 0f, por, 0f, mas, 0f, 0f, 0f, 1f, 0f)
        }
    }
}
