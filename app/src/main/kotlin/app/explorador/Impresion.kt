package app.explorador

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.math.sqrt

/** Lo que se sabe imprimir y cómo se hace. */
enum class Impresion {
    FOTOS, PDF, TEXTO,

    /** Lo imprime la aplicación que lo abre. */
    OTRA;

    companion object {
        private val EXTENSIONES_TEXTO = setOf("txt", "md", "log", "csv")

        /** Android no sabe pintarlas. */
        private val SIN_PINTAR = setOf("svg", "tif", "tiff")
        const val MAXIMO_FOTOS = 50
        const val MAXIMO_TEXTO = 2_000_000L

        /** Null si no se puede. Varios archivos a la vez, solo si son fotos. */
        fun de(elementos: List<Elemento>): Impresion? {
            if (elementos.isEmpty() || elementos.any { it.esCarpeta }) return null
            val modos = elementos.map(::de).toSet()
            return modos.singleOrNull()?.takeIf { it == FOTOS || elementos.size == 1 }
        }

        private fun de(elemento: Elemento): Impresion? {
            val extension = Tipos.extension(elemento.nombre)
            return when (Tipos.familia(elemento.nombre)) {
                Familia.IMAGEN -> FOTOS.takeIf { extension !in SIN_PINTAR }
                Familia.PDF -> PDF
                Familia.DOCUMENTO, Familia.HOJA, Familia.PRESENTACION -> if (extension in EXTENSIONES_TEXTO) TEXTO else OTRA
                // Al leerlo se verá si es de texto.
                Familia.OTRO -> TEXTO
                else -> null
            }
        }

        fun disponible(contexto: Context) = contexto.packageManager.hasSystemFeature(PackageManager.FEATURE_PRINTING)

        /** Abre la pantalla de impresión de Android. [alFallar] recibe por qué no se ha podido. */
        fun empezar(actividad: Activity, archivos: List<File>, modo: Impresion, alFallar: (String) -> Unit) {
            val nombre = archivos.singleOrNull()?.name ?: "${archivos.size} fotos"
            MainActivity.lector.execute {
                val hojas = runCatching { preparar(actividad, nombre, archivos, modo) }
                actividad.runOnUiThread {
                    if (actividad.isDestroyed) return@runOnUiThread
                    hojas.mapCatching { (adaptador, atributos) ->
                        actividad.getSystemService(PrintManager::class.java).print(nombre, adaptador, atributos)
                    }.onFailure { alFallar(it.message ?: "Android no ha podido prepararlo") }
                }
            }
        }

        /** Lee lo justo para saber que se va a poder: la pantalla de Android no explica qué ha fallado. */
        private fun preparar(contexto: Context, nombre: String, archivos: List<File>, modo: Impresion): Pair<PrintDocumentAdapter, PrintAttributes?> = when (modo) {
            FOTOS -> {
                if (archivos.size > MAXIMO_FOTOS) throw IOException("son demasiadas fotos: como mucho, $MAXIMO_FOTOS a la vez")
                val medidas = archivos.map { HojasFotos.medir(it) ?: throw IOException("no se puede leer «${it.name}»") }
                val papel = medidas.singleOrNull()?.let { (ancho, alto) ->
                    if (ancho > alto) PrintAttributes.MediaSize.UNKNOWN_LANDSCAPE else PrintAttributes.MediaSize.UNKNOWN_PORTRAIT
                }
                HojasFotos(contexto, nombre, archivos) to papel?.let { PrintAttributes.Builder().setMediaSize(it).build() }
            }
            PDF -> HojasPdf(nombre, archivos.single(), HojasPdf.contar(archivos.single())) to null
            TEXTO -> {
                val archivo = archivos.single()
                if (archivo.length() > MAXIMO_TEXTO) throw IOException("es un texto demasiado largo para imprimirlo")
                val texto = Previa.descifrar(archivo.readBytes(), completo = true) ?: throw IOException("no es un documento que se pueda imprimir")
                if (texto.isBlank()) throw IOException("está vacío")
                HojasTexto(contexto, nombre, texto, igualAncho = Tipos.extension(archivo.name) !in setOf("txt", "md")) to null
            }
            OTRA -> error("Lo imprime otra aplicación")
        }

        /** Las líneas que van en cada hoja de [alto], según dónde acaba cada una. */
        fun repartir(finales: List<Int>, alto: Int): List<IntRange> {
            val hojas = mutableListOf<IntRange>()
            var primera = 0
            var arriba = 0
            finales.forEachIndexed { i, final ->
                // Una línea más alta que la hoja se queda sola en la suya.
                if (final - arriba > alto && i > primera) {
                    hojas += primera until i
                    primera = i
                    arriba = finales[i - 1]
                }
            }
            if (finales.isNotEmpty()) hojas += primera..finales.lastIndex
            return hojas
        }
    }
}

