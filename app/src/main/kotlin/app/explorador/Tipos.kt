package app.explorador

/** Familias de archivos, con el color de su etiqueta en el icono. */
enum class Familia(val color: Int) {
    IMAGEN(0xFF0B7A67.toInt()),
    VIDEO(0xFF6B3FB5.toInt()),
    AUDIO(0xFFB4470B.toInt()),
    PDF(0xFFC0282D.toInt()),
    DOCUMENTO(0xFF1F5FBF.toInt()),
    HOJA(0xFF1C7A3E.toInt()),
    PRESENTACION(0xFFC1441A.toInt()),
    COMPRIMIDO(0xFF8A6100.toInt()),
    APLICACION(0xFF2C7A2C.toInt()),
    OTRO(0xFF5B6673.toInt()),
}

object Tipos {
    private val conocidos: Map<String, Pair<Familia, String>> = buildMap {
        fun poner(familia: Familia, extensiones: String, descripcion: (String) -> String) =
            extensiones.split(' ').forEach { put(it, familia to descripcion(it.uppercase())) }
        poner(Familia.IMAGEN, "jpg jpeg png gif webp bmp heic heif avif svg tif tiff dng") { "Imagen $it" }
        poner(Familia.VIDEO, "mp4 mkv avi mov webm 3gp m4v ts") { "Vídeo $it" }
        poner(Familia.AUDIO, "mp3 flac wav ogg opus m4a aac wma mid") { "Audio $it" }
        poner(Familia.PDF, "pdf") { "Documento PDF" }
        poner(Familia.DOCUMENTO, "doc docx odt rtf") { "Documento de texto" }
        poner(Familia.DOCUMENTO, "epub mobi") { "Libro $it" }
        poner(Familia.DOCUMENTO, "txt md log") { "Texto" }
        poner(Familia.HOJA, "xls xlsx ods csv") { "Hoja de cálculo" }
        poner(Familia.PRESENTACION, "ppt pptx odp") { "Presentación" }
        poner(Familia.COMPRIMIDO, "zip rar 7z tar gz xz bz2 tgz") { "Comprimido $it" }
        poner(Familia.APLICACION, "apk apks xapk") { "Aplicación de Android" }
        poner(Familia.OTRO, Acceso.EXTENSION) { "Acceso directo" }
    }

    fun extension(nombre: String): String {
        val punto = nombre.lastIndexOf('.')
        return if (punto > 0) nombre.substring(punto + 1).lowercase() else ""
    }

    fun familia(nombre: String) = conocidos[extension(nombre)]?.first ?: Familia.OTRO

    fun descripcion(elemento: Elemento): String {
        if (elemento.esCarpeta) return "Carpeta"
        val extension = extension(elemento.nombre)
        return conocidos[extension]?.second ?: if (extension.isEmpty()) "Archivo" else "Archivo ${extension.uppercase()}"
    }

    /** El nombre que se muestra: sin la extensión, si se ha elegido ocultarla. La de un acceso directo no se ve nunca. */
    fun nombreVisible(elemento: Elemento, conExtension: Boolean): String {
        val extension = extension(elemento.nombre)
        return if (conExtension && extension != Acceso.EXTENSION || elemento.esCarpeta || extension.isEmpty()) {
            elemento.nombre
        } else {
            elemento.nombre.dropLast(extension.length + 1)
        }
    }
}
