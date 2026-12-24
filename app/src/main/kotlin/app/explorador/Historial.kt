package app.explorador

/** Carpetas visitadas en una ventana, para los botones Atrás y Adelante. */
class Historial<T>(atras: List<T> = emptyList(), adelante: List<T> = emptyList()) {
    private val anteriores = ArrayDeque(atras)
    private val siguientes = ArrayDeque(adelante)
    val atras: List<T> get() = anteriores
    val adelante: List<T> get() = siguientes

    fun salirDe(actual: T) {
        anteriores.addLast(actual)
        siguientes.clear()
    }

    fun retroceder(actual: T): T? = anteriores.removeLastOrNull()?.also { siguientes.addLast(actual) }

    fun avanzar(actual: T): T? = siguientes.removeLastOrNull()?.also { anteriores.addLast(actual) }
}
