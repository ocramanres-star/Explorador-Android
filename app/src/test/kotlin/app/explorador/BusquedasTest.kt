package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Test

class BusquedasTest {
    @Test fun loUltimoVaDelanteYNoSeRepite() {
        val lista = listOf("viaje", "facturas", "fotos").fold(emptyList<String>(), Busquedas::con)
        assertEquals(listOf("fotos", "facturas", "viaje"), lista)
        assertEquals(listOf("Viaje", "fotos", "facturas"), Busquedas.con(lista, "  Viaje "))
        assertEquals(lista, Busquedas.con(lista, "   "))
    }

    @Test fun seGuardanCincuenta() {
        val lista = (1..70).map { "n$it" }.fold(emptyList<String>(), Busquedas::con)
        assertEquals(50, lista.size)
        assertEquals("n70", lista.first())
    }

    @Test fun seQuitaUna() = assertEquals(listOf("a", "c"), Busquedas.sin(listOf("a", "b", "c"), "B"))

    @Test fun seVenLasQueLlevanLoEscrito() {
        val lista = listOf("camión rojo", "camino", "rojo")
        assertEquals(listOf("camión rojo"), Busquedas.parecidas(lista, "rojo CAMION"))
        assertEquals(lista, Busquedas.parecidas(lista, ""))
    }
}
