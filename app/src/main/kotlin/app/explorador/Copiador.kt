package app.explorador

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.zip.CRC32

/** Copia archivos y carpetas dentro de la tablet y comprueba el resultado. No decide nombres ni borra nada. */
class Copiador(private val guia: Guia, private val alCopiar: (bytes: Int) -> Unit) {
    var nanos = 0L
        private set

    /** Con [comprobarContenido] se vuelve a leer lo escrito: es lo que permite después borrar el original. */
    fun copiar(origen: File, copia: File, comprobarContenido: Boolean) {
        if (origen.isDirectory) {
            if (!copia.mkdir()) throw IOException("no se pudo crear la carpeta")
            val hijos = origen.listFiles() ?: throw IOException("no se puede leer la carpeta ${origen.name}")
            hijos.forEach { copiar(it, File(copia, it.name), comprobarContenido) }
        } else {
            val inicio = System.nanoTime()
            // Un archivo enorme en una tarjeta FAT32 fallaría tras copiar 4 GB: mejor saberlo antes de empezar.
            if (origen.length() >= CUATRO_GB) RandomAccessFile(copia, "rw").use { it.setLength(origen.length()) }
            val suma = CRC32()
            var copiado = 0L
            origen.inputStream().use { entrada ->
                FileOutputStream(copia).use { salida ->
                    val bloque = ByteArray(BLOQUE)
                    while (true) {
                        if (guia.cancelado) throw Cancelado()
                        val leido = entrada.read(bloque)
                        if (leido < 0) break
                        salida.write(bloque, 0, leido)
                        if (comprobarContenido) suma.update(bloque, 0, leido)
                        copiado += leido
                        alCopiar(leido)
                    }
                    // Espera a que los datos estén de verdad en la tarjeta antes de darla por buena.
                    salida.fd.sync()
                }
            }
            nanos += System.nanoTime() - inicio
            if (copia.length() != copiado || origen.length() != copiado) {
                throw IOException("la copia no coincide con el original")
            }
            if (comprobarContenido && crc(copia) != suma.value) {
                throw IOException("la copia está dañada; se conserva el original")
            }
        }
        copia.setLastModified(origen.lastModified())
    }

    private fun crc(archivo: File): Long {
        val suma = CRC32()
        archivo.inputStream().use { entrada ->
            val bloque = ByteArray(BLOQUE)
            while (true) {
                if (guia.cancelado) throw Cancelado()
                val leido = entrada.read(bloque)
                if (leido < 0) break
                suma.update(bloque, 0, leido)
            }
        }
        return suma.value
    }

    companion object {
        private const val BLOQUE = 1 shl 20
        private const val CUATRO_GB = 1L shl 32

        fun nombreLibre(carpeta: File, origen: File) =
            File(carpeta, nombreLibre(origen.name, origen.isDirectory) { File(carpeta, it).exists() })
    }
}
