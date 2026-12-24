package app.explorador

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Environment
import java.io.File

/** Herramientas para que Ocram pruebe cada entrega. No formarán parte de la app definitiva. */
object DialogosPrueba {
    private const val TAMANO_GRANDE = 200L shl 20

    /** Puede tardar: fuera del hilo principal. */
    fun crearArchivos(): File {
        val base = File(Environment.getExternalStorageDirectory(), "${Environment.DIRECTORY_DOWNLOADS}/Prueba Explorador")
        File(base, "Destino").mkdirs()
        (1..12).forEach { File(base, "Nota $it.txt").writeText("Archivo de prueba $it\n") }
        val grande = File(base, "Archivo grande (200 MB).bin")
        if (grande.length() != TAMANO_GRANDE) {
            val bloque = java.util.Random(1).let { azar -> ByteArray(1 shl 20).also(azar::nextBytes) }
            grande.outputStream().use { salida -> repeat((TAMANO_GRANDE shr 20).toInt()) { salida.write(bloque) } }
        }
        return base
    }

    fun informe(actividad: Activity) {
        val informe = Pruebas.informe(actividad)
        AlertDialog.Builder(actividad)
            .setTitle("Informe de pruebas")
            .setMessage(informe)
            .setPositiveButton("Copiar") { _, _ ->
                actividad.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Informe", informe))
            }
            .setNeutralButton("Empezar de cero") { _, _ -> Pruebas.reiniciar(actividad) }
            .setNegativeButton("Cerrar", null)
            .show()
    }
}
