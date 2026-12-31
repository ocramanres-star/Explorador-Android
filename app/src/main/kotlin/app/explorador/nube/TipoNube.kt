package app.explorador.nube

import java.net.URI

/** Las nubes que se pueden añadir con rclone, y qué pide cada una. Para añadir otra hay que incluirla también en `motor/`. */
enum class TipoNube(
    val titulo: String,
    /** Cómo la llama rclone. */
    val motor: String,
    val campos: List<Campo>,
    /** Lo que hay que saber para rellenarlos. */
    val ayuda: String,
    val fijos: Map<String, String> = emptyMap(),
    /** La dirección a la que vuelve el navegador, que hay que registrar en el servicio. Null si no se entra con el navegador. */
    val vuelta: String? = null,
) {
    ONEDRIVE(
        "OneDrive", "onedrive", listOf(Campo.ID),
        "Antes hay que registrar PiExplorer en Microsoft, una sola vez. En entra.microsoft.com, en «Registros de aplicaciones», crea uno para cuentas de cualquier " +
            "directorio y cuentas personales. En «Autenticación», añade la plataforma «Aplicaciones móviles y de escritorio» con esta dirección:",
        mapOf("disable_site_permission" to "true"), "http://localhost:53682/",
    ),
    DROPBOX(
        "Dropbox", "dropbox", listOf(Campo.ID),
        "Antes hay que registrar PiExplorer en Dropbox, una sola vez. En dropbox.com/developers/apps, crea una aplicación con acceso «Full Dropbox». En «Permissions», marca " +
            "account_info.read, files.metadata.write, files.content.read, files.content.write y sharing.write. El identificador es la «App key». En «Redirect URIs», añade esta dirección:",
        mapOf("batch_mode" to "off"), "http://localhost:53682/",
    ),
    BOX(
        "Box", "box", listOf(Campo.ID, Campo.SECRETO),
        "Antes hay que registrar PiExplorer en Box, una sola vez. En app.box.com/developers/console, crea una aplicación con «User Authentication (OAuth 2.0)» y permiso para " +
            "leer y escribir archivos. En «OAuth 2.0 Redirect URI», pon esta dirección:",
        vuelta = "http://127.0.0.1:53682/",
    ),
    PCLOUD(
        "pCloud", "pcloud", listOf(Campo.ID, Campo.SECRETO),
        "Antes hay que registrar PiExplorer en pCloud, en docs.pcloud.com/my_apps. Si ahora no dejan crear aplicaciones, cancela y añade pCloud como «Otra nube con WebDAV». " +
            "En «Redirect URIs», pon esta dirección:",
        vuelta = "http://localhost:53682/",
    ),
    KOOFR(
        "Koofr", "koofr", listOf(Campo("user", "Correo de tu cuenta"), Campo("password", "Contraseña de aplicación", secreto = true)),
        "No sirve tu contraseña de siempre: crea una para PiExplorer en la web de Koofr, en Preferencias, «Contraseña».", mapOf("provider" to "koofr"),
    ),
    NEXTCLOUD(
        "Nextcloud", "webdav", listOf(Campo.DIRECCION, Campo.USUARIO, Campo.CONTRASENA),
        "La dirección es la que usas en el navegador, como https://nube.ejemplo.com. Si entras con un código además de la contraseña, crea en Nextcloud una contraseña de aplicación, en Ajustes, «Seguridad».",
        mapOf("vendor" to "nextcloud"),
    ),
    WEBDAV(
        "Otra nube con WebDAV", "webdav", listOf(Campo.DIRECCION, Campo.USUARIO, Campo.CONTRASENA),
        "Muchas nubes dan una dirección WebDAV en su ayuda. La de pCloud es https://ewebdav.pcloud.com para las cuentas de Europa y https://webdav.pcloud.com para las de Estados Unidos, " +
            "con el correo y la contraseña de siempre.",
        mapOf("vendor" to "other"),
    );

    /** Lo que se le dice a rclone, o por qué no se puede. */
    fun preparar(escrito: Map<String, String>): Result<Map<String, String>> {
        val datos = campos.associate { it.clave to escrito[it.clave].orEmpty().let { texto -> if (it.secreto) texto else texto.trim() } }.toMutableMap()
        campos.firstOrNull { datos.getValue(it.clave).isEmpty() }?.let { return Result.failure(IllegalArgumentException("Falta: ${it.titulo.lowercase()}.")) }
        datos["url"]?.let { url ->
            val completa = direccion(url, datos["user"].orEmpty()) ?: return Result.failure(
                IllegalArgumentException("Esa dirección no sirve. Tiene que empezar por https://; sin la «s» solo se admite dentro de tu red, porque la contraseña viajaría sin cifrar."),
            )
            datos["url"] = completa
        }
        return Result.success(datos + fijos)
    }

    private fun direccion(escrita: String, usuario: String): String? {
        val sitio = runCatching { URI(if ("://" in escrita) escrita else "https://$escrita") }.getOrNull() ?: return null
        val servidor = sitio.host ?: return null
        if (sitio.scheme != "https" && !(sitio.scheme == "http" && EN_CASA.matches(servidor))) return null
        val texto = sitio.toString().trimEnd('/')
        return if (this == NEXTCLOUD && "/remote.php" !in texto) "$texto/remote.php/dav/files/${Web.codificar(usuario)}" else texto
    }

    class Campo(val clave: String, val titulo: String, val secreto: Boolean = false) {
        companion object {
            val ID = Campo("client_id", "Identificador de la aplicación")
            val SECRETO = Campo("client_secret", "Secreto de la aplicación", secreto = true)
            val DIRECCION = Campo("url", "Dirección")
            val USUARIO = Campo("user", "Usuario")
            val CONTRASENA = Campo("pass", "Contraseña", secreto = true)
        }
    }

    private companion object {
        val EN_CASA = Regex("""localhost|127\.\d+\.\d+\.\d+|10\.\d+\.\d+\.\d+|192\.168\.\d+\.\d+|172\.(1[6-9]|2\d|3[01])\.\d+\.\d+|[^.]+(\.local|\.lan|\.home\.arpa)?""", RegexOption.IGNORE_CASE)
    }
}
