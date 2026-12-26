package app.explorador

import android.app.Activity
import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import android.widget.Toast
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Lo que otra aplicación le pide a una ventana: que se elijan archivos para dárselos, o dónde guardar los suyos. */
sealed interface Encargo {
    class Elegir(private val tipos: List<String>, val varios: Boolean) : Encargo {
        /** Se puede pedir verlo todo: hay aplicaciones que piden menos tipos de los que aceptan. */
        @Volatile var todos = tipos.isEmpty() || "*/*" in tipos
        val filtra = !todos

        fun admite(elemento: Elemento) = todos || elemento.esCarpeta || tipos.any { coincide(ProveedorArchivos.tipoMime(elemento.nombre), it) }
    }

    class Guardar(val recibidos: List<Recibido>) : Encargo

    companion object {
        /** Con más, la respuesta no cabría en lo que Android deja pasar de una aplicación a otra. */
        const val MAXIMO = 500

        /** Null si no hay nada que hacer con lo que se ha recibido. */
        fun de(contexto: Context, intencion: Intent): Encargo? = when (intencion.action) {
            Intent.ACTION_GET_CONTENT -> {
                val tipos = intencion.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList() ?: listOfNotNull(intencion.type)
                Elegir(tipos, intencion.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
            }
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE ->
                Recibido.de(contexto, intencion).takeIf { it.isNotEmpty() }?.let(::Guardar)
            else -> null
        }

        /** «image/png» coincide con «image/png», «image/…» y con cualquiera. */
        fun coincide(tipo: String, pedido: String): Boolean {
            val (familia, detalle) = pedido.lowercase().split('/').takeIf { it.size == 2 } ?: return false
            return (familia == "*" || familia == tipo.substringBefore('/')) && (detalle == "*" || detalle == tipo.substringAfter('/'))
        }
    }
}

/** Algo que ha compartido otra aplicación. El [tamano] es null si no lo dice. */
class Recibido(val nombre: String, val tamano: Long?, val abrir: () -> InputStream) {
    companion object {
        fun de(contexto: Context, intencion: Intent): List<Recibido> {
            val sueltos = if (intencion.action == Intent.ACTION_SEND_MULTIPLE) {
                intencion.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            } else {
                listOfNotNull(intencion.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
            }
            val texto = intencion.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }
            // Con un texto, lo del portapapeles suele ser solo la miniatura con la que se anuncia.
            val uris = if (sueltos.isNotEmpty() || texto != null) sueltos else intencion.clipData?.let { datos -> (0 until datos.itemCount).mapNotNull { datos.getItemAt(it).uri } }.orEmpty()
            if (uris.isNotEmpty()) return uris.filter { seAdmite(contexto, it) }.map { archivo(contexto.applicationContext, it, intencion.type) }
            if (texto == null) return emptyList()
            val titulo = intencion.getStringExtra(Intent.EXTRA_SUBJECT) ?: intencion.getStringExtra(Intent.EXTRA_TITLE)
            val bytes = texto.toByteArray()
            return listOf(Recibido(nombreDeTexto(titulo), bytes.size.toLong()) { bytes.inputStream() })
        }

        fun nombreDeTexto(titulo: String?) = nombreValido(titulo.orEmpty().trim().take(60).ifBlank { "Texto" }) + ".txt"

        /** Otra aplicación podría señalar los datos privados de esta, como la sesión de MEGA, para que los sacase de su sitio. */
        private fun seAdmite(contexto: Context, uri: Uri): Boolean = when {
            uri.scheme == ContentResolver.SCHEME_CONTENT && uri.authority != "${contexto.packageName}.archivos" -> true
            uri.scheme == ContentResolver.SCHEME_CONTENT || uri.scheme == ContentResolver.SCHEME_FILE ->
                uri.path?.let { esDelUsuario(contexto, File(it)) } == true
            else -> false
        }

        fun esDelUsuario(contexto: Context, archivo: File): Boolean {
            val real = runCatching { archivo.canonicalFile }.getOrNull() ?: return false
            return Unidades.locales(contexto).any { real.startsWith(File(it.raiz.id).canonicalFile) }
        }

        private fun archivo(contexto: Context, uri: Uri, tipoComun: String?): Recibido {
            var nombre: String? = null
            var tamano: Long? = null
            runCatching {
                contexto.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                    if (it.moveToFirst()) {
                        val (columnaNombre, columnaTamano) = it.getColumnIndex(OpenableColumns.DISPLAY_NAME) to it.getColumnIndex(OpenableColumns.SIZE)
                        if (columnaNombre >= 0) nombre = it.getString(columnaNombre)
                        if (columnaTamano >= 0 && !it.isNull(columnaTamano)) tamano = it.getLong(columnaTamano)
                    }
                }
            }
            val puesto = nombreValido(nombre?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Archivo")
            val tipo = runCatching { contexto.contentResolver.getType(uri) }.getOrNull() ?: tipoComun
            val extension = if (Tipos.extension(puesto).isEmpty()) MimeTypeMap.getSingleton().getExtensionFromMimeType(tipo) else null
            return Recibido(if (extension == null) puesto else "$puesto.$extension", tamano) {
                contexto.contentResolver.openInputStream(uri) ?: throw IOException("la otra aplicación no lo entrega")
            }
        }
    }
}

/**
 * Guarda lo recibido. Primero lo trae entero a un sitio aparte y después lo pone en su carpeta con [Traslado],
 * que pregunta si un nombre se repite: nunca queda nada a medias a la vista.
 */
class Recepcion(private val guia: Guia) {
    /** [cerca] es la unidad en la que se prepara: la del destino o, si es una nube, una de la tablet. */
    fun guardar(recibidos: List<Recibido>, destino: Elemento, hacia: Unidad, cerca: UnidadLocal): Resultado {
        val total = recibidos.sumOf { it.tamano ?: 0 }
        val libre = minOf(hacia.libre(destino) ?: Long.MAX_VALUE, cerca.libre(cerca.raiz))
        if (total > libre) return Resultado(fallos = recibidos.map { Fallo(comoElemento(it), "no hay espacio suficiente en el destino") })
        val fallos = mutableListOf<Fallo>()
        var parcial: File? = null
        val entradas = mutableListOf<Pair<Recibido, InputStream>>()
        try {
            // Se abren todos al principio: si después se cierra la otra aplicación, ya no pueden retirar el permiso.
            for (recibido in recibidos) {
                runCatching { recibido.abrir() }.onSuccess { entradas += recibido to it }.onFailure { fallos += Fallo(comoElemento(recibido), motivo(it)) }
            }
            val sitio = cerca.papelera.parcial().also { parcial = it }
            var hecho = 0L
            val traidos = entradas.mapNotNull { (recibido, entrada) ->
                val copia = File(sitio, nombreLibre(recibido.nombre, esCarpeta = false) { File(sitio, it).exists() })
                try {
                    copia.outputStream().use { salida ->
                        val bloque = ByteArray(1 shl 18)
                        while (true) {
                            if (guia.cancelado) throw Cancelado()
                            val leido = entrada.read(bloque)
                            if (leido < 0) break
                            salida.write(bloque, 0, leido)
                            hecho += leido
                            guia.progreso(hecho, total)
                        }
                        salida.fd.sync()
                    }
                    if (recibido.tamano != null && recibido.tamano > copia.length()) throw IOException("no ha llegado entero")
                    Elemento.de(copia)
                } catch (e: Cancelado) {
                    throw e
                } catch (e: Exception) {
                    copia.delete()
                    fallos += Fallo(comoElemento(recibido), motivo(e))
                    null
                }
            }
            if (traidos.isEmpty()) return Resultado(fallos = fallos)
            val puesto = Traslado(guia).transferir(traidos, cerca, destino, hacia, mover = hacia !is UnidadNube)
            // Deshacer lo manda a la papelera: no hay un sitio anterior al que devolverlo.
            val cambios = puesto.cambios.map { if (it is Cambio.Movido) Cambio.Creado(it.ahora) else it }
            return Resultado(puesto.hechos, fallos + puesto.fallos, cambios, puesto.cancelado, puesto.bytesCopiados, puesto.msCopiando)
        } catch (_: Cancelado) {
            return Resultado(fallos = fallos, cancelado = true)
        } finally {
            entradas.forEach { runCatching { it.second.close() } }
            parcial?.deleteRecursively()
        }
    }

