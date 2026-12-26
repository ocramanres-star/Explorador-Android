package app.explorador

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.GridView
import android.widget.ImageView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** El panel de vista previa y el historial de archivos abiertos. */
@RunWith(AndroidJUnit4::class)
class PreviaYRecientesTest : PruebaConVentanas() {
    @Test fun laVistaPreviaEnsenaTextoImagenYPdf() {
        Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.let { imagen ->
            File(origen, "foto.png").outputStream().use { imagen.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        PdfDocument().apply {
            repeat(2) {
                val pagina = startPage(PdfDocument.PageInfo.Builder(200, 300, it + 1).create())
                pagina.canvas.drawColor(Color.BLUE)
                finishPage(pagina)
            }
            File(origen, "hojas.pdf").outputStream().use(::writeTo)
            close()
        }
        val v = abrir(3)
        assertFalse("Empieza oculta", enPrincipal { previa(v).isShown })
        clic(centro(enPrincipal { v.window.decorView.buscar { it.contentDescription == "Vista previa" }!! }))
        esperar("a la vista") { enPrincipal { previa(v).isShown } }
        elegir(v, "a.txt")
        esperar("el texto") { seLeeEn(previa(v), "hola") }
        elegir(v, "foto.png")
        esperar("las medidas de la imagen") { enPrincipal { textos(previa(v)) }.any { "400 × 200" in it } }
        capturar("previa-imagen")
        val color = enPrincipal {
            val imagen = previa(v).buscar { it is ImageView && it.contentDescription == "Vista previa de la imagen" } as ImageView
            (imagen.drawable as android.graphics.drawable.BitmapDrawable).bitmap.getPixel(5, 5)
        }
        assertEquals(Color.RED, color)
        elegir(v, "hojas.pdf")
        esperar("las páginas") { enPrincipal { textos(previa(v)) }.any { "2 páginas" in it } }
        for (lado in Lado.entries) {
            enPrincipal { MainActivity.ajustar(Opciones.ajuste(Barra.PREVIA).copy(lado = lado)) }
            SystemClock.sleep(900)
            capturar("previa-${lado.name.lowercase()}")
            enPrincipal {
                val (x, y) = IntArray(2).also(previa(v)::getLocationInWindow).let { it[0] to it[1] }
                val (listaX, listaY) = IntArray(2).also(lista(v)::getLocationInWindow).let { it[0] to it[1] }
                val bien = when (lado) {
                    Lado.ARRIBA -> y < listaY
                    Lado.ABAJO -> y >= listaY + lista(v).height
                    Lado.IZQUIERDA -> x < listaX
                    Lado.DERECHA -> x >= listaX + lista(v).width
                }
                assertTrue("$lado: previa en $x,$y; lista en $listaX,$listaY", bien)
                assertTrue("Sin sitio para los archivos", lista(v).height > 100 * v.resources.displayMetrics.density)
            }
        }
        // Con el teclado se vuelve a esconder.
        tecla(KeyEvent.KEYCODE_P, KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON)
        esperar("oculta") { enPrincipal { !previa(v).isShown } }
    }

    @Test fun elHistorialSeVeSeQuitaYNoTocaLosArchivos() {
        val v = abrir(1)
        File(origen, "b.txt").writeText("hola")
        val ahora = System.currentTimeMillis()
        val hora = 60 * 60 * 1000L
        enPrincipal {
            MainActivity.ponerRecientes(
                listOf(
                    Reciente(File(origen, "a.txt").path, "a.txt", 4, ahora, ahora - 1000),
                    Reciente(File(origen, "b.txt").path, "b.txt", 4, ahora, ahora - 3 * hora),
                    Reciente(File(origen, "borrado.txt").path, "borrado.txt", 4, ahora, ahora - 5 * hora),
                ),
            )
            v.entradas.abrir(Entrada.recientes)
        }
        esperar("los que existen, el último primero") { enPrincipal { archivos(v) } == listOf("a.txt", "b.txt") }
        SystemClock.sleep(1000)
        capturar("recientes")
        clic(centro(enPrincipal { lista(v).buscar { it.contentDescription == "Quitar del historial" && it.width > 0 }!! }))
        esperar("sin el primero") { enPrincipal { archivos(v) } == listOf("b.txt") }
        SystemClock.sleep(800)
        enPrincipal {
            (lista(v).adapter as ListaArchivos).run {
                seleccion.todo(archivos)
                avisarSeleccion()
            }
        }
        tecla(KeyEvent.KEYCODE_FORWARD_DEL)
        esperar("vacío") { enPrincipal { archivos(v) }.isEmpty() }
        assertTrue("Los archivos siguen", File(origen, "a.txt").exists() && File(origen, "b.txt").exists())
        // Se puede deshacer desde el aviso.
        clic(centro(enPrincipal { v.window.decorView.buscar { it is Mensaje }!!.buscar { it is android.widget.Button }!! }))
        esperar("de vuelta") { enPrincipal { archivos(v) } == listOf("b.txt") }
    }

    @Test fun loAbiertoSaleEnElPanelYEnLaPaginaDeInicio() {
        val v = abrir(1)
        enPrincipal {
            MainActivity.ajustar(Ajuste(Barra.RECIENTES).copy(visibilidad = Visibilidad.FIJA))
            anotar(v, File(origen, "a.txt"))
        }
        esperar("en el panel") { enPrincipal { v.window.decorView.buscar { it is PanelRecientes }!!.buscar { it.contentDescription == "a.txt" } } != null }
        enPrincipal { v.entradas.abrir(Entrada.inicio) }
        esperar("en la página de inicio") {
            enPrincipal { v.window.decorView.buscar { it is PaginaInicio }!!.let { it.isShown && it.buscar { fila -> fila.contentDescription == "a.txt" } != null } }
        }
        SystemClock.sleep(800)
        capturar("inicio-recientes")
        // Se abre su carpeta con el archivo elegido.
        val fila = centro(enPrincipal { v.window.decorView.buscar { it is PanelRecientes }!!.buscar { it.contentDescription == "a.txt" }!! })
        clic(fila, MotionEvent.BUTTON_SECONDARY)
        pulsarTexto("Abrir la ubicación")
        esperar("en su carpeta") {
            enPrincipal { v.title.toString() == "ci-origen" && (lista(v).adapter as ListaArchivos).seleccion.elementos.map { it.nombre } == listOf("a.txt") }
        }
    }

    @Test fun loDeCarpetasOcultasSoloSeGuardaSiSePide() {
        val v = abrir(1)
        val dentro = File(origen, ".privada/fotos").apply { mkdirs() }
        val archivos = listOf("uno.txt", "dos.txt").map { nombre -> File(dentro, nombre).apply { writeText("hola") } }
        val suelto = File(origen, ".suelto.txt").apply { writeText("hola") }
        enPrincipal {
            anotar(v, archivos[0])
            anotar(v, suelto)
        }
        SystemClock.sleep(1500)
        assertEquals("No se guardan", emptyList<Reciente>(), enPrincipal { Recientes.lista })
        enPrincipal {
            Opciones.recientesOcultos = true
            anotar(v, archivos[1])
        }
        esperar("se guarda") { enPrincipal { Recientes.lista }.any { it.nombre == "dos.txt" } }
    }

    // ---- Ayudas ----

    private fun anotar(ventana: MainActivity, archivo: File) {
        MainActivity::class.java.getDeclaredMethod("anotarReciente", Elemento::class.java).apply { isAccessible = true }
            .invoke(ventana, Elemento.de(archivo))
    }

    private fun abrir(cuantos: Int): MainActivity {
        abrirEn(origen)
        esperar("ventana lista") {
            enPrincipal { MainActivity.visibles.singleOrNull()?.takeIf { it.hasWindowFocus() }?.let { lista(it).count } } == cuantos
        }
        SystemClock.sleep(2000)
        return enPrincipal { MainActivity.visibles.single() }
    }

    private fun lista(v: MainActivity) = v.window.decorView.buscar { it.contentDescription == "Lista de archivos" } as GridView
    private fun archivos(v: MainActivity) = (lista(v).adapter as ListaArchivos).archivos.map { it.nombre }
    private fun previa(v: MainActivity) = v.window.decorView.buscar { it is PanelPrevia }!!

    private fun textos(vista: View): List<String> = when {
        !vista.isShown -> emptyList()
        vista is TextView -> listOf(vista.text.toString())
        vista is android.view.ViewGroup -> (0 until vista.childCount).flatMap { textos(vista.getChildAt(it)) }
        else -> emptyList()
    }

    private fun seLeeEn(vista: View, texto: String) = enPrincipal { textos(vista) }.any { it == texto }

    private fun elegir(v: MainActivity, nombre: String) = enPrincipal {
        (lista(v).adapter as ListaArchivos).run {
            seleccion.solo(archivos.first { it.nombre == nombre })
            avisarSeleccion()
        }
    }

    private fun clic(punto: Pair<Float, Float>, boton: Int = MotionEvent.BUTTON_PRIMARY) {
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = true, botones = boton)
        SystemClock.sleep(60)
        puntero(MotionEvent.ACTION_UP, punto, inicio, raton = true, botones = 0)
    }

    private fun tecla(codigo: Int, meta: Int = 0) {
        for (accion in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val ahora = SystemClock.uptimeMillis()
            automatizacion.injectInputEvent(KeyEvent(ahora, ahora, accion, codigo, 0, meta, -1, 0, 0, android.view.InputDevice.SOURCE_KEYBOARD), true)
        }
    }
}
