package app.explorador

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Los accesos directos, como los de Windows: un archivo pequeño que se puede guardar en cualquier carpeta y que, al
 * abrirlo, lleva a otra carpeta o abre otro archivo. Es texto, con una línea por dato.
 */
object Acceso {
    const val EXTENSION = "acceso"
    private const val CABECERA = "PiExplorer: acceso directo, formato 1"
    private const val MAYOR = 100_000L
    private const val MAXIMO_NOMBRE = 200

    /** [relativa] es la ruta desde la carpeta del acceso directo: sirve si se mueven los dos juntos. */
    data class Destino(val id: String, val nombre: String, val esCarpeta: Boolean, val relativa: String? = null)

    fun es(elemento: Elemento) = !elemento.esCarpeta && Tipos.extension(elemento.nombre) == EXTENSION

    fun nombreDe(destino: Elemento): String {
        var nombre = nombreValido(destino.nombre)
        while (nombre.toByteArray().size > MAXIMO_NOMBRE) nombre = nombre.substring(0, nombre.offsetByCodePoints(nombre.length, -1))
        return "$nombre - Acceso directo.$EXTENSION"
    }

    fun hacia(destino: Elemento, desde: Elemento, mismaUnidad: Boolean) = Destino(
        destino.id, destino.nombre, destino.esCarpeta,
        if (mismaUnidad && destino.id.startsWith("/")) File(destino.id).toRelativeString(File(desde.id)) else null,
    )

    fun escribir(destino: Destino) = listOfNotNull(
        CABECERA, "destino\t${Respaldo.escapar(destino.id)}", "nombre\t${Respaldo.escapar(destino.nombre)}",
        "tipo\t${if (destino.esCarpeta) "carpeta" else "archivo"}", destino.relativa?.let { "relativa\t${Respaldo.escapar(it)}" },
    ).joinToString("\n", postfix = "\n")

    @Throws(IOException::class)
    fun leer(texto: String): Destino {
        val lineas = texto.removePrefix("\uFEFF").lines()
        if (lineas.first() != CABECERA) throw IOException("no es un acceso directo de PiExplorer")
        val datos = lineas.drop(1).filter { '\t' in it }.associate { it.substringBefore('\t') to Respaldo.desescapar(it.substringAfter('\t')) }
        val id = datos["destino"].orEmpty()
        if (id.isEmpty()) throw IOException("el acceso directo está dañado")
        return Destino(id, datos["nombre"] ?: id.substringAfterLast('/'), datos["tipo"] == "carpeta", datos["relativa"])
    }

    @Throws(IOException::class)
    fun leer(archivo: File): Destino {
        if (archivo.length() > MAYOR) throw IOException("no es un acceso directo de PiExplorer")
        return leer(archivo.readText())
    }

    /** Lo que hay ahora en el destino, o null si ya no existe. Falla si su unidad no está. */
    @Throws(IOException::class)
    fun buscar(destino: Destino, acceso: Elemento, unidades: List<Unidad>): Elemento? {
        val unidad = Unidades.de(unidades, destino.id)
        unidad?.elemento(destino.id)?.let { return it }
        if (destino.relativa != null && acceso.id.startsWith("/")) {
            val cerca = File(File(acceso.id).parentFile, destino.relativa).normalize().path
            Unidades.de(unidades, cerca)?.elemento(cerca)?.takeIf { it.esCarpeta == destino.esCarpeta }?.let { return it }
        }
        if (unidad == null) throw IOException("el sitio en el que está no se encuentra conectado ahora")
        return null
    }

    // ---- A dónde llevan los que se ven ----

    private val sabidos = ConcurrentHashMap<String, Destino>()
    private val ilegibles = ConcurrentHashMap.newKeySet<String>()
    private val hilo = Executors.newSingleThreadExecutor()
    private val principal by lazy { Handler(Looper.getMainLooper()) }

    private fun clave(acceso: Elemento) = "${acceso.id}|${acceso.modificado}|${acceso.tamano}"

    fun recordar(acceso: Elemento, destino: Destino) {
        sabidos[clave(acceso)] = destino
    }

    /** Null si no es un acceso directo o si todavía no se ha leído. */
    fun conocido(acceso: Elemento): Destino? = if (es(acceso)) sabidos[clave(acceso)] else null

    /** Lo lee en el momento: nunca desde el hilo principal. Los de la nube no se descargan solo para esto. */
    fun mirar(acceso: Elemento): Destino? {
        conocido(acceso)?.let { return it }
        if (!es(acceso) || !acceso.id.startsWith("/") || clave(acceso) in ilegibles) return null
        return runCatching { leer(File(acceso.id)) }.onSuccess { recordar(acceso, it) }.onFailure { ilegibles += clave(acceso) }.getOrNull()
    }

    /** Lo devuelve si ya se sabe. Si no, lo lee y avisa con [alLlegar], si [siguePedido] dice que aún hace falta. */
    fun pedir(acceso: Elemento, siguePedido: () -> Boolean, alLlegar: (Destino) -> Unit): Destino? {
        conocido(acceso)?.let { return it }
        if (!acceso.id.startsWith("/") || clave(acceso) in ilegibles) return null
        hilo.execute {
            if (!siguePedido()) return@execute
            val leido = mirar(acceso) ?: return@execute
            principal.post { if (siguePedido()) alLlegar(leido) }
        }
        return null
    }
}

/** El icono del destino con una flecha en la esquina. Si no se sabe cuál es, una hoja en blanco. */
class IconoAcceso(contexto: Context, tema: Tema, destino: Acceso.Destino?) : Drawable() {
    private val dibujo = if (destino?.esCarpeta == true) IconoCarpeta(contexto, Opciones.aspectos[destino.id] ?: Aspecto()) else IconoArchivo(destino?.nombre.orEmpty(), tema)
    private val pintura = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(lienzo: Canvas) {
        dibujo.bounds = bounds
        dibujo.draw(lienzo)
        val lado = minOf(bounds.width(), bounds.height()).toFloat()
        lienzo.save()
        lienzo.translate(bounds.exactCenterX() - lado / 2, bounds.exactCenterY() - lado / 2)
        lienzo.scale(lado / 24, lado / 24)
        pintura.style = Paint.Style.FILL
        pintura.color = 0xFFFFFFFF.toInt()
        lienzo.drawRoundRect(0.5f, 13.5f, 10.5f, 23.5f, 1.5f, 1.5f, pintura)
        pintura.style = Paint.Style.STROKE
        pintura.strokeWidth = 0.6f
        pintura.color = 0xFF8A8F98.toInt()
        lienzo.drawRoundRect(0.5f, 13.5f, 10.5f, 23.5f, 1.5f, 1.5f, pintura)
        pintura.strokeWidth = 1.5f
        pintura.strokeCap = Paint.Cap.ROUND
        pintura.strokeJoin = Paint.Join.ROUND
        pintura.color = 0xFF0B5CAD.toInt()
        lienzo.drawPath(FLECHA, pintura)
        lienzo.restore()
    }

    override fun setAlpha(alfa: Int) = Unit
    override fun setColorFilter(filtro: ColorFilter?) = Unit

    @Deprecated("Lo exige Drawable")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        val FLECHA = Path().apply {
            moveTo(3f, 21f)
            quadTo(3f, 17f, 7.8f, 16.6f)
            moveTo(5.4f, 15.2f)
            lineTo(8.2f, 16.6f)
            lineTo(6.4f, 19.2f)
        }
    }
}
