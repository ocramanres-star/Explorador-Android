package app.explorador.nube

import app.explorador.Cancelado
import app.explorador.Control
import app.explorador.Elemento
import app.explorador.Resultado
import app.explorador.Traslado
import app.explorador.UnidadLocal
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** El motor de verdad contra un servidor WebDAV mínimo. Necesita `motor/compilar.sh linux`, que GitHub ejecuta siempre. */
class RcloneTest {
    @get:Rule val temporal = TemporaryFolder()

    private val nube by lazy { WebdavDePrueba(temporal.newFolder("servidor")) }
    private lateinit var tablet: File
    private lateinit var local: UnidadLocal
    private lateinit var unidad: UnidadServicio
    private val remota = "prueba${cuenta.incrementAndGet()}"

    @Before fun preparar() {
        assumeTrue("Falta el motor para este ordenador", biblioteca != null)
        motor
        tablet = temporal.newFolder("tablet")
        local = UnidadLocal("Interno", tablet, extraible = false)
        val datos = TipoNube.WEBDAV.preparar(mapOf("url" to nube.servidor.direccion, "user" to "ana", "pass" to "una clave")).getOrThrow()
        Entrada(motor, pausa = 5).entrar(remota, TipoNube.WEBDAV, "config/create", datos, { false }) { throw AssertionError("No hace falta navegador") }
        unidad = UnidadServicio(Rclone("Mi nube", "nube-x:", remota, motor, pausa = 10)) { temporal.root }
    }

    @After fun cerrar() {
        if (biblioteca != null) nube.servidor.close()
    }

    private fun fallosDe(resultado: Resultado) = resultado.fallos.map { it.toString() }

    private fun llevar(que: Elemento, desde: app.explorador.Unidad, destino: Elemento, hacia: app.explorador.Unidad, mover: Boolean = false) =
        assertEquals(emptyList<String>(), fallosDe(Traslado().transferir(listOf(que), desde, destino, hacia, mover)))

    @Test fun subeYBajaUnaCarpetaConTodoLoQueTiene() {
        val viaje = File(tablet, "Viaje").apply { File(this, "dentro").mkdirs() }
        val grande = ByteArray(3_000_001) { (it % 251).toByte() }
        File(viaje, "grande.bin").writeBytes(grande)
        File(viaje, "dentro/vacío.txt").writeText("")
        File(viaje, "dentro/niño 😀 100%.txt").writeText("hola")
        llevar(Elemento.de(viaje), local, unidad.raiz, unidad)
        val subida = unidad.listar(unidad.raiz).single()
        assertEquals("Viaje", subida.nombre)
        assertEquals(setOf("grande.bin", "dentro"), unidad.listar(subida).map { it.nombre }.toSet())
        val otra = File(tablet, "otra").apply { mkdirs() }
        llevar(subida, unidad, Elemento.de(otra), local)
        assertArrayEquals(grande, File(otra, "Viaje/grande.bin").readBytes())
        assertEquals("hola", File(otra, "Viaje/dentro/niño 😀 100%.txt").readText())
        assertTrue(File(otra, "Viaje/dentro/vacío.txt").exists())
    }

    @Test fun cambiaDeNombreMueveEliminaYRecupera() {
        val carpeta = unidad.crearCarpeta(unidad.raiz, "Fotos")
        assertThrows(IOException::class.java) { unidad.crearCarpeta(unidad.raiz, "Fotos") }
        nube.poner("a.txt", "hola")
        val b = unidad.renombrar(unidad.hijo(unidad.raiz, "a.txt")!!, "b.txt")
        assertEquals("b.txt", b.nombre)
        val c = unidad.mover(b, carpeta, "c.txt")
        assertEquals(carpeta, unidad.padre(c))
        assertEquals(listOf("c.txt"), unidad.listar(carpeta).map { it.nombre })
        assertNull(unidad.elemento(b.id))

        val borrado = unidad.aPapelera(c)
        assertEquals(0, unidad.listar(carpeta).size)
        assertEquals("c.txt", unidad.restaurar(borrado).nombre)
        assertEquals("hola", nube.leer("Fotos/c.txt"))

        val fotos = unidad.renombrar(carpeta, "fotos")
        assertEquals("fotos", fotos.nombre)
        assertEquals(listOf("c.txt"), unidad.listar(fotos).map { it.nombre })
        val otra = unidad.mover(fotos, unidad.crearCarpeta(unidad.raiz, "Otra"), "Dentro")
        assertEquals("hola", nube.leer("Otra/Dentro/c.txt"))
        unidad.borrar(otra)
        assertNull(unidad.elemento(otra.id))
    }

