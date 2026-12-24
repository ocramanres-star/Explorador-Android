package app.explorador

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CopiadorTest {
    @get:Rule val temporal = TemporaryFolder()
    private lateinit var origen: File
    private lateinit var destino: File

    @Before fun preparar() {
        origen = temporal.newFolder("origen")
        destino = temporal.newFolder("destino")
    }

    private fun archivo(nombre: String, contenido: String = nombre) =
        File(origen, nombre).apply { parentFile!!.mkdirs(); writeText(contenido) }

    @Test fun copiaConservaOriginalYFecha() {
        val a = archivo("a.txt").apply { setLastModified(1_600_000_000_000) }
        val r = Copiador().transferir(listOf(a), destino, mover = false, mismaUnidad = true)
        assertEquals(1, r.hechos)
        assertTrue(a.exists())
        assertEquals("a.txt", File(destino, "a.txt").readText())
        assertEquals(1_600_000_000_000, File(destino, "a.txt").lastModified())
    }

    @Test fun mueveCarpetasEntreUnidades() {
        archivo("c/sub/x.txt")
        val r = Copiador().transferir(listOf(File(origen, "c")), destino, mover = true, mismaUnidad = false)
        assertEquals(emptyList<String>(), r.errores)
        assertFalse(File(origen, "c").exists())
        assertEquals("c/sub/x.txt", File(destino, "c/sub/x.txt").readText())
    }

    @Test fun nuncaSobrescribe() {
        File(destino, "a.txt").writeText("antiguo")
        for ((mover, misma) in listOf(false to true, true to true, true to false)) {
            Copiador().transferir(listOf(archivo("a.txt", "nuevo")), destino, mover, misma)
        }
        assertEquals("antiguo", File(destino, "a.txt").readText())
        (2..4).forEach { assertEquals("nuevo", File(destino, "a ($it).txt").readText()) }
    }

    @Test fun cancelarNoDejaRestosNiBorraElOriginal() {
        val datos = ByteArray(3 shl 20) { it.toByte() }
        val a = File(origen, "a.bin").apply { writeBytes(datos) }
        var parar = false
        val r = Copiador({ parar }) { _, _ -> parar = true }.transferir(listOf(a), destino, mover = true, mismaUnidad = false)
        assertTrue(r.cancelado)
        assertArrayEquals(datos, a.readBytes())
        assertEquals(0, destino.list()!!.size)
    }

    @Test fun noMeteUnaCarpetaDentroDeSiMisma() {
        val dentro = File(origen, "c/d").apply { mkdirs() }
        val r = Copiador().transferir(listOf(File(origen, "c")), dentro, mover = true, mismaUnidad = true)
        assertEquals(1, r.errores.size)
        assertTrue(dentro.isDirectory)
    }

    @Test fun moverALaMismaCarpetaNoCambiaNada() {
        val a = archivo("a.txt")
        Copiador().transferir(listOf(a), origen, mover = true, mismaUnidad = true)
        assertEquals(listOf("a.txt"), origen.list()!!.toList())
    }
}
