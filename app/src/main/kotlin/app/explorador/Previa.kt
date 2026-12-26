package app.explorador

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import java.io.File
import kotlin.math.roundToInt

/** Lo que se enseña de un archivo sin abrirlo. */
class Previa(val imagen: Bitmap? = null, val texto: String? = null, val detalle: String? = null, val aviso: String? = null) {
    companion object {
        private const val BYTES_TEXTO = 64 * 1024
        private val DE_TEXTO = setOf("txt", "md", "log", "csv")

        /** [lado] es el mayor tamaño útil de la imagen, en píxeles. Puede tardar. */
        fun de(elemento: Elemento, lado: Int): Previa {
            if (elemento.id.startsWith(UnidadZip.PREFIJO)) return Previa(aviso = "Los archivos de un ZIP se ven al abrirlos.")
            if (!elemento.id.startsWith("/")) return Previa(aviso = "Los archivos de la nube se ven al abrirlos.")
            if (Acceso.es(elemento)) return Previa(aviso = Acceso.mirar(elemento)?.let { "Lleva a «${it.nombre}»." } ?: "No se puede leer este acceso directo.")
            val archivo = File(elemento.id)
            val familia = Tipos.familia(elemento.nombre)
            // Un archivo dañado, o demasiado grande para la memoria, se queda sin vista previa y nada más.
            return try {
                when {
                    familia == Familia.IMAGEN -> imagen(archivo, lado)
                    familia == Familia.PDF -> pdf(archivo, lado)
                    familia == Familia.VIDEO -> video(archivo, lado)
                    familia == Familia.AUDIO -> audio(archivo, lado)
                    familia == Familia.OTRO || Tipos.extension(elemento.nombre) in DE_TEXTO -> texto(archivo)
                    else -> null
                }
            } catch (_: Exception) {
                null
            } catch (_: OutOfMemoryError) {
                null
            } ?: Previa(aviso = "No hay vista previa de este archivo.")
        }

        private fun imagen(archivo: File, lado: Int): Previa {
            var medidas = ""
            val imagen = ImageDecoder.decodeBitmap(ImageDecoder.createSource(archivo)) { decodificador, datos, _ ->
                val (ancho, alto) = datos.size.width to datos.size.height
                medidas = "$ancho × $alto"
                val (w, h) = encajar(ancho, alto, lado)
                decodificador.setTargetSize(w, h)
                decodificador.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            return Previa(imagen, detalle = medidas)
        }

        private fun pdf(archivo: File, lado: Int): Previa =
            ParcelFileDescriptor.open(archivo, ParcelFileDescriptor.MODE_READ_ONLY).use { datos ->
                PdfRenderer(datos).use { documento ->
                    documento.openPage(0).use { pagina ->
                        val escala = lado.toFloat() / maxOf(pagina.width, pagina.height)
                        val hoja = Bitmap.createBitmap(
                            (pagina.width * escala).toInt().coerceAtLeast(1), (pagina.height * escala).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888,
                        )
                        // Los PDF no pintan el papel.
                        hoja.eraseColor(0xFFFFFFFF.toInt())
                        pagina.render(hoja, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        Previa(hoja, detalle = if (documento.pageCount == 1) "1 página" else "${documento.pageCount} páginas")
                    }
                }
            }

        private fun video(archivo: File, lado: Int): Previa = MediaMetadataRetriever().use { datos ->
            datos.setDataSource(archivo.path)
            val imagen = datos.getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, lado, lado)
            val ancho = datos.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val alto = datos.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            Previa(imagen, detalle = listOfNotNull(duracion(datos), "$ancho × $alto".takeIf { ancho != null && alto != null }).joinToString(" · "))
        }

        private fun audio(archivo: File, lado: Int): Previa = MediaMetadataRetriever().use { datos ->
            datos.setDataSource(archivo.path)
            val portada = datos.embeddedPicture?.let { bytes ->
                val medidas = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, medidas)
                val reduccion = (maxOf(medidas.outWidth, medidas.outHeight) / lado).coerceAtLeast(1)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = reduccion })
            }
            val campos = listOf(MediaMetadataRetriever.METADATA_KEY_TITLE, MediaMetadataRetriever.METADATA_KEY_ARTIST)
                .map(datos::extractMetadata).filter { !it.isNullOrBlank() }
            Previa(portada, detalle = (campos + duracion(datos)).filterNotNull().joinToString("\n"))
        }

        private fun duracion(datos: MediaMetadataRetriever) =
            datos.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let(::tiempo)

        private fun texto(archivo: File): Previa? {
            val bytes = archivo.inputStream().use { it.readNBytes(BYTES_TEXTO) }
            val leido = descifrar(bytes, completo = bytes.size.toLong() == archivo.length()) ?: return null
            return Previa(texto = leido.ifEmpty { "(vacío)" })
        }

        // ---- Sin Android ----

        /** El texto del principio de un archivo, o null si no es de texto. */
        fun descifrar(bytes: ByteArray, completo: Boolean): String? {
            fun byte(i: Int) = bytes.getOrNull(i)?.toInt()?.and(0xFF)
            if (byte(0) == 0xFF && byte(1) == 0xFE || byte(0) == 0xFE && byte(1) == 0xFF) return String(bytes, Charsets.UTF_16)
            if (bytes.any { it == 0.toByte() }) return null
            val texto = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
            // El corte puede haber partido la última letra.
            val seguro = if (completo) texto else texto.trimEnd('\uFFFD')
            val leido = if ('\uFFFD' in seguro) String(bytes, Charsets.ISO_8859_1) else seguro
            return if (completo) leido else "$leido…"
        }

        fun tiempo(milisegundos: Long): String {
            val s = (milisegundos / 1000.0).roundToInt()
            return if (s < 3600) "%d:%02d".format(s / 60, s % 60) else "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
        }

        /** Las medidas que caben en un cuadrado de [lado], sin deformar ni ampliar. */
        fun encajar(ancho: Int, alto: Int, lado: Int): Pair<Int, Int> {
            val escala = minOf(1f, lado.toFloat() / maxOf(ancho, alto))
            return (ancho * escala).toInt().coerceAtLeast(1) to (alto * escala).toInt().coerceAtLeast(1)
        }
    }
}
