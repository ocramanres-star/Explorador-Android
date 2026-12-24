package app.explorador

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.zip.CRC32

class Cancelado : IOException("Cancelado")

data class Resultado(
    val hechos: Int,
    val errores: List<String>,
    val bytesCopiados: Long,
    val msCopiando: Long,
    val cancelado: Boolean,
)

/**
 * Copia y mueve archivos sin arriesgar los originales: copia con un nombre temporal, comprueba el
 * resultado, le pone su nombre definitivo y solo entonces borra el original si se está moviendo.
 * Nunca sobrescribe: si el nombre existe, conserva ambos.
 */
class Copiador(
    private val cancelado: () -> Boolean = { false },
    private val progreso: (hecho: Long, total: Long) -> Unit = { _, _ -> },
) {
    private var total = 0L
    private var hecho = 0L
    private var nanosCopiando = 0L

    fun transferir(origenes: List<File>, destino: File, mover: Boolean, mismaUnidad: Boolean): Resultado {
        val errores = mutableListOf<String>()
        var hechos = 0
        var parado = false
        val renombrar = mover && mismaUnidad
        if (!renombrar) {
            total = origenes.sumOf(::tamano)
            if (total > destino.usableSpace) {
                return Resultado(0, listOf("No hay espacio suficiente en el destino"), 0, 0, false)
            }
        }
        for (origen in origenes) {
            try {
                if (cancelado()) throw Cancelado()
                comprobar(origen, destino)
                when {
                    mover && origen.parentFile?.canonicalFile == destino.canonicalFile -> Unit
                    renombrar -> Files.move(origen.toPath(), nombreLibre(destino, origen).toPath())
                    else -> copiarSeguro(origen, destino, mover)
                }
                hechos++
            } catch (_: Cancelado) {
                parado = true
                break
            } catch (e: Exception) {
                errores += "${origen.name}: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        return Resultado(hechos, errores, hecho, nanosCopiando / 1_000_000, parado)
    }

    private fun comprobar(origen: File, destino: File) {
        if (!origen.exists()) throw IOException("ya no existe")
        if (!destino.isDirectory) throw IOException("el destino ya no existe")
        if (origen.isDirectory && destino.canonicalFile.startsWith(origen.canonicalFile)) {
            throw IOException("no se puede poner una carpeta dentro de sí misma")
        }
    }

    private fun copiarSeguro(origen: File, destino: File, mover: Boolean) {
        val temporal = File(destino, ".explorador-${System.nanoTime()}.parcial")
        try {
            copiar(origen, temporal, comprobarContenido = mover)
            Files.move(temporal.toPath(), nombreLibre(destino, origen).toPath())
        } finally {
            // Tras el cambio de nombre ya no existe; si algo falló, elimina los restos.
            temporal.deleteRecursively()
        }
        if (mover && !origen.deleteRecursively()) {
            throw IOException("copiado, pero no se pudo borrar del todo el original")
        }
    }

    private fun copiar(origen: File, copia: File, comprobarContenido: Boolean) {
        if (origen.isDirectory) {
            if (!copia.mkdir()) throw IOException("no se pudo crear la carpeta")
            val hijos = origen.listFiles() ?: throw IOException("no se puede leer la carpeta ${origen.name}")
            hijos.forEach { copiar(it, File(copia, it.name), comprobarContenido) }
        } else {
            val inicio = System.nanoTime()
            val suma = CRC32()
            var copiado = 0L
            origen.inputStream().use { entrada ->
                FileOutputStream(copia).use { salida ->
                    val bloque = ByteArray(BLOQUE)
                    while (true) {
                        if (cancelado()) throw Cancelado()
                        val leido = entrada.read(bloque)
                        if (leido < 0) break
                        salida.write(bloque, 0, leido)
                        if (comprobarContenido) suma.update(bloque, 0, leido)
                        copiado += leido
                        hecho += leido
                        progreso(hecho, total)
                    }
                    // Espera a que los datos estén de verdad en la tarjeta antes de darla por buena.
                    salida.fd.sync()
                }
            }
            nanosCopiando += System.nanoTime() - inicio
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
                if (cancelado()) throw Cancelado()
                val leido = entrada.read(bloque)
                if (leido < 0) break
                suma.update(bloque, 0, leido)
            }
        }
        return suma.value
    }

    private fun tamano(archivo: File): Long = archivo.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    companion object {
        private const val BLOQUE = 1 shl 20

        /** «foto.jpg» si está libre; si no, «foto (2).jpg», «foto (3).jpg»… */
        fun nombreLibre(carpeta: File, origen: File): File {
            val directo = File(carpeta, origen.name)
            if (!directo.exists()) return directo
            val punto = if (origen.isDirectory) -1 else origen.name.lastIndexOf('.')
            val base = if (punto > 0) origen.name.substring(0, punto) else origen.name
            val extension = if (punto > 0) origen.name.substring(punto) else ""
            return generateSequence(2) { it + 1 }
                .map { File(carpeta, "$base ($it)$extension") }
                .first { !it.exists() }
        }
    }
}
