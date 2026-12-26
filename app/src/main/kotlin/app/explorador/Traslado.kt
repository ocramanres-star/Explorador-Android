package app.explorador

import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * Copia y mueve entre unidades de cualquier tipo, sin arriesgar los originales. La copia se hace en un
 * sitio aparte, se comprueba, recibe su nombre definitivo y solo entonces se quita el original. Lo que
 * se reemplaza va antes a la papelera, así que todo se puede deshacer.
 */
class Traslado(private val guia: Guia = GuiaAutomatica(), private val alAcabar: (Elemento) -> Unit = {}) {
    private var total = 0L
    private var terminado = 0L
    private var hechos = 0
    private val fallos = mutableListOf<Fallo>()
    private val cambios = mutableListOf<Cambio>()

    /** Respuestas dadas «para todos», según lo que se podía elegir. */
    private val recordadas = HashMap<Decision?, Decision>()
    private val copiador = Copiador(guia) {
        terminado += it
        guia.progreso(terminado, total)
    }

    fun transferir(origenes: List<Elemento>, desde: Unidad, destino: Elemento, hacia: Unidad, mover: Boolean): Resultado {
        val inicio = System.nanoTime()
        var parado = false
        try {
            if (guia.cancelado) throw Cancelado()
            if (preparar(origenes, desde, destino, hacia, mover)) {
                origenes.forEach {
                    val antes = fallos.size
                    intentar(it, desde, destino, hacia, mover)
                    if (fallos.size == antes) alAcabar(it)
                }
            }
        } catch (_: Cancelado) {
            parado = true
        }
        val nanos = if (copiador.nanos > 0) copiador.nanos else System.nanoTime() - inicio
        return Resultado(hechos, fallos, cambios, parado, terminado, nanos / 1_000_000)
    }

    /** Devuelve si se puede empezar. */
    private fun preparar(
        origenes: List<Elemento>, desde: Unidad, destino: Elemento, hacia: Unidad, mover: Boolean,
    ): Boolean {
        // Dentro de la misma unidad mover no lleva datos, y en la nube el servicio copia por su cuenta.
        if (desde.raiz == hacia.raiz && (mover || desde is UnidadNube)) return true
        try {
            // Si falta alguno, se dirá al llegar a él.
            total = origenes.sumOf { origen ->
                try {
                    contenido(desde, origen).bytes
                } catch (e: Cancelado) {
                    throw e
                } catch (_: IOException) {
                    0L
                }
            }
            val libre = hacia.libre(destino)
            if (libre != null && total > libre) throw IOException("no hay espacio suficiente en el destino")
        } catch (e: IOException) {
            if (e is Cancelado) throw e
            fallos += origenes.map { Fallo(it, motivo(e), destino) }
            return false
        }
        guia.progreso(0, total)
        return true
    }

    /** Un fallo no detiene a los demás elementos. */
    private fun intentar(origen: Elemento, desde: Unidad, destino: Elemento, hacia: Unidad, mover: Boolean) {
        if (guia.cancelado) throw Cancelado()
        try {
            uno(origen, desde, destino, hacia, mover)
        } catch (e: Cancelado) {
            throw e
        } catch (e: Exception) {
            fallos += Fallo(origen, motivo(e), destino.takeIf { e !is SinRemedio })
        }
    }

    private fun uno(pedido: Elemento, desde: Unidad, destino: Elemento, hacia: Unidad, mover: Boolean) {
        val origen = desde.elemento(pedido.id) ?: throw IOException("ya no existe o su unidad no está conectada")
        if (hacia.elemento(destino.id)?.esCarpeta != true) throw IOException("el destino ya no existe")
        val misma = desde.raiz == hacia.raiz
        if (misma && origen.esCarpeta && generateSequence(destino) { hacia.padre(it) }.any { hacia.esElMismo(it, origen) }) {
            throw SinRemedio("no se puede poner una carpeta dentro de sí misma")
        }
        val carpeta = desde.padre(origen) ?: throw SinRemedio("no se puede ${if (mover) "mover" else "copiar"} una unidad entera")
        val enSuSitio = misma && hacia.esElMismo(carpeta, destino)
        if (enSuSitio && mover) {
            hechos++
            return
        }
        // La nube admite nombres que una tarjeta SD no puede guardar.
        val nombre = if (desde is UnidadDescargable && hacia !is UnidadNube) nombreValido(origen.nombre) else origen.nombre
        val existente = if (enSuSitio) null else hacia.hijo(destino, nombre)
        when (existente?.let { decidir(Conflicto(origen, it)) }) {
            Decision.CANCELAR -> throw Cancelado()
            Decision.OMITIR -> total = maxOf(terminado, total - runCatching { contenido(desde, origen).bytes }.getOrDefault(0))
            Decision.COMBINAR -> combinar(origen, desde, existente, hacia, mover)
            Decision.REEMPLAZAR -> {
                poner(origen, carpeta, desde, destino, hacia, nombre, existente, mover)
                hechos++
            }
            Decision.CONSERVAR, null -> {
                val libre = nombreLibre(nombre, origen.esCarpeta) { hacia.hijo(destino, it) != null }
                poner(origen, carpeta, desde, destino, hacia, libre, null, mover)
                hechos++
            }
        }
    }

