package app.explorador

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardOpenOption

/** Crear, renombrar, eliminar, restaurar y deshacer. Cada función devuelve cómo deshacer lo que ha hecho. */
class Edicion(private val unidades: List<Unidad>, private val guia: Guia = GuiaAutomatica()) {
    fun crearCarpeta(padre: Elemento, nombre: String) = porCada(listOf(padre)) {
        val nueva = unidad(padre).crearCarpeta(padre, nombre)
        listOf(Cambio.Creado(nueva))
    }

    /** Un acceso directo en [carpeta] por cada uno de los [destinos]. */
    fun crearAccesos(destinos: List<Elemento>, carpeta: Elemento, temporal: File) = porCada(destinos) { destino ->
        val unidad = unidad(carpeta)
        val datos = Acceso.hacia(destino, carpeta, mismaUnidad = unidad.contiene(destino.id))
        val nombre = nombreLibre(Acceso.nombreDe(destino), esCarpeta = false) { unidad.hijo(carpeta, it) != null }
        val nuevo = when (unidad) {
            is UnidadLocal -> {
                val archivo = File(carpeta.id, nombre)
                Files.write(archivo.toPath(), Acceso.escribir(datos).toByteArray(), StandardOpenOption.CREATE_NEW)
                Elemento.de(archivo)
            }
            is UnidadNube -> {
                temporal.mkdirs()
                val copia = File.createTempFile("acceso", null, temporal)
                try {
                    copia.writeText(Acceso.escribir(datos))
                    unidad.subir(copia, carpeta, nombre, object : Control {
                        override val cancelado get() = guia.cancelado
                        override fun avance(bytes: Long) = Unit
                    })
                } finally {
                    copia.delete()
                }
            }
            else -> throw IOException("aquí no se pueden guardar archivos")
        }
        Acceso.recordar(nuevo, datos)
        listOf(Cambio.Creado(nuevo))
    }

    /** [nombres] va en el mismo orden que [elementos]. */
    fun renombrar(elementos: List<Elemento>, nombres: List<String>): Resultado {
        val nuevos = elementos.zip(nombres).toMap()
        fun cambiar(elemento: Elemento, nombre: String): Cambio.Movido {
            val unidad = unidad(elemento)
            val carpeta = unidad.padre(elemento) ?: throw IOException("no se puede cambiar el nombre de una unidad")
            return Cambio.Movido(unidad.renombrar(elemento, nombre), carpeta, elemento.nombre)
        }
        // «1» pasa a «2» y «2» a «3»: los que van a un nombre que todavía tiene otro se apartan antes con uno provisional.
        val deAhora = elementos.map { it.nombre.lowercase() }.toSet()
        val apartados = LinkedHashMap<Elemento, Cambio.Movido>()
        elementos.forEach { elemento ->
            val nuevo = nuevos.getValue(elemento).lowercase()
            if (nuevo == elemento.nombre.lowercase() || nuevo !in deAhora) return@forEach
            runCatching { cambiar(elemento, "$PROVISIONAL${apartados.size}") }.onSuccess { apartados[elemento] = it }
        }
        val previos = apartados.values.toList()
        val resultado = porCada(elementos) { elemento ->
            val nombre = nuevos.getValue(elemento)
            if (nombre == elemento.nombre) return@porCada emptyList()
            listOf(cambiar(apartados[elemento]?.ahora ?: elemento, nombre)).also { apartados -= elemento }
        }
        // Lo que no ha podido llegar a su nombre nuevo recupera el que tenía.
        val devueltos = apartados.mapNotNull { (elemento, apartado) ->
            runCatching {
                val unidad = unidad(apartado.ahora)
                cambiar(apartado.ahora, nombreLibre(elemento.nombre, elemento.esCarpeta) { unidad.hijo(apartado.carpeta, it) != null })
            }.getOrNull()
        }
        return Resultado(resultado.hechos, resultado.fallos, previos + resultado.cambios + devueltos, resultado.cancelado)
    }

    fun aPapelera(elementos: List<Elemento>) = porCada(elementos) { listOf(Cambio.Eliminado(unidad(it).aPapelera(it))) }

    /** Para siempre: no se puede deshacer. */
    fun borrar(elementos: List<Elemento>) = porCada(elementos) {
        unidad(it).borrar(it)
        emptyList()
    }

    /** Elementos vistos dentro de la papelera. */
    fun restaurar(elementos: List<Elemento>) = porCada(elementos) {
        val papelera = unidad(it) as? UnidadPapelera ?: throw IOException("no está en la papelera")
        listOf(Cambio.Creado(papelera.restaurar(it)))
    }

    /** Empieza por lo último que se hizo. Si se cancela, lo que falte queda en [Resultado.pendientes]. */
    fun deshacer(cambios: List<Cambio>): Resultado {
        val quedan = cambios.toMutableList()
        val nuevos = mutableListOf<Cambio>()
        val fallos = mutableListOf<Fallo>()
        var hechos = 0
        var parado = false
        while (quedan.isNotEmpty() && !parado) {
            val cambio = quedan.last()
            try {
                if (guia.cancelado) throw Cancelado()
                nuevos += alReves(cambio)
                hechos++
                quedan.removeAt(quedan.lastIndex)
            } catch (_: Cancelado) {
                parado = true
            } catch (e: Exception) {
                fallos += Fallo(elementoDe(cambio), motivo(e))
                quedan.removeAt(quedan.lastIndex)
            }
        }
        return Resultado(hechos, fallos, nuevos, parado, pendientes = quedan)
    }

