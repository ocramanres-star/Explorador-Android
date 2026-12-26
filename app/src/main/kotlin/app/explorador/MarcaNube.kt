package app.explorador

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import app.explorador.nube.EstadoNube

/** La señal que lleva en la esquina el icono de lo que está en la nube, como en Windows. */
class MarcaNube(private val contexto: Context, private val estado: EstadoNube) : Drawable() {
    private val pintura = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(lienzo: Canvas) {
        val lado = maxOf(minOf(bounds.width(), bounds.height()) * 0.36f, contexto.dp(14).toFloat())
        val x = bounds.left.toFloat()
        val y = bounds.bottom - lado
        val centroX = x + lado / 2
        val centroY = y + lado / 2
        pintura.style = Paint.Style.FILL
        pintura.color = BLANCO
        lienzo.drawCircle(centroX, centroY, lado / 2, pintura)
        val color = when (estado) {
            EstadoNube.AQUI -> VERDE
            EstadoNube.POR_SUBIR -> NARANJA
            else -> AZUL
        }
        pintura.color = color
        if (estado == EstadoNube.NUBE) {
            pintura.style = Paint.Style.STROKE
            pintura.strokeWidth = lado / 16
            lienzo.drawCircle(centroX, centroY, lado * 15 / 32, pintura)
            val margen = lado * 0.18f
            contexto.getDrawable(R.drawable.ic_nube)!!.mutate().apply {
                setTint(color)
                setBounds((x + margen).toInt(), (y + margen).toInt(), (x + lado - margen).toInt(), (y + lado - margen).toInt())
            }.draw(lienzo)
            return
        }
        lienzo.drawCircle(centroX, centroY, lado * 15 / 32, pintura)
        pintura.style = Paint.Style.STROKE
        pintura.strokeWidth = lado / 9
        pintura.strokeCap = Paint.Cap.ROUND
        pintura.strokeJoin = Paint.Join.ROUND
        pintura.color = BLANCO
        fun linea(vararg puntos: Float) = Path().apply {
            moveTo(x + lado * puntos[0], y + lado * puntos[1])
            for (i in 2 until puntos.size step 2) lineTo(x + lado * puntos[i], y + lado * puntos[i + 1])
        }.let { lienzo.drawPath(it, pintura) }
        when (estado) {
            EstadoNube.AQUI -> linea(0.29f, 0.52f, 0.44f, 0.67f, 0.72f, 0.36f)
            EstadoNube.POR_SUBIR -> {
                linea(0.5f, 0.74f, 0.5f, 0.28f)
                linea(0.31f, 0.46f, 0.5f, 0.27f, 0.69f, 0.46f)
            }
            else -> {
                linea(0.5f, 0.26f, 0.5f, 0.72f)
                linea(0.31f, 0.54f, 0.5f, 0.73f, 0.69f, 0.54f)
            }
        }
    }

    override fun setAlpha(alfa: Int) = Unit
    override fun setColorFilter(filtro: ColorFilter?) = Unit

    @Deprecated("Lo exige Drawable")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        const val BLANCO = 0xFFFFFFFF.toInt()
        const val AZUL = 0xFF1A73C8.toInt()
        const val VERDE = 0xFF1E8E3E.toInt()
        const val NARANJA = 0xFFC26401.toInt()
    }
}
