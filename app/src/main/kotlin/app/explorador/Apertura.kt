package app.explorador

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/** Abre un archivo con la aplicación habitual del dispositivo. */
class Apertura(private val actividad: Activity, private val hilo: Executor, private val alAbrir: (Elemento) -> Unit) {
    fun abrir(elemento: Elemento, unidad: Unidad) {
        if (unidad is UnidadNube) descargarYAbrir(elemento, unidad) else lanzar(elemento, File(elemento.id), modificable = true)
    }

    private fun lanzar(elemento: Elemento, archivo: File, modificable: Boolean) {
        val permisos = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            if (modificable) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0
        val ver = Intent(Intent.ACTION_VIEW)
            .setDataAndType(ProveedorArchivos.uri(actividad, archivo), ProveedorArchivos.tipoMime(archivo.name))
            // En su propia ventana, para no tapar ni bloquear la del explorador.
            .addFlags(permisos or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            actividad.startActivity(ver)
            alAbrir(elemento)
        } catch (_: ActivityNotFoundException) {
            avisar("No hay ninguna aplicación para abrir este archivo")
        } catch (_: SecurityException) {
            avisar("La aplicación no permite abrir este archivo")
        }
    }

    /** Los archivos de la nube se abren desde una copia temporal, que no se puede modificar. */
    private fun descargarYAbrir(elemento: Elemento, nube: UnidadNube) {
        val carpeta = File(raiz(), "${elemento.id.hashCode().toUInt()}-${elemento.modificado}")
        val copia = File(carpeta, elemento.nombre.replace('/', '_'))
        if (copia.isFile && copia.length() == elemento.tamano) return lanzar(elemento, copia, modificable = false)

        val parar = AtomicBoolean()
        val dialogo = AlertDialog.Builder(actividad)
            .setTitle("Descargando de ${nube.nombre}")
            .setMessage("0 %")
            .setNegativeButton("Cancelar", null)
            .setOnDismissListener { parar.set(true) }
            .show()
        hilo.execute {
            val resultado = runCatching {
                carpeta.deleteRecursively()
                if (!carpeta.mkdirs()) throw IOException("no hay sitio para la copia temporal")
                nube.descargar(
                    elemento, carpeta, copia.name,
                    object : Control {
                        override val cancelado get() = parar.get()
                        override fun avance(bytes: Long) = actividad.runOnUiThread {
                            if (elemento.tamano > 0) dialogo.setMessage("${bytes * 100 / elemento.tamano} %")
                        }
                    },
                )
            }
            if (resultado.isFailure) carpeta.deleteRecursively()
            actividad.runOnUiThread {
                if (actividad.isDestroyed) return@runOnUiThread
                val cancelada = parar.get()
                dialogo.dismiss()
                resultado.onSuccess { if (!cancelada) lanzar(elemento, copia, modificable = false) }
                    .onFailure { if (!cancelada) avisar("No se ha podido abrir: ${it.message}") }
            }
        }
    }

    /** Borra las copias temporales de hace más de un día. */
    fun limpiar() = hilo.execute {
        val limite = System.currentTimeMillis() - 24 * 60 * 60 * 1000
        raiz().listFiles().orEmpty().filter { it.lastModified() < limite }.forEach { it.deleteRecursively() }
    }

    private fun raiz() = File(actividad.cacheDir, "abiertos")

    private fun avisar(mensaje: String) = Toast.makeText(actividad, mensaje, Toast.LENGTH_SHORT).show()
}
