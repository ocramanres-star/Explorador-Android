package app.explorador

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable

/** Hoja con una etiqueta del color de su familia y la extensión escrita. */
class IconoArchivo(nombre: String, private val tema: Tema) : Drawable() {
    private val familia = Tipos.familia(nombre)
    private val etiqueta = Tipos.extension(nombre).take(4).uppercase()
    private val pintura = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(lienzo: Canvas) {
        val lado = minOf(bounds.width(), bounds.height()).toFloat()
        val x = bounds.exactCenterX() - lado / 2
        val y = bounds.exactCenterY() - lado / 2
        fun px(v: Float) = x + lado * v / 24
        fun py(v: Float) = y + lado * v / 24

        val hoja = Path().apply {
            moveTo(px(5f), py(2f))
            lineTo(px(14f), py(2f))
            lineTo(px(19f), py(7f))
            lineTo(px(19f), py(22f))
            lineTo(px(5f), py(22f))
            close()
        }
        pintura.style = Paint.Style.FILL
        pintura.color = tema.fondoCampo
        lienzo.drawPath(hoja, pintura)
        pintura.style = Paint.Style.STROKE
        pintura.strokeWidth = lado / 24
        pintura.strokeJoin = Paint.Join.ROUND
        pintura.color = tema.textoSecundario
        lienzo.drawPath(hoja, pintura)
        lienzo.drawPath(
            Path().apply {
                moveTo(px(14f), py(2f))
                lineTo(px(14f), py(7f))
                lineTo(px(19f), py(7f))
            },
            pintura,
        )

        if (etiqueta.isEmpty()) return
        pintura.style = Paint.Style.FILL
        pintura.color = familia.color
        lienzo.drawRoundRect(RectF(px(1.5f), py(10.5f), px(22.5f), py(19f)), lado / 16, lado / 16, pintura)
        pintura.color = 0xFFFFFFFF.toInt()
        pintura.typeface = Typeface.DEFAULT_BOLD
        pintura.textAlign = Paint.Align.CENTER
        pintura.textSize = lado * 7f / 24
        val ancho = pintura.measureText(etiqueta)
        val maximo = lado * 19f / 24
        if (ancho > maximo) pintura.textSize *= maximo / ancho
        lienzo.drawText(etiqueta, px(12f), py(14.75f) - (pintura.ascent() + pintura.descent()) / 2, pintura)
    }

    override fun setAlpha(alfa: Int) = Unit
    override fun setColorFilter(filtro: ColorFilter?) = Unit

    @Deprecated("Lo exige Drawable")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
