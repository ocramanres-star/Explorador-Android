package app.explorador

import java.io.File

/** Qué hay dentro de un archivo cuando su nombre no lo dice. */
object TipoReal {
    const val DESCONOCIDO = "application/octet-stream"
    const val TEXTO = "text/plain"
    private const val BYTES = 4096

    /**
     * Con qué tipos se intenta abrir, por orden. Un texto se puede abrir como texto aunque ninguna
     * aplicación conozca su formato, como «.md» o «.json».
     */
    fun paraAbrir(archivo: File): List<String> {
        val porNombre = ProveedorArchivos.tipoMime(archivo.name)
        val principio = runCatching { archivo.inputStream().use { it.readNBytes(BYTES) } }.getOrNull() ?: return listOf(porNombre)
        return paraAbrir(porNombre, principio, completo = principio.size < BYTES)
    }

    fun paraAbrir(porNombre: String, principio: ByteArray, completo: Boolean): List<String> {
        val firma = firma(principio)
        val esTexto = firma == null && Previa.descifrar(principio, completo) != null
        return listOfNotNull(
            porNombre.takeIf { it != DESCONOCIDO },
            firma.takeIf { porNombre == DESCONOCIDO },
            TEXTO.takeIf { esTexto },
        ).distinct().ifEmpty { listOf(DESCONOCIDO) }
    }

    /** Por los primeros bytes, que en estos formatos son siempre los mismos. */
    private fun firma(b: ByteArray): String? {
        fun es(texto: String, desde: Int = 0) =
            b.size >= desde + texto.length && texto.indices.all { (b[desde + it].toInt() and 0xFF) == texto[it].code }
        return when {
            es("%PDF-") -> "application/pdf"
            es("PK\u0003\u0004") -> "application/zip"
            es("\u00FF\u00D8\u00FF") -> "image/jpeg"
            es("\u0089PNG") -> "image/png"
            es("GIF8") -> "image/gif"
            es("RIFF") && es("WEBP", 8) -> "image/webp"
            es("RIFF") && es("WAVE", 8) -> "audio/x-wav"
            es("ftypheic", 4) -> "image/heic"
            es("ftypM4A", 4) -> "audio/mp4"
            es("ftyp", 4) -> "video/mp4"
            es("\u001A\u0045\u00DF\u00A3") -> "video/x-matroska"
            es("ID3") -> "audio/mpeg"
            es("OggS") -> "audio/ogg"
            es("fLaC") -> "audio/flac"
            else -> null
        }
    }
}
