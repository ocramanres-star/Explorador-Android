package app.explorador

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import app.explorador.nube.SinConexion
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/** Abre un archivo con otra aplicación: la habitual del dispositivo o la que se elija. */
class Apertura(private val actividad: Activity, private val hilo: Executor, private val alAbrir: (Elemento) -> Unit) {
    fun abrir(elemento: Elemento, unidad: Unidad, elegir: Boolean = false) =
        conArchivo(elemento, unidad) { lanzar(elemento, it, modificable = unidad !is UnidadDescargable || SinConexion.sePuedeCambiar(elemento, it), elegir) }

    /** El archivo de verdad o, si está en la nube, una copia. Solo se puede modificar si es de las que se mantienen en el dispositivo. */
    fun conArchivo(elemento: Elemento, unidad: Unidad, hacer: (File) -> Unit) {
        if (unidad is UnidadDescargable) descargar(elemento, unidad, hacer) else hacer(File(elemento.id))
    }

    private fun lanzar(elemento: Elemento, archivo: File, modificable: Boolean, elegir: Boolean) {
        val tipos = TipoReal.paraAbrir(archivo)
        // Sin saber qué es, Android puede dárselo a una aplicación que dice abrirlo todo y se cierra sin avisar:
        // los servicios de Google lo hacen.
        if (tipos.first() == TipoReal.DESCONOCIDO) return preguntarTipo(elemento, archivo, modificable, NO_SE_SABE)
        // Lo que lleva varias partes no lo instala Android, aunque lo parezca.
        if (Tipos.extension(archivo.name) in VARIAS_PARTES && !elegir) {
            return preguntarTipo(elemento, archivo, modificable, "Es una aplicación en varias partes. Android solo sabe instalar los .apk; para este archivo hace falta la aplicación de la tienda de donde salió.")
        }
        val abierto = tipos.any { tipo ->
            try {
                empezar(elemento, archivo, tipo, modificable, elegir)
                true
            } catch (_: ActivityNotFoundException) {
                false
            } catch (_: SecurityException) {
                false
            }
        }
        if (!abierto) preguntarTipo(elemento, archivo, modificable, NINGUNA)
    }

    private fun empezar(elemento: Elemento, archivo: File, tipo: String, modificable: Boolean, elegir: Boolean) {
        val permisos = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            if (modificable) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0
        val ver = Intent(Intent.ACTION_VIEW)
            .setDataAndType(ProveedorArchivos.uri(actividad, archivo), tipo)
            // En su propia ventana, para no tapar ni bloquear la del explorador.
            .addFlags(permisos or Intent.FLAG_ACTIVITY_NEW_TASK)
        actividad.startActivity(if (elegir) Intent.createChooser(ver, AccionMenu.ABRIR_CON.titulo) else ver)
        alAbrir(elemento)
    }

    /** Dice por qué no se ha abierto y deja elegir como qué abrirlo. */
    private fun preguntarTipo(elemento: Elemento, archivo: File, modificable: Boolean, motivo: String) {
        // Un diálogo no puede llevar a la vez un mensaje y una lista.
        AlertDialog.Builder(actividad)
            .setTitle("No se puede abrir «${archivo.name}»")
            .setMessage(motivo)
            .setPositiveButton(ABRIR_COMO) { _, _ ->
                AlertDialog.Builder(actividad)
                    .setTitle(ABRIR_COMO)
                    .setItems(COMO.map { it.first }.toTypedArray()) { _, cual ->
                        runCatching { empezar(elemento, archivo, COMO[cual].second, modificable, elegir = true) }
                            .onFailure { avisar("No se ha podido abrir: ${it.message}") }
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun descargar(elemento: Elemento, nube: UnidadDescargable, hacer: (File) -> Unit) {
        CopiaTemporal.lista(actividad, elemento)?.let { return hacer(it) }

        val parar = AtomicBoolean()
        val dialogo = AlertDialog.Builder(actividad)
            .setTitle(if (nube is UnidadZip) "Extrayendo" else "Descargando de ${nube.nombre}")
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

    private fun avisar(mensaje: String) = Aviso.mostrar(actividad, mensaje)

    companion object {
        const val ABRIR_COMO = "Abrir como…"
        private const val NO_SE_SABE = "No se sabe qué tipo de archivo es, así que Android no puede elegir la aplicación."
        private const val NINGUNA = "No hay instalada ninguna aplicación que abra este tipo de archivo."
        private val VARIAS_PARTES = setOf("apks", "xapk", "apkm")
        private val COMO = listOf(
            "Texto" to "text/plain", "Imagen" to "image/*", "Vídeo" to "video/*", "Audio" to "audio/*", "PDF" to "application/pdf",
            "Comprimido" to "application/zip", "Con cualquier aplicación" to "*/*",
        )
    }
}
