package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImpresionTest {
    private fun de(vararg nombres: String) = Impresion.de(nombres.map { Elemento("/$it", it, esCarpeta = false) })

    @Test fun cadaTipoSeImprimeASuManera() {
        assertEquals(Impresion.FOTOS, de("a.jpg"))
        assertEquals(Impresion.FOTOS, de("a.jpg", "b.png"))
        assertEquals(Impresion.PDF, de("a.pdf"))
        assertEquals(Impresion.TEXTO, de("a.txt"))
        assertEquals(Impresion.TEXTO, de("datos.csv"))
        assertEquals(Impresion.TEXTO, de("programa.kt"))
        assertEquals(Impresion.OTRA, de("carta.docx"))
        assertEquals(Impresion.OTRA, de("cuentas.xlsx"))
    }

    @Test fun loQueNoSePuedeNoSeOfrece() {
        assertNull(de())
        assertNull(de("a.mp4"))
        assertNull(de("a.svg"))
        assertNull(de("a.pdf", "b.pdf"))
        assertNull(de("a.jpg", "b.pdf"))
        assertNull(Impresion.de(listOf(Elemento("/a", "a", esCarpeta = true))))
    }

    @Test fun lasLineasSeRepartenEnHojas() {
        assertEquals(listOf(0..2, 3..4), Impresion.repartir(listOf(10, 20, 30, 40, 50), 30))
        assertEquals("Una línea demasiado alta va sola", listOf(0..0, 1..1, 2..2), Impresion.repartir(listOf(10, 60, 70), 30))
        assertEquals(emptyList<IntRange>(), Impresion.repartir(emptyList(), 30))
    }
}
