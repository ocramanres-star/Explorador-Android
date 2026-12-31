package app.explorador.nube

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.time.Instant

/** Google Drive, con su interfaz web (versión 3). */
class Drive(llave: Web.Llave, private val base: String = "https://www.googleapis.com", pausa: Long = 1000) : Servicio {
    override val nombre = NOMBRE
    override val prefijo = "gdrive:"
    private val web = Web(llave, ::explicar, ::pideEsperar, pausa)
    private val archivos = "$base/drive/v3/files"

    private val principal by lazy { JSONObject(web.pedir("GET", "$archivos/root?fields=id").cuerpo).getString("id") }

    override fun raiz() = principal

    override fun ficha(id: String): Ficha? {
        val respuesta = web.pedir("GET", "$archivos/$id?fields=$CAMPOS,trashed&$TODAS", vale = { it in 200..299 || it == 404 })
        if (respuesta.codigo == 404) return null
        val datos = JSONObject(respuesta.cuerpo)
        return if (datos.optBoolean("trashed")) null else leer(datos)
    }

    override fun hijos(carpeta: String): List<Ficha> {
        val pregunta = Web.codificar("'$carpeta' in parents and trashed = false")
        val todos = mutableListOf<Ficha>()
        var pagina = ""
        do {
            val datos = JSONObject(
                web.pedir("GET", "$archivos?q=$pregunta&pageSize=1000&fields=nextPageToken,files($CAMPOS)&$TODAS&includeItemsFromAllDrives=true$pagina").cuerpo,
            )
            val lista = datos.optJSONArray("files") ?: JSONArray()
            for (i in 0 until lista.length()) todos += leer(lista.getJSONObject(i))
            val siguiente = datos.optString("nextPageToken")
            pagina = "&pageToken=" + Web.codificar(siguiente)
        } while (siguiente.isNotEmpty())
        return todos
    }

    private fun leer(datos: JSONObject): Ficha {
        val id = datos.getString("id")
        val acceso = datos.optJSONObject("shortcutDetails")
        val tipo = acceso?.optString("targetMimeType") ?: datos.optString("mimeType")
        val conversion = CONVERSIONES[tipo]
        val nombre = datos.optString("name")
        return Ficha(
            id,
            if (conversion == null || nombre.endsWith(".${conversion.extension}")) nombre else "$nombre.${conversion.extension}",
            esCarpeta = tipo == CARPETA,
            // Un acceso directo no dice cuánto ocupa el otro.
            tamano = if (acceso != null && tipo != CARPETA && conversion == null) tamanoDe(acceso.optString("targetId")) else datos.optString("size").toLongOrNull() ?: 0,
            modificado = runCatching { Instant.parse(datos.optString("modifiedTime")).toEpochMilli() }.getOrDefault(0),
            padre = datos.optJSONArray("parents")?.optString(0)?.takeIf { it.isNotEmpty() },
            real = acceso?.optString("targetId")?.takeIf { it.isNotEmpty() } ?: id,
            conversion = conversion,
            bajable = tipo == CARPETA || conversion != null || !tipo.startsWith(DE_GOOGLE),
        )
    }

    private fun tamanoDe(id: String) = runCatching {
        JSONObject(web.pedir("GET", "$archivos/$id?fields=size&$TODAS").cuerpo).optString("size").toLong()
    }.getOrDefault(0)

    /** Null si la cuenta no tiene límite. */
    override fun libre(): Long? {
        val cuota = JSONObject(web.pedir("GET", "$base/drive/v3/about?fields=storageQuota(limit,usage)").cuerpo).getJSONObject("storageQuota")
        val limite = cuota.optString("limit").toLongOrNull() ?: return null
        return (limite - (cuota.optString("usage").toLongOrNull() ?: 0)).coerceAtLeast(0)
    }

    fun correo(): String =
        JSONObject(web.pedir("GET", "$base/drive/v3/about?fields=user(emailAddress)").cuerpo).getJSONObject("user").getString("emailAddress")

