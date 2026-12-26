package app.explorador

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.GridView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Los controles configurables: teclado, ratón, dedo y lápiz. */
@RunWith(AndroidJUnit4::class)
class ControlesEnPantallaTest : PruebaConVentanas() {
    @Test fun unAtajoCambiadoFuncionaYElDeAntesNo() {
        val v = abrir()
        enPrincipal { Opciones.atajos = Atajos().poner(AccionTecla.TODO, Atajo(KeyEvent.KEYCODE_F8)) }
        tecla(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
        SystemClock.sleep(500)
        assertEquals(emptySet<String>(), marcados(v))
        tecla(KeyEvent.KEYCODE_F8)
        esperar("todo elegido") { marcados(v).size == 3 }
    }

    @Test fun elAtajoSeCambiaDesdeLasOpciones() {
        val v = abrir()
        abrirControles(v, "Atajos de teclado")
        capturar("atajos")
        pulsarTexto("Abrir la carpeta aparte")
        SystemClock.sleep(600)
        tecla(KeyEvent.KEYCODE_F7)
        SystemClock.sleep(300)
        capturar("atajo-nuevo")
        pulsarTexto("Guardar")
        esperar("guardado") { enPrincipal { Opciones.atajos.de(AccionTecla.ABRIR_APARTE) } == listOf(Atajo(KeyEvent.KEYCODE_F7)) }
    }

    @Test fun losGestosSeCambianDesdeLasOpciones() {
        val v = abrir()
        for (puntero in Puntero.entries) {
            abrirControles(v, puntero.titulo)
            capturar("controles-${puntero.name.lowercase()}")
            pulsarTexto("Cerrar las opciones")
            SystemClock.sleep(600)
        }
        abrirControles(v, "Ratón")
        // El primer «Abrir» es el del clic.
        pulsarTexto("Abrir")
        esperar("un clic abre") { enPrincipal { Opciones.gestos(Puntero.RATON).toque } == AccionGesto.ABRIR }
        pulsarTexto("Cerrar las opciones")
        SystemClock.sleep(600)
        clic(centro(casilla(v, "carpeta")), MotionEvent.BUTTON_PRIMARY)
        esperar("carpeta abierta con un clic") { enPrincipal { v.title } == "carpeta" }
    }

    @Test fun elBotonCentralAbreLaCarpetaEnOtraPestana() {
        val v = abrir()
        clic(centro(casilla(v, "carpeta")), MotionEvent.BUTTON_TERTIARY)
        esperar("otra pestaña") { enPrincipal { v.title } == "carpeta" && v.window.decorView.let { raiz -> enPrincipal { raiz.buscar { it.contentDescription == "Pestaña ci-origen" } } } != null }
    }

    @Test fun elRecuadroDelRatonSelecciona() {
        val v = abrir()
        val lista = lista(v)
        val (x, y) = enPrincipal { IntArray(2).also(lista::getLocationOnScreen) }.let { it[0].toFloat() to it[1].toFloat() }
        val desde = x + lista.width * 0.5f to y + lista.height * 0.9f
        val hasta = x + 60f to y + 20f
        val inicio = SystemClock.uptimeMillis()
        arrastrar(desde, hasta) { accion, punto -> puntero(accion, punto, inicio, raton = true) }
        capturar("recuadro")
        puntero(MotionEvent.ACTION_UP, hasta, inicio, raton = true)
        esperar("todos elegidos") { marcados(v).size == 3 }
    }

    @Test fun elLapizHaceDeRatonYSuBotonDibujaElRecuadro() {
        val v = abrir()
        val a = centro(casilla(v, "a.txt"))
        val b = centro(casilla(v, "b.txt"))
        toqueDeLapiz(a, 0)
        toqueDeLapiz(b, 0)
        esperar("cada toque elige solo uno") { marcados(v) == setOf("b.txt") }
        SystemClock.sleep(500)
        val inicio = SystemClock.uptimeMillis()
        val boton = MotionEvent.BUTTON_STYLUS_PRIMARY
        arrastrar(a, b) { accion, punto -> puntero(accion, punto, inicio, raton = false, lapiz = true, botones = boton) }
        puntero(MotionEvent.ACTION_UP, b, inicio, raton = false, lapiz = true, botones = 0)
        esperar("el recuadro elige los dos") { marcados(v) == setOf("a.txt", "b.txt") }
        SystemClock.sleep(500)
        toqueDeLapiz(a, boton)
        pulsarTexto("Propiedades")
    }

    @Test fun elTiempoDeMantenerPulsadoSeRespeta() {
        val v = abrir()
        enPrincipal { Opciones.ponerGestos(Puntero.DEDO, Gestos.normal(Puntero.DEDO).copy(mantener = AccionGesto.MENU, tiempoMantener = 1200)) }
        val a = centro(casilla(v, "a.txt"))
        val corto = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, a, corto, raton = false)
        SystemClock.sleep(700)
        puntero(MotionEvent.ACTION_UP, a, corto, raton = false)
        esperar("solo es un toque") { marcados(v) == setOf("a.txt") }
        SystemClock.sleep(600)
        val largo = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, a, largo, raton = false)
        SystemClock.sleep(1700)
        puntero(MotionEvent.ACTION_UP, a, largo, raton = false)
        pulsarTexto("Propiedades")
    }

    @Test fun elDobleToqueFuncionaAunqueUnToqueAbra() {
        val v = abrir()
        enPrincipal {
            for (puntero in Puntero.entries) {
                val nuevos = Gestos.normal(puntero).copy(toque = AccionGesto.ABRIR, doble = AccionGesto.PROPIEDADES, tiempoDoble = 600)
                Opciones.ponerGestos(puntero, nuevos)
            }
        }
        val punto = centro(casilla(v, "carpeta"))
        val toques = listOf<() -> Unit>(
            {
                val inicio = SystemClock.uptimeMillis()
                puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = false)
                SystemClock.sleep(60)
                puntero(MotionEvent.ACTION_UP, punto, inicio, raton = false)
            },
            { clic(punto, MotionEvent.BUTTON_PRIMARY) },
            { toqueDeLapiz(punto, 0) },
        )
        for (tocar in toques) {
            tocar()
            SystemClock.sleep(100)
            tocar()
            esperar("las propiedades") { !v.hasWindowFocus() }
            SystemClock.sleep(900)
            assertEquals("No se ha abierto", "ci-origen", enPrincipal { v.title.toString() })
            tecla(KeyEvent.KEYCODE_ESCAPE)
            esperar("de vuelta") { v.hasWindowFocus() }
            SystemClock.sleep(700)
        }
        // El tiempo cuenta hasta que baja el segundo, aunque se levante después.
        toques.first()()
        SystemClock.sleep(380)
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = false)
        SystemClock.sleep(300)
        puntero(MotionEvent.ACTION_UP, punto, inicio, raton = false)
        esperar("las propiedades con un toque lento") { !v.hasWindowFocus() }
        assertEquals("No se ha abierto", "ci-origen", enPrincipal { v.title.toString() })
        tecla(KeyEvent.KEYCODE_ESCAPE)
        esperar("de vuelta") { v.hasWindowFocus() }
        SystemClock.sleep(700)
        // También puede seleccionar, y los siguientes se suman.
        enPrincipal { Opciones.ponerGestos(Puntero.RATON, Opciones.gestos(Puntero.RATON).copy(doble = AccionGesto.SELECCIONAR)) }
        enPrincipal { (lista(v).adapter as ListaArchivos).run { seleccion.vaciar(); avisarSeleccion() } }
        for (nombre in listOf("a.txt", "b.txt")) {
            val archivo = centro(casilla(v, nombre))
            repeat(2) {
                clic(archivo, MotionEvent.BUTTON_PRIMARY)
                SystemClock.sleep(100)
            }
            SystemClock.sleep(900)
        }
        esperar("los dos elegidos") { marcados(v) == setOf("a.txt", "b.txt") }
        // Uno solo sí abre.
        toques.first()()
        esperar("la carpeta") { enPrincipal { v.title.toString() } == "carpeta" }
    }

    // ---- Ayudas ----

    private fun abrir(): MainActivity {
        File(origen, "b.txt").writeText("hola")
        File(origen, "carpeta").mkdirs()
        abrirEn(origen)
        esperar("ventana con tres elementos") {
            enPrincipal { MainActivity.visibles.singleOrNull()?.takeIf { it.hasWindowFocus() }?.let { lista(it).count } } == 3
        }
        SystemClock.sleep(2000)
        return enPrincipal { MainActivity.visibles.single() }
    }

    private fun abrirControles(v: MainActivity, apartado: String) {
        clic(centro(enPrincipal { boton(v, "Opciones") }), MotionEvent.BUTTON_PRIMARY)
        pulsarTexto("Controles")
        SystemClock.sleep(600)
        pulsarTexto(apartado)
        SystemClock.sleep(800)
    }

    private fun lista(v: MainActivity) = v.window.decorView.buscar { it.contentDescription == "Lista de archivos" } as GridView

    private fun casilla(v: MainActivity, nombre: String): View = enPrincipal {
        lista(v).buscar { it.contentDescription == nombre && it.width > 0 }.also { assertTrue("No está $nombre", it != null) }!!
    }

    private fun marcados(v: MainActivity) = enPrincipal { (lista(v).adapter as ListaArchivos).seleccion.elementos.map { it.nombre }.toSet() }

    private fun clic(punto: Pair<Float, Float>, boton: Int) {
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = true, botones = boton)
        SystemClock.sleep(60)
        puntero(MotionEvent.ACTION_UP, punto, inicio, raton = true, botones = 0)
    }

    private fun toqueDeLapiz(punto: Pair<Float, Float>, boton: Int) {
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = false, lapiz = true, botones = boton)
        SystemClock.sleep(60)
        puntero(MotionEvent.ACTION_UP, punto, inicio, raton = false, lapiz = true, botones = 0)
    }

    /** Sin soltar. */
    private fun arrastrar(desde: Pair<Float, Float>, hasta: Pair<Float, Float>, evento: (Int, Pair<Float, Float>) -> Unit) {
        evento(MotionEvent.ACTION_DOWN, desde)
        for (i in 1..20) {
            SystemClock.sleep(30)
            val t = i / 20f
            evento(MotionEvent.ACTION_MOVE, desde.first + (hasta.first - desde.first) * t to desde.second + (hasta.second - desde.second) * t)
        }
        SystemClock.sleep(200)
    }

    private fun tecla(codigo: Int, meta: Int = 0) {
        for (accion in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val ahora = SystemClock.uptimeMillis()
            automatizacion.injectInputEvent(KeyEvent(ahora, ahora, accion, codigo, 0, meta, -1, 0, 0, InputDevice.SOURCE_KEYBOARD), true)
        }
    }
}
