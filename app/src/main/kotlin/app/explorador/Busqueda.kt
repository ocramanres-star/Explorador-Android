package app.explorador

import app.explorador.mega.Mega
import app.explorador.mega.UnidadMega
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.text.Normalizer
import java.time.LocalDate
import java.time.ZoneId

enum class TipoBuscado(val titulo: String, vararg val familias: Familia) {
    TODO("Todo"),
    CARPETAS("Carpetas"),
    IMAGENES("Imágenes", Familia.IMAGEN),
    VIDEOS("Vídeos", Familia.VIDEO),
    AUDIO("Audio", Familia.AUDIO),
    DOCUMENTOS("Documentos", Familia.PDF, Familia.DOCUMENTO, Familia.HOJA, Familia.PRESENTACION),
    COMPRIMIDOS("Comprimidos", Familia.COMPRIMIDO),
    APLICACIONES("Aplicaciones", Familia.APLICACION),
}

/** [dias] hacia atrás, contando hoy. */
enum class FechaBuscada(val titulo: String, val dias: Long) {
    CUALQUIERA("Cualquiera", 0), HOY("Hoy", 1), SEMANA("Últimos 7 días", 7), MES("Últimos 30 días", 30), ANO("Último año", 365)
}

enum class TamanoBuscado(val titulo: String, val desde: Long, val hasta: Long) {
    CUALQUIERA("Cualquiera", 0, Long.MAX_VALUE),
    PEQUENO("Menos de 1 MB", 0, 1_000_000),
    MEDIO("De 1 a 100 MB", 1_000_000, 100_000_000),
    GRANDE("Más de 100 MB", 100_000_000, Long.MAX_VALUE),
    ENORME("Más de 1 GB", 1_000_000_000, Long.MAX_VALUE),
}

/** Qué se busca y dónde. Se guarda entera en el identificador de su carpeta: así tiene historial, pestañas y sesión. */
data class Consulta(
    val texto: String,
    /** Identificador de la carpeta; vacío, en todos los almacenamientos. */
    val carpeta: String = "",
    val tipo: TipoBuscado = TipoBuscado.TODO,
    val fecha: FechaBuscada = FechaBuscada.CUALQUIERA,
    val tamano: TamanoBuscado = TamanoBuscado.CUALQUIERA,
) {
    fun elemento() = Elemento(
        PREFIJO + listOf(carpeta, tipo.name, fecha.name, tamano.name, texto).joinToString("&") { URLEncoder.encode(it, "UTF-8") },
        "Búsqueda: $texto", esCarpeta = true,
    )

    /** Con el momento desde el que cuenta la fecha ya calculado: se usa para miles de archivos. */
    fun filtro(hoy: LocalDate = LocalDate.now(), zona: ZoneId = ZoneId.systemDefault()): (Elemento) -> Boolean {
        val porNombre = porNombre(texto)
        val desde = if (fecha.dias == 0L) null else hoy.minusDays(fecha.dias - 1).atStartOfDay(zona).toInstant().toEpochMilli()
        return { elemento ->
            val tipoBien = when (tipo) {
                TipoBuscado.TODO -> true
                TipoBuscado.CARPETAS -> elemento.esCarpeta
                else -> !elemento.esCarpeta && Tipos.familia(elemento.nombre) in tipo.familias
            }
            val tamanoBien = tamano == TamanoBuscado.CUALQUIERA || !elemento.esCarpeta && elemento.tamano in tamano.desde until tamano.hasta
            tipoBien && tamanoBien && (desde == null || elemento.modificado >= desde) && porNombre(elemento.nombre)
        }
    }

    companion object {
        const val PREFIJO = "buscar:"

        fun leer(id: String): Consulta? = runCatching {
            val (carpeta, tipo, fecha, tamano, texto) = id.removePrefix(PREFIJO).split("&").map { URLDecoder.decode(it, "UTF-8") }
            Consulta(texto, carpeta, TipoBuscado.valueOf(tipo), FechaBuscada.valueOf(fecha), TamanoBuscado.valueOf(tamano))
        }.getOrNull()

        /** Sin tildes ni mayúsculas. */
        fun simple(texto: String) = Normalizer.normalize(texto, Normalizer.Form.NFD).replace(TILDES, "").lowercase()

        /**
         * Tienen que estar todas las palabras, en cualquier orden; entre comillas, la frase tal cual. Con «*» o «?»,
         * como en Windows, se compara el nombre entero.
         */
        fun porNombre(texto: String): (String) -> Boolean {
            val limpio = simple(texto).trim()
            if (limpio.any { it == '*' || it == '?' }) {
                val patron = Regex(limpio.map { if (it == '*') ".*" else if (it == '?') "." else Regex.escape(it.toString()) }.joinToString(""), RegexOption.DOT_MATCHES_ALL)
                return { patron.matches(simple(it)) }
            }
            val partes = PARTE.findAll(limpio).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.filter { it.isNotEmpty() }.toList()
            return { nombre -> simple(nombre).let { visto -> partes.all { it in visto } } }
        }

        private val TILDES = Regex("\\p{Mn}+")
        private val PARTE = Regex("\"([^\"]*)\"?|([^\\s\"]+)")
    }
}

