package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Favoritos y menús contextuales, sin pantalla. */
class OpcionesTest {
    private fun carpeta(ruta: String) = Elemento(ruta, ruta.substringAfterLast('/'), esCarpeta = true)
    private val lista = listOf(Favorito("/t/Fotos", "Fotos"), Favorito("/t/Fotos/Verano", "Las del verano"), Favorito("/t/Otra", "Otra"))

    @Test fun soloSeAnadenCarpetasQueNoEsten() {
        val nueva = Favoritos.anadidos(lista, listOf(carpeta("/t/Otra"), carpeta("/t/Nueva"), Elemento("/t/a.txt", "a.txt", esCarpeta = false)))
        assertEquals(lista + Favorito("/t/Nueva", "Nueva"), nueva)
    }

    @Test fun unFavoritoSigueASuCarpeta() {
        val cambio = Cambio.Movido(carpeta("/t/Imágenes"), carpeta("/t"), "Fotos")
        assertEquals(
            listOf(Favorito("/t/Imágenes", "Imágenes"), Favorito("/t/Imágenes/Verano", "Las del verano"), Favorito("/t/Otra", "Otra")),
            Favoritos.seguir(lista, cambio),
        )
        assertEquals("«Foto» no es «Fotos»", lista, Favoritos.seguir(lista, Cambio.Movido(carpeta("/t/X"), carpeta("/t"), "Foto")))
    }

    @Test fun ordenarUnaLista() {
        assertEquals(listOf(3, 1, 2), listOf(1, 2, 3).conEn(3, 0))
        assertEquals(listOf(2, 1, 3), listOf(1, 2, 3).conEn(1, 1))
        assertEquals(listOf(2, 3, 1), listOf(1, 2, 3).conEn(1, 99))
    }

    @Test fun elMenuGuardadoVuelveIgualYNoPierdeLasOpciones() {
        for (tipo in TipoMenu.entries) {
            assertEquals(tipo.normales, tipo.leer(null))
            val otro = tipo.todas.reversed()
            assertEquals(otro, tipo.leer(tipo.escribir(otro)))
            assertTrue("Nada repetido", tipo.todas.toSet().size == tipo.todas.size)
        }
        assertEquals(listOf(AccionMenu.VER, AccionMenu.OPCIONES), TipoMenu.HUECO.leer("VER,NO_EXISTE,VER"))
        assertEquals(emptyList<AccionMenu>(), TipoMenu.ARCHIVOS.leer(""))
    }

    @Test fun unMenuYaCambiadoRecibeLoNuevoEnSuSitio() {
        val nuevas = setOf(AccionMenu.OCULTAR, AccionMenu.VER_OCULTOS)
        val suyo = listOf(AccionMenu.PROPIEDADES, AccionMenu.RENOMBRAR, AccionMenu.COPIAR)
        assertEquals(suyo + AccionMenu.OCULTAR, TipoMenu.ARCHIVOS.conNuevas(suyo, nuevas))
        val otro = listOf(AccionMenu.RENOMBRAR, AccionMenu.ELIMINAR)
        assertEquals(listOf(AccionMenu.RENOMBRAR, AccionMenu.OCULTAR, AccionMenu.ELIMINAR), TipoMenu.ARCHIVOS.conNuevas(otro, nuevas))
        TipoMenu.entries.forEach { assertEquals(it.normales, it.conNuevas(it.normales, nuevas)) }
    }

    @Test fun enLosSitiosVirtualesNoSePuedeEscribir() {
        val inicio = UnidadInicio.raiz
        assertEquals(inicio, Unidades.de(listOf(UnidadInicio, UnidadPapelera(emptyList())), inicio.id)?.raiz)
        assertTrue(runCatching { UnidadInicio.crearCarpeta(inicio, "Nueva") }.isFailure)
        assertEquals(null, UnidadInicio.padre(inicio))
    }
}