/** Trabaja fuera del hilo principal, y responde en él. */
abstract class Hojas(private val nombre: String) : PrintDocumentAdapter() {
    private val hilo = Executors.newSingleThreadExecutor()
    private val principal = Handler(Looper.getMainLooper())

    /** Cuántas hojas salen con ese papel. */
    abstract fun contar(papel: PrintAttributes): Int

    /** Escribe las de [paginas] y devuelve cuáles ha escrito. */
    abstract fun escribir(papel: PrintAttributes, paginas: List<IntRange>, salida: FileOutputStream, cancelado: () -> Boolean): Array<PageRange>

    private lateinit var papel: PrintAttributes

    override fun onLayout(antes: PrintAttributes?, ahora: PrintAttributes, parar: CancellationSignal, responder: LayoutResultCallback, extras: Bundle?) {
        papel = ahora
        hilo.execute {
            val cuantas = runCatching { contar(ahora) }
            principal.post {
                when {
                    parar.isCanceled -> responder.onLayoutCancelled()
                    cuantas.isFailure -> responder.onLayoutFailed(NO_SE_PUEDE)
                    else -> responder.onLayoutFinished(
                        PrintDocumentInfo.Builder(nombre).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(cuantas.getOrThrow()).build(),
                        antes != ahora,
                    )
                }
            }
        }
    }

    override fun onWrite(paginas: Array<PageRange>, destino: ParcelFileDescriptor, parar: CancellationSignal, responder: WriteResultCallback) {
        val pedidas = paginas.map { it.start..it.end }
        val conPapel = papel
        hilo.execute {
            val escritas = try {
                Result.success(escribir(conPapel, pedidas, FileOutputStream(destino.fileDescriptor)) { parar.isCanceled })
            } catch (e: Exception) {
                Result.failure(e)
            } catch (e: OutOfMemoryError) {
                Result.failure(e)
            }
            principal.post {
                when {
                    parar.isCanceled -> responder.onWriteCancelled()
                    escritas.isFailure -> responder.onWriteFailed(NO_SE_PUEDE)
                    else -> responder.onWriteFinished(escritas.getOrThrow())
                }
            }
        }
    }

    override fun onFinish() = hilo.shutdown()

    private companion object {
        const val NO_SE_PUEDE = "No se ha podido preparar el documento"
    }
}

/** Un PDF va tal cual. */
class HojasPdf(nombre: String, private val archivo: File, private val cuantas: Int) : Hojas(nombre) {
    override fun contar(papel: PrintAttributes) = cuantas

    override fun escribir(papel: PrintAttributes, paginas: List<IntRange>, salida: FileOutputStream, cancelado: () -> Boolean): Array<PageRange> {
        archivo.inputStream().use { it.copyTo(salida) }
        return arrayOf(PageRange.ALL_PAGES)
    }

    companion object {
        @Throws(IOException::class)
        fun contar(archivo: File): Int = try {
            ParcelFileDescriptor.open(archivo, ParcelFileDescriptor.MODE_READ_ONLY).use { datos -> PdfRenderer(datos).use { it.pageCount } }
        } catch (e: SecurityException) {
            throw IOException("tiene contraseña: ábrelo e imprímelo desde la aplicación que lo abre", e)
        }
    }
}

/** Las que se dibujan aquí, en puntos de 1/72 de pulgada. */
abstract class HojasDibujadas(private val contexto: Context, nombre: String) : Hojas(nombre) {
    protected abstract fun dibujar(lienzo: Canvas, hoja: Int, sitio: RectF, pedidas: Int)

    /** Donde la impresora puede pintar, contado desde la esquina de la hoja. */
    protected fun sitio(papel: PrintAttributes): RectF {
        val documento = PrintedPdfDocument(contexto, papel)
        return RectF(documento.pageContentRect).also { documento.close() }
    }

    override fun escribir(papel: PrintAttributes, paginas: List<IntRange>, salida: FileOutputStream, cancelado: () -> Boolean): Array<PageRange> {
        val hojas = (0 until contar(papel)).filter { hoja -> paginas.any { hoja in it } }
        val documento = PrintedPdfDocument(contexto, papel)
        try {
            for (hoja in hojas) {
                if (cancelado()) break
                val pagina = documento.startPage(hoja)
                dibujar(pagina.canvas, hoja, RectF(documento.pageContentRect), hojas.size)
                documento.finishPage(pagina)
            }
            if (!cancelado()) documento.writeTo(salida)
        } finally {
            documento.close()
        }
        return hojas.map { PageRange(it, it) }.toTypedArray()
    }
}

/** Cada foto en su hoja, entera y lo más grande posible. */
class HojasFotos(contexto: Context, nombre: String, private val archivos: List<File>) : HojasDibujadas(contexto, nombre) {
    override fun contar(papel: PrintAttributes) = archivos.size