    private fun comoElemento(recibido: Recibido) = Elemento("", recibido.nombre, esCarpeta = false, recibido.tamano ?: 0)
}

/**
 * La ventana que se abre al adjuntar o al compartir desde otra aplicación. Es la de siempre, con una barra para
 * terminar, pero vive dentro de la tarea de la otra: cerrarla solo vuelve allí.
 */
class VentanaEncargo : MainActivity() {
    override val encargo: Encargo? by lazy { Encargo.de(this, intent) }

    override fun hayAlgoQueHacer(): Boolean {
        if (encargo != null) return true
        Toast.makeText(this, "No hay ningún archivo que guardar", Toast.LENGTH_SHORT).show()
        finish()
        return false
    }

    override fun finishAndRemoveTask() = finish()

    override fun moveTaskToBack(aunqueNoSeaLaPrimera: Boolean): Boolean {
        finish()
        return true
    }

    companion object {
        /** Da permiso para leer justo esos archivos. */
        fun responder(actividad: Activity, archivos: List<File>) {
            val uris = archivos.map { ProveedorArchivos.uri(actividad, it) }
            val datos = ClipData.newUri(actividad.contentResolver, "Archivos", uris.first())
            uris.drop(1).forEach { datos.addItem(ClipData.Item(it)) }
            val respuesta = Intent().setData(uris.first()).addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
            )
            respuesta.clipData = datos
            actividad.setResult(Activity.RESULT_OK, respuesta)
            actividad.finish()
        }
    }
}
