package app.explorador

import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Con qué se abre un ZIP. */
enum class AbreZip(val titulo: String) { CARPETA("PiExplorer, como una carpeta"), OTRA("Otra aplicación") }

/**
 * Los archivos .zip del dispositivo, vistos como carpetas en las que no se puede cambiar nada. El identificador de lo
 * que hay dentro lleva la ruta del archivo y la de dentro: «zip:‹archivo›!‹carpeta/foto.jpg›».
 */
class UnidadZip(private val otras: List<Unidad>) : UnidadVirtual(Elemento(PREFIJO, "ZIP", esCarpeta = true)), UnidadDescargable {
    /** Lo que hay en un ZIP. Las carpetas pueden no venir apuntadas: se deducen de los nombres. */
    private class Indice(val sello: Pair<Long, Long>, val todos: Map<String, Elemento>, val hijos: Map<String, List<Elemento>>, val entradas: Map<String, String>)

    private val leidos = object : LinkedHashMap<File, Indice>(8, 0.75f, true) {
        override fun removeEldestEntry(viejo: Map.Entry<File, Indice>) = size > 4
    }

    override fun elemento(id: String): Elemento? {
        val (archivo, dentro) = partes(id) ?: return null
        if (!archivo.isFile) return null
        return if (dentro.isEmpty()) carpetaDe(Elemento.de(archivo)) else indice(archivo).todos[dentro]
    }

    override fun listar(carpeta: Elemento): List<Elemento> {
        val (archivo, dentro) = partes(carpeta.id) ?: throw IOException("el archivo ZIP ya no existe")
        return indice(archivo).hijos[dentro].orEmpty()
    }

    /** Por encima del ZIP está la carpeta que lo contiene. */
    override fun padre(elemento: Elemento): Elemento? {
        val (archivo, dentro) = partes(elemento.id) ?: return Unidades.de(otras, elemento.id)?.padre(elemento)
        if (dentro.isEmpty()) return Unidades.de(otras, archivo.path)?.padre(Elemento.de(archivo))
        val encima = dentro.substringBeforeLast('/', "")
        return if (encima.isEmpty()) carpetaDe(Elemento.de(archivo)) else indice(archivo).todos[encima]
    }

    override fun contenido(elemento: Elemento): Contenido {
        val (archivo, dentro) = partes(elemento.id) ?: throw IOException("ya no existe")
        val suyos = indice(archivo).todos.filter { (ruta, suyo) -> !suyo.esCarpeta && estaEn(ruta, dentro) }.values
        return Contenido(suyos.size, suyos.sumOf { it.tamano })
    }

    override fun descargar(origen: Elemento, carpeta: File, nombre: String, control: Control) {
        val (archivo, dentro) = partes(origen.id) ?: throw IOException("ya no existe")
        val indice = indice(archivo)
        var hecho = 0L
        abrir(archivo) { zip ->
            fun sacar(elemento: Elemento, ruta: String, sitio: File, comoSeLlama: String) {
                if (control.cancelado) throw Cancelado()
                val nuevo = File(sitio, comoSeLlama)
                if (elemento.esCarpeta) {
                    if (!nuevo.mkdir()) throw IOException("no se puede crear la carpeta «$comoSeLlama»")
                    indice.hijos[ruta].orEmpty().forEach { hijo ->
                        val libre = nombreLibre(nombreValido(hijo.nombre), hijo.esCarpeta) { File(nuevo, it).exists() }
                        sacar(hijo, if (ruta.isEmpty()) hijo.nombre else "$ruta/${hijo.nombre}", nuevo, libre)
                    }
                } else {
                    val entrada = zip.getEntry(indice.entradas.getValue(ruta)) ?: throw IOException("«${elemento.nombre}» ya no está en el ZIP")
                    val suma = CRC32()
                    var escrito = 0L
                    zip.getInputStream(entrada).use { lectura ->
                        nuevo.outputStream().use { salida ->
                            val bloque = ByteArray(BLOQUE)
                            while (true) {
                                if (control.cancelado) throw Cancelado()
                                val leido = lectura.read(bloque)
                                if (leido < 0) break
                                escrito += leido
                                // Uno preparado para llenar el dispositivo dice que ocupa menos de lo que ocupa.
                                if (escrito > elemento.tamano) throw IOException("«${elemento.nombre}» está dañado dentro del ZIP")
                                salida.write(bloque, 0, leido)
                                suma.update(bloque, 0, leido)
                                hecho += leido
                                control.avance(hecho)
                            }
                        }
                    }
                    if (escrito != elemento.tamano || entrada.crc >= 0 && suma.value != entrada.crc) throw IOException("«${elemento.nombre}» está dañado dentro del ZIP")
                }
                if (elemento.modificado > 0) nuevo.setLastModified(elemento.modificado)
            }
            sacar(origen, dentro, carpeta, nombre)
        }
    }

