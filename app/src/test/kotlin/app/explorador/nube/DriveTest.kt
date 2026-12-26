package app.explorador.nube

import app.explorador.Elemento
import app.explorador.Resultado
import app.explorador.Traslado
import app.explorador.UnidadLocal
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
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

/** Contra un servidor que se comporta como Google Drive. */
class DriveTest {
    @get:Rule val temporal = TemporaryFolder()

    private val google = GoogleDePrueba()
    private lateinit var tablet: File
    private lateinit var local: UnidadLocal
    private lateinit var drive: UnidadServicio

    @Before fun preparar() {
        tablet = temporal.newFolder("tablet")
        local = UnidadLocal("Interno", tablet, extraible = false)
        val convertidos = temporal.newFolder("convertidos")
        drive = UnidadServicio(Drive({ if (it == null) "caducado" else "bueno" }, google.servidor.direccion, pausa = 1)) { convertidos }
    }

    @After fun cerrar() = google.servidor.close()

    private fun fallosDe(resultado: Resultado) = resultado.fallos.map { it.toString() }

    @Test fun subeYBajaUnaCarpetaConTodoLoQueTiene() {
        val viaje = File(tablet, "Viaje").apply { File(this, "dentro").mkdirs() }
        val grande = ByteArray(15_000_001) { (it % 251).toByte() }
        File(viaje, "grande.bin").writeBytes(grande)
        File(viaje, "dentro/vacío.txt").writeText("")
        File(viaje, "dentro/it's.txt").writeText("hola")
        assertEquals(emptyList<String>(), fallosDe(Traslado().transferir(listOf(Elemento.de(viaje)), local, drive.raiz, drive, mover = false)))
        val subida = drive.listar(drive.raiz).single()
        assertEquals("Viaje", subida.nombre)
        assertEquals(setOf("grande.bin", "dentro"), drive.listar(subida).map { it.nombre }.toSet())

        val otra = File(tablet, "otra").apply { mkdirs() }
        google.corte = 1_000_000
        assertEquals(emptyList<String>(), fallosDe(Traslado().transferir(listOf(subida), drive, Elemento.de(otra), local, mover = false)))
        assertArrayEquals(grande, File(otra, "Viaje/grande.bin").readBytes())
        assertEquals("hola", File(otra, "Viaje/dentro/it's.txt").readText())
        assertTrue(File(otra, "Viaje/dentro/vacío.txt").exists())
    }

    @Test fun veListasDeVariasPaginasYEsperaSiSeLoPiden() {
        repeat(5) { google.poner("archivo$it.txt", "x") }
        google.prisas = 2
        assertEquals(5, drive.listar(drive.raiz).size)
    }

    @Test fun cambiaDeNombreMueveYRecupera() {
        val carpeta = drive.crearCarpeta(drive.raiz, "Fotos")
        assertThrows(IOException::class.java) { drive.crearCarpeta(drive.raiz, "Fotos") }
        google.poner("a.txt", "hola")
        val nota = drive.hijo(drive.raiz, "a.txt")!!
        assertEquals("b.txt", drive.renombrar(nota, "b.txt").nombre)
        val movida = drive.mover(nota, carpeta, "c.txt")
        assertEquals(listOf("c.txt"), drive.listar(carpeta).map { it.nombre })
        assertEquals(carpeta, drive.padre(movida))
        val borrado = drive.aPapelera(movida)
        assertEquals(0, drive.listar(carpeta).size)
        assertNull(drive.elemento(movida.id))
        assertEquals("c.txt", drive.restaurar(borrado).nombre)
        assertEquals(1, drive.listar(carpeta).size)
        drive.borrar(movida)
        assertNull(drive.elemento(movida.id))
    }

    @Test fun copiaUnaCarpetaDentroDelServicio() {
        val carpeta = drive.crearCarpeta(drive.raiz, "Fotos")
        google.poner("a.txt", "hola", carpeta.id.removePrefix("gdrive:"))
        val copia = drive.copiar(carpeta, drive.raiz, "Fotos (2)")
        assertEquals(listOf("a.txt"), drive.listar(copia).map { it.nombre })
        // Dentro de sí misma tampoco se repite sin fin.
        val dentro = drive.copiar(carpeta, carpeta, "Copia")
        assertEquals(listOf("a.txt"), drive.listar(dentro).map { it.nombre })
    }

