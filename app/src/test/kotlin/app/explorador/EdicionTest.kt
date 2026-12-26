package app.explorador

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Copiar, mover, eliminar y deshacer con una tablet y una tarjeta de mentira. */
class EdicionTest {
    @get:Rule val temporal = TemporaryFolder()
    private lateinit var tablet: File
    private lateinit var tarjeta: File
    private lateinit var interna: UnidadLocal
    private lateinit var externa: UnidadLocal
    private lateinit var edicion: Edicion

    @Before fun preparar() {
        tablet = temporal.newFolder("tablet")
        tarjeta = temporal.newFolder("tarjeta")
        interna = UnidadLocal("Interno", tablet, extraible = false)
        externa = UnidadLocal("Tarjeta", tarjeta, extraible = true)
        edicion = Edicion(listOf(interna, externa, UnidadPapelera(listOf(interna, externa))))
    }

    @After fun sinRestos() {
        for (raiz in listOf(tablet, tarjeta)) {
            assertEquals("Copias a medias", 0, File(raiz, "${Papelera.CARPETA}/parcial").list().orEmpty().size)
        }
    }

    // ---- Copiar y mover ----

    @Test fun copiarConservaElOriginalYLaFecha() {
        val a = archivo("origen/a.txt").apply { setLastModified(1_600_000_000_000) }
        val r = copiar(a, carpeta("destino"))
        assertEquals(1, r.hechos)
        assertTrue(a.exists())
        assertEquals("origen/a.txt", File(tablet, "destino/a.txt").readText())
        assertEquals(1_600_000_000_000, File(tablet, "destino/a.txt").lastModified())
    }

    @Test fun mueveCarpetasEntreUnidadesYLasDevuelve() {
        archivo("c/sub/x.txt")
        val antes = foto()
        val r = mover(File(tablet, "c"), tarjeta)
        assertEquals(emptyList<Fallo>(), r.fallos)
        assertFalse(File(tablet, "c").exists())
        assertEquals("c/sub/x.txt", File(tarjeta, "c/sub/x.txt").readText())
        deshacerYRehacer(r, antes)
    }

    @Test fun vaciarLaPapeleraSoloBorraLoQueHayEnElla() {
        val (a, b) = archivo("a.txt") to archivo("b.txt")
        edicion.aPapelera(listOf(Elemento.de(a)))
        assertEquals(1, interna.papelera.listar().size)
        assertTrue(interna.papelera.ocupa() > 0)
        interna.papelera.vaciar()
        assertEquals(0, interna.papelera.listar().size)
        edicion.aPapelera(listOf(Elemento.de(archivo("c.txt"))))
        interna.papelera.quitarDelTodo()
        assertEquals(listOf("b.txt"), tablet.list()!!.toList())
        assertEquals("b.txt", b.readText())
        interna.papelera.quitarDelTodo()
    }

    @Test fun cambiaNombresQueSePisanEntreSi() {
        val archivos = listOf("1", "2", "3").map { archivo("n/$it.txt", it) }
        val antes = foto()
        val r = edicion.renombrar(archivos.map(Elemento::de), listOf("2.txt", "3.txt", "1.txt"))
        assertEquals(emptyList<Fallo>(), r.fallos)
        assertEquals(3, r.hechos)
        assertEquals(listOf("3", "1", "2"), listOf("1", "2", "3").map { File(tablet, "n/$it.txt").readText() })
        assertEquals(3, File(tablet, "n").list()!!.size)
        deshacerYRehacer(r, antes)
    }

    @Test fun siUnNombreNoSePuedePonerSeQuedaConElQueTenia() {
        val archivos = listOf("1", "2").map { archivo("n/$it.txt", it) }
        File(tablet, "n/2.txt").delete()
        archivo("n/9.txt", "9")
        val r = edicion.renombrar(archivos.map(Elemento::de), listOf("2.txt", "9.txt"))
        assertEquals("«2» ya no estaba", 1, r.fallos.size)
        assertEquals(setOf("2.txt", "9.txt"), File(tablet, "n").list()!!.toSet())
        assertEquals("9", File(tablet, "n/9.txt").readText())
    }

