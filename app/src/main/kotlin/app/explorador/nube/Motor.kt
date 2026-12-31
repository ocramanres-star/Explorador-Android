package app.explorador.nube

import android.content.Context
import app.explorador.mega.CajaFuerte
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/** A quien [Rclone] le pide las cosas: una orden de rclone con sus datos. Lanza una excepción si no sale bien. */
fun interface Ordenes {
    @Throws(IOException::class)
    fun pedir(orden: String, datos: JSONObject): JSONObject
}

/**
 * rclone, compilado dentro de la aplicación desde `motor/`. Ocupa memoria, así que no se carga hasta que se usa una de sus
 * nubes. Los permisos y las contraseñas están en su configuración, cifrada con una clave que guarda la [CajaFuerte].
 */
object Motor : Ordenes {
    private lateinit var app: Context
    private var listo = false

    fun iniciar(contexto: Context) {
        app = contexto.applicationContext
    }

    private external fun llamar(orden: ByteArray, datos: ByteArray): ByteArray?

    @Synchronized private fun preparar() {
        if (listo) return
        try {
            System.loadLibrary("motor")
        } catch (e: UnsatisfiedLinkError) {
            throw IOException("esta versión de la aplicación no trae el motor de las nubes", e)
        }
        val ruta = File(app.noBackupFilesDir, "nubes/configuracion")
        val caja = CajaFuerte(app)
        val clave = caja.leer(CLAVE) ?: UUID.randomUUID().toString().also {
            // Sin su clave, la que hubiera no se puede leer.
            ruta.delete()
            caja.guardar(CLAVE, it)
        }
        ruta.parentFile?.mkdirs()
        arrancar(ruta, clave, app.cacheDir)
        listo = true
    }

    private fun arrancar(ruta: File, clave: String, provisional: File) {
        directa("motor/iniciar", JSONObject().put("ruta", ruta.path).put("clave", clave).put("provisional", provisional.path))
    }

    /** Solo para las pruebas que no se hacen en Android. */
    internal fun arrancarSuelto(biblioteca: File, carpeta: File) {
        System.load(biblioteca.path)
        arrancar(File(carpeta, "configuracion"), "clave de prueba", carpeta)
        listo = true
    }

    override fun pedir(orden: String, datos: JSONObject): JSONObject {
        preparar()
        return directa(orden, datos)
    }

    private fun directa(orden: String, datos: JSONObject): JSONObject {
        val bytes = llamar(orden.toByteArray(), datos.toString().toByteArray()) ?: throw IOException("no queda memoria")
        val respuesta = JSONObject(bytes.toString(Charsets.UTF_8))
        // Las tareas también tienen «error», pero no «status».
        if (respuesta.has("error") && respuesta.opt("status") is Int) throw IOException(explicar(respuesta.optString("error")))
        return respuesta
    }

    /** Lo que dice rclone, que está en inglés, en pocas palabras. Lo que no se reconoce se enseña tal cual. */
    fun explicar(error: String): String {
        fun dice(vararg trozos: String) = trozos.any { error.contains(it, ignoreCase = true) }
        return when {
            dice("oauth authentication was cancelled") -> "se ha cancelado"
            dice("access_denied") -> "no se ha dado permiso"
            dice("no such host", "network is unreachable", "no route to host") -> "no se encuentra el servicio: comprueba la conexión y la dirección"
            dice("address already in use") -> "ya hay otra aplicación usando la entrada; ciérrala y vuelve a probar"
            dice("invalid_client", "unauthorized_client", "AADSTS700016", "AADSTS7000218") -> "el servicio no reconoce los datos de registro de la aplicación"
            dice("invalid_grant", "couldn't fetch token", "empty token found", "expired_access_token", "invalid_access_token") ->
                "el permiso ha caducado: vuelve a entrar en Opciones, «Cuentas y servicios»"
            dice("401", "unauthorized", "invalid username", "password is incorrect") -> "el servicio no acepta el usuario o la contraseña"
            dice("certificate", "x509") -> "el certificado de ese servidor no es de confianza"
            dice("connection refused") -> "el servidor no acepta la conexión"
            dice("quota", "insufficient_space", "insufficientstorage", "507 ", "storage_limit") -> "no queda espacio en esa nube"
            dice("too many requests", "ratelimit", "rate limit", "429") -> "el servicio pide esperar un poco antes de seguir"
            dice("file_size_limit") -> "el archivo es más grande de lo que admite tu cuenta"
            dice("timeout", "deadline exceeded", "connection reset", "unexpected EOF") -> "se ha perdido la conexión"
            dice("object not found", "directory not found", "itemnotfound", "not_found") -> "ya no existe"
            dice("access_denied", "accessdenied", "403") -> "no tienes permiso"
            else -> error.lineSequence().first().take(300)
        }
    }

    private const val CLAVE = "nubes"
}
