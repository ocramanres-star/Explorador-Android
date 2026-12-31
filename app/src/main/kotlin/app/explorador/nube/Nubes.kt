package app.explorador.nube

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import app.explorador.Cancelado
import app.explorador.Operaciones
import app.explorador.Respaldo
import app.explorador.Resultado
import app.explorador.Tarea
import app.explorador.nombreLibre
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.concurrent.thread

/** Una de las nubes que se han añadido con rclone. */
class Nube(val clave: String, val tipo: TipoNube, val nombre: String, convertidos: () -> File) {
    val remota get() = "pi-$clave"
    val unidad = UnidadConCopias(
        UnidadServicio(Rclone(nombre, "nube-$clave:", remota), convertidos), { SinConexion.copias("nube-$clave") }, { SinConexion.hayRed }, alTocar = SinConexion::repasar,
    )
}

/** Las que hay, y cómo se entra en ellas. Solo se cambia desde el hilo principal. */
object Nubes {
    private lateinit var datos: SharedPreferences
    private lateinit var app: Context
    private val principal = Handler(Looper.getMainLooper())

    var todas = emptyList<Nube>()
        private set

    /** Si se está entrando en una. Todas vuelven del navegador por el mismo sitio: solo puede haber una a la vez. */
    var entrando = false
        private set

    fun iniciar(contexto: Context) {
        if (::datos.isInitialized) return
        app = contexto.applicationContext
        Motor.iniciar(app)
        datos = app.getSharedPreferences("nubes", Context.MODE_PRIVATE)
        todas = datos.getString(LISTA, null).orEmpty().lines().mapNotNull { linea ->
            val campos = linea.split('\t').map(Respaldo::desescapar)
            val tipo = TipoNube.entries.firstOrNull { it.name == campos.getOrNull(1) }
            if (tipo == null || campos.size < 3) null else nube(campos[0], tipo, campos[2])
        }
        todas.forEach(::suCuenta)
    }

    private fun nube(clave: String, tipo: TipoNube, nombre: String) = Nube(clave, tipo, nombre) { File(app.cacheDir, "convertidos") }

    private fun suCuenta(nube: Nube) = SinConexion.ponerCuenta("nube-${nube.clave}", nube.clave)

    /** Con otro nombre si ya hay una que se llama así: los avisos las distinguen por él. */
    fun nombrePara(pedido: String): String {
        val puestos = SinConexion.unidades.map { it.nombre.lowercase() }.toSet() + "google drive"
        return nombreLibre(pedido, esCarpeta = true) { it.lowercase() in puestos }
    }

    /** [abrir] recibe la dirección en la que se da permiso. [alAcabar] recibe la nube o por qué no se ha podido; ninguna de las dos, si se ha cancelado. */
    fun anadir(tipo: TipoNube, nombre: String, parametros: Map<String, String>, abrir: (String) -> Unit, alAcabar: (Nube?, String?) -> Unit) {
        val nueva = nube(UUID.randomUUID().toString().take(8), tipo, nombrePara(nombre))
        entrar(nueva, "config/create", parametros, abrir) { fallo, cancelado ->
            if (fallo == null && !cancelado) {
                suCuenta(nueva)
                poner(todas + nueva)
                alAcabar(nueva, null)
            } else {
                olvidar(nueva)
                alAcabar(null, fallo)
            }
        }
    }

    /** Pide otra vez permiso para una que ya está, con la misma cuenta. */
    fun volverAEntrar(nube: Nube, abrir: (String) -> Unit, alAcabar: (Nube?, String?) -> Unit) =
        entrar(nube, "config/update", emptyMap(), abrir) { fallo, cancelado ->
            Cuentas.alCambiar()
            if (fallo == null && !cancelado) SinConexion.repasar(yaMismo = true)
            alAcabar(nube.takeIf { fallo == null && !cancelado }, fallo)
        }