    private fun alReves(cambio: Cambio): List<Cambio> = when (cambio) {
        is Cambio.Creado -> {
            val unidad = unidad(cambio.elemento)
            unidad.elemento(cambio.elemento.id) ?: throw IOException("ya no existe")
            listOf(Cambio.Eliminado(unidad.aPapelera(cambio.elemento)))
        }
        is Cambio.Eliminado -> listOf(Cambio.Creado(unidad(cambio.borrado.guardado).restaurar(cambio.borrado)))
        is Cambio.Movido -> devolver(cambio)
    }

    private fun devolver(cambio: Cambio.Movido): List<Cambio> {
        val desde = unidad(cambio.ahora)
        val hacia = unidad(cambio.carpeta)
        desde.elemento(cambio.ahora.id) ?: throw IOException("ya no existe")
        if (hacia.elemento(cambio.carpeta.id)?.esCarpeta != true) throw IOException("la carpeta en la que estaba ya no existe")
        if (desde.raiz == hacia.raiz) {
            val carpeta = desde.padre(cambio.ahora) ?: throw IOException("ya no existe")
            val nuevo = if (desde.esElMismo(carpeta, cambio.carpeta)) {
                desde.renombrar(cambio.ahora, cambio.nombre)
            } else {
                val nombre = nombreLibre(cambio.nombre, cambio.ahora.esCarpeta) { hacia.hijo(cambio.carpeta, it) != null }
                desde.mover(cambio.ahora, cambio.carpeta, nombre)
            }
            return listOf(Cambio.Movido(nuevo, carpeta, cambio.ahora.nombre))
        }
        // Estaba en otra unidad: hay que volver a llevar los datos, con las mismas comprobaciones.
        val sinPreguntar = object : GuiaAutomatica() {
            override val cancelado get() = guia.cancelado
            override fun progreso(hecho: Long, total: Long) = guia.progreso(hecho, total)
        }
        val vuelta = Traslado(sinPreguntar).transferir(listOf(cambio.ahora), desde, cambio.carpeta, hacia, mover = true)
        if (vuelta.cancelado) throw Cancelado()
        vuelta.fallos.firstOrNull()?.let { throw IOException(it.motivo) }
        return vuelta.cambios.map { paso ->
            // Si al moverlo recibió un «(2)», recupera su nombre de antes.
            val (llegado, sitio, antes) = when (paso) {
                is Cambio.Movido -> Triple(paso.ahora, paso.carpeta, paso.nombre)
                is Cambio.Creado -> Triple(paso.elemento, null, null)
                is Cambio.Eliminado -> return@map paso
            }
            val nuevo = if (llegado.nombre == cambio.nombre) llegado else
                runCatching { hacia.renombrar(llegado, cambio.nombre) }.getOrDefault(llegado)
            if (sitio != null && antes != null) Cambio.Movido(nuevo, sitio, antes) else Cambio.Creado(nuevo)
        }
    }

    private fun elementoDe(cambio: Cambio) = when (cambio) {
        is Cambio.Creado -> cambio.elemento
        is Cambio.Eliminado -> cambio.borrado.guardado
        is Cambio.Movido -> cambio.ahora
    }

    private fun unidad(elemento: Elemento) = Unidades.de(unidades, elemento.id) ?: throw IOException("su unidad ya no está")

    private fun porCada(elementos: List<Elemento>, accion: (Elemento) -> List<Cambio>): Resultado {
        val cambios = mutableListOf<Cambio>()
        val fallos = mutableListOf<Fallo>()
        var hechos = 0
        for (elemento in elementos) {
            if (guia.cancelado) return Resultado(hechos, fallos, cambios, cancelado = true)
            try {
                cambios += accion(elemento)
                hechos++
            } catch (e: Exception) {
                fallos += Fallo(elemento, motivo(e))
            }
        }
        return Resultado(hechos, fallos, cambios)
    }
}

private const val PROVISIONAL = ".piexplorer-cambiando-"

/** Lo que se puede deshacer y rehacer, común a todas las ventanas. Solo se usa desde el hilo principal. */
object Registro {
    class Paso(val titulo: String, val cambios: List<Cambio>)

    private const val MAXIMO = 50
    private val hechos = ArrayDeque<Paso>()
    private val deshechos = ArrayDeque<Paso>()

    val ultimo: Paso? get() = hechos.lastOrNull()
    val ultimoDeshecho: Paso? get() = deshechos.lastOrNull()

    /** Una operación nueva: como en cualquier programa, ya no se puede rehacer lo deshecho antes. */
    fun anotar(paso: Paso) {
        if (paso.cambios.isEmpty()) return
        deshechos.clear()
        guardar(hechos, paso)
    }

    /** Saca el último para darle la vuelta: mientras se deshace no se puede volver a pedir. */
    fun tomar(rehacer: Boolean): Paso? = (if (rehacer) deshechos else hechos).removeLastOrNull()

    /** El resultado de darle la vuelta a [paso] pasa a la otra lista; lo que se canceló vuelve a la suya. */
    fun devolver(paso: Paso, resultado: Resultado, rehacer: Boolean) {
        if (resultado.cambios.isNotEmpty()) guardar(if (rehacer) hechos else deshechos, Paso(paso.titulo, resultado.cambios))
        if (resultado.pendientes.isNotEmpty()) guardar(if (rehacer) deshechos else hechos, Paso(paso.titulo, resultado.pendientes))
    }

    fun vaciar() {
        hechos.clear()
        deshechos.clear()
    }

    private fun guardar(lista: ArrayDeque<Paso>, paso: Paso) {
        lista.addLast(paso)
        if (lista.size > MAXIMO) lista.removeFirst()
    }
}