    private fun enviar(metodo: String, url: String, datos: JSONObject) =
        leer(JSONObject(web.pedir(metodo, "$url${if ('?' in url) "&" else "?"}fields=$CAMPOS&$TODAS", datos.toString().toByteArray()).cuerpo))

    override fun crearCarpeta(padre: String, nombre: String) =
        enviar("POST", archivos, JSONObject().put("name", nombre).put("mimeType", CARPETA).put("parents", JSONArray().put(padre)))

    override fun cambiar(ficha: Ficha, nombre: String, padre: String): Ficha {
        val traslado = if (padre == ficha.padre) "" else
            "?addParents=$padre" + ficha.padre?.let { "&removeParents=$it" }.orEmpty()
        return enviar("PATCH", "$archivos/${ficha.id}$traslado", JSONObject().put("name", nombre))
    }

    override fun copiar(ficha: Ficha, padre: String, nombre: String) =
        enviar("POST", "$archivos/${ficha.real}/copy", JSONObject().put("name", nombre).put("parents", JSONArray().put(padre)))

    override fun aPapelera(ficha: Ficha) = enviar("PATCH", "$archivos/${ficha.id}", JSONObject().put("trashed", true))

    override fun restaurar(ficha: Ficha, padre: String, nombre: String): Ficha {
        val vuelta = enviar("PATCH", "$archivos/${ficha.id}", JSONObject().put("trashed", false))
        return if (nombre == vuelta.nombre) vuelta else cambiar(vuelta, vuelta.conversion?.let { nombre.removeSuffix(".${it.extension}") } ?: nombre, padre)
    }

    override fun borrar(ficha: Ficha) {
        web.pedir("DELETE", "$archivos/${ficha.id}?$TODAS")
    }

    override fun bajar(ficha: Ficha, destino: File, avance: (Long) -> Unit) {
        val url = ficha.conversion?.let { "$archivos/${ficha.real}/export?mimeType=${Web.codificar(it.tipo)}" } ?: "$archivos/${ficha.real}?alt=media&$TODAS"
        web.bajar(url, destino, avance)
    }

    override fun subir(origen: File, padre: String, nombre: String, avance: (Long) -> Unit): Ficha {
        return enviarDatos("POST", "", JSONObject().put("name", nombre).put("parents", JSONArray().put(padre)), origen, avance)
    }

    override fun sustituir(ficha: Ficha, origen: File, avance: (Long) -> Unit): Ficha {
        val nueva = enviarDatos("PATCH", "/${ficha.real}", JSONObject(), origen, avance)
        return if (ficha.esAcceso) ficha(ficha.id) ?: throw IOException("ya no existe en Google Drive") else nueva
    }

    private fun enviarDatos(metodo: String, cual: String, datos: JSONObject, origen: File, avance: (Long) -> Unit): Ficha {
        datos.put("modifiedTime", Instant.ofEpochMilli(origen.lastModified()).toString())
        val sesion = web.pedir(
            metodo, "$base/upload/drive/v3/files$cual?uploadType=resumable&fields=$CAMPOS&$TODAS", datos.toString().toByteArray(),
            cabeceras = mapOf("X-Upload-Content-Length" to origen.length().toString()),
        ).cabecera("Location") ?: throw IOException("Google Drive no ha empezado la subida")
        return leer(JSONObject(subirPorTrozos(web, sesion, origen, conLlave = true, avance)))
    }

