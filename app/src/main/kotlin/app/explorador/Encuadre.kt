package app.explorador

import kotlin.math.abs
import kotlin.math.sign

/**
 * Qué parte se ve de una foto o de un vídeo ampliado. [x] e [y] son lo que se ha movido desde el centro. Las
 * medidas del contenido son las que tiene sin ampliar, cuando cabe entero.
 */
class Encuadre {
    var escala = 1f
        private set
    var x = 0f
        private set
    var y = 0f
        private set
    private var ancho = 0f
    private var alto = 0f
    private var anchoContenido = 0f
    private var altoContenido = 0f

    val ampliado get() = escala > 1.01f

    fun medir(ancho: Int, alto: Int, anchoContenido: Int, altoContenido: Int) {
        this.ancho = ancho.toFloat()
        this.alto = alto.toFloat()
        this.anchoContenido = anchoContenido.toFloat()
        this.altoContenido = altoContenido.toFloat()
        limitar()
    }

    fun entero() {
        escala = 1f
        x = 0f
        y = 0f
    }

    /** Lo que hay en el punto indicado, contado desde el centro, no se mueve de debajo del dedo o del cursor. */
    fun ampliar(factor: Float, dondeX: Float, dondeY: Float) {
        val nueva = (escala * factor).coerceIn(1f, MAYOR)
        x = dondeX - (dondeX - x) * nueva / escala
        y = dondeY - (dondeY - y) * nueva / escala
        escala = nueva
        limitar()
    }

    fun mover(dx: Float, dy: Float) {
        x += dx
        y += dy
        limitar()
    }

    /** No deja huecos: si por un lado cabe entero, por ese lado se queda centrado. */
    private fun limitar() {
        val margenX = ((anchoContenido * escala - ancho) / 2).coerceAtLeast(0f)
        val margenY = ((altoContenido * escala - alto) / 2).coerceAtLeast(0f)
        x = x.coerceIn(-margenX, margenX)
        y = y.coerceIn(-margenY, margenY)
    }

    companion object {
        const val MAYOR = 10f

        /** Las medidas con las que algo de [ancho] × [alto] ocupa todo lo que puede sin deformarse. */
        fun ajustar(ancho: Int, alto: Int, dentroAncho: Int, dentroAlto: Int, ampliar: Boolean): Pair<Int, Int> {
            if (ancho <= 0 || alto <= 0 || dentroAncho <= 0 || dentroAlto <= 0) return dentroAncho to dentroAlto
            val cabe = minOf(dentroAncho.toFloat() / ancho, dentroAlto.toFloat() / alto)
            val escala = if (ampliar) cabe else minOf(1f, cabe)
            return (ancho * escala).toInt().coerceAtLeast(1) to (alto * escala).toInt().coerceAtLeast(1)
        }
    }
}

/** Toques seguidos en la misma parte de la pantalla. El tiempo se cuenta como en [DosToques]. */
class Toques {
    private var donde: Any? = null
    private var hora = 0L
    private var cuantos = 0

    /** Devuelve cuántos van con este. */
    fun otro(donde: Any, bajada: Long, subida: Long, tiempo: Int): Int {
        cuantos = if (donde == this.donde && bajada - hora < tiempo) cuantos + 1 else 1
        this.donde = donde
        hora = subida
        return cuantos
    }

    fun olvidar() {
        donde = null
    }
}

/**
 * A cuántos segundos de vídeo por segundo se avanza al deslizar, o se retrocede si es negativo: más cuanto más
 * lejos esté el dedo de donde se puso. Con vídeos largos se llega a ir más deprisa.
 */
fun velocidadAlDeslizar(distancia: Float, ancho: Int, duracion: Long): Float {
    val lejos = (abs(distancia) / (ancho * 0.6f).coerceAtLeast(1f)).coerceAtMost(1f)
    val mayor = (duracion / 1000f / 20).coerceIn(5f, 300f)
    return sign(distancia) * (1 + (mayor - 1) * lejos * lejos)
}
