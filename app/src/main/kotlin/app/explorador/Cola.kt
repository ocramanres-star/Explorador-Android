package app.explorador

import kotlin.random.Random

enum class Repetir(val titulo: String) {
    NO("No repetir"), TODO("Repetir la cola"), UNA("Repetir esta canción");

    val siguiente get() = entries[(ordinal + 1) % entries.size]
}

/** Una canción en la cola. La misma puede estar varias veces, y cada una tiene su [numero]. */
class Cancion(val numero: Long, val elemento: Elemento, val unidad: Unidad)

/**
 * Lo que suena y lo que viene después, en el orden en que va a sonar. Cada cambio devuelve otra cola. Sin
 * dependencias de Android.
 */
class Cola private constructor(
    val canciones: List<Cancion>,
    /** Cuál suena; -1 si no hay ninguna. */
    val indice: Int,
    /** El orden de antes de mezclar, para volver a él. Nulo si no está mezclada. */
    private val sinMezclar: List<Cancion>?,
) {
    val actual get() = canciones.getOrNull(indice)
    val vacia get() = canciones.isEmpty()
    val mezclada get() = sinMezclar != null

    fun con(cancion: Cancion) = canciones.any { it.numero == cancion.numero }

    /** La que toca al acabar la que suena, o null si no queda ninguna. */
    fun siguiente(repetir: Repetir): Cola? = when {
        vacia -> null
        indice < canciones.lastIndex -> en(indice + 1)
        repetir == Repetir.NO -> null
        else -> en(0)
    }

    fun anterior(repetir: Repetir): Cola? = when {
        vacia -> null
        indice > 0 -> en(indice - 1)
        repetir == Repetir.NO -> null
        else -> en(canciones.lastIndex)
    }

    fun ir(numero: Long) = canciones.indexOfFirst { it.numero == numero }.let { if (it < 0) this else en(it) }

    fun anadir(nuevas: List<Cancion>, aContinuacion: Boolean): Cola {
        val sitio = if (aContinuacion) indice + 1 else canciones.size
        val juntas = canciones.take(sitio) + nuevas + canciones.drop(sitio)
        // En el orden de antes van también detrás de la que suena, o al final.
        val antes = sinMezclar?.let { orden ->
            val alli = if (aContinuacion) orden.indexOf(actual) + 1 else orden.size
            orden.take(alli) + nuevas + orden.drop(alli)
        }
        return Cola(juntas, if (vacia && nuevas.isNotEmpty()) 0 else indice, antes)
    }

    /** Si se quita la que suena, pasa a ser la que la seguía o, si era la última, la anterior. */
    fun quitar(numero: Long): Cola {
        val i = canciones.indexOfFirst { it.numero == numero }
        if (i < 0) return this
        val quedan = canciones - canciones[i]
        return Cola(quedan, (if (i < indice) indice - 1 else indice).coerceAtMost(quedan.lastIndex), sinMezclar?.minus(canciones[i]))
    }

    /** La deja en el puesto [sitio]. Con la cola mezclada, solo cambia el orden mezclado. */
    fun mover(numero: Long, sitio: Int): Cola {
        val cual = canciones.firstOrNull { it.numero == numero } ?: return this
        val nuevas = canciones.toMutableList().apply {
            remove(cual)
            add(sitio.coerceIn(0, size), cual)
        }
        return Cola(nuevas, nuevas.indexOf(actual), sinMezclar)
    }

    /** La que suena no cambia: pasa a ser la primera, y las demás van detrás al azar. */
    fun mezclar(azar: Random = Random): Cola {
        val primera = actual ?: return this
        return Cola(listOf(primera) + (canciones - primera).shuffled(azar), 0, sinMezclar ?: canciones)
    }

    fun ordenar(): Cola = sinMezclar?.let { Cola(it, it.indexOf(actual), null) } ?: this

    private fun en(nuevo: Int) = Cola(canciones, nuevo, sinMezclar)

    companion object {
        val VACIA = Cola(emptyList(), -1, null)

        fun de(canciones: List<Cancion>, indice: Int) = if (canciones.isEmpty()) VACIA else Cola(canciones, indice.coerceIn(canciones.indices), null)
    }
}
