package app.explorador.nube

import android.accounts.Account
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * El permiso para usar Google Drive. Lo gestiona Android con las cuentas que ya tiene el dispositivo: la app nunca ve
 * la contraseña ni guarda nada que sirva para entrar. Google reconoce la app por su nombre de paquete y su firma.
 */
class LlaveGoogle(contexto: Context, private val correo: () -> String?) : Web.Llave {
    private val cliente = Identity.getAuthorizationClient(contexto)
    private val permisos = listOf(Scope("https://www.googleapis.com/auth/drive"))

    /** Dura cerca de una hora. Google Play lo guarda y lo renueva. */
    @Volatile private var ultima: String? = null

    private fun peticion() = AuthorizationRequest.builder().setRequestedScopes(permisos)
        .apply { correo()?.let { setAccount(Account(it, "com.google")) } }.build()

    override fun dar(caducado: String?): String {
        if (caducado == null) ultima?.let { return it }
        if (caducado != null) esperar { cliente.clearToken(ClearTokenRequest.builder().setToken(caducado).build()) }
        val respuesta = esperar { cliente.authorize(peticion()) }
        if (respuesta.hasResolution()) throw IOException("hay que volver a entrar en Google Drive, en Opciones, «Cuentas y servicios»")
        return respuesta.accessToken?.also { ultima = it } ?: throw IOException("Google no ha dado permiso")
    }

    private fun <T> esperar(tarea: () -> com.google.android.gms.tasks.Task<T>): T = try {
        Tasks.await(tarea(), 30, TimeUnit.SECONDS)
    } catch (e: ExecutionException) {
        throw IOException(explicar(e.cause ?: e))
    } catch (_: TimeoutException) {
        throw IOException("Google no responde")
    }

    /** [preguntar] recibe la pantalla de Google con la que se elige la cuenta, si hace falta. Los avisos llegan por el hilo principal. */
    fun pedir(actividad: Activity, preguntar: (PendingIntent) -> Unit, alAcabar: (String?) -> Unit) {
        Identity.getAuthorizationClient(actividad).authorize(peticion())
            .addOnSuccessListener { respuesta ->
                val pantalla = respuesta.pendingIntent
                if (respuesta.hasResolution() && pantalla != null) preguntar(pantalla) else alAcabar(recibir(respuesta))
            }
            .addOnFailureListener { alAcabar(explicar(it)) }
    }

    /**
     * Lo que ha contestado la pantalla de Google. Null si hay permiso. Cuando Google no reconoce la app también
     * dice que se ha cancelado, igual que si se cierra la pantalla: el motivo, si lo da, solo está en [datos].
     */
    fun leer(datos: Intent?): String? = when (datos) {
        null -> CANCELADO
        else -> try {
            recibir(cliente.getAuthorizationResultFromIntent(datos))
        } catch (e: ApiException) {
            explicar(e)
        }
    }

    private fun recibir(respuesta: AuthorizationResult): String? {
        ultima = respuesta.accessToken
        return if (ultima == null) "Google no ha dado permiso" else null
    }

    /** Google olvida que la app tenía permiso. */
    fun retirar() {
        ultima = null
        val cuenta = correo() ?: return
        cliente.revokeAccess(RevokeAccessRequest.builder().setAccount(Account(cuenta, "com.google")).setScopes(permisos).build())
    }

    private fun explicar(error: Throwable): String = when ((error as? ApiException)?.statusCode) {
        CommonStatusCodes.CANCELED -> CANCELADO + error.message?.let { " (Google dice: $it)" }.orEmpty()
        CommonStatusCodes.NETWORK_ERROR, CommonStatusCodes.TIMEOUT -> "no hay conexión con Google"
        CommonStatusCodes.DEVELOPER_ERROR -> "Google todavía no conoce esta aplicación: falta registrarla en su consola"
        else -> "Google ha respondido con un error" + error.message?.let { ": $it" }.orEmpty()
    }

    companion object {
        const val CANCELADO = "Google ha cerrado la pantalla sin dar permiso"
    }
}