    @Test fun conservarAmbosNoTocaElQueEstaba() {
        archivo("destino/a.txt", "antiguo")
        val destino = File(tablet, "destino")
        copiar(archivo("a.txt", "nuevo"), destino)
        mover(archivo("a.txt", "nuevo"), destino)
        assertEquals("antiguo", File(destino, "a.txt").readText())
        assertEquals("nuevo", File(destino, "a (2).txt").readText())
        assertEquals("nuevo", File(destino, "a (3).txt").readText())
    }

    @Test fun reemplazarGuardaElAnteriorEnLaPapelera() {
        for (mover in listOf(false, true)) {
            for (raiz in listOf(tablet, tarjeta)) {
                val destino = File(raiz, "destino$mover").apply { mkdirs() }
                File(destino, "a.txt").writeText("antiguo")
                val a = archivo("a.txt", "nuevo")
                val antes = foto()
                val r = transferir(listOf(a), destino, mover, Contesta(Decision.REEMPLAZAR))
                assertEquals("nuevo", File(destino, "a.txt").readText())
                assertEquals(listOf("a.txt"), destino.list()!!.toList())
                deshacerYRehacer(r, antes)
            }
        }
    }

    @Test fun omitirNoHaceNada() {
        archivo("destino/a.txt", "antiguo")
        val a = archivo("a.txt", "nuevo")
        val antes = foto()
        val r = transferir(listOf(a), File(tablet, "destino"), mover = true, Contesta(Decision.OMITIR))
        assertEquals(0, r.hechos)
        assertEquals(0, r.cambios.size)
        assertEquals(antes, foto())
    }

    @Test fun combinarCarpetasSoloPreguntaPorLosArchivosRepetidos() {
        for (mover in listOf(false, true)) {
            for (raiz in listOf(tablet, tarjeta)) {
                val destino = File(raiz, "destino$mover").apply { mkdirs() }
                File(destino, "Viaje/dentro").mkdirs()
                File(destino, "Viaje/a.txt").writeText("antiguo")
                archivo("Viaje/a.txt", "nuevo")
                archivo("Viaje/b.txt", "b")
                archivo("Viaje/dentro/c.txt", "c")
                archivo("Viaje/otra/d.txt", "d")
                val antes = foto()
                val guia = Contesta(Decision.COMBINAR, Decision.REEMPLAZAR)
                val r = transferir(listOf(File(tablet, "Viaje")), destino, mover, guia)
                assertEquals(emptyList<Fallo>(), r.fallos)
                assertEquals(listOf("Viaje", "a.txt", "dentro"), guia.preguntas.sorted())
                assertEquals("nuevo", File(destino, "Viaje/a.txt").readText())
                assertEquals("c", File(destino, "Viaje/dentro/c.txt").readText())
                assertEquals("d", File(destino, "Viaje/otra/d.txt").readText())
                assertEquals(!mover, File(tablet, "Viaje").exists())
                deshacerYRehacer(r, antes)
                File(tablet, "Viaje").deleteRecursively()
            }
        }
    }

    @Test fun laRespuestaParaTodosNoSeRepite() {
        val varios = (1..3).map { archivo("destino/$it.txt", "antiguo"); archivo("$it.txt", "nuevo") }
        val guia = Contesta(Decision.REEMPLAZAR, paraTodos = true)
        transferir(varios, File(tablet, "destino"), mover = false, guia)
        assertEquals(listOf("1.txt"), guia.preguntas)
        (1..3).forEach { assertEquals("nuevo", File(tablet, "destino/$it.txt").readText()) }
    }

    @Test fun unaCarpetaNoPuedeReemplazarAUnArchivo() {
        assertNull(Conflicto(Elemento("/a", "x", esCarpeta = true), Elemento("/b", "x", esCarpeta = false)).alternativa)
    }

    @Test fun cancelarNoDejaRestosNiBorraElOriginal() {
        val datos = ByteArray(3 shl 20) { it.toByte() }
        val a = File(tablet, "a.bin").apply { writeBytes(datos) }
        val guia = object : GuiaAutomatica() {
            var parar = false
            override val cancelado get() = parar
            override fun progreso(hecho: Long, total: Long) {
                if (hecho > 0) parar = true
            }
        }
        val r = transferir(listOf(a), tarjeta, mover = true, guia)
        assertTrue(r.cancelado)
        assertArrayEquals(datos, a.readBytes())
        assertEquals(emptyList<String>(), externa.listar(externa.raiz).map { it.nombre })
    }

