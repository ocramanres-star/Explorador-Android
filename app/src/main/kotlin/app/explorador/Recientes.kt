package app.explorador

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import java.io.File

/** Un archivo que se ha abierto desde el explorador, y cuándo. */
data class Reciente(val id: String, val nombre: String, val tamano: Long, val modificado: Long, val hora: Long)

/**
 * El historial de archivos abiertos, con el último primero. Solo guarda dónde están: quitar algo de aquí
 * nunca toca el archivo.
 */
object Recientes {
    const val MAXIMO = 500
    private lateinit var datos: SharedPreferences

    /** Leer cientos de archivos lleva un rato: no se hace hasta que hacen falta. */
    @Volatile private var leida: List<Reciente>? = null
    val lista: List<Reciente>
        get() = leida ?: synchronized(this) {
            leida ?: runCatching { leer(datos.getString("lista", null)!!) }.getOrDefault(emptyList()).also { leida = it }
        }

    fun iniciar(contexto: Context) {
        if (::datos.isInitialized) return
        datos = contexto.applicationContext.getSharedPreferences("recientes", Context.MODE_PRIVATE)
    }

    fun poner(nueva: List<Reciente>) {
        leida = nueva
        val texto = JSONArray(nueva.map { JSONArray(listOf(it.id, it.nombre, it.tamano, it.modificado, it.hora)) }).toString()
        datos.edit().putString("lista", texto).apply()
    }

    private fun leer(texto: String): List<Reciente> {
        val todos = JSONArray(texto)
        return (0 until todos.length()).map(todos::getJSONArray).map {
            Reciente(it.getString(0), it.getString(1), it.getLong(2), it.getLong(3), it.getLong(4))
        }
    }

    // ---- Sin Android ----

    /** Lo que se vuelve a abrir pasa a ser lo primero, y lo más antiguo se descarta. */
    fun con(lista: List<Reciente>, nuevo: Reciente, maximo: Int) =
        (listOf(nuevo) + lista.filter { it.id != nuevo.id }).take(maximo)

    /** Si alguna de las carpetas en las que está, desde la unidad hasta el archivo, es oculta. */
    fun enOculta(cadena: List<Elemento>) = cadena.dropLast(1).any { it.nombre.startsWith(".") }

    /** Sin lo abierto desde ese momento. */
    fun sinDesde(lista: List<Reciente>, momento: Long) = lista.filter { it.hora < momento }

    fun seguir(lista: List<Reciente>, cambio: Cambio.Movido) = lista.map { reciente ->
        val nuevo = cambio.seguir(reciente.id)
        when {
            nuevo == null -> reciente
            nuevo == cambio.ahora.id -> reciente.copy(id = nuevo, nombre = cambio.ahora.nombre)
            else -> reciente.copy(id = nuevo)
        }
    }

    /** Con la fecha en la que se abrió, que es por la que se ordena. */
    fun elemento(reciente: Reciente) = Elemento(reciente.id, reciente.nombre, false, reciente.tamano, reciente.hora)

    /** El archivo de verdad, con su propia fecha. */
    fun real(elemento: Elemento): Elemento {
        if (elemento.id.startsWith("/")) return Elemento.de(File(elemento.id))
        val reciente = lista.firstOrNull { it.id == elemento.id } ?: return elemento
        return Elemento(reciente.id, reciente.nombre, false, reciente.tamano, reciente.modificado)
    }

    /** Los que siguen en su sitio. Los de una tarjeta que se ha sacado vuelven a verse al ponerla. Puede tardar. */
    fun disponibles() = lista.filter { !it.id.startsWith("/") || File(it.id).exists() }
}

/** El historial, visto como una carpeta más. Sus elementos son los archivos de verdad. */
object UnidadRecientes : UnidadVirtual(Elemento("recientes:", "Recientes", esCarpeta = true)) {
    override fun listar(carpeta: Elemento) = Recientes.disponibles().map(Recientes::elemento)
}
