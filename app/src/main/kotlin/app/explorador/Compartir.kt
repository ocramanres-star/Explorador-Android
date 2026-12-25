package app.explorador

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File

/** Entrega archivos a otras aplicaciones, solo para leerlos: los originales no se mueven ni se borran. */
object Compartir {
    /** Con cientos de archivos se supera lo que Android admite en un solo envío. */
    private const val MAXIMO = 100

    /** Las carpetas y lo que está en la nube no se pueden entregar tal cual. */
    fun sePuede(elementos: List<Elemento>) =
        elementos.size in 1..MAXIMO && elementos.all { !it.esCarpeta && it.id.startsWith("/") }

    /** Para arrastrar a otra aplicación, o null si solo tiene sentido dentro de esta. */
    fun datosDeArrastre(contexto: Context, elementos: List<Elemento>): ClipData? =
        if (sePuede(elementos)) datos(contexto, elementos, Arrastre.MIME) else null

    fun enviar(actividad: Activity, elementos: List<Elemento>) {
        val envio = datos(actividad, elementos)
        val uris = ArrayList((0 until envio.itemCount).map { envio.getItemAt(it).uri })
        val intencion = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        intencion.type = tipoComun(tipos(elementos))
        // El permiso de lectura acompaña a estos datos.
        intencion.clipData = envio
        intencion.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Guardar en PiExplorer lo que ya está en PiExplorer es copiar y pegar.
        val propia = arrayOf(ComponentName(actividad, VentanaEncargo::class.java))
        actividad.startActivity(Intent.createChooser(intencion, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, propia))
    }

    private fun datos(contexto: Context, elementos: List<Elemento>, vararg propios: String): ClipData {
        val uris: List<Uri> = elementos.map { ProveedorArchivos.uri(contexto, File(it.id)) }
        val descripcion = ClipDescription("Archivos", (tipos(elementos) + propios).toTypedArray())
        return ClipData(descripcion, ClipData.Item(uris.first())).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    }

    private fun tipos(elementos: List<Elemento>) = elementos.map { ProveedorArchivos.tipoMime(it.nombre) }.distinct()

    /** «image/png» si todos lo son; «image/…» si solo coinciden en eso; si no, cualquiera. */
    fun tipoComun(tipos: List<String>): String {
        tipos.singleOrNull()?.let { return it }
        val familia = tipos.map { it.substringBefore('/') }.distinct().singleOrNull()
        return if (familia == null) "*/*" else "$familia/*"
    }
}
