package app.explorador.nube

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLEncoder
import java.net.UnknownHostException

class Respuesta(val codigo: Int, val cuerpo: String, private val conexion: HttpURLConnection) {
    fun cabecera(nombre: String): String? = conexion.getHeaderField(nombre)
}

/** Peticiones a un servicio con el permiso de la persona. Vuelve a intentarlo cuando el servicio pide esperar. */
class Web(
    private val llave: Llave,
    /** Explica una respuesta de error. */
    private val explicar: (codigo: Int, cuerpo: String) -> String,
    /** Si el servicio pide ir más despacio. */
    private val pideEsperar: (codigo: Int, cuerpo: String) -> Boolean = { codigo, _ -> codigo == 429 },
    private val pausa: Long = 1000,
) {
    /** El permiso para usar una cuenta. Si se indica el [caducado], consigue otro. */
    fun interface Llave {
        @Throws(IOException::class)
        fun dar(caducado: String?): String
    }

    fun pedir(
        metodo: String, url: String, cuerpo: ByteArray? = null, tipo: String = JSON, cabeceras: Map<String, String> = emptyMap(),
        conLlave: Boolean = true, vale: (Int) -> Boolean = { it in 200..299 },
    ): Respuesta = insistir(repetible = metodo != "POST", conLlave) { permiso ->
        val conexion = abrir(metodo, url, permiso, cabeceras)
        conexion.instanceFollowRedirects = false
        if (cuerpo != null) {
            conexion.doOutput = true
            conexion.setRequestProperty("Content-Type", tipo)
            conexion.setFixedLengthStreamingMode(cuerpo.size)
            conexion.outputStream.use { it.write(cuerpo) }
        }
        val codigo = conexion.responseCode
        val texto = if (codigo >= 400) conexion.errorStream.leer() else runCatching { conexion.inputStream }.getOrNull().leer()
        if (!vale(codigo)) throw Rechazo(codigo, texto)
        Respuesta(codigo, texto, conexion)
    }

    /** Si se corta, sigue por donde iba. */
    fun bajar(url: String, destino: File, avance: (Long) -> Unit, conLlave: Boolean = true) {
        destino.outputStream().use { salida ->
            var escritos = 0L
            var cortes = 0
            while (true) {
                try {
                    insistir(repetible = true, conLlave) { permiso ->
                        val conexion = abrir("GET", url, permiso, if (escritos > 0) mapOf("Range" to "bytes=$escritos-") else emptyMap())
                        val codigo = conexion.responseCode
                        if (codigo !in 200..299) throw Rechazo(codigo, conexion.errorStream.leer())
                        if (escritos > 0 && codigo != 206) throw IOException("la descarga se ha cortado")
                        val largo = conexion.contentLengthLong
                        val inicio = escritos
                        conexion.inputStream.use { entrada ->
                            val trozo = ByteArray(TROZO)
                            while (true) {
                                avance(0)
                                val leidos = try {
                                    entrada.read(trozo)
                                } catch (e: IOException) {
                                    throw Corte(e)
                                }
                                if (leidos < 0) break
                                salida.write(trozo, 0, leidos)
                                escritos += leidos
                                avance(leidos.toLong())
                            }
                        }
                        if (largo >= 0 && escritos - inicio < largo) throw Corte(null)
                    }
                    return
                } catch (e: Corte) {
                    if (++cortes > INTENTOS) throw IOException("se ha perdido la conexión", e)
                    Thread.sleep(pausa * cortes)
                }
            }
        }
    }

    private class Rechazo(val codigo: Int, val cuerpo: String) : IOException("error $codigo")

    private class Corte(causa: Throwable?) : IOException(causa)

    private fun <T> insistir(repetible: Boolean, conLlave: Boolean, accion: (String?) -> T): T {
        var intento = 0
        var renovado = false
        var permiso = if (conLlave) llave.dar(null) else null
        while (true) {
            try {
                return accion(permiso)
            } catch (e: Rechazo) {
                val espera = pideEsperar(e.codigo, e.cuerpo) || repetible && e.codigo in 500..599
                when {
                    e.codigo == 401 && conLlave && !renovado -> {
                        renovado = true
                        permiso = llave.dar(permiso)
                    }
                    espera && intento < INTENTOS -> Thread.sleep(pausa shl intento++)
                    else -> throw IOException(explicar(e.codigo, e.cuerpo))
                }
            } catch (_: UnknownHostException) {
                throw IOException("no hay conexión a internet")
            } catch (e: java.net.SocketException) {
                if (!repetible || intento++ >= INTENTOS) throw IOException("se ha perdido la conexión", e)
                Thread.sleep(pausa)
            } catch (e: SocketTimeoutException) {
                if (!repetible || intento++ >= INTENTOS) throw IOException("el servicio no responde", e)
            }
        }
    }

    private fun abrir(metodo: String, url: String, permiso: String?, cabeceras: Map<String, String>): HttpURLConnection {
        val conexion = URI(url).toURL().openConnection() as HttpURLConnection
        try {
            conexion.requestMethod = metodo
        } catch (_: ProtocolException) {
            // Java, al contrario que Android, no conoce PATCH.
            conexion.requestMethod = "POST"
            conexion.setRequestProperty("X-HTTP-Method-Override", metodo)
        }
        conexion.connectTimeout = 15_000
        conexion.readTimeout = 60_000
        if (permiso != null) conexion.setRequestProperty("Authorization", "Bearer $permiso")
        cabeceras.forEach(conexion::setRequestProperty)
        return conexion
    }

    private fun InputStream?.leer() = this?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()

    companion object {
        const val JSON = "application/json; charset=UTF-8"
        private const val INTENTOS = 4
        private const val TROZO = 128 * 1024

        fun codificar(texto: String): String = URLEncoder.encode(texto, "UTF-8").replace("+", "%20")
    }
}
