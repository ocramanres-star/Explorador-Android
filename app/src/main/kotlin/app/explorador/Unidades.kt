package app.explorador

import android.content.Context
import android.os.storage.StorageManager
import java.io.File

data class Unidad(val nombre: String, val raiz: File, val extraible: Boolean)

object Unidades {
    fun todas(contexto: Context): List<Unidad> =
        contexto.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { volumen ->
            volumen.directory?.let { raiz ->
                val nombre = if (volumen.isPrimary) "Interno" else volumen.getDescription(contexto)
                Unidad(nombre, raiz, volumen.isRemovable)
            }
        }

    fun de(unidades: List<Unidad>, archivo: File): Unidad? =
        unidades.filter { archivo.startsWith(it.raiz) }.maxByOrNull { it.raiz.path.length }
}