/** Los resultados de una búsqueda, vistos como una carpeta más. Sus elementos son los archivos de verdad. */
class UnidadBusqueda(private val otras: List<Unidad>) : UnidadVirtual(Elemento(Consulta.PREFIJO, "Búsqueda", esCarpeta = true)) {
    override fun elemento(id: String) = Consulta.leer(id)?.elemento()

    /** Por encima de los resultados está la carpeta en la que se ha buscado. */
    override fun padre(elemento: Elemento): Elemento? {
        if (!contiene(elemento.id)) return Unidades.de(otras, elemento.id)?.padre(elemento)
        val carpeta = Consulta.leer(elemento.id)?.carpeta.orEmpty()
        return Unidades.de(otras, carpeta)?.elemento(carpeta) ?: UnidadInicio.raiz
    }

    override fun listar(carpeta: Elemento): List<Elemento> = buildList {
        buscar(Consulta.leer(carpeta.id) ?: return@buildList, conOcultos = false, { false }) { hallado, _ -> add(hallado) }
    }

    /** Llama a [alHallar] con cada resultado y el sitio en el que está. Puede tardar. */
    fun buscar(consulta: Consulta, conOcultos: Boolean, cancelada: () -> Boolean, alHallar: (Elemento, String) -> Unit) {
        val filtro = consulta.filtro()
        val suya = Unidades.de(otras, consulta.carpeta)
        val sitios = if (suya != null) {
            listOf(suya to (suya.elemento(consulta.carpeta) ?: return))
        } else {
            otras.filter { it is UnidadLocal || it is UnidadMega && Mega.estado is Mega.Estado.Conectada }.map { it to it.raiz }
        }
        var hallados = 0
        val parar = { cancelada() || hallados >= MAXIMO }
        val apuntar = { elemento: Elemento, sitio: String ->
            if (filtro(elemento)) {
                hallados++
                alHallar(elemento, sitio)
            }
        }
        for ((unidad, desde) in sitios) {
            if (parar()) return
            if (unidad is UnidadLocal) enLocal(unidad, File(desde.id), conOcultos, parar, apuntar)
            else enOtra(unidad, desde, conOcultos, parar, apuntar)
        }
    }

    /** Lee cada archivo una sola vez: en el almacenamiento de Android, cada pregunta sobre un archivo cuesta. */
    private fun enLocal(unidad: UnidadLocal, desde: File, conOcultos: Boolean, parar: () -> Boolean, apuntar: (Elemento, String) -> Unit) {
        val base = desde.toPath()
        val raiz = File(unidad.raiz.id)
        fun sitio(carpeta: Path) = carpeta.toFile().relativeTo(raiz).path.let { if (it.isEmpty()) unidad.nombre else "${unidad.nombre}/$it" }
        Files.walkFileTree(base, object : SimpleFileVisitor<Path>() {
            private var carpeta = base
            private var suSitio = sitio(base)

            private fun ver(ruta: Path, datos: BasicFileAttributes) {
                if (ruta.parent != carpeta) {
                    carpeta = ruta.parent
                    suSitio = sitio(carpeta)
                }
                val tamano = if (datos.isDirectory) 0 else datos.size()
                apuntar(Elemento(ruta.toString(), ruta.fileName.toString(), datos.isDirectory, tamano, datos.lastModifiedTime().toMillis()), suSitio)
            }

            override fun preVisitDirectory(ruta: Path, datos: BasicFileAttributes): FileVisitResult {
                if (parar()) return FileVisitResult.TERMINATE
                if (ruta == base) return FileVisitResult.CONTINUE
                val nombre = ruta.fileName.toString()
                if (nombre == Papelera.CARPETA || !conOcultos && estaOculto(nombre)) return FileVisitResult.SKIP_SUBTREE
                ver(ruta, datos)
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(ruta: Path, datos: BasicFileAttributes): FileVisitResult {
                if (parar()) return FileVisitResult.TERMINATE
                if (conOcultos || !estaOculto(ruta.fileName.toString())) ver(ruta, datos)
                return FileVisitResult.CONTINUE
            }

            // Las carpetas protegidas de Android no se pueden mirar.
            override fun visitFileFailed(ruta: Path, fallo: IOException) = FileVisitResult.CONTINUE
            override fun postVisitDirectory(ruta: Path, fallo: IOException?) = FileVisitResult.CONTINUE
        })
    }

    private fun enOtra(unidad: Unidad, desde: Elemento, conOcultos: Boolean, parar: () -> Boolean, apuntar: (Elemento, String) -> Unit) {
        val pendientes = ArrayDeque(listOf(desde to Unidades.ruta(unidad, desde).joinToString("/")))
        while (pendientes.isNotEmpty() && !parar()) {
            val (carpeta, sitio) = pendientes.removeFirst()
            val hijos = runCatching { unidad.listar(carpeta) }.getOrDefault(emptyList())
            for (hijo in hijos) {
                if (parar()) return
                if (!conOcultos && estaOculto(hijo.nombre)) continue
                apuntar(hijo, sitio)
                if (hijo.esCarpeta) pendientes += hijo to "$sitio/${hijo.nombre}"
            }
        }
    }

    companion object {
        /** Con más, la lista no sirve para encontrar nada. */
        const val MAXIMO = 5000
    }
}
