package app.explorador.nube

import java.io.File
import java.io.IOException

/** Lo que un servicio cuenta de uno de sus archivos o carpetas. */
data class Ficha(
    val id: String,
    /** Como se ve en la app. A los documentos que se convierten al bajarlos se les añade la extensión que tendrán. */
    val nombre: String,
    val esCarpeta: Boolean,
    val tamano: Long = 0,
    val modificado: Long = 0,
    /** La carpeta en la que está, o null si no se sabe o está suelto. */
    val padre: String? = null,
    /** De dónde salen los datos. Un acceso directo tiene los de otro. */
    val real: String = id,
    /** Solo existe dentro del servicio, y para bajarlo hay que convertirlo a este tipo. */
    val conversion: Conversion? = null,
    /** Ni siquiera se puede convertir, como un formulario. */
    val bajable: Boolean = true,
) {
    val esAcceso get() = real != id
}

data class Conversion(val tipo: String, val extension: String)

/**
 * Las operaciones de un servicio web de archivos en el que todo tiene un identificador propio.
 * [UnidadServicio] las convierte en una unidad como las demás. Todas pueden tardar.
 */
interface Servicio {
    val nombre: String
    val prefijo: String

    /** Si lo eliminado se puede sacar de su papelera desde aquí. */
    val conPapelera: Boolean get() = true

    /** Si el servicio no puede tener los dos en la misma carpeta. */
    fun mismoNombre(uno: String, otro: String): Boolean = uno == otro

    /** El identificador de la carpeta principal. */
    @Throws(IOException::class)
    fun raiz(): String

    /** Null si no existe o está en la papelera. */
    @Throws(IOException::class)
    fun ficha(id: String): Ficha?

    @Throws(IOException::class)
    fun hijos(carpeta: String): List<Ficha>

    fun libre(): Long?

    @Throws(IOException::class)
    fun crearCarpeta(padre: String, nombre: String): Ficha

    /** Cambia el nombre y, si se indica otra carpeta, también de sitio. */
    @Throws(IOException::class)
    fun cambiar(ficha: Ficha, nombre: String, padre: String): Ficha

    /** Solo archivos. */
    @Throws(IOException::class)
    fun copiar(ficha: Ficha, padre: String, nombre: String): Ficha

    /** Devuelve cómo queda, para poder recuperarlo. */
    @Throws(IOException::class)
    fun aPapelera(ficha: Ficha): Ficha

    @Throws(IOException::class)
    fun restaurar(ficha: Ficha, padre: String, nombre: String): Ficha

    /** Para siempre. */
    @Throws(IOException::class)
    fun borrar(ficha: Ficha)

    /** [avance] recibe cada trozo que llega, y puede lanzar una excepción para pararlo. */
    @Throws(IOException::class)
    fun bajar(ficha: Ficha, destino: File, avance: (Long) -> Unit)

    @Throws(IOException::class)
    fun subir(origen: File, padre: String, nombre: String, avance: (Long) -> Unit): Ficha

    /** Cambia lo que hay dentro de un archivo, que sigue siendo el mismo. */
    @Throws(IOException::class)
    fun sustituir(ficha: Ficha, origen: File, avance: (Long) -> Unit): Ficha
}
