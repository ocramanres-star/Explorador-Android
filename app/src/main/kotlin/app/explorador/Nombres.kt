package app.explorador

private val NO_VALIDOS = Regex("[\\x00-\\x1f\"*/:<>?\\\\|]")
private const val MAXIMO_BYTES = 255

/** El nombre más parecido que se puede guardar en cualquier unidad de la tablet. */
fun nombreValido(nombre: String): String {
    val limpio = nombre.replace(NO_VALIDOS, "_").trimEnd('.', ' ')
    return limpio.ifEmpty { "_" }
}

/** En Android, y en Linux, está oculto lo que tiene un nombre que empieza por un punto. */
fun estaOculto(nombre: String) = nombre.startsWith(".")

/** El nombre que tendría [nombre] oculto, o sin ocultar. */
fun nombreOculto(nombre: String, ocultar: Boolean) = when {
    !ocultar -> nombre.trimStart('.')
    estaOculto(nombre) -> nombre
    else -> ".$nombre"
}

/** Por qué no sirve un nombre escrito a mano, o null si sirve. */
fun problemaDelNombre(nombre: String): String? = when {
    nombre.isBlank() -> "Escribe un nombre"
    NO_VALIDOS.containsMatchIn(nombre) -> "No puede llevar \\ / : * ? \" < > |"
    nombre.last() == '.' || nombre.last() == ' ' -> "No puede acabar en punto ni en espacio"
    nombre.toByteArray().size > MAXIMO_BYTES -> "Es demasiado largo"
    else -> null
}

/** Lo mismo para una extensión escrita sin el punto. */
fun problemaDeLaExtension(extension: String): String? = when {
    extension.isBlank() -> "Escribe la extensión"
    else -> problemaDelNombre(extension)
}

/** «foto.jpg» si está libre; si no, «foto (2).jpg», «foto (3).jpg»… */
fun nombreLibre(nombre: String, esCarpeta: Boolean, ocupado: (String) -> Boolean): String {
    if (!ocupado(nombre)) return nombre
    val (base, extension) = partir(nombre, esCarpeta)
    return generateSequence(2) { it + 1 }.map { "$base ($it)$extension" }.first { !ocupado(it) }
}

/** Separa «foto» y «.jpg». Las carpetas y los archivos como «.nomedia» no tienen extensión. */
fun partir(nombre: String, esCarpeta: Boolean): Pair<String, String> {
    val punto = if (esCarpeta) -1 else nombre.lastIndexOf('.')
    return if (punto > 0) nombre.substring(0, punto) to nombre.substring(punto) else nombre to ""
}

/**
 * Al renombrar varios a la vez, como Windows: «viaje (1).jpg», «viaje (2).jpg»… Cada archivo conserva su extensión,
 * salvo que se dé otra para todos. Entonces el nombre se puede dejar vacío, y cada uno conserva el suyo.
 */
fun nombresEnSerie(elementos: List<Elemento>, escrito: String, extension: String? = null): List<String> {
    fun nueva(elemento: Elemento) = if (extension == null || elemento.esCarpeta) partir(elemento.nombre, elemento.esCarpeta).second else ".$extension"
    if (extension != null && escrito.isBlank()) {
        // «a.jpg» y «a.png» no pueden acabar llamándose igual.
        val puestos = HashSet<String>()
        return elementos.map { elemento ->
            val nombre = partir(elemento.nombre, elemento.esCarpeta).first + nueva(elemento)
            nombreLibre(nombre, elemento.esCarpeta) { it.lowercase() in puestos }.also { puestos += it.lowercase() }
        }
    }
    val propia = partir(elementos.first().nombre, elementos.first().esCarpeta).second
    val base = if (propia.isNotEmpty()) escrito.removeSuffix(propia) else escrito
    return elementos.mapIndexed { i, elemento -> "$base (${i + 1})${nueva(elemento)}" }
}
