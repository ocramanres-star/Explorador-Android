package app.explorador

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Lo que hay que saber para devolver algo de la papelera a su sitio. */
class Borrado(
    /** El elemento tal como está ahora, ya en la papelera. */
    val guardado: Elemento,
    /** La carpeta de la que salió. */
    val carpeta: Elemento,
    val nombre: String,
)

/**
 * La papelera de una unidad de la tablet. Está en una carpeta oculta de la propia unidad: así borrar y
 * restaurar solo cambia de sitio el archivo, sin copiarlo. Cada elemento tiene su carpeta, con
 * «origen» (de dónde salió) y «dentro/», que lo guarda con su nombre de siempre.
 */
class Papelera(private val raiz: File) {
    private val base = File(raiz, "$CARPETA/papelera")
    private val parciales = File(raiz, "$CARPETA/parcial")

    fun meter(archivo: File): Borrado {
        if (!archivo.exists()) throw IOException("ya no existe")
        val padre = archivo.parentFile ?: throw IOException("no se puede eliminar")
        val ficha = nueva(base)
        try {
            DataOutputStream(File(ficha, "origen").outputStream()).use { it.writeUTF(padre.relativeTo(raiz).path) }
            val dentro = File(ficha, "dentro")
            if (!dentro.mkdir()) throw IOException("no se puede escribir en la papelera")
            val guardado = File(dentro, archivo.name)
            Files.move(archivo.toPath(), guardado.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return Borrado(Elemento.de(guardado), Elemento.de(padre), archivo.name)
        } catch (e: Exception) {
            // Solo si sigue vacía: lo que hubiera llegado a entrar no se toca.
            if (File(ficha, "dentro").list().isNullOrEmpty()) ficha.deleteRecursively()
            throw e as? IOException ?: IOException(e)
        }
    }

    fun listar(): List<Borrado> = base.listFiles().orEmpty().mapNotNull(::leer)

    /** Lo devuelve a su carpeta, que vuelve a crear si hace falta. Si el nombre está ocupado, conserva ambos. */
    fun restaurar(guardado: File): File {
        val ficha = fichaDe(guardado)
        val borrado = leer(ficha) ?: throw IOException("ya no está en la papelera")
        val carpeta = File(borrado.carpeta.id)
        if (!carpeta.isDirectory && !carpeta.mkdirs()) throw IOException("no se puede volver a crear su carpeta")
        val destino = Copiador.nombreLibre(carpeta, guardado)
        Files.move(guardado.toPath(), destino.toPath())
        ficha.deleteRecursively()
        return destino
    }

    fun borrar(guardado: File) {
        if (!fichaDe(guardado).deleteRecursively()) throw IOException("no se ha podido borrar del todo")
    }

    /** Un sitio de la misma unidad para copias a medias: lo que quede ahí nunca está completo. */
    fun parcial(): File = nueva(parciales)

    /** Restos de copias que se interrumpieron al cerrarse la app. Solo se llama sin copias en marcha. */
    fun limpiarParciales() {
        parciales.deleteRecursively()
    }

    private fun leer(ficha: File): Borrado? {
        val guardado = File(ficha, "dentro").listFiles()?.singleOrNull() ?: return null
        val origen = runCatching { DataInputStream(File(ficha, "origen").inputStream()).use { it.readUTF() } }.getOrDefault("")
        return Borrado(Elemento.de(guardado), Elemento.de(File(raiz, origen).normalize()), guardado.name)
    }

    /** La ficha de un elemento, comprobando que de verdad es de esta papelera: lo siguiente puede ser borrarla. */
    private fun fichaDe(guardado: File): File {
        val ficha = guardado.parentFile?.parentFile
        if (ficha == null || ficha.parentFile != base) throw IOException("no está en la papelera")
        return ficha
    }

    private fun nueva(donde: File): File {
        if (!donde.isDirectory) {
            if (!donde.mkdirs()) throw IOException("no se puede escribir en esta unidad")
            // Para que la galería no enseñe lo que hay dentro.
            runCatching { File(raiz, "$CARPETA/.nomedia").createNewFile() }
        }
        var clave = System.currentTimeMillis()
        repeat(1000) {
            val carpeta = File(donde, (clave++).toString())
            if (carpeta.mkdir()) return carpeta
            // Si no se crea y tampoco existía, no es cuestión de nombre.
            if (!carpeta.exists()) throw IOException("no se puede escribir en esta unidad")
        }
        throw IOException("no se puede escribir en esta unidad")
    }

    /** Cuándo se eliminó: es el nombre de su ficha. */
    fun fecha(borrado: Borrado): Long = File(borrado.guardado.id).parentFile?.parentFile?.name?.toLongOrNull() ?: 0

    companion object {
        /** No aparece nunca en las listas, ni siquiera al ver los elementos ocultos. */
        const val CARPETA = ".piexplorer"
    }
}

/** Las papeleras de todas las unidades de la tablet, reunidas como en Windows. La de MEGA es la de su servicio. */
class UnidadPapelera(private val locales: List<UnidadLocal>) : Unidad {
    override val nombre = "Papelera"
    override val raiz = RAIZ
    override val extraible = false

    override fun contiene(id: String) = id.startsWith(PREFIJO)
    override fun elemento(id: String) = if (id == RAIZ.id) RAIZ else listar(RAIZ).firstOrNull { it.id == id }

    override fun listar(carpeta: Elemento) = locales.flatMap { unidad ->
        unidad.papelera.listar().map {
            val e = it.guardado
            Elemento(PREFIJO + e.id, e.nombre, e.esCarpeta, e.tamano, unidad.papelera.fecha(it))
        }
    }

    override fun padre(elemento: Elemento) = if (elemento == RAIZ) null else RAIZ
    override fun libre(carpeta: Elemento): Long? = null

    fun restaurar(elemento: Elemento): Elemento {
        val (unidad, archivo) = real(elemento)
        return Elemento.de(unidad.papelera.restaurar(archivo))
    }

    override fun borrar(elemento: Elemento) {
        val (unidad, archivo) = real(elemento)
        unidad.papelera.borrar(archivo)
    }

    private fun real(elemento: Elemento): Pair<UnidadLocal, File> {
        val ruta = elemento.id.removePrefix(PREFIJO)
        val unidad = Unidades.de(locales, ruta) as? UnidadLocal ?: throw IOException("su unidad ya no está")
        return unidad to File(ruta)
    }

    override fun crearCarpeta(padre: Elemento, nombre: String) = noSePuede()
    override fun renombrar(elemento: Elemento, nombre: String) = noSePuede()
    override fun mover(origen: Elemento, destino: Elemento, nombre: String) = noSePuede()
    override fun aPapelera(elemento: Elemento) = noSePuede()
    override fun restaurar(borrado: Borrado) = noSePuede()

    private fun noSePuede(): Nothing = throw IOException("no se puede hacer dentro de la papelera")

    companion object {
        private const val PREFIJO = "papelera:"
        val RAIZ = Elemento(PREFIJO, "Papelera", esCarpeta = true)
    }
}
