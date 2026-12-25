package app.explorador

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/** Abre un archivo con otra aplicación: la habitual del dispositivo o la que se elija. */
class Apertura(private val actividad: Activity, private val hilo: Executor, private val alAbrir: (Elemento) -> Unit) {
    fun abrir(elemento: Elemento, unidad: Unidad, elegir: Boolean = false) =
        conArchivo(elemento, unidad) { lanzar(elemento, it, modificable = unidad !is UnidadNube, elegir) }

    /** El archivo de verdad o, si está en la nube, una copia temporal, que no se puede modificar. */
    fun conArchivo(elemento: Elemento, unidad: Unidad, hacer: (File) -> Unit) {
        if (unidad is UnidadNube) descargar(elemento, unidad, hacer) else hacer(File(elemento.id))
    }

    private fun lanzar(elemento: Elemento, archivo: File, modificable: Boolean, elegir: Boolean) {
        val permisos = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            if (modificable) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0
        val ver = Intent(Intent.ACTION_VIEW)
            .setDataAndType(ProveedorArchivos.uri(actividad, archivo), ProveedorArchivos.tipoMime(archivo.name))
            // En su propia ventana, para no tapar ni bloquear la del explorador.
            .addFlags(permisos or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            actividad.startActivity(if (elegir) Intent.createChooser(ver, AccionMenu.ABRIR_CON.titulo) else ver)
            alAbrir(elemento)
        } catch (_: ActivityNotFoundException) {
            avisar("No hay ninguna aplicación para abrir este archivo")
        } catch (_: SecurityException) {
            avisar("La aplicación no permite abrir este archivo")
        }
    }

    private fun descargar(elemento: Elemento, nube: UnidadNube, hacer: (File) -> Unit) {
        CopiaTemporal.lista(actividad, elemento)?.let { return hacer(it) }

        val parar = AtomicBoolean()
        val dialogo = AlertDialog.Builder(actividad)
            .setTitle("Descargando de ${nube.nombre}")
            .setMessage("0 %")
            .setNegativeButton("Cancelar", null)
            .setOnDismissListener { parar.set(true) }
            .show()
        hilo.execute {
            val resultado = runCatching {
                CopiaTemporal.traer(
                    actividad, elemento, nube,
                    object : Control {
                        override val cancelado get() = parar.get()
                        override fun avance(bytes: Long) = actividad.runOnUiThread {
                            if (elemento.tamano > 0) dialogo.setMessage("${bytes * 100 / elemento.tamano} %")
                        }
                    },
                )
            }
            actividad.runOnUiThread {
                if (actividad.isDestroyed) return@runOnUiThread
                val cancelada = parar.get()
                dialogo.dismiss()
                resultado.onSuccess { if (!cancelada) hacer(it) }
                    .onFailure { if (!cancelada) avisar("No se ha podido abrir: ${it.message}") }
            }
        }
    }

    /** Borra las copias temporales de hace más de un día y todas las del visor. */
    fun limpiar() = hilo.execute {
        CopiaTemporal.limpiar(actividad.applicationContext)
        Visor.limpiar(actividad.applicationContext)
    }

    private fun avisar(mensaje: String) = Toast.makeText(actividad, mensaje, Toast.LENGTH_SHORT).show()
}
