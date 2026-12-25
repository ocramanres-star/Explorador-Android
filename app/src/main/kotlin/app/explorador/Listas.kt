package app.explorador

/** La misma lista con [valor] en el puesto [indice], contado sin él. */
fun <T> List<T>.conEn(valor: T, indice: Int): List<T> {
    val resto = filter { it != valor }
    val hueco = indice.coerceIn(0, resto.size)
    return resto.take(hueco) + valor + resto.drop(hueco)
}