    override fun dibujar(lienzo: Canvas, hoja: Int, sitio: RectF, pedidas: Int) {
        // Las de todas las hojas están a la vez en la memoria hasta que se escribe el documento.
        val pixeles = (PIXELES_TOTAL / pedidas).coerceIn(PIXELES_MENOR, PIXELES_MAYOR)
        val foto = ImageDecoder.decodeBitmap(ImageDecoder.createSource(archivos[hoja])) { decodificador, datos, _ ->
            val (ancho, alto) = datos.size.width to datos.size.height
            val escala = sqrt(pixeles / (ancho.toDouble() * alto))
            if (escala < 1) decodificador.setTargetSize((ancho * escala).toInt().coerceAtLeast(1), (alto * escala).toInt().coerceAtLeast(1))
            decodificador.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        // Con varias fotos, el papel no puede estar derecho para todas.
        val girar = archivos.size > 1 && (foto.width > foto.height) != (sitio.width() > sitio.height())
        val (ancho, alto) = if (girar) foto.height to foto.width else foto.width to foto.height
        val escala = minOf(sitio.width() / ancho, sitio.height() / alto)
        val colocar = Matrix().apply {
            postTranslate(-foto.width / 2f, -foto.height / 2f)
            if (girar) postRotate(90f)
            postScale(escala, escala)
            postTranslate(sitio.width() / 2, sitio.height() / 2)
        }
        lienzo.drawBitmap(foto, colocar, Paint(Paint.FILTER_BITMAP_FLAG))
    }

    companion object {
        private const val PIXELES_TOTAL = 40_000_000.0
        private const val PIXELES_MENOR = 1_000_000.0

        /** Un A4 a 300 puntos por pulgada. */
        private const val PIXELES_MAYOR = 8_700_000.0

        /** Null si Android no la entiende. */
        fun medir(archivo: File): Pair<Int, Int>? {
            var medidas: Pair<Int, Int>? = null
            return try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(archivo)) { decodificador, datos, _ ->
                    medidas = datos.size.width to datos.size.height
                    // Basta con comprobar que se puede leer.
                    val (ancho, alto) = Previa.encajar(datos.size.width, datos.size.height, 64)
                    decodificador.setTargetSize(ancho, alto)
                }
                medidas
            } catch (_: IOException) {
                null
            }
        }
    }
}

/** Un texto, con el número de cada hoja debajo. */
class HojasTexto(contexto: Context, nombre: String, private val texto: String, igualAncho: Boolean) : HojasDibujadas(contexto, nombre) {
    private val letra = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = LETRA
        typeface = if (igualAncho) Typeface.MONOSPACE else Typeface.SANS_SERIF
    }
    private val pie = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 8f
        textAlign = Paint.Align.CENTER
    }

    /** El último reparto: dónde va el texto, sus líneas y las que tocan a cada hoja. */
    private var reparto: Triple<PrintAttributes, Layout, List<IntRange>>? = null

    override fun contar(papel: PrintAttributes): Int {
        reparto?.let { if (it.first == papel) return it.third.size }
        val zona = zona(sitio(papel))
        val lineas = StaticLayout.Builder.obtain(texto, 0, texto.length, letra, zona.width().toInt().coerceAtLeast(1)).setIncludePad(false).build()
        val hojas = Impresion.repartir((0 until lineas.lineCount).map(lineas::getLineBottom), zona.height().toInt())
        reparto = Triple(papel, lineas, hojas)
        return hojas.size
    }

    /** El texto deja un margen aunque la impresora no lo necesite. */
    private fun zona(sitio: RectF) = RectF(maxOf(sitio.left, MARGEN), maxOf(sitio.top, MARGEN), 0f, 0f).apply {
        // Los márgenes de la derecha y de abajo no se saben: se suponen como los otros.
        right = maxOf(left + 1, sitio.right - (left - sitio.left))
        bottom = maxOf(top + 1, sitio.bottom - (top - sitio.top))
    }

    override fun dibujar(lienzo: Canvas, hoja: Int, sitio: RectF, pedidas: Int) {
        val (_, lineas, hojas) = reparto ?: return
        val zona = zona(sitio).apply { offset(-sitio.left, -sitio.top) }
        val suyas = hojas[hoja]
        val arriba = lineas.getLineTop(suyas.first)
        lienzo.save()
        lienzo.translate(zona.left, zona.top)
        lienzo.clipRect(0f, 0f, zona.width(), (lineas.getLineBottom(suyas.last) - arriba).toFloat())
        lienzo.translate(0f, -arriba.toFloat())
        lineas.draw(lienzo)
        lienzo.restore()
        lienzo.drawText("${hoja + 1} de ${hojas.size}", zona.centerX(), zona.bottom + 20, pie)
    }

    private companion object {
        const val LETRA = 10f

        /** Dos centímetros. */
        const val MARGEN = 56f
    }
}
