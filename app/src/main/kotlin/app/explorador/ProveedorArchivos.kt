package app.explorador

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.MatrixCursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import app.explorador.nube.SinConexion
import java.io.File

/**
 * Presta archivos a otras aplicaciones. No es público: cada una solo accede al archivo concreto
 * que se le abre, y solo escribe si se le concede.
 */
class ProveedorArchivos : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, modo: String): ParcelFileDescriptor {
        val archivo = archivo(uri)
        val como = ParcelFileDescriptor.parseMode(modo)
        val contexto = requireNotNull(context)
        // Lo que se guarde en un archivo de la nube hay que subirlo cuando la otra aplicación lo cierre.
        if ('w' !in modo || !SinConexion.esCopia(contexto, archivo)) return ParcelFileDescriptor.open(archivo, como)
        return ParcelFileDescriptor.open(archivo, como, Handler(Looper.getMainLooper())) {
            Opciones.iniciar(contexto)
            SinConexion.cambiada(contexto)
        }
    }

    override fun getType(uri: Uri) = tipoMime(archivo(uri).name)

    override fun query(uri: Uri, columnas: Array<String>?, filtro: String?, valores: Array<String>?, orden: String?): MatrixCursor {
        val archivo = archivo(uri)
        val pedidas = (columnas ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
        return MatrixCursor(pedidas).apply {
            addRow(
                pedidas.map {
                    when (it) {
                        OpenableColumns.DISPLAY_NAME -> archivo.name
                        OpenableColumns.SIZE -> archivo.length()
                        else -> null
                    }
                },
            )
        }
    }

    override fun insert(uri: Uri, valores: ContentValues?) = null
    override fun delete(uri: Uri, filtro: String?, valores: Array<String>?) = 0
    override fun update(uri: Uri, datos: ContentValues?, filtro: String?, valores: Array<String>?) = 0

    private fun archivo(uri: Uri) = File(requireNotNull(uri.path))

    companion object {
        fun uri(contexto: Context, archivo: File): Uri =
            Uri.Builder().scheme("content").authority("${contexto.packageName}.archivos").path(archivo.path).build()

        fun tipoMime(nombre: String): String =
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(Tipos.extension(nombre)) ?: TipoReal.DESCONOCIDO
    }
}
