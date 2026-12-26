package app.explorador.nube

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import kotlin.concurrent.thread

class Pedido(val metodo: String, val ruta: String, val datos: Map<String, String>, val cabeceras: Map<String, String>, val cuerpo: ByteArray)

class Contestacion(val codigo: Int, val cuerpo: ByteArray = ByteArray(0), val cabeceras: Map<String, String> = emptyMap(), /** Corta la conexión tras enviar estos bytes. */ val corte: Int? = null) {
    constructor(codigo: Int, texto: String, cabeceras: Map<String, String> = emptyMap()) : this(codigo, texto.toByteArray(), cabeceras)
}

/** Un servidor web mínimo, para probar los servicios sin internet. Atiende una petición por conexión. */
class ServidorHttp(private val contestar: (Pedido) -> Contestacion) : AutoCloseable {
    private val puerta = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    val direccion = "http://127.0.0.1:${puerta.localPort}"

    init {
        thread(isDaemon = true) {
            while (!puerta.isClosed) runCatching { puerta.accept() }.onSuccess { conexion ->
                thread(isDaemon = true) { conexion.use { runCatching { atender(it.getInputStream(), it.getOutputStream()) } } }
            }
        }
    }

    private fun atender(entrada: InputStream, salida: java.io.OutputStream) {
        val (metodo, destino) = linea(entrada).split(' ')
        val cabeceras = generateSequence { linea(entrada).ifEmpty { null } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        val cuerpo = entrada.readNBytes(cabeceras["content-length"]?.toInt() ?: 0)
        val datos = destino.substringAfter('?', "").split('&').filter { it.isNotEmpty() }
            .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
        val respuesta = contestar(Pedido(cabeceras["x-http-method-override"] ?: metodo, destino.substringBefore('?'), datos, cabeceras, cuerpo))
        val cabecera = "HTTP/1.1 ${respuesta.codigo} X\r\nContent-Length: ${respuesta.cuerpo.size}\r\nConnection: close\r\n" +
            respuesta.cabeceras.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } + "\r\n"
        salida.write(cabecera.toByteArray())
        if (metodo != "HEAD") salida.write(respuesta.cuerpo, 0, respuesta.corte ?: respuesta.cuerpo.size)
        salida.flush()
    }

    private fun linea(entrada: InputStream): String {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val byte = entrada.read()
            if (byte < 0 || byte == '\n'.code) break
            if (byte != '\r'.code) bytes.write(byte)
        }
        return bytes.toString("UTF-8")
    }

    override fun close() = puerta.close()
}