    private fun indice(archivo: File): Indice {
        val sello = archivo.length() to archivo.lastModified()
        synchronized(leidos) { leidos[archivo]?.takeIf { it.sello == sello }?.let { return it } }
        val todos = LinkedHashMap<String, Elemento>()
        val entradas = HashMap<String, String>()
        abrir(archivo) { zip ->
            for (entrada in zip.entries()) {
                val tramos = entrada.name.split('/', '\\').filter { it.isNotEmpty() && it != "." }
                // Con «..» se intenta escribir fuera de la carpeta en la que se extrae.
                if (tramos.isEmpty() || ".." in tramos) continue
                for (i in 1 until tramos.size) {
                    val ruta = tramos.take(i).joinToString("/")
                    todos.getOrPut(ruta) { Elemento(id(archivo, ruta), tramos[i - 1], esCarpeta = true) }
                }
                val ruta = tramos.joinToString("/")
                val hora = entrada.time.coerceAtLeast(0)
                val esCarpeta = entrada.isDirectory || entrada.name.endsWith('\\')
                if (esCarpeta) {
                    if (todos[ruta]?.esCarpeta != false) todos[ruta] = Elemento(id(archivo, ruta), tramos.last(), true, 0, hora)
                } else if (ruta !in todos) {
                    todos[ruta] = Elemento(id(archivo, ruta), tramos.last(), false, entrada.size.coerceAtLeast(0), hora)
                    entradas[ruta] = entrada.name
                }
            }
        }
        val hijos = todos.entries.groupBy({ it.key.substringBeforeLast('/', "") }, { it.value })
        return Indice(sello, todos, hijos, entradas).also { synchronized(leidos) { leidos[archivo] = it } }
    }

    /** Los nombres van en UTF-8 o, en los hechos con programas antiguos, como los escribía MS-DOS. */
    private fun <T> abrir(archivo: File, hacer: (ZipFile) -> T): T {
        fun con(letras: Charset) = ZipFile(archivo, letras).use(hacer)
        return try {
            try {
                con(Charsets.UTF_8)
            } catch (e: IllegalArgumentException) {
                con(ANTIGUA)
            } catch (e: ZipException) {
                if (e.message.orEmpty().contains("entry name") || e.message.orEmpty().contains("bad entry")) con(ANTIGUA) else throw e
            }
        } catch (e: ZipException) {
            throw IOException(
                if (e.message.orEmpty().contains("encrypted")) "el ZIP tiene contraseña: ábrelo con otra aplicación" else "el ZIP está dañado o no es de un tipo conocido", e,
            )
        }
    }

    companion object {
        const val PREFIJO = "zip:"
        private const val BLOQUE = 128 * 1024
        private val ANTIGUA: Charset = runCatching { Charset.forName("IBM437") }.getOrDefault(Charsets.ISO_8859_1)

        fun es(elemento: Elemento) = !elemento.esCarpeta && elemento.id.startsWith("/") && Tipos.extension(elemento.nombre) == "zip"

        /** El archivo ZIP en el que está [id] y su ruta dentro. */
        fun dondeEsta(id: String) = partes(id)

        fun existe(id: String) = partes(id)?.first?.isFile == true

        /** El archivo [zip] visto como carpeta. */
        fun carpetaDe(zip: Elemento) = Elemento(id(File(zip.id), ""), zip.nombre, esCarpeta = true, 0, zip.modificado)

        private fun id(archivo: File, dentro: String) = "$PREFIJO${URLEncoder.encode(archivo.path, "UTF-8")}!$dentro"

        private fun estaEn(ruta: String, carpeta: String) = carpeta.isEmpty() || ruta == carpeta || ruta.startsWith("$carpeta/")

        private fun partes(id: String): Pair<File, String>? {
            if (!id.startsWith(PREFIJO) || '!' !in id) return null
            val resto = id.removePrefix(PREFIJO)
            return File(URLDecoder.decode(resto.substringBefore('!'), "UTF-8")) to resto.substringAfter('!')
        }
    }
}

/** Extraer y comprimir. Lo que se crea aparece en su sitio cuando ya está entero. */
class TrabajoZip(private val guia: Guia = GuiaAutomatica()) {
    /** Lo que hay en [zip], a una carpeta nueva con su nombre, al lado. */
    fun extraer(zip: Elemento, unidad: UnidadZip, hacia: UnidadLocal): Resultado {
        val sitio = hacia.padre(zip) ?: return fallo(zip, "no se sabe en qué carpeta está")
        val nombre = nombreLibre(partir(zip.nombre, esCarpeta = false).first, esCarpeta = true) { hacia.hijo(sitio, it) != null }
        val inicio = System.nanoTime()
        val parcial = hacia.papelera.parcial()
        return try {
            val raiz = UnidadZip.carpetaDe(zip)
            val esperado = unidad.contenido(raiz)
            if (esperado.bytes > hacia.libre(sitio)) throw IOException("no hay espacio suficiente")
            unidad.descargar(raiz, parcial, nombre, control(esperado.bytes))
            val nueva = hacia.mover(Elemento.de(File(parcial, nombre)), sitio, nombre)
            Resultado(1, cambios = listOf(Cambio.Creado(nueva)), bytesCopiados = esperado.bytes, msCopiando = (System.nanoTime() - inicio) / 1_000_000)
        } catch (_: Cancelado) {
            Resultado(cancelado = true)
        } catch (e: Exception) {
            fallo(zip, motivo(e))
        } finally {
            parcial.deleteRecursively()
        }
    }