    @Test fun noMeteUnaCarpetaDentroDeSiMisma() {
        val dentro = File(tablet, "c/d").apply { mkdirs() }
        val r = mover(File(tablet, "c"), dentro)
        assertEquals(1, r.fallos.size)
        assertTrue(dentro.isDirectory)
    }

    @Test fun enSuPropiaCarpetaMoverNoHaceNadaYCopiarDuplica() {
        val a = archivo("c/a.txt")
        val guia = Contesta(Decision.CANCELAR)
        transferir(listOf(a), a.parentFile!!, mover = true, guia)
        assertEquals(listOf("a.txt"), a.parentFile!!.list()!!.toList())
        transferir(listOf(a), a.parentFile!!, mover = false, guia)
        assertEquals(listOf("a (2).txt", "a.txt"), a.parentFile!!.list()!!.sorted())
        assertEquals("No hay nada que preguntar", 0, guia.preguntas.size)
    }

    @Test fun unFalloNoDetieneALosDemas() {
        val a = archivo("a.txt")
        val b = archivo("b.txt")
        val lista = listOf(Elemento.de(a), Elemento(File(tablet, "no.txt").path, "no.txt", false), Elemento.de(b))
        val r = Traslado().transferir(lista, interna, Elemento.de(tarjeta), externa, mover = false)
        assertEquals(2, r.hechos)
        assertEquals("no.txt", r.fallos.single().elemento.nombre)
        assertEquals(tarjeta.path, r.fallos.single().destino!!.id)
    }

    // ---- Papelera ----

    @Test fun eliminarVaALaPapeleraDeSuUnidadYVuelve() {
        val a = archivo("c/a.txt")
        val b = File(tarjeta, "b").apply { mkdir() }.also { File(it, "x.txt").writeText("x") }
        val antes = foto()
        val r = edicion.aPapelera(listOf(Elemento.de(a), Elemento.de(b)))
        assertEquals(2, r.hechos)
        assertFalse(a.exists() || b.exists())
        assertEquals(listOf("a.txt", "b"), enPapelera().map { it.nombre }.sorted())
        assertTrue("La papelera no se ve en su unidad", interna.listar(interna.raiz).none { it.nombre == Papelera.CARPETA })
        deshacerYRehacer(r, antes)
    }

    @Test fun dosConElMismoNombreCabenEnLaPapelera() {
        repeat(2) { edicion.aPapelera(listOf(Elemento.de(archivo("a.txt", "v$it")))) }
        assertEquals(2, enPapelera().size)
        assertEquals(2, edicion.restaurar(enPapelera()).hechos)
        assertEquals(setOf("v0", "v1"), setOf(File(tablet, "a.txt").readText(), File(tablet, "a (2).txt").readText()))
        assertEquals(0, enPapelera().size)
    }

    @Test fun restaurarVuelveACrearSuCarpeta() {
        val a = archivo("c/d/a.txt")
        edicion.aPapelera(listOf(Elemento.de(a)))
        File(tablet, "c").deleteRecursively()
        edicion.restaurar(enPapelera())
        assertEquals("c/d/a.txt", a.readText())
    }

    @Test fun borrarDeLaPapeleraSoloQuitaLoElegido() {
        edicion.aPapelera(listOf(archivo("a.txt"), archivo("b.txt")).map(Elemento::de))
        val r = edicion.borrar(enPapelera().filter { it.nombre == "a.txt" })
        assertEquals(1, r.hechos)
        assertEquals("No se puede deshacer", 0, r.cambios.size)
        assertEquals(listOf("b.txt"), enPapelera().map { it.nombre })
    }

