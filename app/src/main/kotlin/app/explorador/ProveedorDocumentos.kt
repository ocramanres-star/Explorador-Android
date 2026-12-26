package app.explorador

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Point
import android.media.ThumbnailUtils
import android.os.CancellationSignal
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.util.Size
import android.webkit.MimeTypeMap
import app.explorador.mega.Mega
import app.explorador.nube.SinConexion
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Lleva los favoritos, las unidades y MEGA al selector de archivos de Android, que es el único que pueden usar
 * muchas aplicaciones. Solo puede llamarlo el sistema, que da permiso a cada una para lo que se elija.
 *
 * El identificador de un documento es el del [Elemento]; [TODO] es la carpeta que los reúne.
 */
class ProveedorDocumentos : DocumentsProvider() {
    // Se crea al arrancar la aplicación: aquí no se puede hacer nada que tarde.
    override fun onCreate() = true

    private val contexto get() = requireNotNull(context)

    @Volatile private var preparado = false

    /** Las opciones y la sesión de MEGA se preparan en el hilo principal, como en una ventana. */
    private fun preparar() {
        if (preparado) return
        val listo = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            Opciones.iniciar(contexto)
            Recientes.iniciar(contexto)
            Mega.iniciar(contexto)
            preparado = true
            listo.countDown()
        }
        listo.await(5, TimeUnit.SECONDS)
    }

    override fun queryRoots(columnas: Array<String>?): Cursor {
        preparar()
        return MatrixCursor(columnas ?: RAICES).apply {
            setNotificationUri(contexto.contentResolver, DocumentsContract.buildRootsUri(autoridad(contexto)))
            if (Environment.isExternalStorageManager()) {
                newRow().add(Root.COLUMN_ROOT_ID, TODO).add(Root.COLUMN_DOCUMENT_ID, TODO)
                    .add(Root.COLUMN_TITLE, "PiExplorer").add(Root.COLUMN_SUMMARY, "Favoritos y unidades")
                    .add(Root.COLUMN_ICON, R.mipmap.ic_launcher).add(Root.COLUMN_MIME_TYPES, "*/*")
                    .add(
                        Root.COLUMN_FLAGS,
                        Root.FLAG_SUPPORTS_CREATE or Root.FLAG_LOCAL_ONLY or Root.FLAG_SUPPORTS_IS_CHILD or Root.FLAG_SUPPORTS_RECENTS,
                    )
            }
            if (Mega.estado !is Mega.Estado.Desconectada) {
                newRow().add(Root.COLUMN_ROOT_ID, "mega").add(Root.COLUMN_DOCUMENT_ID, Mega.unidad.raiz.id)
                    .add(Root.COLUMN_TITLE, "PiExplorer: MEGA").add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
                    .add(Root.COLUMN_MIME_TYPES, "*/*").add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_IS_CHILD)
            }
        }
    }

    override fun queryDocument(id: String, columnas: Array<String>?): Cursor {
        preparar()
        return MatrixCursor(columnas ?: DOCUMENTO).apply { anadir(buscar(id)) }
    }

    override fun queryChildDocuments(id: String, columnas: Array<String>?, orden: String?): Cursor {
        preparar()
        val hijos = if (id == TODO) sitios() else {
            val carpeta = buscar(id)
            unidad(id).listar(carpeta).filter { Opciones.ocultos || !estaOculto(it.nombre) }
        }
        return MatrixCursor(columnas ?: DOCUMENTO).apply {
            hijos.forEach { anadir(it) }
            setNotificationUri(contexto.contentResolver, DocumentsContract.buildChildDocumentsUri(autoridad(contexto), id))
        }
    }

    override fun queryRecentDocuments(raiz: String, columnas: Array<String>?): Cursor {
        preparar()
        val abiertos = Recientes.disponibles().filter { it.id.startsWith("/") }.take(64)
        return MatrixCursor(columnas ?: DOCUMENTO).apply { abiertos.forEach { anadir(Recientes.elemento(it)) } }
    }

    override fun isChildDocument(padre: String, id: String): Boolean {
        preparar()
        if (padre == TODO) return id.startsWith("/")
        // Con «..» se saldría de la carpeta a la que se ha dado permiso.
        if (padre.startsWith("/")) return sinRodeos(id) && id.startsWith("${padre.trimEnd('/')}/")
        return runCatching { Unidades.cadena(unidad(id), buscar(id)).any { it.id == padre } }.getOrDefault(false)
    }

    override fun getDocumentType(id: String): String {
        preparar()
        return tipo(buscar(id))
    }

    override fun openDocument(id: String, modo: String, senal: CancellationSignal?): ParcelFileDescriptor {
        preparar()
        val elemento = buscar(id)
        val unidad = unidad(id)
        if (unidad !is UnidadNube) return ParcelFileDescriptor.open(File(id), ParcelFileDescriptor.parseMode(modo))
        if (modo != "r") throw UnsupportedOperationException("Lo que está en ${unidad.nombre} solo se puede leer")
        val copia = CopiaTemporal.traer(contexto, elemento, unidad, object : Control {
            override val cancelado get() = senal?.isCanceled == true
            override fun avance(bytes: Long) = Unit
        })
        return ParcelFileDescriptor.open(copia, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun openDocumentThumbnail(id: String, tamano: Point, senal: CancellationSignal?): AssetFileDescriptor {
        val archivo = local(id)
        val medida = Size(tamano.x, tamano.y)
        val miniatura = if (Tipos.familia(archivo.name) == Familia.VIDEO) {
            ThumbnailUtils.createVideoThumbnail(archivo, medida, senal)
        } else {
            ThumbnailUtils.createImageThumbnail(archivo, medida, senal)
        }
        val (lectura, escritura) = ParcelFileDescriptor.createReliablePipe()
        thread(name = "miniatura") {
            // Quien la ha pedido puede dejar de leer a medias.
            runCatching { ParcelFileDescriptor.AutoCloseOutputStream(escritura).use { miniatura.compress(Bitmap.CompressFormat.JPEG, 85, it) } }
        }
        return AssetFileDescriptor(lectura, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    override fun createDocument(padre: String, tipo: String, nombre: String): String {
        preparar()
        val carpeta = local(padre)
        val limpio = nombreValido(nombre)
        if (tipo == Document.MIME_TYPE_DIR) {
            val nueva = File(carpeta, nombreLibre(limpio, esCarpeta = true) { File(carpeta, it).exists() })
            if (!nueva.mkdir()) throw FileNotFoundException("No se puede crear la carpeta")
            return creado(padre, nueva)
        }
        val extension = if (Tipos.extension(limpio).isEmpty()) MimeTypeMap.getSingleton().getExtensionFromMimeType(tipo) else null
        val completo = if (extension == null) limpio else "$limpio.$extension"
        val nuevo = File(carpeta, nombreLibre(completo, esCarpeta = false) { File(carpeta, it).exists() })
        if (!nuevo.createNewFile()) throw FileNotFoundException("No se puede crear el archivo")
        return creado(padre, nuevo)
    }

    private fun creado(padre: String, nuevo: File): String {
        contexto.contentResolver.notifyChange(DocumentsContract.buildChildDocumentsUri(autoridad(contexto), padre), null)
        return nuevo.path
    }

    // ---- Ayudas ----

    /** Los favoritos que existen y las unidades de la tablet, sin repetir. */
    private fun sitios(): List<Elemento> {
        val favoritos = Opciones.favoritos.filter { it.id.startsWith("/") && File(it.id).isDirectory }
            .map { favorito -> Elemento.de(File(favorito.id)).run { Elemento(id, favorito.nombre, esCarpeta, tamano, modificado) } }
        return (Unidades.locales(contexto).map { it.raiz } + favoritos).distinctBy { it.id }
    }

    private fun unidad(id: String): Unidad =
        if (id.startsWith("/")) Unidades.de(Unidades.locales(contexto), id) ?: throw FileNotFoundException(id) else mega()

    private fun buscar(id: String): Elemento {
        if (id == TODO) return Elemento(TODO, "PiExplorer", esCarpeta = true)
        if (id.startsWith("/")) {
            val archivo = local(id)
            return Unidades.locales(contexto).firstOrNull { it.raiz.id == id }?.raiz ?: Elemento.de(archivo)
        }
        return mega().elemento(id) ?: throw FileNotFoundException(id)
    }

    /** Comprueba que es del usuario: nunca los datos de la aplicación ni lo que guarda para la papelera. */
    private fun local(id: String): File {
        val archivo = File(id)
        val permitido = id.startsWith("/") && sinRodeos(id) && Recibido.esDelUsuario(contexto, archivo) && archivo.toPath().none { it.toString() == Papelera.CARPETA }
        if (!permitido || !archivo.exists()) throw FileNotFoundException(id)
        return archivo
    }

    private fun sinRodeos(id: String) = File(id).normalize().path == id

    /** Espera a que se recupere la sesión guardada. */
    private fun mega(): UnidadNube {
        Handler(Looper.getMainLooper()).post { Mega.conectar() }
        val limite = SystemClock.uptimeMillis() + 20_000
        val conCopias = Mega.estado !is Mega.Estado.Desconectada && Mega.unidad.copias.hayAlgo
        if (conCopias && !SinConexion.hayRed) return Mega.unidad
        while (Mega.estado is Mega.Estado.Conectando && SystemClock.uptimeMillis() < limite) SystemClock.sleep(100)
        if (Mega.estado !is Mega.Estado.Conectada && !conCopias) throw FileNotFoundException("MEGA no está conectado")
        return Mega.unidad
    }

    private fun tipo(elemento: Elemento) = if (elemento.esCarpeta) Document.MIME_TYPE_DIR else ProveedorArchivos.tipoMime(elemento.nombre)

    private fun MatrixCursor.anadir(elemento: Elemento) {
        val local = elemento.id.startsWith("/")
        val conMiniatura = local && Tipos.familia(elemento.nombre).let { it == Familia.IMAGEN || it == Familia.VIDEO }
        val marcas = when {
            // Como en Android, no se puede dar a otra aplicación una unidad entera.
            elemento.id == TODO -> Document.FLAG_DIR_BLOCKS_OPEN_DOCUMENT_TREE
            elemento.esCarpeta && Unidades.locales(contexto).any { it.raiz.id == elemento.id } ->
                Document.FLAG_DIR_SUPPORTS_CREATE or Document.FLAG_DIR_BLOCKS_OPEN_DOCUMENT_TREE
            elemento.esCarpeta -> if (local) Document.FLAG_DIR_SUPPORTS_CREATE else 0
            local -> Document.FLAG_SUPPORTS_WRITE or if (conMiniatura) Document.FLAG_SUPPORTS_THUMBNAIL else 0
            else -> 0
        }
        newRow().add(Document.COLUMN_DOCUMENT_ID, elemento.id).add(Document.COLUMN_DISPLAY_NAME, elemento.nombre)
            .add(Document.COLUMN_MIME_TYPE, tipo(elemento)).add(Document.COLUMN_FLAGS, marcas)
            .add(Document.COLUMN_SIZE, if (elemento.esCarpeta) null else elemento.tamano)
            .add(Document.COLUMN_LAST_MODIFIED, elemento.modificado.takeIf { it > 0 })
    }

    companion object {
        const val TODO = "todo"
        private val RAICES = arrayOf(
            Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_SUMMARY,
            Root.COLUMN_ICON, Root.COLUMN_MIME_TYPES, Root.COLUMN_FLAGS,
        )
        private val DOCUMENTO = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED,
        )

        fun autoridad(contexto: Context) = "${contexto.packageName}.documentos"

        /** Han cambiado los favoritos, la cuenta de MEGA o el permiso para ver los archivos. */
        fun haCambiado(contexto: Context) {
            contexto.contentResolver.notifyChange(DocumentsContract.buildRootsUri(autoridad(contexto)), null)
            contexto.contentResolver.notifyChange(DocumentsContract.buildChildDocumentsUri(autoridad(contexto), TODO), null)
        }
    }
}