    private companion object {
        const val NOMBRE = "Google Drive"
        const val DE_GOOGLE = "application/vnd.google-apps."
        const val CARPETA = DE_GOOGLE + "folder"
        const val CAMPOS = "id,name,mimeType,size,modifiedTime,parents,shortcutDetails(targetId,targetMimeType)"
        const val TODAS = "supportsAllDrives=true"
        const val OFFICE = "application/vnd.openxmlformats-officedocument."

        val CONVERSIONES = mapOf(
            DE_GOOGLE + "document" to Conversion(OFFICE + "wordprocessingml.document", "docx"),
            DE_GOOGLE + "spreadsheet" to Conversion(OFFICE + "spreadsheetml.sheet", "xlsx"),
            DE_GOOGLE + "presentation" to Conversion(OFFICE + "presentationml.presentation", "pptx"),
            DE_GOOGLE + "drawing" to Conversion("application/pdf", "pdf"),
        )

        fun motivo(cuerpo: String) = runCatching {
            JSONObject(cuerpo).getJSONObject("error").getJSONArray("errors").getJSONObject(0).getString("reason")
        }.getOrDefault("")

        fun pideEsperar(codigo: Int, cuerpo: String) =
            codigo == 429 || codigo == 403 && motivo(cuerpo) in setOf("rateLimitExceeded", "userRateLimitExceeded")

        fun explicar(codigo: Int, cuerpo: String): String = when (val motivo = motivo(cuerpo)) {
            "accessNotConfigured" -> "falta activar «Google Drive API» en el proyecto de Google"
            "storageQuotaExceeded" -> "no queda espacio en tu cuenta de Google"
            "exportSizeLimitExceeded" -> "Google no convierte documentos tan grandes"
            "rateLimitExceeded", "userRateLimitExceeded" -> "Google pide esperar un poco antes de seguir"
            "downloadQuotaExceeded" -> "ese archivo ha llegado a su límite de descargas"
            else -> when (codigo) {
                401 -> "Google ha retirado el permiso; vuelve a entrar en Opciones, «Cuentas y servicios»"
                403 -> "no tienes permiso en Google Drive"
                404 -> "ya no existe en Google Drive"
                else -> "error $codigo de Google Drive" + if (motivo.isEmpty()) "" else " ($motivo)"
            }
        }
    }
}

/** Lo que hacen igual Google Drive y OneDrive: enviar un archivo a trozos, y seguir desde el último que llegó. Devuelve la última respuesta. */
internal fun subirPorTrozos(web: Web, sesion: String, origen: File, conLlave: Boolean, avance: (Long) -> Unit): String {
    val total = origen.length()
    if (total == 0L) return web.pedir("PUT", sesion, ByteArray(0), BINARIO, conLlave = conLlave).cuerpo
    RandomAccessFile(origen, "r").use { archivo ->
        var sitio = 0L
        var parado = 0
        while (true) {
            avance(0)
            val trozo = ByteArray(minOf(TROZO_SUBIDA.toLong(), total - sitio).toInt())
            archivo.seek(sitio)
            archivo.readFully(trozo)
            val respuesta = web.pedir(
                "PUT", sesion, trozo, BINARIO, mapOf("Content-Range" to "bytes $sitio-${sitio + trozo.size - 1}/$total"), conLlave,
                // 308 en Google y 202 en Microsoft: falta más.
                vale = { it in 200..299 || it == 308 },
            )
            if (respuesta.codigo == 200 || respuesta.codigo == 201) {
                avance(trozo.size.toLong())
                return respuesta.cuerpo
            }
            val siguiente = if (respuesta.codigo == 308) {
                respuesta.cabecera("Range")?.substringAfter('-')?.toLongOrNull()?.plus(1) ?: 0
            } else {
                runCatching { JSONObject(respuesta.cuerpo).getJSONArray("nextExpectedRanges").getString(0).substringBefore('-').toLong() }.getOrDefault(sitio + trozo.size)
            }
            if (siguiente <= sitio && ++parado > 3 || siguiente >= total) throw IOException("la subida se ha parado")
            avance((siguiente - sitio).coerceAtLeast(0))
            sitio = siguiente
        }
    }
}

private const val BINARIO = "application/octet-stream"

/** Múltiplo de 256 KB, que pide Google, y de 320 KB, que pide Microsoft. */
private const val TROZO_SUBIDA = 5 * 1280 * 1024
