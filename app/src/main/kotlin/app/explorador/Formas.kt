package app.explorador

/** Cómo se ven los archivos de una carpeta: la vista y el orden. */
data class Forma(val vista: Vista = Vista.DETALLES, val orden: Orden = Orden())

/** Las de las carpetas en las que se ha elegido otra cosa. Las demás usan la general. */
object Formas {
    /** Las últimas carpetas cambiadas. Con muchas más, leerlas al abrir la aplicación se notaría. */
    const val MAXIMO = 1000

    /** Todas las búsquedas se ven igual: cada una tiene un identificador distinto. */
    fun clave(id: String) = if (id.startsWith(Consulta.PREFIJO)) Consulta.PREFIJO else id

    /** Mientras no se cambie, el historial empieza por lo último abierto. */
    fun normal(id: String, general: Forma) =
        if (id == UnidadRecientes.raiz.id) general.copy(orden = Orden(Criterio.FECHA, descendente = true)) else general

    /** La cambiada pasa a ser la última; si no caben, se olvida la que hace más que no se cambia. */
    fun con(todas: Map<String, Forma>, id: String, forma: Forma): Map<String, Forma> =
        (todas - clave(id) + (clave(id) to forma)).entries.toList().takeLast(MAXIMO).associate { it.toPair() }

    fun escribir(todas: Map<String, Forma>) = todas.entries.joinToString("\n") { (id, suya) ->
        listOf(Respaldo.escapar(id), suya.vista.name, suya.orden.criterio.name, suya.orden.descendente).joinToString("\t")
    }

    /** Lo que no se entienda se deja fuera. */
    fun leer(texto: String?): Map<String, Forma> = texto.orEmpty().lines().mapNotNull { linea ->
        val campos = linea.split('\t')
        if (campos.size != 4) return@mapNotNull null
        val vista = Vista.entries.firstOrNull { it.name == campos[1] } ?: return@mapNotNull null
        val criterio = Criterio.entries.firstOrNull { it.name == campos[2] } ?: return@mapNotNull null
        Respaldo.desescapar(campos[0]) to Forma(vista, Orden(criterio, campos[3] == "true"))
    }.toMap()

    /** Si una carpeta cambia de sitio o de nombre desde la app, se sigue viendo igual, y las de dentro también. */
    fun seguir(todas: Map<String, Forma>, cambio: Cambio.Movido) = todas.mapKeys { (id, _) -> cambio.seguir(id) ?: id }
}