    /** [elementos] están en [sitio], o al menos en la misma unidad. */
    fun comprimir(elementos: List<Elemento>, sitio: Elemento, hacia: UnidadLocal): Resultado {
        val primero = elementos.first()
        val base = if (elementos.size == 1) partir(primero.nombre, primero.esCarpeta).first else sitio.nombre
        val nombre = nombreLibre("$base.zip", esCarpeta = false) { hacia.hijo(sitio, it) != null }
        val parcial = hacia.papelera.parcial()
        return try {
            val total = elementos.sumOf { elemento -> File(elemento.id).walkTopDown().filter { it.isFile }.sumOf { it.length() } }
            // Lo que ya está comprimido no encoge.
            if (total > hacia.libre(sitio)) throw IOException("puede que no quepa: no hay espacio suficiente")
            val nuevo = File(parcial, nombre)
            val control = control(total)
            var leidos = 0L
            nuevo.outputStream().use { archivo ->
                ZipOutputStream(SinCierre(archivo.buffered(1 shl 16))).use { zip ->
                    val usados = HashSet<String>()
                    for (elemento in elementos) {
                        // Los resultados de una búsqueda pueden llamarse igual.
                        val suyo = nombreLibre(elemento.nombre, elemento.esCarpeta) { it in usados }.also(usados::add)
                        meter(zip, File(elemento.id), suyo, control) { leidos += it; leidos }
                    }
                }
                archivo.fd.sync()
            }
            val puesto = hacia.mover(Elemento.de(nuevo), sitio, nombre)
            Resultado(elementos.size, cambios = listOf(Cambio.Creado(puesto)))
        } catch (_: Cancelado) {
            Resultado(cancelado = true)
        } catch (e: Exception) {
            fallo(primero, motivo(e))
        } finally {
            parcial.deleteRecursively()
        }
    }

    private fun meter(zip: ZipOutputStream, archivo: File, ruta: String, control: Control, contar: (Int) -> Long) {
        if (control.cancelado) throw Cancelado()
        if (archivo.isDirectory) {
            zip.putNextEntry(ZipEntry("$ruta/").apply { time = archivo.lastModified() })
            zip.closeEntry()
            val hijos = archivo.listFiles() ?: throw IOException("no se puede leer la carpeta ${archivo.name}")
            hijos.filter { it.name != Papelera.CARPETA }.sortedBy { it.name }.forEach { meter(zip, it, "$ruta/${it.name}", control, contar) }
            return
        }
        // Volver a comprimir una foto o un vídeo tarda mucho y no ahorra nada.
        val yaComprimido = Tipos.familia(archivo.name) in COMPRIMIDAS
        zip.setLevel(if (yaComprimido) Deflater.NO_COMPRESSION else Deflater.DEFAULT_COMPRESSION)
        zip.putNextEntry(ZipEntry(ruta).apply { time = archivo.lastModified() })
        archivo.inputStream().use { entrada ->
            val bloque = ByteArray(128 * 1024)
            while (true) {
                if (control.cancelado) throw Cancelado()
                val leido = entrada.read(bloque)
                if (leido < 0) break
                zip.write(bloque, 0, leido)
                control.avance(contar(leido))
            }
        }
        zip.closeEntry()
    }

    private fun control(total: Long) = object : Control {
        override val cancelado get() = guia.cancelado
        override fun avance(bytes: Long) = guia.progreso(bytes.coerceAtMost(total), total)
    }

    private fun fallo(elemento: Elemento, porque: String) = Resultado(fallos = listOf(Fallo(elemento, porque)))

    /** Al cerrar el ZIP hay que asegurarse de que los datos llegan al disco antes de cerrar el archivo. */
    private class SinCierre(salida: OutputStream) : FilterOutputStream(salida) {
        override fun write(datos: ByteArray, desde: Int, cuantos: Int) = out.write(datos, desde, cuantos)
        override fun close() = flush()
    }

    private companion object {
        val COMPRIMIDAS = setOf(Familia.IMAGEN, Familia.VIDEO, Familia.AUDIO, Familia.COMPRIMIDO, Familia.APLICACION)
    }
}
