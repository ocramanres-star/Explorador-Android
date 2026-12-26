package app.explorador

/** Cómo se ve una carpeta. [color] nulo es el de siempre; [simbolo] es el nombre de un dibujo o un texto corto, como un emoji. */
data class Aspecto(val color: Int? = null, val simbolo: String? = null) {
    val esNormal get() = color == null && simbolo == null

    fun escribir() = "${color?.let { "%06x".format(it and 0xFFFFFF) }.orEmpty()};${simbolo.orEmpty()}"

    companion object {
        fun leer(texto: String): Aspecto {
            val color = texto.substringBefore(';').takeIf { it.length == 6 }?.toIntOrNull(16)?.let { it or (0xFF shl 24) }
            return Aspecto(color, texto.substringAfter(';', "").ifEmpty { null })
        }

        val COLORES = listOf(
            "Rojo" to 0xFFE5534B, "Naranja" to 0xFFF0883E, "Verde" to 0xFF57AB5A, "Turquesa" to 0xFF39B5B2, "Azul" to 0xFF539BF5,
            "Añil" to 0xFF6C71E0, "Morado" to 0xFFB083F0, "Rosa" to 0xFFE275AD, "Marrón" to 0xFFA6795B, "Gris" to 0xFF909DAB,
        ).map { (nombre, color) -> nombre to color.toInt() }

        val SIMBOLOS = listOf(
            "Casa" to "ic_casa", "Descargas" to "ic_descargas", "Documentos" to "ic_documentos", "Imágenes" to "ic_imagenes",
            "Cámara" to "ic_camara", "Vídeos" to "ic_videos", "Música" to "ic_musica", "Nube" to "ic_nube", "Archivo" to "ic_zip",
            "Ajustes" to "ic_opciones", "Historial" to "ic_recientes", "Chincheta" to "ic_fijar",
        )

        fun dibujo(simbolo: String?) = when (simbolo) {
            "ic_casa" -> R.drawable.ic_casa
            "ic_descargas" -> R.drawable.ic_descargas
            "ic_documentos" -> R.drawable.ic_documentos
            "ic_imagenes" -> R.drawable.ic_imagenes
            "ic_camara" -> R.drawable.ic_camara
            "ic_videos" -> R.drawable.ic_videos
            "ic_musica" -> R.drawable.ic_musica
            "ic_nube" -> R.drawable.ic_nube
            "ic_zip" -> R.drawable.ic_zip
            "ic_opciones" -> R.drawable.ic_opciones
            "ic_recientes" -> R.drawable.ic_recientes
            "ic_fijar" -> R.drawable.ic_fijar
            else -> null
        }

        /** Los de todas las carpetas cambiadas, por su identificador. */
        fun escribir(todos: Map<String, Aspecto>) = todos.entries.joinToString("\n") { (id, suyo) ->
            "${Respaldo.escapar(id)}\t${Respaldo.escapar(suyo.escribir())}"
        }

        fun leerTodos(texto: String?): Map<String, Aspecto> = texto.orEmpty().lines().filter { '\t' in it }.associate { linea ->
            Respaldo.desescapar(linea.substringBefore('\t')) to leer(Respaldo.desescapar(linea.substringAfter('\t')))
        }

        /** Si una carpeta cambia de sitio o de nombre desde la app, conserva su aspecto, y las de dentro también. */
        fun seguir(todos: Map<String, Aspecto>, cambio: Cambio.Movido) = todos.mapKeys { (id, _) -> cambio.seguir(id) ?: id }
    }
}
