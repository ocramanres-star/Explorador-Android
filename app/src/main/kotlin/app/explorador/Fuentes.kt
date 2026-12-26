package app.explorador

import android.graphics.Typeface
import android.graphics.fonts.FontStyle
import android.graphics.fonts.SystemFonts
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.RandomAccessFile
import java.text.Collator
import kotlin.math.abs

/** Un tipo de letra: uno de los estilos de Android, que se piden por su [familia], o un archivo del sistema. */
data class Fuente(val nombre: String, val familia: String? = null, val archivo: String? = null, val indice: Int = 0) {
    fun escribir() = if (archivo == null) familia!! else "$archivo|$indice|$nombre"

    companion object {
        val NORMAL = Fuente("Normal", "sans-serif")
        val REMATES = Fuente("Con remates", "serif")
        val DE_ANDROID = listOf(
            NORMAL, Fuente("Fina", "sans-serif-light"), Fuente("Gruesa", "sans-serif-medium"), Fuente("Estrecha", "sans-serif-condensed"),
            REMATES, Fuente("De ancho fijo", "monospace"), Fuente("Informal", "casual"), Fuente("Manuscrita", "cursive"),
        )

        /** La 0.9.0 guardaba estos nombres. */
        private val ANTES = listOf("NORMAL", "FINA", "GRUESA", "ESTRECHA", "REMATES", "FIJA", "INFORMAL", "MANUSCRITA")

        fun leer(texto: String?): Fuente {
            if (texto == null) return NORMAL
            val campos = texto.split("|")
            if (campos.size == 3) return Fuente(campos[2], archivo = campos[0], indice = campos[1].toIntOrNull() ?: 0)
            return DE_ANDROID.firstOrNull { it.familia == texto } ?: DE_ANDROID.getOrNull(ANTES.indexOf(texto)) ?: NORMAL
        }
    }
}

object Fuentes {
    private val hechas = HashMap<Fuente, Typeface>()

    /** Las del sistema, una por familia; nulo hasta que se busquen. */
    var sistema: List<Fuente>? = null
        private set

    /** Si una actualización del sistema ha quitado el archivo, se usa la normal. */
    fun tipografia(fuente: Fuente): Typeface = hechas.getOrPut(fuente) {
        val propia = fuente.archivo?.let { ruta ->
            runCatching { Typeface.Builder(File(ruta)).setTtcIndex(fuente.indice).setFallback("sans-serif").build() }.getOrNull()
        }
        propia ?: Typeface.create(fuente.familia ?: Fuente.NORMAL.familia, Typeface.NORMAL)
    }

    /** Hay que leer un poco de cada archivo: se hace aparte y avisa al terminar. */
    fun buscar(alTerminar: () -> Unit) = MainActivity.lector.execute {
        val halladas = runCatching(::leerSistema).getOrDefault(emptyList())
        Handler(Looper.getMainLooper()).post {
            sistema = halladas
            alTerminar()
        }
    }

    private fun leerSistema(): List<Fuente> {
        val alfabeto = Collator.getInstance()
        return SystemFonts.getAvailableFonts()
            .filter { it.file != null && it.style.slant == FontStyle.FONT_SLANT_UPRIGHT }
            // De cada familia, el grosor más parecido al normal.
            .sortedBy { abs(it.style.weight - FontStyle.FONT_WEIGHT_NORMAL) }
            .distinctBy { it.file!!.path to it.ttcIndex }
            .mapNotNull { letra ->
                val ruta = letra.file!!.path
                nombreLatino(File(ruta), letra.ttcIndex)?.let { Fuente(it, archivo = ruta, indice = letra.ttcIndex) }
            }
            .filter { fuente -> SEPARADORES.none { it in fuente.nombre || it in fuente.archivo!! } }
            .distinctBy { it.nombre }
            .sortedWith { a, b -> alfabeto.compare(a.nombre, b.nombre) }
    }

    /** Son los que separan los campos al guardar las opciones. */
    private const val SEPARADORES = ";|"

    /**
     * La familia de una fuente TrueType u OpenType, o null si no tiene las letras del español, como las
     * que solo sirven para otro alfabeto o para dibujos.
     */
    fun nombreLatino(archivo: File, indice: Int): String? = runCatching {
        RandomAccessFile(archivo, "r").use { datos ->
            var inicio = 0L
            if (datos.readInt() == COLECCION) {
                datos.seek(12L + 4 * indice)
                inicio = datos.readInt().toLong()
            }
            datos.seek(inicio + 4)
            val cuantas = datos.readUnsignedShort()
            datos.seek(inicio + 12)
            val tablas = (0 until cuantas).associate {
                val etiqueta = datos.readInt()
                datos.readInt()
                val donde = datos.readInt().toLong()
                etiqueta to (donde to datos.readInt())
            }
            fun tabla(etiqueta: Int): ByteArray {
                val (donde, largo) = tablas.getValue(etiqueta)
                datos.seek(donde)
                return ByteArray(largo).also(datos::readFully)
            }
            val letras = tabla(CMAP)
            if ("añÑ€".all { tiene(letras, it.code) }) familia(tabla(NAME)) else null
        }
    }.getOrNull()

    private fun ByteArray.u16(i: Int) = (this[i].toInt() and 0xFF shl 8) or (this[i + 1].toInt() and 0xFF)
    private fun ByteArray.u32(i: Int) = (u16(i) shl 16) or u16(i + 2)

    /** Si la fuente dibuja [letra], según sus tablas de formato 4 o 12. */
    private fun tiene(cmap: ByteArray, letra: Int): Boolean = (0 until cmap.u16(2)).any { n ->
        val t = cmap.u32(4 + 8 * n + 4)
        when (cmap.u16(t)) {
            4 -> {
                val tramos = cmap.u16(t + 6) / 2
                (0 until tramos).any { i ->
                    val fin = cmap.u16(t + 14 + 2 * i)
                    letra in cmap.u16(t + 16 + 2 * tramos + 2 * i)..fin
                }
            }
            12 -> (0 until cmap.u32(t + 12)).any { i -> letra in cmap.u32(t + 16 + 12 * i)..cmap.u32(t + 20 + 12 * i) }
            else -> false
        }
    }

    /** El nombre de la familia completa (16) o, si no lo dice, el de la familia (1). */
    private fun familia(name: ByteArray): String? {
        val textos = name.u16(4)
        val nombres = (0 until name.u16(2)).map { 6 + 12 * it }.filter { name.u16(it) == 3 && name.u16(it + 6) in listOf(16, 1) }
        // El 16 primero y, de cada uno, el que esté en inglés.
        val elegido = nombres.maxByOrNull { name.u16(it + 6) * 2 + if (name.u16(it + 4) == 0x409) 1 else 0 } ?: return null
        return String(name, textos + name.u16(elegido + 10), name.u16(elegido + 8), Charsets.UTF_16BE).trim().ifEmpty { null }
    }

    private const val COLECCION = 0x74746366
    private const val CMAP = 0x636D6170
    private const val NAME = 0x6E616D65
}
