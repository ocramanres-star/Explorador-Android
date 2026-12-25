package app.explorador

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

fun Context.dp(valor: Int) = (valor * resources.displayMetrics.density).toInt()

/**
 * Alinear por la línea base, que es lo normal en Android, obliga a medir dos veces lo que ocupa el sitio
 * sobrante. Con unas filas dentro de otras, la lista de archivos se medía decenas de veces.
 */
open class Horizontal(contexto: Context) : LinearLayout(contexto) {
    init {
        isBaselineAligned = false
    }
}

/** Controles con los colores y las fuentes del tema. */
class Piezas(private val contexto: Context, val tema: Tema) {
    fun dp(valor: Int) = contexto.dp(valor)

    /** Las mismas, con la letra elegida para [barra]. */
    fun para(barra: Barra) = Piezas(contexto, tema.con(Opciones.ajuste(barra)))

    fun fila() = Horizontal(contexto).apply { gravity = Gravity.CENTER_VERTICAL }

    fun columna() = LinearLayout(contexto).apply { orientation = LinearLayout.VERTICAL }

    fun texto(contenido: String = "", tamano: Float = tema.tamanoTexto, color: Int = tema.texto) =
        TextView(contexto).apply {
            text = contenido
            textSize = tamano
            typeface = tema.tipografia
            setTextColor(color)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

    fun icono(recurso: Int, color: Int = tema.texto) = ImageView(contexto).apply { tenir(recurso, color) }

    fun ImageView.tenir(recurso: Int, color: Int) {
        setImageResource(recurso)
        imageTintList = ColorStateList.valueOf(color)
    }

    /** Se ve atenuado lo que ahora no se puede pulsar. */
    private fun atenuable(color: Int) =
        ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(tema.borde, color))

    fun botonIcono(recurso: Int, descripcion: String, accion: (View) -> Unit) = ImageButton(contexto).apply {
        tenir(recurso, tema.texto)
        imageTintList = atenuable(tema.texto)
        contentDescription = descripcion
        tooltipText = descripcion
        background = pulsable()
        minimumWidth = dp(44)
        minimumHeight = dp(44)
        isFocusable = false
        setOnClickListener(accion)
    }

    fun boton(titulo: String, recurso: Int? = null, accion: (View) -> Unit) = Button(contexto).apply {
        text = titulo
        isAllCaps = false
        textSize = tema.tamanoTexto
        typeface = tema.tipografia
        setTextColor(atenuable(if (recurso == null) tema.acento else tema.texto))
        background = pulsable()
        stateListAnimator = null
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(44)
        minimumHeight = dp(44)
        maxLines = 1
        setPadding(dp(10), 0, dp(10), 0)
        if (recurso != null) {
            val dibujo = contexto.getDrawable(recurso)!!.apply { setBounds(0, 0, dp(20), dp(20)) }
            setCompoundDrawablesRelative(dibujo, null, null, null)
            compoundDrawableTintList = atenuable(tema.texto)
            compoundDrawablePadding = dp(8)
        }
        // Que Intro no pulse un botón tras hacer clic con el ratón en la lista.
        isFocusable = false
        setOnClickListener(accion)
    }

    /** Medidas en dp. El icono queda centrado en el botón. */
    fun medir(boton: ImageButton, icono: Int, ancho: Int, alto: Int) = boton.run {
        minimumWidth = dp(ancho)
        minimumHeight = dp(alto)
        scaleType = ImageView.ScaleType.FIT_CENTER
        val (x, y) = dp((ancho - icono).coerceAtLeast(0)) / 2 to dp((alto - icono).coerceAtLeast(0)) / 2
        setPadding(x, y, x, y)
    }

    fun medir(boton: Button, icono: Int, alto: Int) = boton.run {
        minHeight = dp(alto)
        minimumHeight = dp(alto)
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        val dibujo = compoundDrawablesRelative[0]?.apply { setBounds(0, 0, dp(icono), dp(icono)) }
        setCompoundDrawablesRelative(dibujo, null, null, null)
    }

    fun linea() = View(contexto).apply { setBackgroundColor(tema.borde) }

    fun fondo(color: Int, radio: Int = 4, conBorde: Boolean = false) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radio).toFloat()
        if (conBorde) setStroke(dp(1), tema.borde)
    }

    /** Un botón [marcado] tiene activado lo que hace. */
    fun pulsable(marcado: Boolean = false) = RippleDrawable(
        ColorStateList.valueOf(tema.seleccion), if (marcado) fondo(tema.seleccion) else null, fondo(tema.texto),
    )

    val transparente get() = ColorDrawable(0)
}
