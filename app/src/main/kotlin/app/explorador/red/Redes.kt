package app.explorador.red

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import app.explorador.mega.CajaFuerte
import java.util.UUID
import kotlin.concurrent.thread

/** Los servidores de la red local que se han añadido. Las contraseñas van cifradas. Solo se cambia desde el hilo principal. */
object Redes {
    private lateinit var datos: SharedPreferences
    private lateinit var caja: CajaFuerte
    private val principal = Handler(Looper.getMainLooper())

    var unidades = emptyList<UnidadRed>()
        private set
    var alCambiar: () -> Unit = {}

    fun iniciar(contexto: Context) {
        if (::datos.isInitialized) return
        caja = CajaFuerte(contexto.applicationContext)
        datos = contexto.applicationContext.getSharedPreferences("servidores", Context.MODE_PRIVATE)
        unidades = datos.getString(LISTA, null).orEmpty().lines().mapNotNull(Servidor::leer).map(::unidad)
    }

    private fun unidad(servidor: Servidor) = UnidadRed(servidor) { caja.leer(SECRETO + servidor.clave).orEmpty() }

    fun claveNueva() = UUID.randomUUID().toString().take(8)

    /** Entra en el servidor sin guardar nada. [alAcabar] recibe por qué no se ha podido, o null si todo va bien. Sin [contrasena], usa la guardada. */
    fun probar(servidor: Servidor, contrasena: String?, alAcabar: (String?) -> Unit) {
        thread(name = "probar servidor") {
            val prueba = UnidadRed(servidor) { contrasena ?: caja.leer(SECRETO + servidor.clave).orEmpty() }
            val fallo = runCatching { prueba.listar(prueba.raiz).forEach { if (servidor.compartida.isNotEmpty()) prueba.listar(it) } }.exceptionOrNull()
            prueba.cerrar()
            principal.post { alAcabar(fallo?.let(UnidadRed::explicar)) }
        }
    }

    /** Añade uno o cambia los datos del que tiene la misma clave. */
    fun guardar(servidor: Servidor, contrasena: String?) {
        if (contrasena != null) caja.guardar(SECRETO + servidor.clave, contrasena)
        val nueva = unidad(servidor)
        val sitio = unidades.indexOfFirst { it.servidor.clave == servidor.clave }
        val anterior = unidades.getOrNull(sitio)
        poner(if (anterior == null) unidades + nueva else unidades.toMutableList().apply { this[sitio] = nueva })
        anterior?.let(::cerrar)
    }

    fun quitar(unidad: UnidadRed) {
        caja.borrar(SECRETO + unidad.servidor.clave)
        poner(unidades - unidad)
        cerrar(unidad)
    }

    private fun poner(nuevas: List<UnidadRed>) {
        unidades = nuevas
        datos.edit().putString(LISTA, nuevas.joinToString("\n") { it.servidor.escribir() }).apply()
        alCambiar()
    }

    private fun cerrar(unidad: UnidadRed) {
        thread(name = "cerrar servidor") { unidad.cerrar() }
    }

    private const val LISTA = "lista"
    private const val SECRETO = "red-"
}
