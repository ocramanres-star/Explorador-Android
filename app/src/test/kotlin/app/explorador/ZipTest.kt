package app.explorador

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
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipTest {
    @get:Rule val temporal = TemporaryFolder()
    private lateinit var local: UnidadLocal
    private lateinit var unidad: UnidadZip
    private val raiz get() = temporal.root

    @Before fun preparar() {
        local = UnidadLocal("Interno", raiz, extraible = false)
        unidad = UnidadZip(listOf(local))
    }

    private fun zip(nombre: String, vararg entradas: Pair<String, String>, letras: Charset = Charsets.UTF_8): Elemento {
        val archivo = File(raiz, nombre)
        ZipOutputStream(archivo.outputStream(), letras).use { zip ->
            entradas.forEach { (ruta, texto) ->
                zip.putNextEntry(ZipEntry(ruta))
                zip.write(texto.toByteArray())
                zip.closeEntry()
            }
        }
        return Elemento.de(archivo)
    }

    private fun nombres(carpeta: Elemento) = unidad.listar(carpeta).map { it.nombre }.toSet()

    @Test fun seRecorreComoUnaCarpetaAunqueNoApunteLasSuyas() {
        val dentro = UnidadZip.carpetaDe(zip("mi viaje!.zip", "a/b/c.txt" to "hola", "raíz.txt" to "1"))
        assertEquals(setOf("a", "raíz.txt"), nombres(dentro))
        val a = unidad.listar(dentro).first { it.nombre == "a" }
        assertTrue(a.esCarpeta)
        val c = unidad.listar(unidad.listar(a).single()).single()
        assertEquals("c.txt" to 4L, c.nombre to c.tamano)
        assertEquals(c, unidad.elemento(c.id))
        assertEquals(listOf("Interno", "mi viaje!.zip", "a", "b", "c.txt"), Unidades.ruta(unidad, c))
        assertEquals(Contenido(1, 4), unidad.contenido(a))
        assertEquals(Contenido(2, 5), unidad.contenido(dentro))
    }

    @Test fun copiarDesdeUnZipSacaLaCarpetaEntera() {
        val dentro = UnidadZip.carpetaDe(zip("v.zip", "a/b/c.txt" to "hola", "a/d.txt" to "adiós"))
        val destino = File(raiz, "destino").apply { mkdirs() }
        val resultado = Traslado().transferir(unidad.listar(dentro), unidad, Elemento.de(destino), local, mover = false)
        assertEquals(emptyList<String>(), resultado.fallos.map { it.motivo })
        assertEquals("hola", File(destino, "a/b/c.txt").readText())
        assertEquals("adiós", File(destino, "a/d.txt").readText())
    }

    @Test fun noSeExtraeNadaFueraDeSuCarpeta() {
        val malo = zip("malo.zip", "../fuera.txt" to "x", "bien/../../otro.txt" to "x", "/abs.txt" to "y", "c\\d.txt" to "z")
        assertEquals(setOf("abs.txt", "c"), nombres(UnidadZip.carpetaDe(malo)))
        val resultado = TrabajoZip().extraer(malo, unidad, local)
        assertEquals(1, resultado.hechos)
        assertEquals(setOf("abs.txt", "c"), File(raiz, "malo").list()!!.toSet())
        assertFalse(File(raiz.parentFile, "fuera.txt").exists() || File(raiz, "fuera.txt").exists() || File(raiz, "otro.txt").exists())
    }

    @Test fun losNombresAntiguosSeLeen() {
        val viejo = zip("viejo.zip", "año.txt" to "x", letras = Charset.forName("IBM437"))
        assertEquals(setOf("año.txt"), nombres(UnidadZip.carpetaDe(viejo)))
    }

    @Test fun unoDanadoLoDiceYNoDejaRestos() {
        val roto = File(raiz, "roto.zip").apply { writeText("esto no es un zip") }
        val resultado = TrabajoZip().extraer(Elemento.de(roto), unidad, local)
        assertEquals("el ZIP está dañado o no es de un tipo conocido", resultado.fallos.single().motivo)
        assertFalse(File(raiz, "roto").exists())
        // Un byte cambiado en los datos: el tamaño cuadra, la comprobación no.
        val bueno = File(raiz, "b.zip")
        ZipOutputStream(bueno.outputStream()).use { zip ->
            zip.setLevel(0)
            zip.putNextEntry(ZipEntry("a.txt"))
            zip.write("contenido original".toByteArray())
            zip.closeEntry()
        }
        val bytes = bueno.readBytes()
        val donde = String(bytes, Charsets.ISO_8859_1).indexOf("original")
        bytes[donde] = 'X'.code.toByte()
        bueno.writeBytes(bytes)
        assertEquals("«a.txt» está dañado dentro del ZIP", TrabajoZip().extraer(Elemento.de(bueno), unidad, local).fallos.single().motivo)
    }

    @Test fun comprimirYExtraerDevuelveLoMismo() {
        val carpeta = File(raiz, "Fotos ñ").apply { mkdirs() }
        File(carpeta, "vacía").mkdirs()
        val datos = ByteArray(300_000) { (it * 7).toByte() }
        File(carpeta, "uno.jpg").writeBytes(datos)
        File(carpeta, "nota.txt").writeText("hola".repeat(1000))
        val hecho = TrabajoZip().comprimir(listOf(Elemento.de(carpeta)), local.raiz, local)
        assertEquals(emptyList<String>(), hecho.fallos.map { it.motivo })
        val creado = (hecho.cambios.single() as Cambio.Creado).elemento
        assertEquals("Fotos ñ.zip", creado.nombre)
        TrabajoZip().extraer(creado, unidad, local)
        val vuelta = File(raiz, "Fotos ñ (2)/Fotos ñ")
        assertArrayEquals(datos, File(vuelta, "uno.jpg").readBytes())
        assertEquals("hola".repeat(1000), File(vuelta, "nota.txt").readText())
        assertTrue(File(vuelta, "vacía").isDirectory)
        assertEquals("Con varios, el nombre de la carpeta", "Interno.zip", (TrabajoZip().comprimir(listOf(Elemento.de(carpeta), creado), local.raiz, local).cambios.single() as Cambio.Creado).elemento.nombre)
    }

    @Test fun siElZipCambiaSeVuelveALeerYSiDesapareceNoEsta() {
        val dentro = UnidadZip.carpetaDe(zip("x.zip", "a.txt" to "1"))
        assertEquals(setOf("a.txt"), nombres(dentro))
        zip("x.zip", "a.txt" to "1", "b.txt" to "2")
        assertEquals(setOf("a.txt", "b.txt"), nombres(dentro))
        File(raiz, "x.zip").delete()
        assertNull(unidad.elemento(dentro.id))
    }
}
