package app.explorador

import java.io.File
import java.security.MessageDigest

/**
 * Las miniaturas de lo que hay dentro de los ZIP, guardadas para no tener que extraerlo otra vez. Están en [raiz], entre
 * los datos privados de la aplicación: otras no las ven. Cada ZIP tiene su carpeta, que se borra cuando el ZIP
 * desaparece o cambia.
 */
class MiniaturasZip(private val raiz: File, private val maximo: Long = MAXIMO) {
    fun leer(zip: File, dentro: String, lado: Int): ByteArray? {
        val sitio = carpeta(zip)
        if (!alDia(sitio, zip)) return null
        return File(sitio, clave("$lado|$dentro")).takeIf { it.isFile }?.readBytes()?.also { sitio.setLastModified(System.currentTimeMillis()) }
    }

    @Synchronized fun guardar(zip: File, dentro: String, lado: Int, datos: ByteArray) {
        val sitio = carpeta(zip)
        if (!alDia(sitio, zip)) {
            sitio.deleteRecursively()
            if (!sitio.mkdirs()) return
            File(sitio, ORIGEN).writeText(sello(zip))
        }
        // Con otro nombre hasta que está entera: Android puede cerrar la aplicación a mitad.
        val parcial = File(sitio, "parcial")
        parcial.writeBytes(datos)
        parcial.renameTo(File(sitio, clave("$lado|$dentro")))
    }

    /** Quita las de los ZIP que ya no están o que han cambiado y, si ocupan demasiado, las que hace más que no se ven. */
    @Synchronized fun limpiar() {
        val quedan = raiz.listFiles().orEmpty().filter { sitio ->
            val zip = runCatching { File(File(sitio, ORIGEN).readText().substringAfter('\n')) }.getOrNull()
            (zip != null && alDia(sitio, zip)).also { if (!it) sitio.deleteRecursively() }
        }
        var ocupan = 0L
        quedan.sortedByDescending { it.lastModified() }.forEach { sitio ->
            ocupan += sitio.listFiles().orEmpty().sumOf { it.length() }
            if (ocupan > maximo) sitio.deleteRecursively()
        }
    }

    @Synchronized fun ocupan(): Long = raiz.walk().filter { it.isFile }.sumOf { it.length() }

    /** Devuelve lo que ocupaban. */
    @Synchronized fun borrarTodas(): Long {
        val ocupaban = ocupan()
        raiz.deleteRecursively()
        return ocupaban
    }

    private fun carpeta(zip: File) = File(raiz, clave(zip.path))

    private fun alDia(sitio: File, zip: File) = zip.isFile && runCatching { File(sitio, ORIGEN).readText() }.getOrNull() == sello(zip)

    private fun sello(zip: File) = "${zip.length()} ${zip.lastModified()}\n${zip.path}"

    private fun clave(texto: String) = MessageDigest.getInstance("SHA-256").digest(texto.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    private companion object {
        const val ORIGEN = "origen"
        const val MAXIMO = 100_000_000L
    }
}
