package app.explorador

import java.text.Collator
import java.util.Locale

enum class Criterio(val titulo: String) {
    NOMBRE("Nombre"), FECHA("Fecha de modificación"), TIPO("Tipo"), TAMANO("Tamaño")
}

/** Orden como en Windows: las carpetas primero y los números por su valor («Nota 2» antes que «Nota 10»). */
data class Orden(val criterio: Criterio = Criterio.NOMBRE, val descendente: Boolean = false) {
    /** Al pulsar una columna: la elige o, si ya lo estaba, invierte el sentido. */
    fun pulsar(columna: Criterio) = Orden(columna, columna == criterio && !descendente)

    fun aplicar(elementos: List<Elemento>): List<Elemento> {
        val porNombre = compareBy<Pair<ClaveNombre, Elemento>> { it.first }
        val principal: Comparator<Pair<ClaveNombre, Elemento>> = when (criterio) {
            Criterio.NOMBRE -> porNombre
            Criterio.FECHA -> compareBy { it.second.modificado }
            Criterio.TIPO -> compareBy { Tipos.descripcion(it.second) }
            Criterio.TAMANO -> compareBy { it.second.tamano }
        }
        val comparador = compareBy<Pair<ClaveNombre, Elemento>> { !it.second.esCarpeta }
            .then(if (descendente) principal.reversed() else principal)
            .then(porNombre)
        return elementos.map { ClaveNombre(it.nombre) to it }.sortedWith(comparador).map { it.second }
    }
}

/** El nombre partido en tramos de texto y de cifras, para compararlos por separado. */
internal class ClaveNombre(private val nombre: String) : Comparable<ClaveNombre> {
    private val tramos = TRAMO.findAll(nombre).map { it.value }.toList()

    override fun compareTo(other: ClaveNombre): Int {
        for (i in 0 until minOf(tramos.size, other.tramos.size)) {
            val a = tramos[i]
            val b = other.tramos[i]
            val cifrasA = a[0] in '0'..'9'
            val cifrasB = b[0] in '0'..'9'
            val resultado = when {
                cifrasA && cifrasB -> compararCifras(a, b)
                cifrasA != cifrasB -> if (cifrasA) -1 else 1
                else -> ALFABETO.get()!!.compare(a, b)
            }
            if (resultado != 0) return resultado
        }
        return compareValuesBy(this, other, { it.tramos.size }, { it.nombre })
    }

    private fun compararCifras(a: String, b: String): Int {
        val x = a.trimStart('0')
        val y = b.trimStart('0')
        return if (x.length != y.length) x.length - y.length else x.compareTo(y)
    }

    private companion object {
        val TRAMO = Regex("[0-9]+|[^0-9]+")

        // Pone «árbol» junto a «arco» y no distingue mayúsculas. Collator no admite varios hilos.
        val ALFABETO: ThreadLocal<Collator> = ThreadLocal.withInitial {
            Collator.getInstance(Locale.getDefault()).apply { strength = Collator.SECONDARY }
        }
    }
}