    private fun decidir(conflicto: Conflicto): Decision {
        recordadas[conflicto.alternativa]?.let { return it }
        val respuesta = guia.preguntar(conflicto)
        if (respuesta.paraTodos) recordadas[conflicto.alternativa] = respuesta.decision
        return respuesta.decision
    }

    private fun combinar(origen: Elemento, desde: Unidad, existente: Elemento, hacia: Unidad, mover: Boolean) {
        desde.listar(origen).forEach { intentar(it, desde, existente, hacia, mover) }
        // Va a la papelera aunque esté vacía: así, al deshacer, vuelve antes que su contenido.
        if (mover && desde.listar(origen).isEmpty()) cambios += Cambio.Eliminado(desde.aPapelera(origen))
    }

    private fun poner(
        origen: Elemento, carpeta: Elemento, desde: Unidad, destino: Elemento, hacia: Unidad,
        nombre: String, reemplazado: Elemento?, mover: Boolean,
    ) {
        when {
            desde.raiz == hacia.raiz && mover -> {
                val nuevo = enLugarDe(reemplazado, hacia) { hacia.mover(origen, destino, nombre) }
                cambios += Cambio.Movido(nuevo, carpeta, origen.nombre)
            }
            desde is UnidadNube && desde.raiz == hacia.raiz -> {
                hacia as UnidadNube
                cambios += Cambio.Creado(enLugarDe(reemplazado, hacia) { hacia.copiar(origen, destino, nombre) })
            }
            desde is UnidadDescargable && hacia is UnidadNube -> {
                cambios += Cambio.Creado(pasar(origen, desde, destino, hacia, nombre, reemplazado))
                if (mover) cambios += Cambio.Eliminado(desde.aPapelera(origen))
            }
            desde is UnidadDescargable -> {
                cambios += Cambio.Creado(bajar(origen, desde, destino, hacia as UnidadLocal, nombre, reemplazado))
                // El original queda en la papelera de la nube: deshacer lo saca de allí sin volver a subirlo.
                if (mover) cambios += Cambio.Eliminado(desde.aPapelera(origen))
            }
            else -> {
                val nuevo = if (hacia is UnidadNube) {
                    subir(File(origen.id), hacia, destino, nombre, reemplazado)
                } else {
                    copiarEnLaTablet(origen, destino, hacia as UnidadLocal, nombre, reemplazado, comprobar = mover)
                }
                if (mover && !File(origen.id).deleteRecursively()) {
                    cambios += Cambio.Creado(nuevo)
                    throw SinRemedio("copiado, pero no se pudo borrar del todo el original")
                }
                cambios += if (mover) Cambio.Movido(nuevo, carpeta, origen.nombre) else Cambio.Creado(nuevo)
            }
        }
    }

    /** Manda a la papelera lo que se reemplaza y, si lo nuevo no llega a ocupar su sitio, lo devuelve. */
    private fun enLugarDe(reemplazado: Elemento?, unidad: Unidad, accion: () -> Elemento): Elemento {
        if (reemplazado == null) return accion()
        val borrado = unidad.aPapelera(reemplazado)
        return try {
            accion().also { cambios += Cambio.Eliminado(borrado) }
        } catch (e: Exception) {
            if (runCatching { unidad.restaurar(borrado) }.isFailure) cambios += Cambio.Eliminado(borrado)
            throw e
        }
    }

    private fun copiarEnLaTablet(
        origen: Elemento, destino: Elemento, hacia: UnidadLocal, nombre: String, reemplazado: Elemento?, comprobar: Boolean,
    ): Elemento {
        val parcial = hacia.papelera.parcial()
        val antes = terminado
        try {
            val copia = File(parcial, nombre)
            copiador.copiar(File(origen.id), copia, comprobar)
            return enLugarDe(reemplazado, hacia) { hacia.mover(Elemento.de(copia), destino, nombre) }
        } catch (e: Exception) {
            terminado = antes
            throw e
        } finally {
            // Lo bueno ya está en su sitio; si algo falló, elimina los restos.
            parcial.deleteRecursively()
        }
    }

