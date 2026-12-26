package app.explorador

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import java.io.File

/** Abre la carpeta, y el archivo, que se han pulsado en un widget o en un acceso directo. */
class AbrirDeFuera : Activity() {
    override fun onCreate(guardado: Bundle?) {
        super.onCreate(guardado)
        intent.getStringExtra(WidgetCarpeta.CARPETA)?.let { abrir(it, intent.getStringExtra(WidgetCarpeta.ARCHIVO)) }
        finish()
    }

    /** En otra ventana o en la que ya está abierta: lo mismo que se haya elegido para el icono de la aplicación. */
    private fun abrir(carpeta: String, archivo: String?) {
        Opciones.iniciar(this)
        val ventana = MainActivity.abiertas.lastOrNull { it.encargo == null }.takeIf { Opciones.alPulsarIcono != AlPulsarIcono.VENTANA }
        val tarea = getSystemService(ActivityManager::class.java).appTasks.firstOrNull { it.taskInfo.taskId == ventana?.taskId }
        if (ventana != null && tarea != null) {
            ventana.abrirDeFuera(carpeta, archivo)
            tarea.moveToFront()
        } else {
            startActivity(
                Intent(this, MainActivity::class.java).putExtra(MainActivity.CARPETA, carpeta).putExtra(MainActivity.POR_ABRIR, archivo?.let(MainActivity::apuntarPorAbrir))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
            )
        }
    }
}

/** Elegir la carpeta de un widget, al ponerlo o al cambiarlo. */
class VentanaWidget : Activity() {
    private val cual get() = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
    private var dialogo: AlertDialog? = null
    private var conNombre = true

    override fun onCreate(guardado: Bundle?) {
        super.onCreate(guardado)
        // Si se sale sin elegir, Android quita el widget que se estaba poniendo.
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, cual))
        if (cual == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
        Opciones.iniciar(this)
        if (!Environment.isExternalStorageManager()) return sinPermiso()
        conNombre = WidgetCarpeta.conNombre(this, cual)
        mostrar(null)
    }

    override fun onDestroy() {
        dialogo?.setOnDismissListener(null)
        dialogo?.dismiss()
        super.onDestroy()
    }

    private fun sinPermiso() = poner(
        AlertDialog.Builder(this)
            .setTitle("Falta el permiso")
            .setMessage("Abre PiExplorer, dale permiso para ver los archivos y vuelve a poner el widget.")
            .setPositiveButton("Cerrar", null),
    )

    /** Las carpetas de [carpeta] o, si es nula, los favoritos y los almacenamientos. */
    private fun mostrar(carpeta: File?) {
        val locales = Unidades.locales(this)
        val opciones: List<Pair<String, File?>> = if (carpeta == null) {
            (Opciones.favoritos.filter { it.id.startsWith("/") && File(it.id).isDirectory }.map { it.nombre to File(it.id) } + locales.map { it.nombre to File(it.raiz.id) })
        } else {
            val encima = carpeta.parentFile.takeIf { locales.none { it.raiz.id == carpeta.path } }
            listOf("↑ Subir" to encima) + carpeta.listFiles().orEmpty().filter { it.isDirectory && !estaOculto(it.name) }
                .sortedWith { a, b -> String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name) }.map { it.name to it }
        }
        val nuevo = AlertDialog.Builder(this)
            .setTitle(carpeta?.name ?: "¿Qué carpeta quieres en el widget?")
            .setItems(opciones.map { it.first }.toTypedArray()) { _, i -> mostrar(opciones[i].second) }
            .setNegativeButton("Cancelar", null)
            // Solo se nota cuando el widget es tan pequeño como un icono.
            .setNeutralButton(if (conNombre) "Con nombre: sí" else "Con nombre: no") { _, _ ->
                conNombre = !conNombre
                mostrar(carpeta)
            }
        if (carpeta != null) nuevo.setPositiveButton("Usar esta") { _, _ -> elegir(carpeta) }
        poner(nuevo)
    }

    private fun poner(nuevo: AlertDialog.Builder) {
        dialogo = nuevo.show().also { suyo -> suyo.setOnDismissListener { if (dialogo === suyo) finish() } }
    }

    private fun elegir(carpeta: File) {
        val app = applicationContext
        val (elegido, nombre) = cual to conNombre
        MainActivity.lector.execute { runCatching { WidgetCarpeta.elegir(app, elegido, carpeta.path, nombre) } }
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, elegido))
    }
}
