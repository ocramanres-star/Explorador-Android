package app.explorador

import android.content.Context
import android.os.storage.StorageManager
import java.io.File
import java.io.IOException

/**
 * Un archivo o una carpeta de cualquier unidad. El [id] es único en toda la app y se puede guardar:
 * es la ruta en las unidades de la tablet y «mega:…» en MEGA.
 */
class Elemento(
    val id: String,
    val nombre: String,
    val esCarpeta: Boolean,
    val tamano: Long = 0,
    /** Fecha de modificación en milisegundos. */
    val modificado: Long = 0,
) {
    override fun equals(other: Any?) = other is Elemento && other.id == id
    override fun hashCode() = id.hashCode()
    override fun toString() = id

    companion object {
        fun de(archivo: File) =
            Elemento(archivo.path, archivo.name, archivo.isDirectory, archivo.length(), archivo.lastModified())
    }
}

/** Un sitio con archivos: el almacenamiento de la tablet, una tarjeta SD o un servicio en la nube. */
interface Unidad {
    val nombre: String
    val raiz: Elemento
    val extraible: Boolean

    /** Si el identificador pertenece a esta unidad, exista o no el elemento. */
    fun contiene(id: String): Boolean

    // Lo que sigue puede tardar o esperar a la red: nunca desde el hilo principal.

    fun elemento(id: String): Elemento?

    @Throws(IOException::class)
    fun listar(carpeta: Elemento): List<Elemento>

    /** La carpeta que lo contiene, o null si ya es la raíz. */
    fun padre(elemento: Elemento): Elemento?

    /** Bytes libres, o null si no se sabe. */
    fun libre(carpeta: Elemento): Long?
}

/** Cuántos archivos hay y cuánto ocupan: sirve para el progreso y para comprobar las copias. */
data class Contenido(val archivos: Int, val bytes: Long)

/** Aviso de avance y de cancelación de una operación larga. */
interface Control {
    val cancelado: Boolean
    fun avance(bytes: Long)
}

/**
 * Lo que debe saber hacer un servicio en la nube. Añadir OneDrive o Google Drive consiste en
 * escribir otra clase como esta; la interfaz y [Traslado] no cambian.
 */
interface UnidadNube : Unidad {
    @Throws(IOException::class)
    fun contenido(elemento: Elemento): Contenido

    /** Descarga [origen], con todo lo que contenga, dentro de [carpeta] y con el nombre indicado. */
    @Throws(IOException::class)
    fun descargar(origen: Elemento, carpeta: File, nombre: String, control: Control)

    @Throws(IOException::class)
    fun subir(origen: File, destino: Elemento, nombre: String, control: Control): Elemento

    @Throws(IOException::class)
    fun copiar(origen: Elemento, destino: Elemento, nombre: String)

    @Throws(IOException::class)
    fun mover(origen: Elemento, destino: Elemento, nombre: String)

    /** Lo envía a la papelera del servicio: se puede recuperar. */
    @Throws(IOException::class)
    fun aPapelera(elemento: Elemento)
}

class UnidadLocal(override val nombre: String, private val carpeta: File, override val extraible: Boolean) : Unidad {
    override val raiz = Elemento(carpeta.path, nombre, esCarpeta = true)

    override fun contiene(id: String) = id.startsWith("/") && File(id).startsWith(carpeta)

    override fun elemento(id: String) = File(id).takeIf { it.exists() }?.let(::elementoDe)

    override fun listar(carpeta: Elemento) =
        (File(carpeta.id).listFiles() ?: throw IOException("no se puede leer la carpeta")).map(Elemento::de)

    override fun padre(elemento: Elemento) =
        if (elemento == raiz) null else File(elemento.id).parentFile?.let(::elementoDe)

    override fun libre(carpeta: Elemento) = File(carpeta.id).usableSpace

    private fun elementoDe(archivo: File) = if (archivo == carpeta) raiz else Elemento.de(archivo)
}

object Unidades {
    fun locales(contexto: Context): List<Unidad> =
        contexto.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { volumen ->
            volumen.directory?.let { raiz ->
                val nombre = if (volumen.isPrimary) "Interno" else volumen.getDescription(contexto)
                UnidadLocal(nombre, raiz, volumen.isRemovable)
            }
        }

    fun de(unidades: List<Unidad>, id: String): Unidad? =
        unidades.filter { it.contiene(id) }.maxByOrNull { it.raiz.id.length }

    /** Desde la unidad hasta el elemento, para la barra de direcciones. */
    fun cadena(unidad: Unidad, elemento: Elemento): List<Elemento> =
        generateSequence(elemento) { unidad.padre(it) }.toList().asReversed()

    fun ruta(unidad: Unidad, elemento: Elemento): List<String> = cadena(unidad, elemento).map { it.nombre }

    /**
     * Busca lo escrito en la barra de direcciones: «Interno/Documentos» o «/storage/…». Admite la
     * barra invertida de Windows y no distingue mayúsculas si no hay una coincidencia exacta.
     */
    @Throws(IOException::class)
    fun buscar(unidades: List<Unidad>, escrito: String): Elemento? {
        val limpio = escrito.trim().replace('\\', '/')
        if (limpio.startsWith("/")) {
            val ruta = File(limpio).normalize().path
            return de(unidades, ruta)?.elemento(ruta)
        }
        val partes = limpio.split('/').filter { it.isNotBlank() }
        val unidad = partes.firstOrNull()?.let { inicio -> unidades.firstOrNull { it.nombre.equals(inicio, ignoreCase = true) } }
            ?: return null
        return partes.drop(1).fold(unidad.raiz as Elemento?) { actual, nombre ->
            actual?.takeIf { it.esCarpeta }?.let(unidad::listar)?.let { hijos ->
                hijos.firstOrNull { it.nombre == nombre } ?: hijos.firstOrNull { it.nombre.equals(nombre, ignoreCase = true) }
            }
        }
    }
}
