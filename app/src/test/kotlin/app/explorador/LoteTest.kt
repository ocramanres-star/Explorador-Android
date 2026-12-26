package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

class LoteTest {
    private val dia = GregorianCalendar(2026, Calendar.MARCH, 5, 9, 7, 3).timeInMillis
    private fun archivos(vararg nombres: String) = nombres.map { Elemento("/x/$it", it, esCarpeta = false, modificado = dia) }
    private fun Lote.con(vararg nombres: String) = nombres(archivos(*nombres))

    @Test fun numeraYPoneLaFecha() {
        assertEquals(listOf("viaje 008.jpg", "viaje 009.png"), Lote("viaje [número]", desde = 8, cifras = 3).con("a.jpg", "b.png"))
        assertEquals(listOf("2026-03-05 09.07.03 a.jpg"), Lote("[fecha] [hora] [nombre]").con("a.jpg"))
        assertEquals(listOf("05-03-2026.jpg", "05-03-2026 (2).jpg"), Lote("[fecha]", fecha = FormatoFecha.DIA_PRIMERO).con("a.jpg", "b.jpg"))
        assertEquals("Lo del nombre no se interpreta", listOf("[fecha].jpg"), Lote().con("[fecha].jpg"))
    }

    @Test fun buscaYReemplaza() {
        val lote = Lote(buscar = "img_", reemplazo = "Foto ")
        assertEquals(listOf("Foto 1.jpg", "otra.jpg"), lote.con("IMG_1.jpg", "otra.jpg"))
        assertEquals(listOf("IMG_1.jpg"), lote.copy(distinguir = true).con("IMG_1.jpg"))
        assertEquals("La extensión no se busca", listOf("a.jpg"), Lote(buscar = "jpg", reemplazo = "x").con("a.jpg"))
        assertEquals("No es una expresión", listOf("a$1.jpg"), Lote(buscar = ".", reemplazo = "$1").con("a..jpg"))
    }

    @Test fun cambiaLasLetrasYLaExtension() {
        assertEquals("Mi Año Nuevo", Letras.PALABRAS.aplicar("MI año nuevo"))
        assertEquals("(Mi año nuevo", Letras.FRASE.aplicar("(MI Año nuevo"))
        assertEquals(listOf("A.jpg", "A (2).jpg"), Lote(letras = Letras.MAYUSCULAS, extension = "jpg").con("a.png", "A.gif"))
    }

    @Test fun explicaLoQueNoSePuede() {
        fun problema(lote: Lote, vararg nombres: String, ocupado: String = "") =
            archivos(*nombres).let { lote.problema(it, lote.nombres(it)) { nuevo -> nuevo == ocupado } }
        assertNull(problema(Lote("x [número]"), "a.jpg", "b.jpg"))
        assertNotNull(problema(Lote(""), "a.jpg"))
        assertNotNull(problema(Lote(buscar = "a"), "a.jpg"))
        assertNotNull(problema(Lote("a/b"), "a.jpg"))
        assertNotNull(problema(Lote("[nombre]", extension = ""), "a.jpg"))
        assertNotNull(problema(Lote("z"), "a.jpg", ocupado = "z.jpg"))
        assertNull("Los que ya estaban ocultos", problema(Lote(), ".nomedia"))
    }
}
