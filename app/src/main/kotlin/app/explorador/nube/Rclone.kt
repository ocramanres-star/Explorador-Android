package app.explorador.nube

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.OffsetDateTime
import java.util.concurrent.atomic.AtomicInteger

/**
 * Una nube de las que sabe usar rclone. Aquí el identificador de cada cosa es su ruta, sin barra delante, y la carpeta
 * principal es la ruta vacía. [remota] es el nombre que tiene en su configuración.
 */
class Rclone(override val nombre: String, override val prefijo: String, private val remota: String, private val motor: Ordenes = Motor, private val pausa: Long = 150) : Servicio {
    override val conPapelera get() = false

    /** En OneDrive o Dropbox, «Foto» y «foto» son el mismo archivo. */
    private val sinMayusculas by lazy {
        motor.pedir("operations/fsinfo", JSONObject().put("fs", "$remota:")).getJSONObject("Features").optBoolean("CaseInsensitive")
    }

    override fun mismoNombre(uno: String, otro: String) = uno == otro || uno.equals(otro, ignoreCase = true) && sinMayusculas

    private fun aqui(ruta: String) = JSONObject().put("fs", "$remota:").put("remote", ruta)

    private fun unir(carpeta: String, nombre: String) = if (carpeta.isEmpty()) nombre else "$carpeta/$nombre"

    override fun raiz() = ""

    override fun ficha(id: String): Ficha? {
        if (id.isEmpty()) return Ficha("", nombre, esCarpeta = true)
        return motor.pedir("operations/stat", aqui(id).put("opt", LISTA)).optJSONObject("item")?.let { leer(it, id.substringBeforeLast('/', "")) }
    }

    override fun hijos(carpeta: String): List<Ficha> {
        val lista = motor.pedir("operations/list", aqui(carpeta).put("opt", LISTA)).optJSONArray("list") ?: JSONArray()
        return (0 until lista.length()).map { leer(lista.getJSONObject(it), carpeta) }
    }

    private fun leer(datos: JSONObject, padre: String): Ficha {
        val nombre = datos.getString("Name")
        val carpeta = datos.optBoolean("IsDir")
        val cuando = runCatching { OffsetDateTime.parse(datos.optString("ModTime")).toInstant().toEpochMilli() }.getOrDefault(0)
        return Ficha(
            unir(padre, nombre), nombre, carpeta, if (carpeta) 0 else datos.optLong("Size").coerceAtLeast(0),
            // Es lo que pone rclone cuando el servicio no dice la fecha de una carpeta.
            if (cuando == SIN_FECHA) 0 else cuando, padre,
        )
    }

    override fun libre(): Long? = motor.pedir("operations/about", JSONObject().put("fs", "$remota:")).run { if (has("free")) getLong("free") else null }

    override fun crearCarpeta(padre: String, nombre: String): Ficha {
        val ruta = unir(padre, nombre)
        motor.pedir("operations/mkdir", aqui(ruta))
        return Ficha(ruta, nombre, esCarpeta = true, padre = padre)
    }

    // ---- Cambiar de sitio ----

    override fun cambiar(ficha: Ficha, nombre: String, padre: String): Ficha {
        val ruta = unir(padre, nombre)
        if (ruta == ficha.id) return ficha
        if (ficha.esCarpeta && ruta.equals(ficha.id, ignoreCase = true)) {
            // Cambiar solo las mayúsculas de una carpeta: para muchos servicios ya está ahí.
            val paso = "$ruta ${System.currentTimeMillis()}"
            llevar(ficha.id, paso, carpeta = true)
            llevar(paso, ruta, carpeta = true)
        } else {
            llevar(ficha.id, ruta, ficha.esCarpeta)
        }
        return ficha(ruta) ?: throw IOException("$nombre no ha confirmado el cambio")
    }

    private fun llevar(antes: String, ahora: String, carpeta: Boolean) {
        if (carpeta) {
            trabajar("sync/move", JSONObject().put("srcFs", "$remota:$antes").put("dstFs", "$remota:$ahora").put("createEmptySrcDirs", true).put("deleteEmptySrcDirs", true)) {}
        } else {
            trabajar("operations/movefile", entre("$remota:", antes, "$remota:", ahora)) {}
        }
    }

    override fun copiar(ficha: Ficha, padre: String, nombre: String): Ficha {
        val ruta = unir(padre, nombre)
        trabajar("operations/copyfile", entre("$remota:", ficha.id, "$remota:", ruta)) {}
        return confirmada(ruta)
    }

    /**
     * No hay una manera común de sacar algo de la papelera de cada servicio. Lo que hay que poder deshacer se aparta unos
     * días en una carpeta oculta, como en los servidores de la red local.
     */
    override fun aPapelera(ficha: Ficha): Ficha {
        limpiar()
        val lugar = "$APARTE/${System.currentTimeMillis()}-${cuenta.incrementAndGet()}"
        motor.pedir("operations/mkdir", aqui(lugar))
        return cambiar(ficha, ficha.nombre, lugar)
    }

