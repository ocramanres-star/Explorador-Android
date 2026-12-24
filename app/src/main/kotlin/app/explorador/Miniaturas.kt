package app.explorador

import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.Size
import java.io.File
import java.util.Collections
import java.util.concurrent.Executors

/** Miniaturas de las fotos y los vídeos guardados en el dispositivo. */
object Miniaturas {
    private val hilos = Executors.newFixedThreadPool(3)
    private val principal = Handler(Looper.getMainLooper())
    private val sinMiniatura = Collections.synchronizedSet(HashSet<String>())
    private val guardadas = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(clave: String, valor: Bitmap) = valor.byteCount / 1024
    }

    /**
     * Devuelve la miniatura si ya está hecha. Si no, la prepara y avisa con [alLlegar], salvo que
     * [siguePedida] diga que ya no hace falta, por ejemplo porque se ha desplazado la lista.
     */
    fun pedir(elemento: Elemento, lado: Int, siguePedida: () -> Boolean, alLlegar: (Bitmap) -> Unit): Bitmap? {
        val familia = Tipos.familia(elemento.nombre)
        if (elemento.esCarpeta || !elemento.id.startsWith("/")) return null
        if (familia != Familia.IMAGEN && familia != Familia.VIDEO) return null
        val clave = "${elemento.id}|${elemento.modificado}|$lado"
        guardadas.get(clave)?.let { return it }
        if (clave in sinMiniatura) return null
        hilos.execute {
            if (!siguePedida()) return@execute
            val archivo = File(elemento.id)
            val tamano = Size(lado, lado)
            val hecha = runCatching {
                if (familia == Familia.IMAGEN) {
                    ThumbnailUtils.createImageThumbnail(archivo, tamano, null)
                } else {
                    ThumbnailUtils.createVideoThumbnail(archivo, tamano, null)
                }
            }.getOrNull()
            if (hecha == null) {
                sinMiniatura += clave
            } else {
                guardadas.put(clave, hecha)
                principal.post { if (siguePedida()) alLlegar(hecha) }
            }
        }
        return null
    }
}
