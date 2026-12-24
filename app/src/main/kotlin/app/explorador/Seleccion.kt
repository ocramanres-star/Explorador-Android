package app.explorador

/**
 * Qué elementos están marcados. Con ratón sigue a Windows. Con el dedo, por decisión de Ocram: un
 * toque marca y va sumando, y mantener pulsado otro elemento marca todo el intervalo.
 */
class Seleccion<T> {
    private val marcados = linkedSetOf<T>()
    private var ancla: T? = null

    val elementos: List<T> get() = marcados.toList()
    val cantidad get() = marcados.size
    operator fun contains(elemento: T) = elemento in marcados

    fun vaciar() {
        marcados.clear()
        ancla = null
    }

    fun solo(elemento: T) {
        marcados.clear()
        marcados += elemento
        ancla = elemento
    }

    fun todo(lista: List<T>) {
        marcados += lista
    }

    fun conservar(lista: List<T>) {
        marcados.retainAll(lista.toSet())
        if (ancla !in marcados) ancla = null
    }

    fun clic(elemento: T, lista: List<T>, ctrl: Boolean, mayus: Boolean) {
        when {
            mayus && ancla != null -> {
                if (!ctrl) marcados.clear()
                intervalo(elemento, lista)
            }
            ctrl -> alternar(elemento)
            else -> solo(elemento)
        }
    }

    fun toque(elemento: T) = alternar(elemento)

    /** Devuelve si hay que empezar a arrastrar; si no, ha marcado el intervalo. */
    fun pulsacionLarga(elemento: T, lista: List<T>): Boolean {
        if (elemento in marcados) return true
        if (marcados.isEmpty()) {
            solo(elemento)
            return true
        }
        if (ancla == null) ancla = marcados.last()
        intervalo(elemento, lista)
        return false
    }

    private fun alternar(elemento: T) {
        if (marcados.remove(elemento)) {
            if (ancla == elemento) ancla = marcados.lastOrNull()
        } else {
            marcados += elemento
            ancla = elemento
        }
    }

    private fun intervalo(hasta: T, lista: List<T>) {
        val a = lista.indexOf(ancla)
        val b = lista.indexOf(hasta)
        if (a < 0 || b < 0) marcados += hasta else marcados += lista.subList(minOf(a, b), maxOf(a, b) + 1)
    }
}
