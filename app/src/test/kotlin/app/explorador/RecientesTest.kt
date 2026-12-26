package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** El historial y la lectura de textos para la vista previa, sin pantalla. */
class RecientesTest {
    private fun abierto(nombre: String, hora: Long) = Reciente("/t/$nombre", nombre, 1, 1, hora)
    private val lista = listOf(abierto("c", 300), abierto("b", 200), abierto("a", 100))

    @Test fun loUltimoVaPrimeroSinRepetirseYLoMasAntiguoSale() {
        val otraVez = Recientes.con(lista, abierto("a", 400), 500)
        assertEquals(listOf("a", "c", "b"), otraVez.map { it.nombre })
        assertEquals(400, otraVez.first().hora)
        assertEquals(listOf("d", "c", "b"), Recientes.con(lista, abierto("d", 400), 3).map { it.nombre })
    }

    @Test fun seReconoceLoQueEstaDentroDeUnaCarpetaOculta() {
        fun cadena(vararg nombres: String) = nombres.map { Elemento(it, it, esCarpeta = true) }
        assertEquals(true, Recientes.ocultoODentro(cadena("Interno", ".privada", "fotos", "a.jpg")))
        assertEquals(false, Recientes.ocultoODentro(cadena("Interno", "fotos", "a.jpg")))
        assertEquals("Un archivo oculto en una carpeta a la vista", true, Recientes.ocultoODentro(cadena("Interno", "fotos", ".a.jpg")))
    }

    @Test fun seQuitaLoAbiertoDesdeUnMomento() {
        assertEquals(listOf("a"), Recientes.sinDesde(lista, 200).map { it.nombre })
        assertEquals(lista, Recientes.sinDesde(lista, 301))
    }

    @Test fun elHistorialSigueALosArchivosQueCambianDeSitio() {
        val carpeta = Elemento("/t", "t", esCarpeta = true)
        val cambio = Cambio.Movido(Elemento("/otra/z", "z", esCarpeta = false), carpeta, "b")
        assertEquals(listOf("/t/c", "/otra/z", "/t/a"), Recientes.seguir(lista, cambio).map { it.id })
        assertEquals(listOf("c", "z", "a"), Recientes.seguir(lista, cambio).map { it.nombre })
    }

    @Test fun losTextosSeLeenConSusLetras() {
        assertEquals("año", Previa.descifrar("año".toByteArray(), completo = true))
        assertEquals("año", Previa.descifrar("año".toByteArray(Charsets.ISO_8859_1), completo = true))
        assertEquals("año", Previa.descifrar("año".toByteArray(Charsets.UTF_16), completo = true))
        assertNull("Binario", Previa.descifrar(byteArrayOf(80, 75, 3, 4, 0, 0), completo = true))
        val partido = "aaañ".toByteArray().dropLast(1).toByteArray()
        assertEquals("Con la última letra a medias", "aaa…", Previa.descifrar(partido, completo = false))
    }

    @Test fun medidasYDuraciones() {
        assertEquals(1000 to 500, Previa.encajar(4000, 2000, 1000))
        assertEquals("No se amplía", 40 to 20, Previa.encajar(40, 20, 1000))
        assertEquals("1:05", Previa.tiempo(65_000))
        assertEquals("1:00:01", Previa.tiempo(3_601_000))
    }
}
