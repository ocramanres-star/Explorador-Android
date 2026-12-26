package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormasTest {
    private val general = Forma()
    private val fotos = Forma(Vista.ICONOS, Orden(Criterio.FECHA, descendente = true))

    @Test fun seGuardanYSeLeenIgual() {
        val todas = mapOf("/storage/emulated/0/Con\ttabulador\ny línea" to fotos, "mega:abc" to Forma(Vista.LISTA))
        assertEquals(todas, Formas.leer(Formas.escribir(todas)))
        assertEquals(emptyMap<String, Forma>(), Formas.leer(null))
        assertEquals("Lo que no se entiende se deja fuera", mapOf("/a" to fotos), Formas.leer("/a\tICONOS\tFECHA\ttrue\n/b\tMOSAICO\tFECHA\ttrue\n/c"))
    }

    @Test fun seOlvidaLaQueHaceMasQueNoSeCambia() {
        val llenas = (1..Formas.MAXIMO).associate { "/$it" to general }
        val renovada = Formas.con(llenas, "/1", fotos)
        assertEquals(Formas.MAXIMO, renovada.size)
        val otra = Formas.con(renovada, "/nueva", fotos)
        assertEquals(Formas.MAXIMO, otra.size)
        assertEquals(fotos, otra["/1"])
        assertTrue("/2" !in otra)
    }

    @Test fun lasBusquedasCompartenLaSuyaYElHistorialEmpiezaPorLoUltimo() {
        val una = Consulta("hola", "/a").elemento().id
        val otra = Consulta("adiós", "").elemento().id
        assertEquals(Formas.clave(una), Formas.clave(otra))
        assertEquals(Orden(Criterio.FECHA, descendente = true), Formas.normal(UnidadRecientes.raiz.id, general).orden)
        assertEquals(general, Formas.normal("/a", general))
    }

    @Test fun siguenALaCarpetaQueCambiaDeNombre() {
        val cambio = Cambio.Movido(Elemento("/a/nuevo", "nuevo", esCarpeta = true), Elemento("/a", "a", esCarpeta = true), "viejo")
        val todas = Formas.seguir(mapOf("/a/viejo" to fotos, "/a/viejo/dentro" to general, "/a/viejos" to fotos), cambio)
        assertEquals(mapOf("/a/nuevo" to fotos, "/a/nuevo/dentro" to general, "/a/viejos" to fotos), todas)
    }
}
