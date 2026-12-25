package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Lo que piden otras aplicaciones, sin Android. */
class EncargoTest {
    @get:Rule val temporal = TemporaryFolder()

    private val tablet by lazy { temporal.newFolder("tablet") }
    private val local by lazy { UnidadLocal("Interno", tablet, extraible = false) }

    private fun recibido(nombre: String, texto: String, tamano: Long? = texto.length.toLong()) = Recibido(nombre, tamano) { texto.byteInputStream() }

    @Test fun losTiposPedidosSeReconocen() {
        assertTrue(Encargo.coincide("image/png", "image/*"))
        assertTrue(Encargo.coincide("image/png", "image/PNG"))
        assertTrue(Encargo.coincide("application/pdf", "*/*"))
        assertFalse(Encargo.coincide("image/png", "image/jpeg"))
        assertFalse(Encargo.coincide("application/pdf", "image/*"))
        assertFalse(Encargo.coincide("application/pdf", "pdf"))
    }

    @Test fun unTextoSeGuardaConUnNombreValido() {
        assertEquals("Texto.txt", Recibido.nombreDeTexto(null))
        assertEquals("Lista_ pan.txt", Recibido.nombreDeTexto(" Lista: pan "))
    }

    @Test fun loRecibidoSeGuardaSinSobrescribirNiDejarRestos() {
        val destino = File(tablet, "Trabajo").apply { mkdirs() }
        File(destino, "nota.txt").writeText("vieja")
        val resultado = Recepcion(GuiaAutomatica()).guardar(
            listOf(recibido("nota.txt", "nueva"), recibido("foto.jpg", "uno"), recibido("foto.jpg", "dos", null)), Elemento.de(destino), local, local,
        )
        assertEquals(emptyList<String>(), resultado.fallos.map { it.toString() })
        assertEquals(3, resultado.hechos)
        assertEquals("vieja", File(destino, "nota.txt").readText())
        assertEquals("nueva", File(destino, "nota (2).txt").readText())
        assertEquals("uno", File(destino, "foto.jpg").readText())
        assertEquals("dos", File(destino, "foto (2).jpg").readText())
        assertTrue(File(tablet, "${Papelera.CARPETA}/parcial").list().orEmpty().isEmpty())
        assertTrue("Deshacer no lo devuelve a un sitio que ya no existe", resultado.cambios.all { it is Cambio.Creado })
    }

    @Test fun loQueLlegaAMediasNoSeGuarda() {
        val roto = Recibido("roto.bin", 10) {
            object : InputStream() {
                override fun read() = throw IOException("se ha cortado")
            }
        }
        val corto = recibido("corto.txt", "abc", 100)
        val resultado = Recepcion(GuiaAutomatica()).guardar(listOf(roto, corto, recibido("bien.txt", "bien")), local.raiz, local, local)
        assertEquals(listOf("roto.bin", "corto.txt"), resultado.fallos.map { it.elemento.nombre })
        assertEquals(1, resultado.hechos)
        assertEquals(setOf("bien.txt", Papelera.CARPETA), tablet.list()!!.toSet())
    }
}
