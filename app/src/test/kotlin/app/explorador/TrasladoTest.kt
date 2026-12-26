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

    @Test fun diceLoQueSeHaAcabadoYLoQueSePuedeReintentar() {
        val foto = File(tablet, "foto.jpg").apply { writeText("hola") }
        val carpeta = carpetaConDosArchivos(tablet)
        val hechos = mutableListOf<String>()
        val falta = Elemento(File(tablet, "no-esta.txt").path, "no-esta.txt", esCarpeta = false)
        val sitio = Elemento.de(File(tablet, "destino").apply { mkdirs() })
        val resultado = Traslado { hechos += it.nombre }.transferir(listOf(Elemento.de(foto), falta), local, sitio, local, mover = false)
        assertEquals(listOf("foto.jpg"), hechos)
        assertEquals(sitio, resultado.fallos.single().destino)
        // Una carpeta dentro de sí misma fallará siempre.
        val dentro = Elemento.de(File(carpeta, "dentro"))
        assertEquals(null, Traslado().transferir(listOf(Elemento.de(carpeta)), local, dentro, local, mover = true).fallos.single().destino)
    }

    @Test fun moverALaNubeBorraElOriginalTrasComprobar() {
        val carpeta = carpetaConDosArchivos(tablet)
        val resultado = Traslado().transferir(listOf(Elemento.de(carpeta)), local, nube.raiz, nube, mover = true)
        assertEquals(emptyList<String>(), resultado.fallos.map { it.toString() })
        assertEquals("b", File(nube.carpeta, "Viaje/dentro/b.txt").readText())
        assertFalse(carpeta.exists())
    }

    @Test fun deUnaNubeAOtraPasaPorElDispositivoSinDejarNada() {
        val otra = NubeDePrueba(temporal.newFolder("otra"), temporal.newFolder("papelera2"), "otra:")
        carpetaConDosArchivos(nube.carpeta)
        val temporales = { File(System.getProperty("java.io.tmpdir")!!).list()!!.count { it.startsWith("paso") } }
        val antes = temporales()
        val viaje = nube.de(File(nube.carpeta, "Viaje"))
        val copia = Traslado().transferir(listOf(viaje), nube, otra.raiz, otra, mover = false)
        assertEquals(emptyList<String>(), copia.fallos.map { it.toString() })
        assertEquals("b", File(otra.carpeta, "Viaje/dentro/b.txt").readText())
        assertTrue(File(nube.carpeta, "Viaje/dentro/b.txt").exists())
        assertEquals(antes, temporales())
        // Si algo se pierde por el camino, el original se queda.
        nube.pierdeArchivos = true
        assertEquals(1, Traslado().transferir(listOf(viaje), nube, otra.raiz, otra, mover = true).fallos.size)
        assertTrue(File(nube.carpeta, "Viaje/dentro/b.txt").exists())
        nube.pierdeArchivos = false
        assertEquals(1, Traslado().transferir(listOf(viaje), nube, otra.raiz, otra, mover = true).hechos)
        assertFalse(File(nube.carpeta, "Viaje").exists())
    }

    @Test fun siLaSubidaQuedaIncompletaConservaElOriginalYLimpia() {
        val carpeta = carpetaConDosArchivos(tablet)
        nube.pierdeArchivos = true
        val resultado = Traslado().transferir(listOf(Elemento.de(carpeta)), local, nube.raiz, nube, mover = true)
        assertEquals(0, resultado.hechos)
        assertEquals(1, resultado.fallos.map { it.toString() }.size)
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
        assertEquals(setOf("nota.txt", "nota (2).txt"), enLaTablet().toSet())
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
        assertEquals(0, enLaTablet().size)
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
        assertEquals(1, resultado.fallos.map { it.toString() }.size)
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
        val traslado = Traslado(object : GuiaAutomatica() {
            override val cancelado get() = nube.carpeta.list()!!.isNotEmpty()
        })
        val resultado = traslado.transferir(notas.map(Elemento::de), local, nube.raiz, nube, mover = true)
        assertTrue(resultado.cancelado)
        assertEquals(1, resultado.hechos)
        assertEquals(listOf("2.txt", "3.txt"), enLaTablet().sorted())
    }

    @Test fun losNombresDeLaNubeNoSalenDeLaCarpetaDeDestino() {
        assertEquals("_", nombreValido(".."))
        assertEquals(".._.._datos", nombreValido("../../datos"))
        assertEquals("10_30 acta_.txt", nombreValido("10:30 acta?.txt"))
        assertEquals("niño.txt", nombreValido("niño.txt"))
    }

    @Test fun reemplazarEnLaNubeConservaElAntiguoEnSuPapelera() {
        File(nube.carpeta, "nota.txt").writeText("vieja")
        val nota = File(tablet, "nota.txt").apply { writeText("nueva") }
        val resultado = Traslado(Contesta(Decision.REEMPLAZAR)).transferir(listOf(Elemento.de(nota)), local, nube.raiz, nube, mover = false)
        assertEquals(emptyList<Fallo>(), resultado.fallos)
        assertEquals("nueva", File(nube.carpeta, "nota.txt").readText())
        assertEquals(listOf("nota.txt"), nube.carpeta.list()!!.toList())
        assertEquals("vieja", File(nube.papelera, "nota.txt").readText())
    }

    @Test fun siFallaLaSubidaNoSePierdeLoQueSeIbaAReemplazar() {
        File(nube.carpeta, "nota.txt").writeText("vieja")
        val nota = File(tablet, "nota.txt").apply { writeText("nueva") }
        nube.pierdeArchivos = true
        val resultado = Traslado(Contesta(Decision.REEMPLAZAR)).transferir(listOf(Elemento.de(nota)), local, nube.raiz, nube, mover = true)
        assertEquals(1, resultado.fallos.size)
        assertEquals("vieja", File(nube.carpeta, "nota.txt").readText())
        assertTrue(nota.exists())
    }

    @Test fun deshacerUnaBajadaLaSacaDeLaPapeleraDeLaNube() {
        val nota = File(nube.carpeta, "nota.txt").apply { writeText("n") }
        val resultado = Traslado().transferir(listOf(nube.de(nota)), nube, local.raiz, local, mover = true)
        val vuelta = Edicion(listOf(local, nube)).deshacer(resultado.cambios)
        assertEquals(emptyList<Fallo>(), vuelta.fallos)
        assertEquals("n", nota.readText())
        assertEquals(emptyList<String>(), enLaTablet().toList())
    }

    @Test fun deshacerUnaSubidaTraeDeVueltaElArchivo() {
        val nota = File(tablet, "nota.txt").apply { writeText("n") }
        val resultado = Traslado().transferir(listOf(Elemento.de(nota)), local, nube.raiz, nube, mover = true)
        assertFalse(nota.exists())
        val vuelta = Edicion(listOf(local, nube)).deshacer(resultado.cambios)
        assertEquals(emptyList<Fallo>(), vuelta.fallos)
        assertEquals("n", nota.readText())
        assertEquals(0, nube.carpeta.list()!!.size)
    }

    private class Contesta(private val decision: Decision) : GuiaAutomatica() {
        override fun preguntar(conflicto: Conflicto) = Respuesta(decision, paraTodos = false)
    }

    /** Sin la carpeta oculta de la papelera, que debe estar siempre sin copias a medias. */
    private fun enLaTablet(): Array<String> {
        assertEquals(0, File(tablet, "${Papelera.CARPETA}/parcial").list().orEmpty().size)
        return tablet.list()!!.filter { it != Papelera.CARPETA }.toTypedArray()
    }

    private fun carpetaConDosArchivos(donde: File) = File(donde, "Viaje").apply {
        File(this, "dentro").mkdirs()
        File(this, "a.txt").writeText("a")
        File(this, "dentro/b.txt").writeText("b")
    }

    /** Una nube que en realidad es una carpeta. */
    private class NubeDePrueba(val carpeta: File, val papelera: File, val prefijo: String = "nube:") : UnidadNube {
        var pierdeArchivos = false
        var espacio = Long.MAX_VALUE

        override val nombre = "Nube"
        override val raiz = Elemento(prefijo, nombre, esCarpeta = true)
        override val extraible = false

        fun de(archivo: File) = if (archivo == carpeta) raiz else
            Elemento(prefijo + archivo.relativeTo(carpeta).path, archivo.name, archivo.isDirectory, archivo.length())

        private fun archivo(elemento: Elemento) =
            elemento.id.removePrefix(prefijo).let { if (it.isEmpty()) carpeta else File(carpeta, it) }

        override fun contiene(id: String) = id.startsWith(prefijo)
        override fun elemento(id: String) = File(carpeta, id.removePrefix(prefijo)).takeIf { it.exists() }?.let(::de)
        override fun listar(carpeta: Elemento) = archivo(carpeta).listFiles()!!.map(::de)
        override fun padre(elemento: Elemento) = if (elemento == raiz) null else de(archivo(elemento).parentFile!!)
        override fun libre(carpeta: Elemento) = espacio
        override fun contenido(elemento: Elemento) =
            archivo(elemento).walkTopDown().filter { it.isFile }.toList().let { Contenido(it.size, it.sumOf(File::length)) }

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

        override fun copiar(origen: Elemento, destino: Elemento, nombre: String): Elemento {
            val copia = File(archivo(destino), nombre)
            copiar(archivo(origen), copia)
            return de(copia)
        }

        override fun mover(origen: Elemento, destino: Elemento, nombre: String): Elemento {
            val nuevo = File(archivo(destino), nombre)
            check(!nuevo.exists() && archivo(origen).renameTo(nuevo))
            return de(nuevo)
        }

        override fun renombrar(elemento: Elemento, nombre: String) = mover(elemento, padre(elemento)!!, nombre)

        override fun crearCarpeta(padre: Elemento, nombre: String) = de(File(archivo(padre), nombre).apply { check(mkdir()) })

        /** La papelera está al lado de la carpeta: «nube:../papelera/…». */
        override fun aPapelera(elemento: Elemento): Borrado {
            val guardado = File(papelera, elemento.nombre)
            check(archivo(elemento).renameTo(guardado))
            return Borrado(de(guardado), padre(elemento)!!, elemento.nombre)
        }

        override fun restaurar(borrado: Borrado) = mover(borrado.guardado, borrado.carpeta, borrado.nombre)

        override fun borrar(elemento: Elemento) = check(archivo(elemento).deleteRecursively())

        override fun pausar(pausa: Boolean) = Unit
    }
}
