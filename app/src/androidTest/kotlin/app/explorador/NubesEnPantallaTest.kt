package app.explorador

import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.explorador.nube.Cuentas
import app.explorador.nube.DialogoNube
import app.explorador.nube.Motor
import app.explorador.nube.Nubes
import app.explorador.nube.TipoNube
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** Añadir una nube de las de rclone, con el motor de verdad y un servidor WebDAV mínimo en el propio dispositivo. */
@RunWith(AndroidJUnit4::class)
class NubesEnPantallaTest : PruebaConVentanas() {
    private val puerta = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))

    @Before fun poner() {
        orden("pm grant ${contexto.packageName} android.permission.POST_NOTIFICATIONS")
        thread(isDaemon = true) {
            while (!puerta.isClosed) runCatching { puerta.accept() }.onSuccess { conexion -> thread(isDaemon = true) { conexion.use { runCatching { atender(it) } } } }
        }
        enPrincipal {
            Cuentas.iniciar(contexto)
            Nubes.todas.toList().forEach(Nubes::quitar)
        }
    }

    @After fun quitar() {
        enPrincipal { Nubes.todas.toList().forEach(Nubes::quitar) }
        puerta.close()
    }

    @Test fun seAnadeSeVeYSeAbre() {
        abrirEn(origen)
        esperar("la ventana") { enPrincipal { MainActivity.visibles.size == 1 } }
        SystemClock.sleep(1000)
        val v = enPrincipal { MainActivity.visibles.single() }
        enPrincipal { DialogoNube.abrir(v, TipoNube.WEBDAV) {} }
        escribir("Dirección", "http://127.0.0.1:${puerta.localPort}")
        escribir("Usuario", "ana")
        escribir("Contraseña", "otra")
        escribir("Nombre con el que la verás", "Mi nube")
        capturar("nubes-datos")
        pulsarTexto("Conectar")
        // Vuelve con todo escrito, para corregirlo.
        pulsarTexto("Volver a probar")
        assertTrue(enPrincipal { Nubes.todas.isEmpty() })
        escribir("Contraseña", "clave")
        pulsarTexto("Conectar")
        esperar("la nube") { enPrincipal { Nubes.todas.singleOrNull()?.nombre == "Mi nube" } }

        val nube = enPrincipal { Nubes.todas.single() }
        val nota = nube.unidad.listar(nube.unidad.raiz).single()
        assertEquals("nota.txt", nota.nombre)
        val baja = object : Control {
            override val cancelado get() = false
            override fun avance(bytes: Long) = Unit
        }
        nube.unidad.descargar(nota, destino, "bajada.txt", baja)
        assertEquals("hola", File(destino, "bajada.txt").readText())
        val configuracion = File(contexto.noBackupFilesDir, "nubes/configuracion").readText()
        assertFalse("Va cifrada", "127.0.0.1" in configuracion)

        enPrincipal { v.abrirOpciones("Cuentas y servicios") }
        SystemClock.sleep(1500)
        capturar("nubes-opciones")
    }

    /** Los certificados que Android da por buenos los tiene que encontrar el motor. No importa qué conteste ese sitio. */
    @Test fun confiaEnLosCertificadosDeAndroid() {
        enPrincipal { Motor.iniciar(contexto) }
        val fallo = runCatching {
            Motor.pedir("operations/list", JSONObject().put("fs", ":webdav,url='https://example.com',vendor=other:").put("remote", ""))
        }.exceptionOrNull() as IOException?
        val motivo = fallo?.message.orEmpty()
        assertFalse(motivo, listOf("certificado", "no se encuentra", "no acepta la conexión", "se ha perdido").any { it in motivo })
    }

    private fun escribir(campo: String, texto: String) = esperar("campo «$campo»") {
        automatizacion.windows.any { ventana ->
            ventana.root?.findAccessibilityNodeInfosByText(campo).orEmpty().firstOrNull { it.isEditable }?.performAction(
                AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, texto) },
            ) == true
        }
    }

    private fun atender(conexion: java.net.Socket) {
        val entrada = conexion.getInputStream().bufferedReader()
        val (metodo, ruta) = entrada.readLine().split(' ')
        val cabeceras = generateSequence { entrada.readLine().ifEmpty { null } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        repeat(cabeceras["content-length"]?.toInt() ?: 0) { entrada.read() }
        val archivo = "<d:response><d:href>/nota.txt</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>4</d:getcontentlength>" +
            "<d:getlastmodified>Fri, 26 Dec 2025 10:00:00 GMT</d:getlastmodified></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"
        val raiz = "<d:response><d:href>/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"
        val (codigo, cuerpo) = when {
            // ana:clave
            cabeceras["authorization"] != "Basic YW5hOmNsYXZl" -> 401 to ""
            metodo == "GET" -> 200 to "hola"
            else -> 207 to "<?xml version=\"1.0\"?><d:multistatus xmlns:d=\"DAV:\">${if (ruta == "/nota.txt") archivo else raiz + archivo}</d:multistatus>"
        }
        conexion.getOutputStream().run {
            write("HTTP/1.1 $codigo X\r\nContent-Type: ${if (codigo == 207) "application/xml" else "text/plain"}\r\nContent-Length: ${cuerpo.toByteArray().size}\r\nConnection: close\r\n\r\n$cuerpo".toByteArray())
            flush()
        }
    }
}