    private fun entrar(nube: Nube, orden: String, parametros: Map<String, String>, abrir: (String) -> Unit, alAcabar: (String?, Boolean) -> Unit) {
        if (entrando) return alAcabar("ya se está entrando en otra nube", false)
        entrando = true
        // Mientras se está en el navegador, Android congelaría la aplicación y no se enteraría de que vuelve.
        val tarea = Tarea(if (nube.tipo.vuelta == null) "Entrando en ${nube.nombre}" else "Entrando en ${nube.nombre}: sigue en el navegador", conDatos = true, aparte = true)
        Operaciones.lanzar(app, tarea, {
            Entrada(Motor).entrar(nube.remota, nube.tipo, orden, parametros, { tarea.parada }) { url -> principal.post { abrir(url) } }
            Resultado()
        }) { resultado ->
            entrando = false
            alAcabar(if (tarea.parada) null else resultado.fallos.firstOrNull()?.motivo, tarea.parada)
        }
    }

    fun quitar(nube: Nube) {
        SinConexion.olvidarCuenta("nube-${nube.clave}")
        poner(todas - nube)
        olvidar(nube)
    }

    private fun olvidar(nube: Nube) {
        thread(name = "olvidar nube") { runCatching { Entrada(Motor).olvidar(nube.remota) } }
    }

    private fun poner(nuevas: List<Nube>) {
        todas = nuevas
        datos.edit().putString(LISTA, nuevas.joinToString("\n") { nube -> listOf(nube.clave, nube.tipo.name, nube.nombre).joinToString("\t", transform = Respaldo::escapar) }).apply()
        Cuentas.alCambiar()
    }

    private const val LISTA = "lista"
}

/** Los pasos para entrar en una nube. Con el navegador, rclone espera la vuelta en una dirección del propio dispositivo. */
class Entrada(private val motor: Ordenes, private val pausa: Long = 200) {
    @Throws(IOException::class)
    fun entrar(remota: String, tipo: TipoNube, orden: String, parametros: Map<String, String>, parada: () -> Boolean, abrir: (String) -> Unit) {
        val datos = JSONObject().put("name", remota).put("_async", true).put("opt", JSONObject().put("obscure", true))
            .put("parameters", JSONObject(parametros + ("config_template" to PAGINA)))
        if (orden == "config/create") datos.put("type", tipo.motor)
        val tarea = JSONObject().put("jobid", motor.pedir(orden, datos).getLong("jobid"))
        var abierta = false
        while (true) {
            val estado = motor.pedir("job/status", tarea)
            if (estado.optBoolean("finished")) {
                if (parada()) throw Cancelado()
                if (!estado.optBoolean("success")) throw IOException(Motor.explicar(estado.optString("error")))
                break
            }
            if (tipo.vuelta != null) {
                val espera = motor.pedir("config/oauthstatus", JSONObject())
                if (espera.optString("status") == "running") {
                    if (parada()) runCatching { motor.pedir("config/oauthstop", JSONObject()) }
                    else if (!abierta) {
                        abierta = true
                        abrir(espera.getString("authUrl"))
                    }
                }
            }
            if (parada()) runCatching { motor.pedir("job/stop", tarea) }
            Thread.sleep(pausa)
        }
        // Hasta que no se ve lo que hay no se sabe si los datos valen.
        motor.pedir("fscache/clear", JSONObject())
        motor.pedir("operations/list", JSONObject().put("fs", "$remota:").put("remote", "").put("opt", JSONObject().put("noMimeType", true)))
    }

    fun olvidar(remota: String) {
        motor.pedir("config/delete", JSONObject().put("name", remota))
        motor.pedir("fscache/clear", JSONObject())
    }

    private companion object {
        /** Lo que se ve en el navegador al terminar. */
        const val PAGINA = "<!DOCTYPE html><html lang=\"es\"><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\"><title>PiExplorer</title>" +
            "<body style=\"font-family:sans-serif;margin:15vh auto;max-width:30em;padding:0 1em;text-align:center\">" +
            "{{if .OK}}<h1>Listo</h1><p>Ya puedes cerrar esta página y volver a PiExplorer.</p>" +
            "{{else}}<h1>No se ha podido entrar</h1><p>{{.Description}}</p><p>Vuelve a PiExplorer para probar otra vez.</p>{{end}}</body></html>"
    }
}
