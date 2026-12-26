package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.pow

class ExplorarTest {
    @Test fun averiguaQueHayEnUnArchivoSinTipo() {
        fun tipos(porNombre: String, vararg bytes: Int) = TipoReal.paraAbrir(porNombre, ByteArray(bytes.size) { bytes[it].toByte() }, completo = true)
        fun tipos(porNombre: String, texto: String) = TipoReal.paraAbrir(porNombre, texto.toByteArray(), completo = true)
        val nada = TipoReal.DESCONOCIDO
        assertEquals(listOf("text/plain"), tipos(nada, "hola"))
        assertEquals(listOf("application/pdf"), tipos(nada, "%PDF-1.7"))
        assertEquals(listOf("image/jpeg"), tipos(nada, 0xFF, 0xD8, 0xFF, 0xE0, 0))
        assertEquals(listOf(nada), tipos(nada, 1, 0, 2))
        // El nombre manda, y un texto se puede abrir siempre como texto.
        assertEquals(listOf("text/markdown", "text/plain"), tipos("text/markdown", "# Hola"))
        assertEquals(listOf("application/vnd.android.package-archive"), tipos("application/vnd.android.package-archive", "PK\u0003\u0004"))
    }

    @get:Rule val temporal = TemporaryFolder()

    private fun archivo(nombre: String, tamano: Long = 0, modificado: Long = 0) =
        Elemento("/x/$nombre", nombre, esCarpeta = false, tamano, modificado)

    private fun carpeta(nombre: String) = Elemento("/x/$nombre", nombre, esCarpeta = true)

    private fun nombres(orden: Orden, vararg elementos: Elemento) = orden.aplicar(elementos.toList()).map { it.nombre }

    // ---- Orden ----

    @Test fun ordenaPorNombreComoWindows() {
        assertEquals(
            listOf("Zeta", "001.txt", "Árbol.txt", "barco.txt", "Nota 2.txt", "nota 10.txt"),
            nombres(
                Orden(), archivo("nota 10.txt"), archivo("barco.txt"), archivo("Nota 2.txt"),
                archivo("Árbol.txt"), archivo("001.txt"), carpeta("Zeta"),
            ),
        )
    }

    @Test fun lasCarpetasVanPrimeroTambienEnDescendente() {
        val orden = Orden(Criterio.TAMANO, descendente = true)
        assertEquals(listOf("c", "grande", "chico"), nombres(orden, archivo("chico", 1), archivo("grande", 9), carpeta("c")))
    }

    @Test fun pulsarOtraVezLaColumnaInvierte() {
        assertEquals(Orden(Criterio.FECHA), Orden().pulsar(Criterio.FECHA))
        assertEquals(Orden(Criterio.FECHA, true), Orden(Criterio.FECHA).pulsar(Criterio.FECHA))
        assertEquals(Orden(Criterio.FECHA), Orden(Criterio.FECHA, true).pulsar(Criterio.FECHA))
    }

    // ---- Selección ----

    private val lista = ('a'..'h').toList()

    @Test fun tocarVaSumando() {
        val s = Seleccion<Char>()
        s.toque('b'); s.toque('d')
        assertEquals(listOf('b', 'd'), s.elementos)
        s.toque('b')
        assertEquals(listOf('d'), s.elementos)
    }

    @Test fun mantenerPulsadoOtroMarcaElIntervalo() {
        val s = Seleccion<Char>()
        s.toque('f')
        assertFalse(s.pulsacionLarga('c', lista))
        assertEquals(setOf('c', 'd', 'e', 'f'), s.elementos.toSet())
        assertTrue("Sobre algo ya marcado, arrastra", s.pulsacionLarga('d', lista))
        assertEquals(4, s.cantidad)
    }

    @Test fun mantenerPulsadoSinSeleccionArrastra() {
        val s = Seleccion<Char>()
        assertTrue(s.pulsacionLarga('c', lista))
        assertEquals(listOf('c'), s.elementos)
    }