    @Test fun copiaDentroDeLaNubeYReemplaza() {
        nube.poner("Fotos/a.txt", "hola")
        val carpeta = unidad.hijo(unidad.raiz, "Fotos")!!
        val copia = unidad.copiar(carpeta, unidad.raiz, "Fotos (2)")
        assertEquals("hola", nube.leer("Fotos (2)/a.txt"))
        val nuevo = File(tablet, "nuevo").apply { writeText("hola otra vez") }
        val antes = unidad.listar(copia).single()
        val despues = unidad.reemplazar(antes, nuevo, SIN_PARAR)
        assertEquals(antes.id, despues.id)
        assertEquals(13L, despues.tamano)
        assertEquals("hola otra vez", nube.leer("Fotos (2)/a.txt"))
    }

    @Test fun seParaAMediasSinDejarNada() {
        nube.poner("grande.bin", "x".repeat(4_000_000))
        nube.despacio = true
        val destino = File(tablet, "grande.bin")
        var visto = 0L
        assertThrows(Cancelado::class.java) {
            unidad.descargar(unidad.hijo(unidad.raiz, "grande.bin")!!, tablet, "grande.bin", object : Control {
                override val cancelado get() = visto > 0
                override fun avance(bytes: Long) {
                    visto = bytes
                }
            })
        }
        assertTrue(visto in 1 until 4_000_000)
        assertFalse(destino.exists())
    }

    @Test fun diceQueLaContrasenaNoVale() {
        val datos = TipoNube.WEBDAV.preparar(mapOf("url" to nube.servidor.direccion, "user" to "ana", "pass" to "otra")).getOrThrow()
        val error = assertThrows(IOException::class.java) {
            Entrada(motor, pausa = 5).entrar("$remota-mal", TipoNube.WEBDAV, "config/create", datos, { false }) {}
        }
        assertEquals("el servicio no acepta el usuario o la contraseña", error.message)
        assertFalse("La configuración va cifrada", "ana" in File(carpetaMotor, "configuracion").readText())
    }

    /** Hasta que Dropbox da el permiso. Lo que sigue necesita Dropbox de verdad. */
    @Test fun entraConElNavegadorSinSecreto() {
        val pedidos = mutableListOf<Pedido>()
        ServidorHttp { pedido ->
            synchronized(pedidos) { pedidos += pedido }
            if (pedido.ruta == "/entrar") Contestacion(302, "", mapOf("Location" to "${pedido.datos["redirect_uri"]}?code=elcodigo&state=${pedido.datos["state"]}"))
            else Contestacion(200, """{"access_token":"a","token_type":"bearer","refresh_token":"r","expires_in":14400}""", mapOf("Content-Type" to "application/json"))
        }.use { servicio ->
            val datos = TipoNube.DROPBOX.preparar(mapOf("client_id" to "miapp")).getOrThrow() +
                mapOf("auth_url" to "${servicio.direccion}/entrar", "token_url" to "${servicio.direccion}/permiso")
            var pagina: String? = null
            val veces = AtomicInteger()
            // La lista de archivos falla, porque aquí no hay Dropbox: para entonces ya hay permiso.
            assertThrows(IOException::class.java) {
                Entrada({ orden, que -> if (orden == "operations/list") throw IOException("hasta aquí") else motor.pedir(orden, que) }, pausa = 5)
                    .entrar("$remota-dropbox", TipoNube.DROPBOX, "config/create", datos, { false }) { url ->
                        veces.incrementAndGet()
                        thread { pagina = URI(url).toURL().readText() }.join()
                    }
            }
            assertEquals(1, veces.get())
            assertTrue(pagina, "Ya puedes cerrar esta página" in pagina!!)
            val (entrar, permiso) = pedidos
            assertEquals("miapp", entrar.datos["client_id"])
            assertEquals("S256", entrar.datos["code_challenge_method"])
            assertEquals("offline", entrar.datos["token_access_type"])
            assertEquals("http://localhost:53682/", entrar.datos["redirect_uri"])
            val enviado = permiso.cuerpo.toString(Charsets.UTF_8).split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
            assertNotNull(enviado["code_verifier"])
            assertEquals("elcodigo", enviado["code"])
            assertFalse("No hay ningún secreto", "client_secret" in enviado || "authorization" in permiso.cabeceras)
        }
    }

