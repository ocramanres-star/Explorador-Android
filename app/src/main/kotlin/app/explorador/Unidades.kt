package app.explorador

import android.content.Context
import android.os.storage.StorageManager
import java.io.File
import java.io.IOException
import java.nio.file.Files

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

    /** Si lo que se elimina se puede recuperar. Si no, se pregunta antes de borrarlo. */
    val conPapelera: Boolean get() = true

    /** Bytes libres, o null si no se sabe. */
    fun libre(carpeta: Elemento): Long?

    /** El elemento de esa carpeta que se llama así, o null si el nombre está libre. */
    fun hijo(carpeta: Elemento, nombre: String): Elemento? = listar(carpeta).firstOrNull { it.nombre == nombre }

    /** Una misma carpeta puede tener dos identificadores, por ejemplo si se escribió su ruta en minúsculas. */
    fun esElMismo(a: Elemento, b: Elemento): Boolean = a == b

    // Ninguna de estas sobrescribe nada, y todas devuelven el elemento como queda.

    @Throws(IOException::class)
    fun crearCarpeta(padre: Elemento, nombre: String): Elemento

    @Throws(IOException::class)
    fun renombrar(elemento: Elemento, nombre: String): Elemento

    /** Dentro de la misma unidad: cambia de sitio sin copiar los datos. */
    @Throws(IOException::class)
    fun mover(origen: Elemento, destino: Elemento, nombre: String): Elemento

    /** Se puede recuperar con [restaurar]. */
    @Throws(IOException::class)
    fun aPapelera(elemento: Elemento): Borrado

    @Throws(IOException::class)
    fun restaurar(borrado: Borrado): Elemento

    /** Para siempre. */
    @Throws(IOException::class)
    fun borrar(elemento: Elemento)
}

/** Cuántos archivos hay y cuánto ocupan: sirve para el progreso y para comprobar las copias. */
data class Contenido(val archivos: Int, val bytes: Long)

/** Aviso de avance y de cancelación de una operación larga. */
interface Control {
    val cancelado: Boolean
    fun avance(bytes: Long)
}

/** Un sitio cuyos archivos no están sueltos en el dispositivo: para usarlos hay que sacar antes una copia. */
interface UnidadDescargable : Unidad {
    @Throws(IOException::class)
    fun contenido(elemento: Elemento): Contenido

    /** Trae [origen], con todo lo que contenga, dentro de [carpeta] y con el nombre indicado. */
    @Throws(IOException::class)
    fun descargar(origen: Elemento, carpeta: File, nombre: String, control: Control)
}

/**
 * Lo que debe saber hacer un servicio en la nube. Añadir OneDrive o Google Drive consiste en
 * escribir otra clase como esta; la interfaz y [Traslado] no cambian.
 */
interface UnidadNube : UnidadDescargable {
    @Throws(IOException::class)
    fun subir(origen: File, destino: Elemento, nombre: String, control: Control): Elemento

    @Throws(IOException::class)
    fun copiar(origen: Elemento, destino: Elemento, nombre: String): Elemento

    /** Si el servicio no puede tener los dos en la misma carpeta. Algunos no distinguen las mayúsculas. */
    fun mismoNombre(uno: String, otro: String): Boolean = uno == otro

    fun elQueSeLlama(hijos: List<Elemento>, nombre: String) = hijos.firstOrNull { it.nombre == nombre } ?: hijos.firstOrNull { mismoNombre(it.nombre, nombre) }

    /** Detiene o reanuda las transferencias en curso. */
    fun pausar(pausa: Boolean)

    // Para mantener archivos en el dispositivo.

    /** Como está ahora el que tenía ese identificador, que puede ser otro. Null solo si es seguro que ya no está, o está en la papelera. */
    @Throws(IOException::class)
    fun vigente(id: String): Elemento? = elemento(id)

    /** Cambia lo que hay dentro de [elemento] por lo que hay en [origen]. El servicio guarda la versión anterior, si puede. */
    @Throws(IOException::class)
    fun reemplazar(elemento: Elemento, origen: File, control: Control): Elemento = throw IOException("no se puede guardar en $nombre")

    fun comoCopia(elemento: Elemento) = ComoCopia.IGUAL
}

/** Qué se consigue al descargar algo de la nube. Con lo convertido, lo que se cambie no se puede devolver a su sitio. */
enum class ComoCopia { IGUAL, CONVERTIDA, IMPOSIBLE }

class UnidadLocal(override val nombre: String, private val carpeta: File, override val extraible: Boolean) : Unidad {
    override val raiz = Elemento(carpeta.path, nombre, esCarpeta = true)
    val papelera = Papelera(carpeta)

    override fun contiene(id: String) = id.startsWith("/") && File(id).startsWith(carpeta)

    override fun elemento(id: String) = File(id).takeIf { it.exists() }?.let(::elementoDe)

    override fun listar(carpeta: Elemento) =
        (File(carpeta.id).listFiles() ?: throw IOException("no se puede leer la carpeta"))
            .filter { it.name != Papelera.CARPETA }.map(Elemento::de)

    override fun padre(elemento: Elemento) =
        if (elemento == raiz) null else File(elemento.id).parentFile?.let(::elementoDe)

    override fun libre(carpeta: Elemento) = File(carpeta.id).usableSpace

    override fun hijo(carpeta: Elemento, nombre: String) = File(carpeta.id, nombre).takeIf { it.exists() }?.let(Elemento::de)

    override fun esElMismo(a: Elemento, b: Elemento) =
        a == b || runCatching { Files.isSameFile(File(a.id).toPath(), File(b.id).toPath()) }.getOrDefault(false)

    override fun crearCarpeta(padre: Elemento, nombre: String): Elemento {
        val nueva = File(padre.id, nombre)
        if (nueva.exists()) throw IOException("ya existe un elemento con ese nombre")
        if (!nueva.mkdir()) throw IOException("no se puede crear la carpeta aquí")
        return Elemento.de(nueva)
    }

    override fun renombrar(elemento: Elemento, nombre: String): Elemento {
        val antes = File(elemento.id)
        val despues = File(antes.parentFile, nombre)
        if (!antes.exists()) throw IOException("ya no existe")
        // En la tablet «Foto» y «foto» son el mismo nombre: cambiar solo las mayúsculas sí se puede.
        if (despues.exists() && !esElMismo(elemento, Elemento.de(despues))) {
            throw IOException("ya existe un elemento con ese nombre")
        }
        if (!antes.renameTo(despues)) throw IOException("no se puede cambiar el nombre")
        return Elemento.de(despues)
    }

    override fun mover(origen: Elemento, destino: Elemento, nombre: String): Elemento {
        val nuevo = File(destino.id, nombre)
        Files.move(File(origen.id).toPath(), nuevo.toPath())
        return Elemento.de(nuevo)
    }

    override fun aPapelera(elemento: Elemento) = papelera.meter(File(elemento.id))

    override fun restaurar(borrado: Borrado) = Elemento.de(papelera.restaurar(File(borrado.guardado.id)))

    override fun borrar(elemento: Elemento) {
        val archivo = File(elemento.id)
        if (!archivo.exists()) throw IOException("ya no existe")
        if (!archivo.deleteRecursively()) throw IOException("no se ha podido borrar del todo")
    }

    private fun elementoDe(archivo: File) = if (archivo == carpeta) raiz else Elemento.de(archivo)
}

object Unidades {
    fun locales(contexto: Context): List<UnidadLocal> =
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
