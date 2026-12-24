package app.explorador

import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * Copia y mueve entre unidades de cualquier tipo. Entre unidades de la tablet lo hace [Copiador]; con
 * la nube sigue las mismas reglas: no sobrescribe nunca, comprueba la copia antes de darla por buena
 * y solo entonces quita el original. En la nube el original va a la papelera del servicio.
 */
class Traslado(
    private val cancelado: () -> Boolean = { false },
    private val progreso: (hecho: Long, total: Long) -> Unit = { _, _ -> },
) {
    private var total = 0L
    private var terminado = 0L

    fun transferir(
        origenes: List<Elemento>, desde: Unidad, destino: Elemento, hacia: Unidad, mover: Boolean,
    ): Resultado {
        if (desde !is UnidadNube && hacia !is UnidadNube) {
            return Copiador(cancelado, progreso)
                .transferir(origenes.map { File(it.id) }, File(destino.id), mover, desde.raiz == hacia.raiz)
        }
        val inicio = System.nanoTime()
        val errores = mutableListOf<String>()
        var hechos = 0
        var parado = false
        try {
            preparar(origenes, desde, destino, hacia)
            for (origen in origenes) {
                try {
                    if (cancelado()) throw Cancelado()
                    uno(origen, desde, destino, hacia, mover)
                    hechos++
                } catch (e: Cancelado) {
                    throw e
                } catch (e: Exception) {
                    errores += "${origen.nombre}: ${e.message ?: e.javaClass.simpleName}"
                }
            }
        } catch (_: Cancelado) {
            parado = true
        } catch (e: Exception) {
            errores += e.message ?: e.javaClass.simpleName
        }
        return Resultado(hechos, errores, terminado, (System.nanoTime() - inicio) / 1_000_000, parado)
    }

    private fun preparar(origenes: List<Elemento>, desde: Unidad, destino: Elemento, hacia: Unidad) {
        // Dentro de la misma nube no viajan datos: el servicio copia y mueve por su cuenta.
        if (desde.raiz == hacia.raiz) return
        total = origenes.sumOf { contenido(desde, it).bytes }
        val libre = hacia.libre(destino)
        if (libre != null && total > libre) throw IOException("No hay espacio suficiente en el destino")
    }

    private fun uno(origen: Elemento, desde: Unidad, destino: Elemento, hacia: Unidad, mover: Boolean) {
        when {
            desde is UnidadNube && desde.raiz == hacia.raiz -> dentroDeLaNube(origen, desde, destino, mover)
            desde is UnidadNube && hacia is UnidadNube ->
                throw IOException("todavía no se puede pasar directamente de una nube a otra")
            desde is UnidadNube -> bajar(origen, desde, File(destino.id), mover)
            hacia is UnidadNube -> subir(File(origen.id), hacia, destino, mover)
        }
    }

    private fun dentroDeLaNube(origen: Elemento, nube: UnidadNube, destino: Elemento, mover: Boolean) {
        if (generateSequence(destino) { nube.padre(it) }.any { it == origen }) {
            throw IOException("no se puede poner una carpeta dentro de sí misma")
        }
        if (mover && nube.padre(origen) == destino) return
        val nombre = nombreLibreEn(nube, destino, origen.nombre, origen.esCarpeta)
        if (mover) nube.mover(origen, destino, nombre) else nube.copiar(origen, destino, nombre)
    }

    private fun bajar(origen: Elemento, nube: UnidadNube, destino: File, mover: Boolean) {
        if (!destino.isDirectory) throw IOException("el destino ya no existe")
        val esperado = nube.contenido(origen)
        val temporal = File(destino, ".explorador-${System.nanoTime()}.parcial")
        if (!temporal.mkdir()) throw IOException("no se puede escribir en el destino")
        try {
            val nombre = nombreValido(origen.nombre)
            nube.descargar(origen, temporal, nombre, control(esperado.bytes))
            val bajado = File(temporal, nombre)
            if (!bajado.exists() || contenido(bajado) != esperado) {
                throw IOException("la descarga no está completa; el original sigue en ${nube.nombre}")
            }
            Files.move(bajado.toPath(), Copiador.nombreLibre(destino, bajado).toPath())
        } finally {
            temporal.deleteRecursively()
        }
        terminado += esperado.bytes
        if (mover) nube.aPapelera(origen)
    }

    private fun subir(origen: File, nube: UnidadNube, destino: Elemento, mover: Boolean) {
        if (!origen.exists()) throw IOException("ya no existe")
        val esperado = contenido(origen)
        val nombre = nombreLibreEn(nube, destino, origen.name, origen.isDirectory)
        var subido: Elemento? = null
        try {
            subido = nube.subir(origen, destino, nombre, control(esperado.bytes))
            // Se vuelve a medir el original: si ha cambiado durante la subida, no se puede borrar.
            if (nube.contenido(subido) != esperado || contenido(origen) != esperado) {
                throw IOException("la copia en ${nube.nombre} no coincide; se conserva el original")
            }
        } catch (e: IOException) {
            // Un archivo a medias no llega a aparecer; una carpeta sí. Su nombre estaba libre, así que
            // lo que haya ahora con él son los restos de esta subida.
            runCatching {
                val resto = subido ?: nube.listar(destino).firstOrNull { it.nombre == nombre && origen.isDirectory }
                resto?.let(nube::aPapelera)
            }
            throw e
        }
        terminado += esperado.bytes
        if (mover && !origen.deleteRecursively()) {
            throw IOException("copiado, pero no se pudo borrar del todo el original")
        }
    }

    private fun control(maximo: Long) = object : Control {
        override val cancelado get() = this@Traslado.cancelado()
        override fun avance(bytes: Long) = progreso(terminado + bytes.coerceIn(0, maximo), total)
    }

    private fun nombreLibreEn(nube: UnidadNube, carpeta: Elemento, nombre: String, esCarpeta: Boolean): String {
        val ocupados = nube.listar(carpeta).mapTo(HashSet()) { it.nombre }
        return nombreLibre(nombre, esCarpeta) { it in ocupados }
    }

    companion object {
        private val NO_VALIDOS = Regex("[\\x00-\\x1f\"*/:<>?\\\\|]")

        /** La nube admite nombres que una tarjeta SD no puede guardar. */
        fun nombreValido(nombre: String): String {
            val limpio = nombre.replace(NO_VALIDOS, "_").trimEnd('.', ' ')
            return limpio.ifEmpty { "_" }
        }

        fun contenido(unidad: Unidad, elemento: Elemento) =
            if (unidad is UnidadNube) unidad.contenido(elemento) else contenido(File(elemento.id))

        fun contenido(archivo: File): Contenido {
            var archivos = 0
            var bytes = 0L
            archivo.walkTopDown().filter { it.isFile }.forEach { archivos++; bytes += it.length() }
            return Contenido(archivos, bytes)
        }
    }
}

/** «foto.jpg» si está libre; si no, «foto (2).jpg», «foto (3).jpg»… */
fun nombreLibre(nombre: String, esCarpeta: Boolean, ocupado: (String) -> Boolean): String {
    if (!ocupado(nombre)) return nombre
    val punto = if (esCarpeta) -1 else nombre.lastIndexOf('.')
    val base = if (punto > 0) nombre.substring(0, punto) else nombre
    val extension = if (punto > 0) nombre.substring(punto) else ""
    return generateSequence(2) { it + 1 }.map { "$base ($it)$extension" }.first { !ocupado(it) }
}