    @Test fun convierteLosDocumentosDeGoogle() {
        google.poner("Informe", "", tipo = "application/vnd.google-apps.document")
        google.poner("Encuesta", "", tipo = "application/vnd.google-apps.form")
        val informe = drive.hijo(drive.raiz, "Informe.docx")!!
        assertEquals(emptyList<String>(), fallosDe(Traslado().transferir(listOf(informe), drive, local.raiz, local, mover = false)))
        assertEquals("convertido", File(tablet, "Informe.docx").readText())
        drive.renombrar(informe, "Final.docx")
        assertTrue("La extensión no llega a Google", google.nombres().contains("Final"))
        assertEquals(1, Traslado().transferir(listOf(drive.hijo(drive.raiz, "Encuesta")!!), drive, local.raiz, local, mover = false).fallos.size)
    }

    @Test fun losAccesosDirectosTraenLosDatosDelOriginal() {
        val original = google.poner("a.txt", "hola")
        val carpeta = drive.crearCarpeta(drive.raiz, "Accesos")
        google.acceso("a", original, "text/plain", carpeta.id.removePrefix("gdrive:"))
        google.acceso("bucle", carpeta.id.removePrefix("gdrive:"), "application/vnd.google-apps.folder", carpeta.id.removePrefix("gdrive:"))
        assertEquals(emptyList<String>(), fallosDe(Traslado().transferir(listOf(carpeta), drive, local.raiz, local, mover = false)))
        assertEquals("hola", File(tablet, "Accesos/a").readText())
        assertFalse(File(tablet, "Accesos/bucle").exists())
    }

    @Test fun guardaOtraVersionDelMismoArchivo() {
        val id = google.poner("a.txt", "hola")
        val antes = drive.hijo(drive.raiz, "a.txt")!!
        val nuevo = File(tablet, "nuevo").apply { writeText("hola otra vez") }
        val despues = drive.reemplazar(antes, nuevo, object : app.explorador.Control {
            override val cancelado get() = false
            override fun avance(bytes: Long) = Unit
        })
        assertEquals("gdrive:$id", despues.id)
        assertEquals("a.txt", despues.nombre)
        assertEquals(13L, despues.tamano)
        assertEquals(1, drive.listar(drive.raiz).size)
    }

    @Test fun explicaLosErrores() {
        google.error = Contestacion(403, """{"error":{"errors":[{"reason":"accessNotConfigured"}]}}""")
        val error = assertThrows(IOException::class.java) { drive.listar(drive.raiz) }
        assertTrue(error.message!!, "Google Drive API" in error.message!!)
    }

    private class GoogleDePrueba {
        private val fichas = LinkedHashMap<String, JSONObject>()
        private val datos = HashMap<String, ByteArray>()
        private val sesiones = HashMap<String, Pair<JSONObject, ByteArray>>()
        private var cuenta = 0
        var prisas = 0
        var corte: Int? = null
        var error: Contestacion? = null
        val servidor = ServidorHttp { synchronized(this) { contestar(it) } }

        fun nombres() = fichas.values.map { it.getString("name") }

        fun poner(nombre: String, texto: String, padre: String = "raiz", tipo: String = "text/plain") =
            nueva(JSONObject().put("name", nombre).put("mimeType", tipo).put("parents", JSONArray().put(padre)), texto.toByteArray()).getString("id")

        fun acceso(nombre: String, id: String, tipo: String, padre: String) = nueva(
            JSONObject().put("name", nombre).put("mimeType", "application/vnd.google-apps.shortcut").put("parents", JSONArray().put(padre))
                .put("shortcutDetails", JSONObject().put("targetId", id).put("targetMimeType", tipo)),
            null,
        )

        private fun nueva(ficha: JSONObject, contenido: ByteArray?): JSONObject {
            // Con identificador, es otra versión de uno que ya estaba.
            val antes = fichas[ficha.optString("id")]
            if (antes != null) for (clave in listOf("name", "mimeType", "parents")) ficha.put(clave, antes.get(clave))
            val id = antes?.getString("id") ?: "id${++cuenta}"
            ficha.put("id", id)
            if (!ficha.has("mimeType")) ficha.put("mimeType", "text/plain")
            if (!ficha.has("modifiedTime")) ficha.put("modifiedTime", "2026-01-02T03:04:05.000Z")
            if (contenido != null && !ficha.getString("mimeType").startsWith("application/vnd.google-apps")) {
                datos[id] = contenido
                ficha.put("size", contenido.size.toString())
            }
            fichas[id] = ficha
            return ficha
        }

