package app.explorador

import java.io.IOException

/** Las opciones, escritas en un archivo para guardarlas o llevarlas a otro dispositivo. Una por línea: clave, tipo y valor. */
object Respaldo {
    const val EXTENSION = "piexplorer"
    private const val CABECERA = "PiExplorer: opciones, formato 1"

    /** Lo que solo sirve en su momento: las pestañas abiertas y las últimas carpetas usadas. */
    val DEL_MOMENTO = setOf("sesion", "ultimaAlElegir", "ultimaAlGuardar", "busquedas")

    fun es(elemento: Elemento) = !elemento.esCarpeta && Tipos.extension(elemento.nombre) == EXTENSION

    fun escribir(datos: Map<String, Any?>): String {
        val lineas = datos.toSortedMap().filterKeys { it !in DEL_MOMENTO }.mapNotNull { (clave, valor) ->
            val tipo = when (valor) {
                is String -> "s"
                is Boolean -> "b"
                is Int -> "i"
                else -> return@mapNotNull null
            }
            listOf(clave, tipo, valor.toString()).joinToString("\t", transform = ::escapar)
        }
        return (listOf(CABECERA) + lineas).joinToString("\n", postfix = "\n")
    }

    @Throws(IOException::class)
    fun leer(texto: String): Map<String, Any> {
        val lineas = texto.removePrefix("\uFEFF").lines().filter { it.isNotEmpty() }
        if (lineas.firstOrNull() != CABECERA) throw IOException("no es un archivo de opciones de PiExplorer")
        return lineas.drop(1).associate { linea ->
            val campos = linea.split("\t").map(::desescapar)
            val valor: Any? = if (campos.size != 3) null else when (campos[1]) {
                "s" -> campos[2]
                "b" -> campos[2].toBooleanStrictOrNull()
                "i" -> campos[2].toIntOrNull()
                else -> null
            }
            campos[0] to (valor ?: throw IOException("el archivo de opciones está dañado"))
        }.filterKeys { it !in DEL_MOMENTO }
    }

    fun escapar(texto: String) = texto.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")

    fun desescapar(texto: String) = buildString {
        var i = 0
        while (i < texto.length) {
            if (texto[i] == '\\' && i + 1 < texto.length) {
                i++
                append(when (texto[i]) { 'n' -> '\n'; 'r' -> '\r'; 't' -> '\t'; else -> texto[i] })
            } else append(texto[i])
            i++
        }
    }
}