    private fun limpiar() {
        val limite = System.currentTimeMillis() - DIAS * 24 * 60 * 60 * 1000L
        // La primera vez no está.
        val viejos = runCatching { hijos(APARTE) }.getOrDefault(emptyList()).filter { suyo -> suyo.nombre.substringBefore('-').toLongOrNull()?.let { it < limite } == true }
        viejos.forEach { runCatching { borrar(it) } }
    }

    override fun restaurar(ficha: Ficha, padre: String, nombre: String): Ficha {
        val vuelta = cambiar(ficha, nombre, padre)
        // La carpeta en la que estaba apartado, si queda vacía.
        ficha.padre?.takeIf { it.startsWith("$APARTE/") }?.let { runCatching { motor.pedir("operations/rmdir", aqui(it)) } }
        return vuelta
    }

    /** Los servicios que tienen papelera lo dejan en ella. */
    override fun borrar(ficha: Ficha) {
        if (ficha.id.isEmpty()) throw IOException("no se puede eliminar")
        motor.pedir(if (ficha.esCarpeta) "operations/purge" else "operations/deletefile", aqui(ficha.id))
    }

    // ---- Llevar datos ----

    override fun bajar(ficha: Ficha, destino: File, avance: (Long) -> Unit) = try {
        trabajar("operations/copyfile", entre("$remota:", ficha.id, destino.parent!!, destino.name), avance)
    } catch (e: IOException) {
        destino.delete()
        throw e
    }

    override fun subir(origen: File, padre: String, nombre: String, avance: (Long) -> Unit): Ficha {
        val ruta = unir(padre, nombre)
        trabajar("operations/copyfile", entre(origen.parent!!, origen.name, "$remota:", ruta), avance)
        return confirmada(ruta)
    }

    override fun sustituir(ficha: Ficha, origen: File, avance: (Long) -> Unit) = subir(origen, ficha.padre ?: ficha.id.substringBeforeLast('/', ""), ficha.nombre, avance)

    private fun confirmada(ruta: String) = ficha(ruta) ?: throw IOException("$nombre no ha confirmado que lo tenga")

    private fun entre(deFs: String, de: String, aFs: String, a: String) = JSONObject()
        .put("srcFs", deFs).put("srcRemote", de).put("dstFs", aFs).put("dstRemote", a)
        // Se copia siempre: si no, dos archivos con el mismo tamaño y la misma fecha se darían por iguales.
        .put("_config", JSONObject().put("IgnoreTimes", true))

    /** Lo que puede durar: rclone lo hace por su cuenta y se le pregunta cómo va. [avance] puede lanzar una excepción para pararlo. */
    private fun trabajar(orden: String, datos: JSONObject, avance: (Long) -> Unit) {
        val grupo = "piexplorer-${cuenta.incrementAndGet()}"
        val suyo = JSONObject().put("group", grupo).put("short", true)
        val tarea = JSONObject().put("jobid", motor.pedir(orden, datos.put("_async", true).put("_group", grupo)).getLong("jobid"))
        var contados = 0L
        fun contar() {
            val ahora = runCatching { motor.pedir("core/stats", suyo).optLong("bytes") }.getOrDefault(contados)
            // Si rclone reintenta un trozo, vuelve a contarlo.
            avance((ahora - contados).coerceAtLeast(0))
            contados = maxOf(contados, ahora)
        }
        try {
            var espera = minOf(10L, pausa)
            while (true) {
                val estado = motor.pedir("job/status", tarea)
                if (estado.optBoolean("finished")) {
                    if (!estado.optBoolean("success")) throw IOException(Motor.explicar(estado.optString("error")))
                    contar()
                    return
                }
                contar()
                Thread.sleep(espera)
                espera = minOf(espera * 2, pausa)
            }
        } catch (e: Exception) {
            parar(tarea)
            throw e
        } finally {
            runCatching { motor.pedir("core/stats-delete", JSONObject().put("group", grupo)) }
        }
    }

    /** Hasta que no ha parado puede seguir escribiendo. */
    private fun parar(tarea: JSONObject) {
        runCatching { motor.pedir("job/stop", tarea) }
        val limite = System.nanoTime() + 10_000_000_000
        while (System.nanoTime() < limite && runCatching { !motor.pedir("job/status", tarea).optBoolean("finished") }.getOrDefault(false)) Thread.sleep(20)
    }

    private companion object {
        const val APARTE = ".piexplorer"
        const val DIAS = 7
        const val SIN_FECHA = 946684800000L
        val LISTA = JSONObject().put("noMimeType", true)
        val cuenta = AtomicInteger()
    }
}
