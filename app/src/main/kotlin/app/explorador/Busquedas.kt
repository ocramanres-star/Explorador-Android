package app.explorador

/** Lo que se ha buscado, de lo último a lo primero. */
object Busquedas {
    private const val MAXIMO = 50

    /** Buscar otra vez lo mismo lo sube al principio. */
    fun con(lista: List<String>, texto: String): List<String> {
        val limpio = texto.trim().replace(Regex("\\s+"), " ")
        if (limpio.isEmpty()) return lista
        return (listOf(limpio) + sin(lista, limpio)).take(MAXIMO)
    }

    fun sin(lista: List<String>, texto: String) = lista.filter { !it.equals(texto, ignoreCase = true) }

    /** Las que llevan todas las palabras escritas. Sin nada escrito, todas. */
    fun parecidas(lista: List<String>, escrito: String): List<String> {
        val palabras = Consulta.simple(escrito).split(' ').filter { it.isNotEmpty() }
        return lista.filter { una -> Consulta.simple(una).let { simple -> palabras.all { it in simple } } }
    }
}