    private fun bajar(
        origen: Elemento, nube: UnidadDescargable, destino: Elemento, hacia: UnidadLocal, nombre: String, reemplazado: Elemento?,
    ): Elemento {
        val esperado = nube.contenido(origen)
        val parcial = hacia.papelera.parcial()
        try {
            nube.descargar(origen, parcial, nombre, control(esperado.bytes))
            val bajado = File(parcial, nombre)
            if (!bajado.exists() || contenido(bajado) != esperado) {
                throw IOException("la descarga no está completa; el original sigue en ${nube.nombre}")
            }
            val nuevo = enLugarDe(reemplazado, hacia) { hacia.mover(Elemento.de(bajado), destino, nombre) }
            terminado += esperado.bytes
            return nuevo
        } finally {
            parcial.deleteRecursively()
        }
    }

    /** De una nube, un servidor o un ZIP a otro sitio que tampoco es el dispositivo: los datos pasan por aquí. */
    private fun pasar(
        origen: Elemento, desde: UnidadDescargable, destino: Elemento, hacia: UnidadNube, nombre: String, reemplazado: Elemento?,
    ): Elemento {
        val esperado = desde.contenido(origen)
        val paso = Files.createTempDirectory("paso").toFile()
        try {
            if (paso.usableSpace < esperado.bytes) throw IOException("no hay espacio en el dispositivo para pasar por él los datos")
            desde.descargar(origen, paso, NOMBRE_PASO, control(esperado.bytes, Tramo.IDA))
            val traido = File(paso, NOMBRE_PASO)
            if (!traido.exists() || contenido(traido) != esperado) throw IOException("la descarga no está completa; el original sigue en ${desde.nombre}")
            return subir(traido, hacia, destino, nombre, reemplazado, aMedias = true)
        } finally {
            paso.deleteRecursively()
        }
    }

    private fun subir(origen: File, nube: UnidadNube, destino: Elemento, nombre: String, reemplazado: Elemento?, aMedias: Boolean = false): Elemento {
        val esperado = contenido(origen)
        // Si reemplaza a otro, sube con un nombre libre y recibe el suyo cuando ya está comprobado.
        val provisional =
            if (reemplazado == null) nombre else nombreLibre(nombre, origen.isDirectory) { nube.hijo(destino, it) != null }
        var subido: Elemento? = null
        try {
            subido = nube.subir(origen, destino, provisional, control(esperado.bytes, if (aMedias) Tramo.VUELTA else Tramo.TODO))
            // Se vuelve a medir el original: si ha cambiado durante la subida, no se puede borrar.
            if (nube.contenido(subido) != esperado || contenido(origen) != esperado) {
                throw IOException("la copia en ${nube.nombre} no coincide; se conserva el original")
            }
            val nuevo = if (reemplazado == null) subido else enLugarDe(reemplazado, nube) { nube.renombrar(subido, nombre) }
            terminado += esperado.bytes
            return nuevo
        } catch (e: IOException) {
            // Un archivo a medias no llega a aparecer; una carpeta sí. Su nombre estaba libre, así que
            // lo que haya ahora con él son los restos de esta subida.
            runCatching {
                val resto = subido ?: nube.hijo(destino, provisional)?.takeIf { origen.isDirectory }
                resto?.let(nube::aPapelera)
            }
            throw e
        }
    }

    private fun control(maximo: Long, tramo: Tramo = Tramo.TODO) = object : Control {
        override val cancelado get() = guia.cancelado
        override fun avance(bytes: Long) {
            val hecho = bytes.coerceIn(0, maximo)
            guia.progreso(
                terminado + when (tramo) {
                    Tramo.TODO -> hecho
                    Tramo.IDA -> hecho / 2
                    Tramo.VUELTA -> (maximo + hecho) / 2
                },
                total,
            )
        }
    }

    /** Al pasar por el dispositivo, traer los datos es la primera mitad y llevarlos, la segunda. */
    private enum class Tramo { TODO, IDA, VUELTA }

    private companion object {
        const val NOMBRE_PASO = "datos"
    }

    private fun contenido(unidad: Unidad, elemento: Elemento) =
        if (unidad is UnidadDescargable) unidad.contenido(elemento) else contenido(File(elemento.id), cancelable = true)

    /** Contar una carpeta enorme se puede cancelar; comprobar una copia ya terminada, no: habría que tirarla. */
    private fun contenido(archivo: File, cancelable: Boolean = false): Contenido {
        var archivos = 0
        var bytes = 0L
        archivo.walkTopDown().forEach {
            if (cancelable && guia.cancelado) throw Cancelado()
            if (it.isFile) {
                archivos++
                bytes += it.length()
            }
        }
        return Contenido(archivos, bytes)
    }
}
