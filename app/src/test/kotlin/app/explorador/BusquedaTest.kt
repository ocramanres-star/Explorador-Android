package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

class BusquedaTest {
    @get:Rule val temporal = TemporaryFolder()

    private fun coincide(texto: String, nombre: String) = Consulta.porNombre(texto)(nombre)

    @Test fun buscaSinTildesNiMayusculasYConTodasLasPalabras() {
        assertTrue(coincide("camion", "El CAMIÓN rojo.jpg"))
        assertTrue(coincide("rojo camión", "El camion rojo.jpg"))
        assertFalse(coincide("rojo azul", "El camion rojo.jpg"))
        assertTrue(coincide("\"camión rojo\"", "El camion rojo.jpg"))
        assertFalse(coincide("\"rojo camión\"", "El camion rojo.jpg"))
        assertTrue("Unas comillas sin cerrar no estorban", coincide("\"camión ro", "El camion rojo.jpg"))
    }

    @Test fun conComodinesSeComparaElNombreEntero() {
        assertTrue(coincide("*.jpg", "foto.JPG"))
        assertFalse(coincide("*.jpg", "foto.jpg.txt"))
        assertTrue(coincide("foto?.png", "foto1.png"))
        assertFalse(coincide("foto?.png", "foto12.png"))
        assertTrue("Lo demás no es una expresión regular", coincide("a(1)*", "a(1).txt"))
    }

    @Test fun laConsultaSeGuardaEnteraEnLaCarpeta() {
        val consulta = Consulta("a & b/ñ %", "/storage/emulated/0/Mis cosas", TipoBuscado.VIDEOS, FechaBuscada.MES, TamanoBuscado.GRANDE)
        assertEquals(consulta, Consulta.leer(consulta.elemento().id))
        assertEquals("Búsqueda: a & b/ñ %", consulta.elemento().nombre)
        assertNull(Consulta.leer("/storage/emulated/0"))
        assertNull(Consulta.leer(Consulta.PREFIJO))
    }

    @Test fun filtraPorTipoFechaYTamano() {
        val hoy = LocalDate.of(2026, 12, 26)
        fun hora(dia: LocalDate) = dia.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        fun pasa(consulta: Consulta, elemento: Elemento) = consulta.filtro(hoy, ZoneOffset.UTC)(elemento)
        val foto = Elemento("/x/foto.jpg", "foto.jpg", false, 2_000_000, hora(hoy.minusDays(6)))
        val carpeta = Elemento("/x/fotos", "fotos", true, 0, hora(hoy))
        assertTrue(pasa(Consulta("foto", tipo = TipoBuscado.IMAGENES), foto))
        assertFalse(pasa(Consulta("foto", tipo = TipoBuscado.IMAGENES), carpeta))
        assertTrue(pasa(Consulta("foto", tipo = TipoBuscado.CARPETAS), carpeta))
        assertTrue(pasa(Consulta("foto", fecha = FechaBuscada.SEMANA), foto))
        assertFalse(pasa(Consulta("foto", fecha = FechaBuscada.HOY), foto))
        assertTrue(pasa(Consulta("foto", fecha = FechaBuscada.HOY), carpeta))
        assertTrue(pasa(Consulta("foto", tamano = TamanoBuscado.MEDIO), foto))
        assertFalse(pasa(Consulta("foto", tamano = TamanoBuscado.PEQUENO), foto))
        assertFalse("Una carpeta no tiene tamaño", pasa(Consulta("foto", tamano = TamanoBuscado.PEQUENO), carpeta))
    }

    private fun buscar(texto: String, desde: File = temporal.root, conOcultos: Boolean = false): Map<String, String> {
        val unidad = UnidadLocal("Interno", temporal.root, extraible = false)
        val hallados = LinkedHashMap<String, String>()
        UnidadBusqueda(listOf(unidad)).buscar(Consulta(texto, desde.path), conOcultos, { false }) { elemento, sitio -> hallados[elemento.nombre] = sitio }
        return hallados
    }

    @Test fun buscaEnLasSubcarpetasYDiceDondeEstaCadaCosa() {
        val honda = File(temporal.root, "a/b").apply { mkdirs() }
        File(temporal.root, "nota.txt").writeText("1")
        File(honda, "nota 2.txt").writeText("22")
        File(temporal.root, ".oculta").mkdirs()
        File(temporal.root, ".oculta/nota 3.txt").writeText("3")
        File(temporal.root, Papelera.CARPETA).mkdirs()
        File(temporal.root, "${Papelera.CARPETA}/nota 4.txt").writeText("4")
        assertEquals(mapOf("nota.txt" to "Interno", "nota 2.txt" to "Interno/a/b"), buscar("nota"))
        assertEquals(setOf("nota.txt", "nota 2.txt", "nota 3.txt"), buscar("nota", conOcultos = true).keys)
        assertEquals(mapOf("nota 2.txt" to "Interno/a/b"), buscar("nota", desde = File(temporal.root, "a")))
        assertEquals("La propia carpeta no es un resultado", emptySet<String>(), buscar("b", desde = honda).keys)
    }

    @Test fun seDejaDeBuscarAlCancelar() {
        repeat(50) { File(temporal.root, "n$it.txt").writeText("") }
        var vistos = 0
        UnidadBusqueda(listOf(UnidadLocal("Interno", temporal.root, extraible = false))).buscar(Consulta("n", temporal.root.path), false, { vistos >= 5 }) { _, _ -> vistos++ }
        assertEquals(5, vistos)
    }

    @Test fun subirDesdeLosResultadosVuelveALaCarpeta() {
        val carpeta = File(temporal.root, "a").apply { mkdirs() }
        val busqueda = UnidadBusqueda(listOf(UnidadLocal("Interno", temporal.root, extraible = false)))
        assertEquals(carpeta.path, busqueda.padre(Consulta("x", carpeta.path).elemento())?.id)
        assertEquals(UnidadInicio.raiz, busqueda.padre(Consulta("x").elemento()))
    }
}