    @Test fun laPapeleraNuncaBorraAlgoDeFuera() {
        val a = archivo("c/d/a.txt")
        val falso = Elemento(UnidadPapelera.RAIZ.id + a.path, "a.txt", esCarpeta = false)
        assertEquals(1, edicion.borrar(listOf(falso)).fallos.size)
        assertEquals(1, edicion.restaurar(listOf(falso)).fallos.size)
        assertTrue(a.exists())
    }

    @Test fun lasCopiasAMediasSeLimpianAlVolver() {
        File(interna.papelera.parcial(), "a.txt").writeText("medio")
        edicion.aPapelera(listOf(Elemento.de(archivo("b.txt"))))
        interna.papelera.limpiarParciales()
        assertEquals("La papelera no se toca", 1, enPapelera().size)
    }

    // ---- Nombres y carpetas ----

    @Test fun crearYRenombrarSePuedenDeshacer() {
        val antes = foto()
        val nueva = edicion.crearCarpeta(interna.raiz, "Nueva")
        assertTrue(File(tablet, "Nueva").isDirectory)
        assertEquals(1, edicion.crearCarpeta(interna.raiz, "Nueva").fallos.size)
        deshacerYRehacer(nueva, antes)

        val a = archivo("a.txt")
        val conA = foto()
        val r = edicion.renombrar(listOf(Elemento.de(a)), listOf("b.txt"))
        assertEquals("a.txt", File(tablet, "b.txt").readText())
        deshacerYRehacer(r, conA)
    }

    @Test fun renombrarNoSobrescribe() {
        val a = archivo("a.txt")
        archivo("b.txt")
        assertEquals(1, edicion.renombrar(listOf(Elemento.de(a)), listOf("b.txt")).fallos.size)
        assertEquals("b.txt", File(tablet, "b.txt").readText())
        assertTrue(a.exists())
    }

    @Test fun ocultarYDejarDeOcultarSonCambiosDeNombre() {
        assertEquals(".foto.jpg", nombreOculto("foto.jpg", ocultar = true))
        assertEquals(".foto.jpg", nombreOculto(".foto.jpg", ocultar = true))
        assertEquals("foto.jpg", nombreOculto(".foto.jpg", ocultar = false))
        assertEquals("foto.jpg", nombreOculto("..foto.jpg", ocultar = false))
        assertTrue(estaOculto(".nomedia"))
        assertTrue(!estaOculto("a.txt"))
    }

    @Test fun nombresQueSirvenYQueNo() {
        listOf("", "  ", "a/b", "a:b", "a?", "..", "punto.", "a".repeat(256)).forEach { assertTrue("«$it»", problemaDelNombre(it) != null) }
        listOf("a.txt", ".nomedia", "Año nuevo (2)", "ñ".repeat(127)).forEach { assertNull("«$it»", problemaDelNombre(it)) }
        assertEquals("foto" to ".jpg", partir("foto.jpg", esCarpeta = false))
        assertEquals("v1.2" to "", partir("v1.2", esCarpeta = true))
        assertEquals(".nomedia" to "", partir(".nomedia", esCarpeta = false))
    }

    @Test fun variosRecibenNumerosYConservanSuExtension() {
        val lista = listOf("x.jpg", "y.png", "z").map { Elemento("/$it", it, esCarpeta = false) }
        assertEquals(listOf("viaje (1).jpg", "viaje (2).png", "viaje (3)"), nombresEnSerie(lista, "viaje.jpg"))
    }

    @Test fun variosPuedenCambiarDeExtension() {
        val lista = listOf("x.jpg", "x.png", "z").map { Elemento("/$it", it, esCarpeta = false) } + Elemento("/c.d", "c.d", esCarpeta = true)
        assertEquals(listOf("viaje (1).txt", "viaje (2).txt", "viaje (3).txt", "viaje (4)"), nombresEnSerie(lista, "viaje.jpg", "txt"))
        assertEquals("Sin nombre, cada uno conserva el suyo", listOf("x.txt", "x (2).txt", "z.txt", "c.d"), nombresEnSerie(lista, "", "txt"))
        assertEquals("No puede llevar", problemaDeLaExtension("a/b")?.take(15))
        assertEquals(null, problemaDeLaExtension("tar.gz"))
    }

    // ---- Deshacer ----

