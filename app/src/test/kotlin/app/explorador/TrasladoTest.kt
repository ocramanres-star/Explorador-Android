package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class TrasladoTest {
    @get:Rule val temporal = TemporaryFolder()

    private lateinit var tablet: File
    private lateinit var local: UnidadLocal
    private lateinit var nube: NubeDePrueba

    @Before fun preparar() {
        tablet = temporal.newFolder("tablet")
        local = UnidadLocal("Interno", tablet, extraible = false)
        nube = NubeDePrueba(temporal.newFolder("nube"), temporal.newFolder("papelera"))
    }

    @Test fun subirCopiaYConservaElOriginal() {
        val foto = File(tablet, "foto.jpg").apply { writeText("hola") }
        val resultado = Traslado().transferir(listOf(Elemento.de(foto)), local, nube.raiz, nube, mover = false)
        assertEquals(1, resultado.hechos)
        assertEquals("hola", File(nube.carpeta, "foto.jpg").readText())
        assertTrue(foto.exists())
    }

    @Test fun moverALaNubeBorraElOriginalTrasComprobar() {
        val carpeta = carpetaConDosArchivos(tablet)
        val resultado = Traslado().transferir(listOf(Elemento.de(carpeta)), local, nube.raiz, nube, mover = true)
        assertEquals(emptyList<String>(), resultado.errores)
        assertEquals("b", File(nube.carpeta, "Viaje/dentro/b.txt").readText())
        assertFalse(carpeta.exists())
    }

    @Test fun siLaSubidaQuedaIncompletaConservaElOriginalYLimpia() {
        val carpeta = carpetaConDosArchivos(tablet)
        nube.pierdeArchivos = true
        val resultado = Traslado().transferir(listOf(Elemento.de(carpeta)), local, nube.raiz, nube, mover = true)
        assertEquals(0, resultado.hechos)
        assertEquals(1, resultado.errores.size)
        assertTrue(File(carpeta, "dentro/b.txt").exists())
        assertFalse(File(nube.carpeta, "Viaje").exists())
    }

    @Test fun subirNoSobrescribe() {
        File(nube.carpeta, "nota.txt").writeText("vieja")
        val nota = File(tablet, "nota.txt").apply { writeText("nueva") }
        Traslado().transferir(listOf(Elemento.de(nota)), local, nube.raiz, nube, mover = false)
        assertEquals("vieja", File(nube.carpeta, "nota.txt").readText())
        assertEquals("nueva", File(nube.carpeta, "nota (2).txt").readText())
    }

    @Test fun bajarNoSobrescribeNiDejaRestos() {
        File(tablet, "nota.txt").writeText("vieja")
        val nota = File(nube.carpeta, "nota.txt").apply { writeText("nueva") }
        val resultado = Traslado().transferir(listOf(nube.de(nota)), nube, local.raiz, local, mover = false)
        assertEquals(1, resultado.hechos)
        assertEquals(setOf("nota.txt", "nota (2).txt"), tablet.list()!!.toSet())
        assertEquals("nueva", File(tablet, "nota (2).txt").readText())
        assertTrue(nota.exists())
    }

    @Test fun moverDesdeLaNubeEnviaElOriginalALaPapelera() {
        val nota = File(nube.carpeta, "nota.txt").apply { writeText("n") }
        Traslado().transferir(listOf(nube.de(nota)), nube, local.raiz, local, mover = true)
        assertTrue(File(tablet, "nota.txt").exists())
        assertFalse(nota.exists())
        assertTrue(File(nube.papelera, "nota.txt").exists())
    }

    @Test fun siLaDescargaQuedaIncompletaNoTocaNada() {
        val carpeta = carpetaConDosArchivos(nube.carpeta)
        nube.pierdeArchivos = true
        val resultado = Traslado().transferir(listOf(nube.de(carpeta)), nube, local.raiz, local, mover = true)
        assertEquals(0, resultado.hechos)
        assertTrue(File(carpeta, "dentro/b.txt").exists())
        assertEquals(0, tablet.list()!!.size)
    }

    @Test fun dentroDeLaNubeMueveSinDescargar() {
        val nota = File(nube.carpeta, "nota.txt").apply { writeText("n") }
        val destino = File(nube.carpeta, "Destino").apply { mkdir() }
        val resultado = Traslado().transferir(listOf(nube.de(nota)), nube, nube.de(destino), nube, mover = true)
        assertEquals(1, resultado.hechos)
        assertTrue(File(destino, "nota.txt").exists())
        assertEquals(0L, resultado.bytesCopiados)
    }

    @Test fun noMeteUnaCarpetaDentroDeSiMisma() {
        val carpeta = carpetaConDosArchivos(nube.carpeta)
        val dentro = nube.de(File(carpeta, "dentro"))
        val resultado = Traslado().transferir(listOf(nube.de(carpeta)), nube, dentro, nube, mover = true)
        assertEquals(1, resultado.errores.size)
        assertTrue(File(carpeta, "dentro/b.txt").exists())
    }

    @Test fun sinEspacioNoEmpieza() {
        nube.espacio = 2
        val nota = File(tablet, "nota.txt").apply { writeText("larga") }
        val resultado = Traslado().transferir(listOf(Elemento.de(nota)), local, nube.raiz, nube, mover = true)
        assertEquals(0, resultado.hechos)
        assertTrue(nota.exists())
        assertEquals(0, nube.carpeta.list()!!.size)
    }

    @Test fun cancelarSePuedeEntreArchivos() {
        val notas = (1..3).map { File(tablet, "$it.txt").apply { writeText("x") } }
        val traslado = Traslado(cancelado = { nube.carpeta.list()!!.isNotEmpty() })
        val resultado = traslado.transferir(notas.map(Elemento::de), local, nube.raiz, nube, mover = true)
        assertTrue(resultado.cancelado)
        assertEquals(1, resultado.hechos)
        assertEquals(listOf("2.txt", "3.txt"), tablet.list()!!.sorted())
    }

    @Test fun losNombresDeLaNubeNoSalenDeLaCarpetaDeDestino() {
        assertEquals("_", Traslado.nombreValido(".."))
        assertEquals(".._.._datos", Traslado.nombreValido("../../datos"))
        assertEquals("10_30 acta_.txt", Traslado.nombreValido("10:30 acta?.txt"))
        assertEquals("niño.txt", Traslado.nombreValido("niño.txt"))
    }

    private fun carpetaConDosArchivos(donde: File) = File(donde, "Viaje").apply {
        File(this, "dentro").mkdirs()
        File(this, "a.txt").writeText("a")
        File(this, "dentro/b.txt").writeText("b")
    }

    /** Una nube que en realidad es una carpeta. */
    private class NubeDePrueba(val carpeta: File, val papelera: File) : UnidadNube {
        var pierdeArchivos = false
        var espacio = Long.MAX_VALUE

        override val nombre = "Nube"
        override val raiz = Elemento("nube:", nombre, esCarpeta = true)
        override val extraible = false

        fun de(archivo: File) = if (archivo == carpeta) raiz else
            Elemento("nube:" + archivo.relativeTo(carpeta).path, archivo.name, archivo.isDirectory, archivo.length())

        private fun archivo(elemento: Elemento) =
            elemento.id.removePrefix("nube:").let { if (it.isEmpty()) carpeta else File(carpeta, it) }

        override fun contiene(id: String) = id.startsWith("nube:")
        override fun elemento(id: String) = de(File(carpeta, id.removePrefix("nube:")))
        override fun listar(carpeta: Elemento) = archivo(carpeta).listFiles()!!.map(::de)
        override fun padre(elemento: Elemento) = if (elemento == raiz) null else de(archivo(elemento).parentFile!!)
        override fun libre(carpeta: Elemento) = espacio
        override fun contenido(elemento: Elemento) = Traslado.contenido(archivo(elemento))

        private fun copiar(origen: File, copia: File) {
            origen.copyRecursively(copia)
            if (pierdeArchivos) copia.walkBottomUp().first { it.isFile }.delete()
        }

        override fun descargar(origen: Elemento, carpeta: File, nombre: String, control: Control) =
            copiar(archivo(origen), File(carpeta, nombre))

        override fun subir(origen: File, destino: Elemento, nombre: String, control: Control): Elemento {
            val copia = File(archivo(destino), nombre)
            if (copia.exists()) throw IOException("ya existe")
            copiar(origen, copia)
            return de(copia)
        }

        override fun copiar(origen: Elemento, destino: Elemento, nombre: String) =
            copiar(archivo(origen), File(archivo(destino), nombre))

        override fun mover(origen: Elemento, destino: Elemento, nombre: String) {
            check(archivo(origen).renameTo(File(archivo(destino), nombre)))
        }

        override fun aPapelera(elemento: Elemento) {
            check(archivo(elemento).renameTo(File(papelera, elemento.nombre)))
        }
    }
}