    @Test fun elRatonSigueAWindows() {
        val s = Seleccion<Char>()
        s.clic('b', lista, ctrl = false, mayus = false)
        s.clic('d', lista, ctrl = false, mayus = true)
        assertEquals(setOf('b', 'c', 'd'), s.elementos.toSet())
        s.clic('g', lista, ctrl = true, mayus = false)
        s.clic('h', lista, ctrl = true, mayus = true)
        assertEquals(setOf('b', 'c', 'd', 'g', 'h'), s.elementos.toSet())
        s.clic('a', lista, ctrl = false, mayus = false)
        assertEquals(listOf('a'), s.elementos)
    }

    @Test fun loQueDesapareceDejaDeEstarMarcado() {
        val s = Seleccion<Char>()
        s.toque('b'); s.toque('c')
        s.conservar(listOf('a', 'b'))
        assertEquals(listOf('b'), s.elementos)
    }

    // ---- Historial, nombres y direcciones ----

    @Test fun atrasYAdelante() {
        val h = Historial<String>()
        assertNull(h.retroceder("a"))
        h.salirDe("a"); h.salirDe("b")
        assertEquals("b", h.retroceder("c"))
        assertEquals("c", h.avanzar("b"))
        h.retroceder("c")
        h.salirDe("b")
        assertNull("Ir a otro sitio olvida lo de adelante", h.avanzar("z"))
    }

    @Test fun ocultaSoloLaExtension() {
        assertEquals("informe.final", Tipos.nombreVisible(archivo("informe.final.pdf"), conExtension = false))
        assertEquals(".nomedia", Tipos.nombreVisible(archivo(".nomedia"), conExtension = false))
        assertEquals("v1.0", Tipos.nombreVisible(carpeta("v1.0"), conExtension = false))
    }

    @Test fun buscaLaDireccionEscrita() {
        val raiz = temporal.newFolder("disco")
        val nota = File(raiz, "Documentos/Casa/nota.txt").apply { parentFile!!.mkdirs(); writeText("x") }
        val unidades = listOf(UnidadLocal("Interno", raiz, extraible = false))
        for (escrito in listOf("Interno/Documentos/Casa/nota.txt", " interno\\documentos\\CASA\\nota.txt ", nota.path)) {
            assertEquals(escrito, nota.path, Unidades.buscar(unidades, escrito)?.id)
        }
        assertEquals(raiz.path, Unidades.buscar(unidades, "Interno")?.id)
        assertNull(Unidades.buscar(unidades, "Interno/no existe"))
        assertNull(Unidades.buscar(unidades, "${raiz.path}/../fuera"))
        assertNull(Unidades.buscar(unidades, ""))
    }

    // ---- Tema ----

    /** Contraste mínimo de la norma WCAG para texto normal: 4,5. */
    @Test fun elTextoSeLeeEnLosDosTemas() {
        for (tema in listOf(Tema.CLARO, Tema.OSCURO) + Temas.incluidos.map { it.tema }) {
            val fondos = listOf(tema.fondoPanel, tema.fondoLista, tema.fondoCampo, tema.sobre, tema.seleccion, tema.destino, tema.fondoVentana)
            for (fondo in fondos) assertContraste(tema.texto, fondo)
            for (fondo in listOf(tema.fondoPanel, tema.fondoLista, tema.fondoVentana, tema.sobre, tema.seleccion)) {
                assertContraste(tema.textoSecundario, fondo)
            }
            assertContraste(tema.acento, tema.fondoPanel)
        }
        Familia.entries.forEach { assertContraste(0xFFFFFFFF.toInt(), it.color) }
    }

    private fun assertContraste(a: Int, b: Int) {
        fun luz(color: Int): Double {
            val (r, g, z) = listOf(16, 8, 0).map { (color shr it and 0xFF) / 255.0 }
                .map { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
            return 0.2126 * r + 0.7152 * g + 0.0722 * z
        }
        val (menor, mayor) = listOf(luz(a), luz(b)).sorted()
        val contraste = (mayor + 0.05) / (menor + 0.05)
        assertTrue("%08X sobre %08X: %.2f".format(a, b, contraste), contraste >= 4.5)
    }
}