    @Test fun deshacerNoSobrescribeSiElSitioSeHaOcupado() {
        val a = archivo("a.txt", "mio")
        val r = mover(a, carpeta("destino"))
        a.writeText("otro")
        assertEquals(0, edicion.deshacer(r.cambios).fallos.size)
        assertEquals("otro", a.readText())
        assertEquals("mio", File(tablet, "a (2).txt").readText())
    }

    @Test fun deshacerLoQueYaNoExisteAvisa() {
        val r = copiar(archivo("a.txt"), carpeta("destino"))
        File(tablet, "destino/a.txt").delete()
        assertEquals("ya no existe", edicion.deshacer(r.cambios).fallos.single().motivo)
    }

    @Test fun elRegistroDeshaceEnOrdenYOlvidaLoRehaceable() {
        Registro.vaciar()
        fun paso(titulo: String) = Registro.Paso(titulo, listOf(Cambio.Creado(interna.raiz)))
        Registro.anotar(paso("uno"))
        Registro.anotar(paso("dos"))
        Registro.anotar(Registro.Paso("vacío", emptyList()))
        val dos = Registro.tomar(rehacer = false)!!
        assertEquals("dos", dos.titulo)
        Registro.devolver(dos, Resultado(cambios = dos.cambios), rehacer = false)
        assertEquals("uno", Registro.ultimo!!.titulo)
        assertEquals("dos", Registro.ultimoDeshecho!!.titulo)
        Registro.anotar(paso("tres"))
        assertNull(Registro.ultimoDeshecho)
        Registro.vaciar()
    }

    // ---- Ayudas ----

    /** Deshacer deja todo como al principio; rehacer, como después; y deshacer otra vez, como al principio. */
    private fun deshacerYRehacer(resultado: Resultado, antes: Map<String, String>) {
        val despues = foto()
        val deshecho = edicion.deshacer(resultado.cambios)
        assertEquals(emptyList<Fallo>(), deshecho.fallos)
        assertEquals("deshacer", antes, foto())
        val rehecho = edicion.deshacer(deshecho.cambios)
        assertEquals(emptyList<Fallo>(), rehecho.fallos)
        assertEquals("rehacer", despues, foto())
        assertEquals(emptyList<Fallo>(), edicion.deshacer(rehecho.cambios).fallos)
        assertEquals("deshacer otra vez", antes, foto())
    }

    /** Todo lo que hay fuera de las papeleras, con su contenido. */
    private fun foto(): Map<String, String> = listOf(tablet, tarjeta).flatMap { raiz ->
        raiz.walkTopDown().onEnter { it.name != Papelera.CARPETA }.filter { it.name != Papelera.CARPETA }
            .map { it.path to if (it.isFile) it.readText() else "carpeta" }
    }.toMap()

    private fun enPapelera() = UnidadPapelera(listOf(interna, externa)).let { it.listar(it.raiz) }

    private fun archivo(ruta: String, contenido: String = ruta) =
        File(tablet, ruta).apply { parentFile!!.mkdirs(); writeText(contenido) }

    private fun carpeta(ruta: String) = File(tablet, ruta).apply { mkdirs() }

    private fun copiar(archivo: File, destino: File) = transferir(listOf(archivo), destino, mover = false)

    private fun mover(archivo: File, destino: File) = transferir(listOf(archivo), destino, mover = true)

    private fun transferir(archivos: List<File>, destino: File, mover: Boolean, guia: Guia = GuiaAutomatica()): Resultado {
        val hacia = if (destino.startsWith(tarjeta)) externa else interna
        return Traslado(guia).transferir(archivos.map(Elemento::de), interna, Elemento.de(destino), hacia, mover)
    }

    /** Responde siempre lo mismo; si la respuesta no vale para lo que se pregunta, la segunda. */
    private class Contesta(
        private val decision: Decision, private val otra: Decision = decision, private val paraTodos: Boolean = false,
    ) : GuiaAutomatica() {
        val preguntas = mutableListOf<String>()

        override fun preguntar(conflicto: Conflicto): Respuesta {
            preguntas += conflicto.origen.nombre
            return Respuesta(if (conflicto.alternativa == otra) otra else decision, paraTodos)
        }
    }
}
