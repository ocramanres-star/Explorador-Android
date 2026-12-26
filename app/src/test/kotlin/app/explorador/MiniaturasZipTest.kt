package app.explorador

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MiniaturasZipTest {
    @get:Rule val temporal = TemporaryFolder()
    private val raiz by lazy { File(temporal.root, "guardadas") }
    private val datos = byteArrayOf(1, 2, 3)

    private fun zip(nombre: String) = File(temporal.root, nombre).apply { writeText(nombre) }

    @Test fun seGuardanPorArchivoYTamano() {
        val zip = zip("a.zip")
        val guardadas = MiniaturasZip(raiz)
        guardadas.guardar(zip, "fotos/1.jpg", 96, datos)
        assertArrayEquals(datos, guardadas.leer(zip, "fotos/1.jpg", 96))
        assertNull(guardadas.leer(zip, "fotos/1.jpg", 200))
        assertNull(guardadas.leer(zip, "fotos/2.jpg", 96))
        assertTrue("Los nombres no se ven", raiz.walk().none { "jpg" in it.name || "zip" in it.name })
    }

    @Test fun siElZipCambiaNoValen() {
        val zip = zip("a.zip")
        val guardadas = MiniaturasZip(raiz)
        guardadas.guardar(zip, "1.jpg", 96, datos)
        zip.writeText("otro contenido")
        assertNull(guardadas.leer(zip, "1.jpg", 96))
        guardadas.limpiar()
        assertEquals(0, raiz.list()!!.size)
    }

    @Test fun alBorrarElZipSeBorran() {
        val (a, b) = zip("a.zip") to zip("b.zip")
        val guardadas = MiniaturasZip(raiz)
        listOf(a, b).forEach { guardadas.guardar(it, "1.jpg", 96, datos) }
        a.delete()
        guardadas.limpiar()
        assertEquals(1, raiz.list()!!.size)
        assertArrayEquals(datos, guardadas.leer(b, "1.jpg", 96))
    }

    @Test fun sePuedenBorrarTodas() {
        val zip = zip("a.zip")
        val guardadas = MiniaturasZip(raiz)
        assertEquals(0L, guardadas.borrarTodas())
        guardadas.guardar(zip, "1.jpg", 96, datos)
        assertTrue(guardadas.borrarTodas() > datos.size)
        assertNull(guardadas.leer(zip, "1.jpg", 96))
        guardadas.guardar(zip, "1.jpg", 96, datos)
        assertArrayEquals("Se pueden volver a guardar", datos, guardadas.leer(zip, "1.jpg", 96))
    }

    @Test fun siOcupanDemasiadoSeVanLasMasViejas() {
        val (a, b) = zip("a.zip") to zip("b.zip")
        val guardadas = MiniaturasZip(raiz, maximo = 1500)
        guardadas.guardar(a, "1.jpg", 96, ByteArray(1000))
        raiz.listFiles()!!.single().setLastModified(1000)
        guardadas.guardar(b, "1.jpg", 96, ByteArray(1000))
        guardadas.limpiar()
        assertNull(guardadas.leer(a, "1.jpg", 96))
        assertEquals(1000, guardadas.leer(b, "1.jpg", 96)?.size)
    }
}
