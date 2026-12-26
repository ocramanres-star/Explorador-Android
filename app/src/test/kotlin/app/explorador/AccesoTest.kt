package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class AccesoTest {
    @get:Rule val temporal = TemporaryFolder()
    private lateinit var tablet: File
    private lateinit var tarjeta: File
    private lateinit var unidades: List<Unidad>
    private lateinit var edicion: Edicion

    @Before fun preparar() {
        tablet = temporal.newFolder("tablet")
        tarjeta = temporal.newFolder("tarjeta")
        val reales = listOf(UnidadLocal("Interno", tablet, extraible = false), UnidadLocal("Tarjeta", tarjeta, extraible = true))
        unidades = reales + UnidadPapelera(reales)
        edicion = Edicion(unidades)
    }

    private fun carpeta(ruta: String, raiz: File = tablet) = File(raiz, ruta).apply { mkdirs() }
    private fun archivo(ruta: String, raiz: File = tablet) = File(raiz, ruta).apply { parentFile!!.mkdirs(); writeText(ruta) }
    private fun crear(destinos: List<File>, donde: File) = edicion.crearAccesos(destinos.map(Elemento::de), Elemento.de(donde), temporal.root)
    private fun llevaA(acceso: File) = Acceso.buscar(Acceso.leer(acceso), Elemento.de(acceso), unidades)?.id

    @Test fun seEscribeYSeLeeIgual() {
        val destinos = listOf(
            Acceso.Destino("/storage/emulated/0/Año\\nuevo\ty más", "ñ\tn", esCarpeta = true, relativa = "../x"),
            Acceso.Destino("mega:abc", "foto.jpg", esCarpeta = false),
        )
        destinos.forEach { assertEquals(it, Acceso.leer(Acceso.escribir(it))) }
        listOf("", "hola", Acceso.escribir(destinos[0]).lines().first()).forEach { malo ->
            assertThrows(IOException::class.java) { Acceso.leer(malo) }
        }
    }

    @Test fun variosEnUnaCarpetaSinPisarNadaYSeDeshacen() {
        val (foto, musica) = archivo("fotos/a.jpg") to carpeta("Música")
        val sitio = carpeta("accesos")
        val primero = crear(listOf(foto, musica), sitio)
        assertEquals(emptyList<Fallo>(), primero.fallos)
        crear(listOf(foto), sitio)
        assertEquals(
            setOf("a.jpg - Acceso directo.acceso", "a.jpg - Acceso directo (2).acceso", "Música - Acceso directo.acceso"), sitio.list()!!.toSet(),
        )
        assertEquals(foto.path, llevaA(File(sitio, "a.jpg - Acceso directo.acceso")))
        assertEquals(musica.path, llevaA(File(sitio, "Música - Acceso directo.acceso")))
        assertTrue(Acceso.conocido(Elemento.de(File(sitio, "Música - Acceso directo.acceso")))!!.esCarpeta)
        edicion.deshacer(primero.cambios)
        assertEquals(listOf("a.jpg - Acceso directo (2).acceso"), sitio.list()!!.toList())
        assertTrue("El original sigue", foto.exists() && musica.exists())
    }

    @Test fun sigueFuncionandoSiSeMuevenLosDosJuntos() {
        val foto = archivo("viaje/fotos/a.jpg")
        crear(listOf(foto), carpeta("viaje/accesos"))
        carpeta("otra")
        assertTrue(File(tablet, "viaje").renameTo(File(tablet, "otra/viaje")))
        assertEquals(File(tablet, "otra/viaje/fotos/a.jpg").path, llevaA(File(tablet, "otra/viaje/accesos/a.jpg - Acceso directo.acceso")))
    }

    @Test fun distingueElDestinoEliminadoDelQueNoEstaConectado() {
        val (cerca, lejos) = archivo("a.txt") to archivo("b.txt", tarjeta)
        val sitio = carpeta("accesos")
        crear(listOf(cerca, lejos), sitio)
        cerca.delete()
        assertNull(llevaA(File(sitio, "a.txt - Acceso directo.acceso")))
        val aLaTarjeta = File(sitio, "b.txt - Acceso directo.acceso")
        assertNull("De otra unidad no hay ruta relativa", Acceso.leer(aLaTarjeta).relativa)
        assertEquals(lejos.path, llevaA(aLaTarjeta))
        assertThrows(IOException::class.java) { Acceso.buscar(Acceso.leer(aLaTarjeta), Elemento.de(aLaTarjeta), unidades.take(1)) }
    }

    @Test fun elNombreCabeYLaExtensionNoSeVe() {
        val largo = Elemento("/x", "ñ😀".repeat(60), esCarpeta = true)
        val nombre = Acceso.nombreDe(largo)
        assertTrue(nombre.toByteArray().size < 250)
        assertFalse("No parte un emoji", nombre.contains('?') || Character.isHighSurrogate(nombre.substringBefore(" - ").last()))
        val acceso = Elemento("/y", "a.jpg - Acceso directo.acceso", esCarpeta = false)
        assertEquals("a.jpg - Acceso directo", Tipos.nombreVisible(acceso, conExtension = true))
        assertEquals("Acceso directo", Tipos.descripcion(acceso))
    }
}
