package app.explorador

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.GridView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Buscar, las descripciones al pasar el ratón y el panel de opciones fijado. */
@RunWith(AndroidJUnit4::class)
class BusquedaEnPantallaTest : PruebaConVentanas() {
    @Test fun seBuscaDesdeElTecladoYSeVuelveALaCarpeta() {
        File(origen, "uno/dos").mkdirs()
        File(origen, "uno/dos/camión.txt").writeText("x")
        File(origen, "uno/camion.jpg").writeText("no es una foto")
        val v = unaVentana(2)
        conCtrl(KeyEvent.KEYCODE_F)
        esperar("el sitio para escribir") { enPrincipal { campo(v)?.isFocused == true } }
        enPrincipal { campo(v)!!.setText("CAMION") }
        intro()
        esperar("los dos resultados") { nombres(v) == setOf("camión.txt", "camion.jpg") }
        assertEquals("Búsqueda: CAMION", v.title.toString())
        esperar("dónde está") { seLee(v, "uno/dos") }
        capturar("busqueda")

        enPrincipal { v.window.decorView.buscar { it is TextView && it.text.startsWith("Tipo:") }!!.performClick() }
        // «Imágenes» está también en los favoritos: hasta que el menú no se ve entero, se pulsaría allí y el menú se cerraría.
        esperar("el menú de los tipos") {
            automatizacion.windows.any { it.root?.findAccessibilityNodeInfosByText(TipoBuscado.COMPRIMIDOS.titulo).orEmpty().isNotEmpty() }
        }
        SystemClock.sleep(500)
        pulsarTexto("Imágenes")
        esperar("solo la imagen") { nombres(v) == setOf("camion.jpg") }
        capturar("busqueda-filtrada")

        enPrincipal { v.window.decorView.buscar { it.contentDescription == "Atrás" }!!.performClick() }
        esperar("volver a la carpeta en un paso") { v.title == "ci-origen" }
        esperar("sus archivos") { nombres(v) == setOf("uno", "a.txt") }
        assertFalse("Los filtros se van", enPrincipal { v.window.decorView.buscar { it.contentDescription == "Filtros de la búsqueda" }!!.isShown })
    }

    @Test fun laLupaBuscaLoEscritoYElHistorialSeUsaYSeBorra() {
        File(origen, "camino.txt").writeText("1")
        File(origen, "rojo.txt").writeText("2")
        enPrincipal { Opciones.busquedas = listOf("rojo", "viejo") }
        val v = unaVentana(3)
        fun lupa() = tocar(centro(enPrincipal { v.window.decorView.buscar { it.contentDescription == "Buscar" && it.isShown }!! }))
        lupa()
        esperar("donde se escribe") { enPrincipal { campo(v)?.hasFocus() } == true }
        enPrincipal { campo(v)!!.setText("camino") }
        lupa()
        esperar("lo que se busca con la lupa") { nombres(v) == setOf("camino.txt") }
        assertEquals(listOf("camino", "rojo", "viejo"), Opciones.busquedas)
        lupa()
        esperar("otra vez donde se escribe") { enPrincipal { campo(v)?.hasFocus() } == true }
        SystemClock.sleep(1500)
        capturar("busqueda-historial")
        pulsarDescrito("Quitar «viejo» del historial")
        esperar("una menos") { Opciones.busquedas == listOf("camino", "rojo") }
        pulsarDescrito("Buscar «rojo»")
        esperar("lo elegido del historial") { nombres(v) == setOf("rojo.txt") }
        assertEquals(listOf("rojo", "camino"), Opciones.busquedas)
    }