    @Test fun sePuedeCancelarMientrasEstaEnElNavegador() {
        var parada = false
        val datos = TipoNube.ONEDRIVE.preparar(mapOf("client_id" to "miapp")).getOrThrow()
        assertThrows(Cancelado::class.java) {
            Entrada(motor, pausa = 5).entrar("$remota-onedrive", TipoNube.ONEDRIVE, "config/create", datos, { parada }) { parada = true }
        }
    }

    /** Guarda los archivos en [carpeta]. */
    private class WebdavDePrueba(private val carpeta: File) {
        @Volatile var despacio = false
        val servidor = ServidorHttp(::contestar)

        fun poner(ruta: String, texto: String) = File(carpeta, ruta).run {
            parentFile!!.mkdirs()
            writeText(texto)
        }

        fun leer(ruta: String) = File(carpeta, ruta).readText()

        private fun archivo(ruta: String) = File(carpeta, URLDecoder.decode(ruta.replace("+", "%2B"), "UTF-8").trim('/'))

        private fun contestar(pedido: Pedido): Contestacion {
            if (pedido.cabeceras["authorization"] != "Basic YW5hOnVuYSBjbGF2ZQ==") return Contestacion(401)
            val suyo = archivo(pedido.ruta)
            val destino = pedido.cabeceras["destination"]?.let { archivo(URI(it).rawPath) }
            return when (pedido.metodo) {
                "PROPFIND" -> if (!suyo.exists()) Contestacion(404) else {
                    val todos = listOf(suyo) + if (pedido.cabeceras["depth"] == "1") suyo.listFiles().orEmpty().toList() else emptyList()
                    Contestacion(207, """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">${todos.joinToString("", transform = ::describir)}</d:multistatus>""", mapOf("Content-Type" to "application/xml"))
                }
                "MKCOL" -> Contestacion(if (!suyo.parentFile!!.exists()) 409 else if (suyo.mkdir()) 201 else 405)
                "PUT" -> Contestacion(201).also { suyo.writeBytes(pedido.cuerpo) }
                "GET" -> {
                    if (despacio) Thread.sleep(50)
                    val desde = pedido.cabeceras["range"]?.substringAfter('=')?.substringBefore('-')?.toInt() ?: 0
                    val todo = suyo.readBytes()
                    Contestacion(if (desde == 0) 200 else 206, todo.copyOfRange(desde, todo.size), corte = if (despacio) minOf(200_000, todo.size - desde) else null)
                }
                "DELETE" -> Contestacion(if (suyo.deleteRecursively()) 204 else 404)
                "MOVE" -> if (destino!!.exists() && pedido.cabeceras["overwrite"] == "F") Contestacion(412) else Contestacion(if (suyo.renameTo(destino)) 201 else 409)
                "COPY" -> Contestacion(201).also { suyo.copyTo(destino!!, overwrite = true) }
                else -> Contestacion(405)
            }
        }

        private fun describir(archivo: File): String {
            val ruta = archivo.relativeTo(carpeta).path.split('/').joinToString("/") { Web.codificar(it) }
            val fecha = DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.ofEpochMilli(archivo.lastModified()).atOffset(ZoneOffset.UTC))
            val tipo = if (archivo.isDirectory) "<d:resourcetype><d:collection/></d:resourcetype>" else "<d:resourcetype/><d:getcontentlength>${archivo.length()}</d:getcontentlength>"
            return "<d:response><d:href>/$ruta${if (archivo.isDirectory && ruta.isNotEmpty()) "/" else ""}</d:href><d:propstat><d:prop>$tipo" +
                "<d:getlastmodified>$fecha</d:getlastmodified></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"
        }
    }

    private companion object {
        val cuenta = AtomicInteger()
        val biblioteca = System.getenv("MOTOR_DE_PRUEBA")?.let(::File)?.takeIf { it.isFile }
        val carpetaMotor: File by lazy { java.nio.file.Files.createTempDirectory("motor").toFile().apply { deleteOnExit() } }

        /** Go solo se puede arrancar una vez en cada proceso. */
        val motor by lazy { Motor.apply { arrancarSuelto(biblioteca!!, carpetaMotor) } }

        val SIN_PARAR = object : Control {
            override val cancelado get() = false
            override fun avance(bytes: Long) = Unit
        }
    }
}