        private fun contestar(pedido: Pedido): Contestacion {
            if (pedido.cabeceras["authorization"] != "Bearer bueno") return Contestacion(401)
            error?.let { return it }
            if (prisas > 0) {
                prisas--
                return Contestacion(403, """{"error":{"errors":[{"reason":"userRateLimitExceeded"}]}}""")
            }
            if (pedido.ruta.startsWith("/upload/drive/v3/files")) {
                val sesion = "/sesion/${sesiones.size}"
                val cambios = JSONObject(pedido.cuerpo.toString(Charsets.UTF_8))
                fichas[pedido.ruta.removePrefix("/upload/drive/v3/files").trim('/')]?.let { cambios.put("id", it.getString("id")) }
                sesiones[sesion] = cambios to ByteArray(0)
                return Contestacion(200, "", mapOf("Location" to servidor.direccion + sesion))
            }
            sesiones[pedido.ruta]?.let { (ficha, antes) ->
                val rango = pedido.cabeceras["content-range"] ?: return Contestacion(200, nueva(ficha, pedido.cuerpo).toString())
                val total = rango.substringAfter('/').toInt()
                assertEquals(antes.size, rango.substringAfter(' ').substringBefore('-').toInt())
                // Google puede quedarse con menos de lo que se le envía.
                val valen = if (antes.isEmpty() && total > pedido.cuerpo.size) pedido.cuerpo.copyOf(262_144) else pedido.cuerpo
                val ahora = antes + valen
                if (ahora.size == total) return Contestacion(200, nueva(ficha, ahora).toString())
                sesiones[pedido.ruta] = ficha to ahora
                return Contestacion(308, "", mapOf("Range" to "bytes=0-${ahora.size - 1}"))
            }
            val resto = pedido.ruta.removePrefix("/drive/v3/files").trim('/')
            if (resto.isEmpty()) return if (pedido.metodo == "GET") lista(pedido) else Contestacion(200, nueva(JSONObject(pedido.cuerpo.toString(Charsets.UTF_8)), null).toString())
            if (resto == "root") return Contestacion(200, """{"id":"raiz"}""")
            val id = resto.substringBefore('/')
            if (id == "raiz") return Contestacion(200, """{"id":"raiz","name":"Mi unidad","mimeType":"application/vnd.google-apps.folder"}""")
            val ficha = fichas[id] ?: return Contestacion(404)
            return when {
                resto.endsWith("/copy") -> Contestacion(200, nueva(JSONObject(pedido.cuerpo.toString(Charsets.UTF_8)), datos[id]).toString())
                resto.endsWith("/export") -> Contestacion(200, "convertido")
                pedido.metodo == "DELETE" -> Contestacion(204).also { fichas.remove(id) }
                pedido.metodo == "PATCH" -> {
                    val cambios = JSONObject(pedido.cuerpo.toString(Charsets.UTF_8))
                    cambios.keys().forEach { ficha.put(it, cambios.get(it)) }
                    pedido.datos["addParents"]?.let { ficha.put("parents", JSONArray().put(it)) }
                    Contestacion(200, ficha.toString())
                }
                pedido.datos["alt"] == "media" -> {
                    val desde = pedido.cabeceras["range"]?.substringAfter('=')?.substringBefore('-')?.toInt()
                    val todo = datos.getValue(id).let { it.copyOfRange(desde ?: 0, it.size) }
                    Contestacion(if (desde == null) 200 else 206, todo, corte = corte?.takeIf { it < todo.size }).also { corte = null }
                }
                else -> Contestacion(200, ficha.toString())
            }
        }

        private fun lista(pedido: Pedido): Contestacion {
            val padre = pedido.datos.getValue("q").substringAfter('\'').substringBefore('\'')
            val suyas = fichas.values.filter { !it.optBoolean("trashed") && it.getJSONArray("parents").getString(0) == padre }
            val desde = pedido.datos["pageToken"]?.toInt() ?: 0
            val pagina = JSONObject().put("files", JSONArray(suyas.drop(desde).take(2)))
            if (desde + 2 < suyas.size) pagina.put("nextPageToken", (desde + 2).toString())
            return Contestacion(200, pagina.toString())
        }
    }
}
