package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EspacioTest {
    @get:Rule val temporal = TemporaryFolder()
    private lateinit var unidad: UnidadLocal
    private val espacio = Espacio({ false }) { _, _ -> }

    @Before fun preparar() {
        unidad = UnidadLocal("Interno", temporal.root, extraible = false)
    }

    private fun archivo(ruta: String, contenido: ByteArray, dia: Long = 1) = File(temporal.root, ruta).apply {
        parentFile!!.mkdirs()
        writeBytes(contenido)
        setLastModified(dia * 86_400_000)
    }

    private fun medir() = espacio.medir(unidad, unidad.raiz)!!

    @Test fun sumaLasCarpetasYLasOrdena() {
        archivo("a/1", ByteArray(100))
        archivo("a/b/2", ByteArray(300))
        archivo("c/3", ByteArray(500))
        archivo("4", ByteArray(50))
        File(temporal.root, "vacia").mkdirs()
        val raiz = medir()
        assertEquals(950, raiz.bytes)
        assertEquals(4, raiz.archivos)
        assertEquals(listOf("c", "a", "4", "vacia"), raiz.hijos.map { it.elemento.nombre })
        assertEquals("a", raiz.hijos[1].hijos.first().padre?.elemento?.nombre)
        raiz.quitar(setOf(File(temporal.root, "a/b").path, File(temporal.root, "4").path))
        assertEquals(600, raiz.bytes)
        assertEquals(2, raiz.archivos)
    }

    @Test fun encuentraLosQueTienenElMismoContenido() {
        val grande = ByteArray(200_000) { (it % 251).toByte() }
        archivo("copia.bin", grande, dia = 9)
        archivo("d/original.bin", grande, dia = 2)
        // Igual de largo e igual al principio, pero no al final.
        archivo("casi.bin", grande.copyOf().also { it[199_999] = 7 })
        archivo("x.txt", "hola".toByteArray())
        archivo("y.txt", "hola".toByteArray())
        archivo("z.txt", "HOLA".toByteArray())
        archivo("v1", ByteArray(0))
        archivo("v2", ByteArray(0))
        val iguales = espacio.repetidos(medir())!!
        assertEquals(listOf(listOf("original.bin", "copia.bin"), listOf("x.txt", "y.txt")), iguales.map { it.copias.map { copia -> copia.elemento.nombre } })
        assertEquals(200_000, iguales.first().sobra)
    }

    @Test fun sePuedeCancelar() {
        archivo("a", ByteArray(10))
        archivo("b", ByteArray(10))
        val raiz = medir()
        val parado = Espacio({ true }) { _, _ -> }
        assertNull(parado.medir(unidad, unidad.raiz))
        assertNull(parado.repetidos(raiz))
        assertTrue(espacio.repetidos(raiz)!!.isNotEmpty())
    }
}
