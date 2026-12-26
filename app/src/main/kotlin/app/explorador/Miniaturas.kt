package app.explorador

import android.content.Context
import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.Size
import java.io.File
import java.util.Collections
import java.util.concurrent.Executors

/**
 * Miniaturas de las fotos y los vídeos guardados en el dispositivo, también dentro de un ZIP. Las de un ZIP solo están
 * en la memoria: lo que hay que extraer para hacerlas se borra al momento.
 */
object Miniaturas {
    private val hilos = Executors.newFixedThreadPool(3)
    /** Extraer cuesta más: de uno en uno, para no parar las demás. */
    private val hiloZip = Executors.newSingleThreadExecutor()
    private val zips = UnidadZip(emptyList())

    /** Donde se extrae, dentro de los datos privados de la aplicación. */
    private var temporal: File? = null
    private val principal = Handler(Looper.getMainLooper())
    private val sinMiniatura = Collections.synchronizedSet(HashSet<String>())
    private val guardadas = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(clave: String, valor: Bitmap) = valor.byteCount / 1024
    }

    /** Al abrir la aplicación. Borra lo que quedara a medias si Android la cerró. */
    fun iniciar(contexto: Context) {
        if (temporal != null) return
        val sitio = File(contexto.cacheDir, "miniaturas")
        temporal = sitio
        hiloZip.execute { sitio.deleteRecursively() }
    }

    /**
     * Devuelve la miniatura si ya está hecha. Si no, la prepara y avisa con [alLlegar], salvo que
     * [siguePedida] diga que ya no hace falta, por ejemplo porque se ha desplazado la lista.
     */
    fun pedir(elemento: Elemento, lado: Int, siguePedida: () -> Boolean, alLlegar: (Bitmap) -> Unit): Bitmap? {
        val familia = Tipos.familia(elemento.nombre)
        val enZip = elemento.id.startsWith(UnidadZip.PREFIJO)
        if (elemento.esCarpeta || !enZip && !elemento.id.startsWith("/")) return null
        if (familia != Familia.IMAGEN && familia != Familia.VIDEO) return null
        if (enZip && elemento.tamano > MAYOR_EN_ZIP) return null
        val clave = "${elemento.id}|${elemento.modificado}|${elemento.tamano}|$lado"
        guardadas.get(clave)?.let { return it }
        if (clave in sinMiniatura) return null
        (if (enZip) hiloZip else hilos).execute {
            if (!siguePedida()) return@execute
            val hecha = try {
                if (enZip) extraida(elemento, siguePedida) { hacer(it, familia, lado) } else hacer(File(elemento.id), familia, lado)
            } catch (_: Cancelado) {
                return@execute
            } catch (_: Exception) {
                null
            }
            if (hecha == null) {
                sinMiniatura += clave
            } else {
                guardadas.put(clave, hecha)
                principal.post { if (siguePedida()) alLlegar(hecha) }
            }
        }
        return null
    }

    private fun hacer(archivo: File, familia: Familia, lado: Int): Bitmap {
        val tamano = Size(lado, lado)
        return if (familia == Familia.IMAGEN) ThumbnailUtils.createImageThumbnail(archivo, tamano, null) else ThumbnailUtils.createVideoThumbnail(archivo, tamano, null)
    }

    private fun extraida(elemento: Elemento, siguePedida: () -> Boolean, hacer: (File) -> Bitmap): Bitmap? {
        val sitio = temporal ?: return null
        sitio.mkdirs()
        if (sitio.usableSpace < elemento.tamano + HOLGURA) return null
        val nombre = "0.${Tipos.extension(elemento.nombre)}"
        val control = object : Control {
            override val cancelado get() = !siguePedida()
            override fun avance(bytes: Long) = Unit
        }
        return try {
            zips.descargar(elemento, sitio, nombre, control)
            hacer(File(sitio, nombre))
        } finally {
            File(sitio, nombre).delete()
        }
    }

    private const val MAYOR_EN_ZIP = 1_000_000_000L
    private const val HOLGURA = 200_000_000L
}
