package app.explorador

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.print.PrintAttributes
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.widget.GridView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class ImprimirYReintentarTest : PruebaConVentanas() {
    private val a4 = PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4)
        .setResolution(PrintAttributes.Resolution("x", "x", 300, 300)).setMinMargins(PrintAttributes.Margins.NO_MARGINS).build()

    @Test fun elTextoYLasFotosSaleEnHojas() {
        val largo = (1..200).joinToString("\n") { "Línea $it" }
        assertEquals(4, hojas(HojasTexto(contexto, "largo.txt", largo, igualAncho = false), 0..9))
        assertEquals("Solo la que se pide", 1, hojas(HojasTexto(contexto, "largo.txt", largo, igualAncho = true), 1..1))
        val fotos = listOf(400 to 200, 200 to 400).mapIndexed { i, (ancho, alto) ->
            File(origen, "foto$i.png").also { archivo ->
                val foto = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFFF0000.toInt()) }
                archivo.outputStream().use { foto.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        assertEquals(400 to 200, HojasFotos.medir(fotos[0]))
        assertEquals(2, hojas(HojasFotos(contexto, "2 fotos", fotos), 0..1) { hoja, imagen ->
            assertEquals("La foto $hoja ocupa el centro", 0xFFFF0000.toInt(), imagen.getPixel(imagen.width / 2, imagen.height / 2))
            assertEquals("Girada, llega casi arriba en las dos", 0xFFFF0000.toInt(), imagen.getPixel(imagen.width / 2, 10))
        })
    }

    @Test fun conCtrlPSaleLaPantallaDeImprimirDeAndroid() {
        val v = ventanaCon(1)
        elegir(v, "a.txt")
        conCtrl(KeyEvent.KEYCODE_P)
        esperar("la pantalla de imprimir") { automatizacion.windows.any { it.root?.packageName?.contains("printspooler") == true } }
        SystemClock.sleep(2500)
        capturar("imprimir")
        orden("input keyevent KEYCODE_BACK")
        esperar("vuelta a los archivos") { enPrincipal { v.hasWindowFocus() } }
    }

    @Test fun loQueSeInterrumpioSeReintenta() {
        val copia = Pendiente("prueba", listOf(Elemento.de(File(origen, "a.txt"))), Elemento.de(destino), mover = false, motivo = null)
        enPrincipal {
            Pendientes.iniciar(contexto)
            Pendientes.quitar(Pendientes.lista)
        }
        val v = ventanaCon(1)
        enPrincipal {
            Pendientes.escribir(copia)
            Pendientes.anadir(listOf(copia))
        }
        esperar("la fila") { enPrincipal { texto(v, copia.titulo) != null } }
        capturar("copia-interrumpida")
        enPrincipal { boton(v, "Reintentar").performClick() }
        esperar("copiado") { File(destino, "a.txt").exists() }
        esperar("ya no queda nada") { enPrincipal { Pendientes.lista.isEmpty() && texto(v, copia.titulo) == null } }
        esperar("ni en el disco") { File(contexto.noBackupFilesDir, "copias-pendientes").list().orEmpty().isEmpty() }
    }

    // ---- Ayudas ----

    private fun lista(v: MainActivity) =
        (v.window.decorView.buscar { it.contentDescription == "Lista de archivos" } as GridView).adapter as ListaArchivos

    private fun ventanaCon(archivos: Int): MainActivity {
        abrirEn(origen)
        esperar("ventana con $archivos elementos") {
            enPrincipal { MainActivity.visibles.singleOrNull()?.takeIf { it.hasWindowFocus() }?.let { lista(it).count } } == archivos
        }
        SystemClock.sleep(1500)
        return enPrincipal { MainActivity.visibles.single() }
    }

    private fun elegir(v: MainActivity, nombre: String) = enPrincipal {
        val lista = lista(v)
        lista.seleccion.solo(lista.archivos.first { it.nombre == nombre })
        lista.avisarSeleccion()
    }

    private fun conCtrl(tecla: Int) {
        val ahora = SystemClock.uptimeMillis()
        for (accion in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            automatizacion.injectInputEvent(
                KeyEvent(ahora, ahora, accion, tecla, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON, -1, 0, 0, InputDevice.SOURCE_KEYBOARD), true,
            )
        }
    }

    /** Escribe las hojas en un PDF y devuelve cuántas tiene. */
    private fun hojas(de: Hojas, pedidas: IntRange, mirar: (Int, Bitmap) -> Unit = { _, _ -> }): Int {
        val pdf = File(contexto.cacheDir, "hojas.pdf")
        FileOutputStream(pdf).use { de.escribir(a4, listOf(pedidas), it) { false } }
        return ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { datos ->
            PdfRenderer(datos).use { documento ->
                for (i in 0 until documento.pageCount) documento.openPage(i).use { pagina ->
                    val imagen = Bitmap.createBitmap(pagina.width, pagina.height, Bitmap.Config.ARGB_8888)
                    pagina.render(imagen, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    mirar(i, imagen)
                }
                documento.pageCount
            }
        }
    }

    private fun texto(v: MainActivity, cual: String): View? = v.window.decorView.buscar { it is TextView && it.text.toString() == cual && it.isShown }
}