    /** Lo busca en todas las ventanas, también en las emergentes. */
    private fun pulsarDescrito(nombre: String) = esperar(nombre) {
        automatizacion.windows.firstNotNullOfOrNull { it.root?.findAccessibilityNodeInfosByText(nombre)?.firstOrNull { nodo -> nodo.contentDescription == nombre } }
            ?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    @Test fun lasFotosDeUnZipTienenMiniaturaYNoDejanRastro() {
        val foto = android.graphics.Bitmap.createBitmap(80, 80, android.graphics.Bitmap.Config.ARGB_8888)
        java.util.zip.ZipOutputStream(File(origen, "fotos.zip").outputStream()).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("foto.png"))
            foto.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, zip)
            zip.closeEntry()
            zip.putNextEntry(java.util.zip.ZipEntry("video.mp4"))
            instrumentacion.context.assets.open("prueba.mp4").use { it.copyTo(zip) }
            zip.closeEntry()
        }
        val zip = UnidadZip(emptyList())
        enPrincipal { Miniaturas.iniciar(contexto) }
        for (elemento in zip.listar(UnidadZip.carpetaDe(Elemento.de(File(origen, "fotos.zip"))))) {
            esperar("la miniatura de ${elemento.nombre}") { enPrincipal { Miniaturas.pedir(elemento, 96, { true }) {} } != null }
        }
        esperar("que no quede nada extraído") { File(contexto.cacheDir, "miniaturas").listFiles().orEmpty().isEmpty() }
    }

    @Test fun alPasarElRatonSaleLaDescripcion() {
        val v = unaVentana(1)
        val punto = centro(enPrincipal { fila(v)!! })
        cursor(punto)
        esperar("la descripción") { "Tipo:" in descripcion() }
        capturar("descripcion")
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_HOVER_EXIT, punto, inicio, raton = true, botonPulsado = false)
        puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = true)
        puntero(MotionEvent.ACTION_UP, punto, inicio, raton = true)
        esperar("que se quite al pulsar") { descripcion().isEmpty() }
        esperar("la selección") { enPrincipal { lista(v).seleccion.cantidad == 1 } }
    }

    @Test fun lasOpcionesFijadasDejanUsarElExplorador() {
        File(origen, "dentro").mkdirs()
        val v = unaVentana(2)
        enPrincipal { v.abrirOpciones(PaginaInterfaz.TITULO, Barra.LISTA.titulo) }
        esperar("las opciones") { rutaOpciones(v)?.size == 2 }
        SystemClock.sleep(800)
        enPrincipal { enPanel(v, "Fijar las opciones").performClick() }
        SystemClock.sleep(500)
        capturar("opciones-fijadas")

        // El teclado es de lo último que se ha pulsado.
        tocar(centro(enPrincipal { fila(v)!! }))
        esperar("elegir un archivo") { enPrincipal { lista(v).seleccion.cantidad == 1 } }
        esperar("el foco en el explorador") { enPrincipal { v.hasWindowFocus() } }
        conCtrl(KeyEvent.KEYCODE_A)
        esperar("seleccionar todo con el teclado") { enPrincipal { lista(v).seleccion.cantidad == 2 } }
        assertEquals("Siguen en el mismo apartado", 2, rutaOpciones(v)?.size)

        // Se mueve por la cabecera.
        val antes = enPrincipal { sitio(v) }
        val titulo = centro(enPrincipal { opciones(v)!!.window!!.decorView.buscar { it is TextView && it.text == Barra.LISTA.titulo }!! })
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, titulo, inicio, raton = false)
        for (i in 1..10) {
            SystemClock.sleep(40)
            puntero(MotionEvent.ACTION_MOVE, titulo.first - i * 40 to titulo.second + i * 10, inicio, raton = false)
        }
        puntero(MotionEvent.ACTION_UP, titulo.first - 400 to titulo.second + 100, inicio, raton = false)
        esperar("el panel en otro sitio") { enPrincipal { sitio(v) }.first < antes.first - 200 }
        capturar("opciones-movidas")

        enPrincipal { enPanel(v, "Reducir las opciones").performClick() }
        esperar("solo la cabecera") { enPrincipal { opciones(v)!!.window!!.decorView.height } < antes.second / 2 + 300 }
        capturar("opciones-reducidas")
        enPrincipal { enPanel(v, "Desplegar las opciones").performClick() }
        enPrincipal { enPanel(v, "Dejar de fijar las opciones").performClick() }
        SystemClock.sleep(600)
        // El panel se ha quedado encima del centro de la fila: se toca su principio.
        val fila = enPrincipal { fila(v)!! }
        tocar(centro(fila).let { (x, y) -> x - fila.width / 2f + 60 to y })
        esperar("que se cierren al tocar fuera") { rutaOpciones(v) == null }
        assertNull(opciones(v))
        assertTrue("Recuerda dónde se dejó", Opciones.sitioOpciones != null)
    }

    @Test fun unZipSeComprimeSeRecorreYSeExtrae() {
        File(origen, "viaje/dentro").mkdirs()
        File(origen, "viaje/dentro/nota.txt").writeText("hola desde el zip")
        val v = unaVentana(2)
        enPrincipal { llamar(v, "comprimir", listOf(Elemento.de(File(origen, "viaje"))), List::class.java) }
        esperar("el ZIP") { nombres(v) == setOf("viaje", "viaje.zip", "a.txt") }
        enPrincipal { v.abrir(lista(v).archivos.first { it.nombre == "viaje.zip" }) }
        esperar("el ZIP abierto como carpeta") { v.title == "viaje.zip" && nombres(v) == setOf("viaje") }
        enPrincipal { v.abrir(lista(v).archivos.single()) }
        esperar("una carpeta de dentro") { nombres(v) == setOf("dentro") }
        capturar("zip-dentro")
        enPrincipal { v.window.decorView.buscar { it.contentDescription == "Subir" }!!.performClick() }
        esperar("subir dentro del ZIP") { v.title == "viaje.zip" }
        enPrincipal { v.window.decorView.buscar { it.contentDescription == "Subir" }!!.performClick() }
        esperar("salir a la carpeta") { v.title == "ci-origen" }
        enPrincipal { llamar(v, "extraer", Elemento.de(File(origen, "viaje.zip")), Elemento::class.java) }
        esperar("lo extraído, sin pisar nada") { File(origen, "viaje (2)/viaje/dentro/nota.txt").takeIf { it.exists() }?.readText() == "hola desde el zip" }
        capturar("zip-extraido")
    }

    private fun llamar(v: MainActivity, nombre: String, con: Any, tipo: Class<*>) {
        MainActivity::class.java.getDeclaredMethod(nombre, tipo).apply { isAccessible = true }.invoke(v, con)
    }

    // ---- Ayudas ----

    private fun unaVentana(archivos: Int): MainActivity {
        abrirEn(origen)
        esperar("ventana con $archivos elementos") {
            enPrincipal { MainActivity.visibles.singleOrNull()?.takeIf { it.hasWindowFocus() }?.let { lista(it).count } } == archivos
        }
        SystemClock.sleep(1500)
        return enPrincipal { MainActivity.visibles.single() }
    }

    private fun lista(v: MainActivity) =
        (v.window.decorView.buscar { it.contentDescription == "Lista de archivos" } as GridView).adapter as ListaArchivos

    private fun nombres(v: MainActivity) = enPrincipal { lista(v).archivos.map { it.nombre }.toSet() }

    private fun campo(v: MainActivity) = v.window.decorView.buscar { it is EditText && it.isShown } as EditText?

    private fun seLee(v: MainActivity, texto: String) =
        enPrincipal { v.window.decorView.buscar { it is TextView && it.isShown && texto in it.text } != null }

    private fun enPanel(v: MainActivity, nombre: String): View = opciones(v)!!.window!!.decorView.buscar { it.contentDescription == nombre }!!

    private fun sitio(v: MainActivity) = IntArray(2).also(opciones(v)!!.window!!.decorView::getLocationOnScreen).let { it[0] to it[1] }

    /** No se puede tocar, y por eso la accesibilidad no la cuenta entre las ventanas. */
    private fun descripcion() = enPrincipal {
        val abierta = Descripcion::class.java.getDeclaredField("abierta").apply { isAccessible = true }.get(Descripcion) as android.widget.PopupWindow?
        (abierta?.takeIf { it.isShowing }?.contentView as TextView?)?.text?.toString().orEmpty()
    }

    private fun conCtrl(tecla: Int) {
        val ahora = SystemClock.uptimeMillis()
        for (accion in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            automatizacion.injectInputEvent(
                KeyEvent(ahora, ahora, accion, tecla, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON, -1, 0, 0, android.view.InputDevice.SOURCE_KEYBOARD), true,
            )
        }
    }

    private fun intro() {
        teclaDe(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)
        teclaDe(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)
    }

    private fun tocar(punto: Pair<Float, Float>) {
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = false)
        SystemClock.sleep(50)
        puntero(MotionEvent.ACTION_UP, punto, inicio, raton = false)
    }

    private fun cursor(punto: Pair<Float, Float>) {
        puntero(MotionEvent.ACTION_HOVER_ENTER, punto, SystemClock.uptimeMillis(), raton = true, botonPulsado = false)
        repeat(3) {
            puntero(MotionEvent.ACTION_HOVER_MOVE, punto.first + it to punto.second, SystemClock.uptimeMillis(), raton = true, botonPulsado = false)
            SystemClock.sleep(50)
        }
    }
}
