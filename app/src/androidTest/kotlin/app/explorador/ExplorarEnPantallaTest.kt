package app.explorador

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.GridView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** La fase 1 en pantalla: vistas, gestos con los dedos, direcciones, temas y tamaño de móvil. */
@RunWith(AndroidJUnit4::class)
class ExplorarEnPantallaTest : PruebaConVentanas() {
    @After fun restaurar() {
        orden("wm size reset")
        orden("wm density reset")
        enPrincipal { if (Opciones.tema != Tema.Modo.SISTEMA) Tema.elegir(contexto, Tema.Modo.SISTEMA) }
        SystemClock.sleep(1000)
    }

    @Test fun losDedosSeleccionanYAbrenElMenu() {
        listOf("b.txt", "c.txt", "d.txt", "e.txt").forEach { File(origen, it).writeText(it) }
        val v = unaVentana(5)
        tocar(casilla(v, "a.txt"))
        SystemClock.sleep(500)
        tocar(casilla(v, "b.txt"))
        assertEquals(setOf("a.txt", "b.txt"), marcados(v))
        SystemClock.sleep(500)
        tocar(casilla(v, "e.txt"), duracion = 1000)
        SystemClock.sleep(300)
        assertEquals("La pulsación larga marca el intervalo", setOf("a.txt", "b.txt", "c.txt", "d.txt", "e.txt"), marcados(v))
        tocarConDosDedos(casilla(v, "c.txt"))
        SystemClock.sleep(800)
        capturar("menu-dos-dedos")
        assertEquals("El menú no cambia la selección", 5, marcados(v).size)
        pulsarTexto("Copiar")
        esperar("lo copiado") { enPrincipal { Portapapeles.archivos.size } == 5 }
    }

    @Test fun dobleToqueAbreUnaCarpetaYAtrasVuelve() {
        File(origen, "dentro").mkdirs()
        val v = unaVentana(2)
        val punto = casilla(v, "dentro")
        dobleToque(punto)
        esperar("carpeta abierta en la ventana ${System.identityHashCode(v)}; marcados: ${marcados(v)}") { enPrincipal { rutaDe(v) } == "dentro" }
        enPrincipal { descrito(v, "Atrás").performClick() }
        esperar("volver") { enPrincipal { rutaDe(v) } == "ci-origen" }
        enPrincipal { descrito(v, "Adelante").performClick() }
        esperar("adelante") { enPrincipal { rutaDe(v) } == "dentro" }
    }

    @Test fun elAtrasDeAndroidSubeDeNivelYAlFinalSale() {
        val dentro = File(origen, "uno/dos").apply { mkdirs() }
        abrirEn(dentro)
        ventanaEstable()
        // La ventana es nueva: no hay historial, así que solo puede estar subiendo.
        for (esperada in listOf("dos", "uno", "ci-origen", "Download", "Interno", "Inicio")) {
            esperar("estar en $esperada") { enPrincipal { MainActivity.visibles.singleOrNull()?.let(::rutaDe) } == esperada }
            SystemClock.sleep(500)
            teclaDe(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)
            teclaDe(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)
        }
        esperar("salir de la ventana") { enPrincipal { MainActivity.visibles.isEmpty() } }
        assertEquals("Salir no cierra la ventana", 1, enPrincipal { MainActivity.abiertas.size })
    }

    @Test fun lasTresVistasMuestranLosArchivos() {
        listOf("foto.png", "informe.pdf", "datos.xlsx").forEach { File(origen, it).writeText("no es de verdad") }
        val v = unaVentana(4)
        for (vista in Vista.entries) {
            enPrincipal {
                MainActivity::class.java.getDeclaredMethod("ponerVista", Vista::class.java).apply { isAccessible = true }.invoke(v, vista)
            }
            SystemClock.sleep(800)
            enPrincipal {
                val columnas = (descrito(v, "Lista de archivos") as GridView).numColumns
                assertTrue("$vista: $columnas columnas", if (vista == Vista.DETALLES) columnas == 1 else columnas > 1)
                assertTrue(descrito(v, "informe.pdf").height > 0)
            }
            capturar("vista-${vista.name.lowercase()}")
        }
    }

    @Test fun seEscribeUnaDireccion() {
        val v = unaVentana(1)
        enPrincipal { (descrito(v, "Barra de direcciones") as BarraDirecciones).editar() }
        SystemClock.sleep(800)
        enPrincipal { (descrito(v, "Escribir la dirección") as EditText).setText("Interno/Download/ci-destino") }
        enPrincipal {
            val campo = descrito(v, "Escribir la dirección")
            assertTrue(
                "visible: ${campo.isShown}, con foco: ${campo.isFocused}, ventana con foco: ${v.hasWindowFocus()}",
                campo.isShown && campo.isFocused && v.hasWindowFocus(),
            )
        }
        capturar("direccion")
        teclaDe(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)
        teclaDe(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)
        esperar("la dirección escrita en la ventana ${System.identityHashCode(v)}") { enPrincipal { rutaDe(v) } == "ci-destino" }
    }

    @Test fun unArchivoSePrestaASuAplicacion() {
        val v = unaVentana(1)
        val filtro = IntentFilter(Intent.ACTION_VIEW).apply {
            addDataScheme("content")
            addDataType("text/plain")
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        val monitor = instrumentacion.addMonitor(filtro, Instrumentation.ActivityResult(Activity.RESULT_OK, null), true)
        val punto = casilla(v, "a.txt")
        dobleToque(punto)
        SystemClock.sleep(1500)
        assertEquals("Intentos de abrir; marcados: ${marcados(v)}; ruta: ${enPrincipal { rutaDe(v) }}", 1, monitor.hits)
        instrumentacion.removeMonitor(monitor)
        val uri: Uri = ProveedorArchivos.uri(contexto, File(origen, "a.txt"))
        assertEquals("text/plain", contexto.contentResolver.getType(uri))
        assertEquals("hola", contexto.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
    }

    @Test fun unApkLlegaAlInstalador() {
        File(contexto.packageCodePath).copyTo(File(origen, "app.apk"))
        val v = unaVentana(2)
        enPrincipal { v.abrir(Elemento.de(File(origen, "app.apk"))) }
        esperar("el instalador de Android") { automatizacion.windows.any { it.root?.packageName?.contains("packageinstaller") == true } }
        capturar("instalador")
        teclaDe(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)
        teclaDe(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)
        esperar("volver") { enPrincipal { v.hasWindowFocus() } }
    }

    @Test fun losAvisosSeCierranAlTocarlos() {
        val v = unaVentana(1)
        fun aviso() = enPrincipal { v.window.decorView.buscar { it is TextView && it.text == "Hola, aviso" && it.width > 0 } }
        enPrincipal { v.avisar("Hola, aviso") }
        esperar("el aviso") { aviso() != null }
        capturar("aviso")
        tocar(centro(aviso()!!))
        // Solo tarda más de esto en irse si el toque no hace nada.
        SystemClock.sleep(600)
        assertTrue("Se ha cerrado", aviso() == null)
        assertEquals("El toque no llega a la lista", emptySet<String>(), marcados(v))
    }

    @Test fun loQueNadieAbreSeExplica() {
        File(origen, "raro.zzz").writeBytes(byteArrayOf(1, 0, 2, 0))
        File(origen, "partes.xapk").writeBytes(byteArrayOf(1, 0, 2, 0))
        val v = unaVentana(3)
        for (nombre in listOf("raro.zzz", "partes.xapk")) {
            enPrincipal { v.abrir(Elemento.de(File(origen, nombre))) }
            pulsarTexto(Apertura.ABRIR_COMO)
            esperar("los tipos") { automatizacion.windows.any { it.root?.findAccessibilityNodeInfosByText("Comprimido")?.isNotEmpty() == true } }
            capturar("abrir-como")
            pulsarTexto("Cancelar")
            esperar("volver") { enPrincipal { v.hasWindowFocus() } }
        }
        assertEquals("No se ha abierto", 0, enPrincipal { Recientes.lista.size })
    }

    @Test fun cambiaATemaOscuroSinPerderLaCarpeta() {
        unaVentana(1)
        enPrincipal { Tema.elegir(contexto, Tema.Modo.OSCURO) }
        esperar("tema oscuro") {
            enPrincipal {
                MainActivity.visibles.singleOrNull()?.let {
                    it.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES &&
                        rutaDe(it) == "ci-origen"
                } == true
            }
        }
        SystemClock.sleep(1000)
        capturar("oscuro")
        enPrincipal { comprobarBotones(MainActivity.visibles.single()) }
    }

    @Test fun enUnMovilCabeTodoYElPanelSirveParaSoltar() {
        orden("wm size 1080x2400")
        orden("wm density 440")
        SystemClock.sleep(3000)
        val v = unaVentana(1)
        SystemClock.sleep(1500)
        capturar("movil")
        enPrincipal {
            comprobarBotones(v)
            assertEquals("El panel empieza oculto", View.GONE, descrito(v, "Panel de navegación", PanelNavegacion::class.java).visibility)
        }
        // Se lleva el archivo al botón del panel, que se abre, y se suelta en una carpeta.
        val fila = casilla(v, "a.txt")
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, fila, inicio, raton = false)
        SystemClock.sleep(1200)
        val menu = centro(enPrincipal { descrito(v, "Panel de navegación", android.widget.ImageButton::class.java) })
        deslizar(fila, menu, inicio)
        esperar("panel abierto al arrastrar") {
            enPrincipal { descrito(v, "Panel de navegación", PanelNavegacion::class.java).let { it.visibility == View.VISIBLE && it.width > 0 } }
        }
        SystemClock.sleep(500)
        capturar("movil-panel")
        val documentos = centro(enPrincipal { descrito(v, "Documentos") })
        deslizar(menu, documentos, inicio)
        puntero(MotionEvent.ACTION_UP, documentos, inicio, raton = false)
        SystemClock.sleep(1000)
        pulsarTexto("Copiar aquí")
        val copia = File(android.os.Environment.getExternalStorageDirectory(), "Documents/a.txt")
        esperar("copia en Documentos") { copia.exists() }
        copia.delete()
    }

    // ---- Ayudas ----

    private fun unaVentana(archivos: Int): MainActivity {
        abrirEn(origen)
        esperar("ventana con $archivos elementos") {
            enPrincipal { MainActivity.visibles.singleOrNull()?.let { (descrito(it, "Lista de archivos") as GridView).count } } == archivos
        }
        return ventanaEstable()
    }

    /**
     * La ventana, cuando lleva dos segundos siendo la misma y con el foco. Al restaurar el tamaño o el tema de
     * la prueba anterior, Android puede volver a crearla, y las teclas enviadas mientras tanto se pierden.
     */
    private fun ventanaEstable(): MainActivity {
        var ultima: MainActivity? = null
        var desde = SystemClock.uptimeMillis()
        esperar("ventana estable y con el foco") {
            val actual = enPrincipal { MainActivity.visibles.singleOrNull()?.takeIf { it.hasWindowFocus() } }
            if (actual == null || actual !== ultima) {
                ultima = actual
                desde = SystemClock.uptimeMillis()
            }
            actual != null && SystemClock.uptimeMillis() - desde > 2000
        }
        return ultima!!
    }

    private fun descrito(v: MainActivity, nombre: String, clase: Class<out View> = View::class.java): View {
        val vista = v.window.decorView.buscar { it.contentDescription == nombre && clase.isInstance(it) }
        assertNotNull("No está «$nombre»", vista)
        return vista!!
    }

    private fun casilla(v: MainActivity, nombre: String) = centro(enPrincipal { descrito(v, nombre) })

    private fun rutaDe(v: MainActivity) = v.title.toString()

    private fun marcados(v: MainActivity) = enPrincipal {
        val lista = (descrito(v, "Lista de archivos") as GridView).adapter as ListaArchivos
        lista.seleccion.elementos.map { it.nombre }.toSet()
    }

    /** Ningún botón debe salirse de la ventana, ser demasiado pequeño para el dedo ni cortar su texto. */
    private fun comprobarBotones(v: MainActivity) {
        val raiz = v.window.decorView
        val minimo = 39 * v.resources.displayMetrics.density
        fun revisar(vista: View, desplazable: Boolean) {
            if (!vista.isShown) return
            if (vista.hasOnClickListeners() && vista is TextView || vista is android.widget.ImageButton) {
                val nombre = vista.contentDescription ?: (vista as? TextView)?.text
                val sitio = IntArray(2).also(vista::getLocationInWindow)
                assertTrue("«$nombre» es bajo: ${vista.height}", vista.height >= minimo * 0.9)
                if (!desplazable) {
                    assertTrue("«$nombre» se sale: ${sitio[0]} + ${vista.width} de ${raiz.width}", sitio[0] >= 0 && sitio[0] + vista.width <= raiz.width)
                }
                val linea = (vista as? TextView)?.layout
                assertTrue("«$nombre» sale cortado", linea == null || (0 until linea.lineCount).all { linea.getEllipsisCount(it) == 0 })
            }
            if (vista is android.view.ViewGroup && vista !is GridView) {
                val dentro = desplazable || vista is android.widget.HorizontalScrollView
                for (i in 0 until vista.childCount) revisar(vista.getChildAt(i), dentro)
            }
        }
        revisar(raiz, false)
    }

    private fun tocar(punto: Pair<Float, Float>, duracion: Long = 50) {
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = false)
        SystemClock.sleep(duracion)
        puntero(MotionEvent.ACTION_UP, punto, inicio, raton = false)
        instrumentacion.waitForIdleSync()
        SystemClock.sleep(60)
    }

    /** Las horas de los toques son fijas: aunque el emulador vaya lento, siguen siendo un doble toque. */
    private fun dobleToque(punto: Pair<Float, Float>) {
        val primero = SystemClock.uptimeMillis()
        for (inicio in listOf(primero, primero + 120)) {
            SystemClock.sleep(maxOf(0L, inicio - SystemClock.uptimeMillis()))
            puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = false, hora = inicio)
            SystemClock.sleep(40)
            puntero(MotionEvent.ACTION_UP, punto, inicio, raton = false, hora = inicio + 40)
        }
    }

    private fun deslizar(desde: Pair<Float, Float>, hasta: Pair<Float, Float>, inicio: Long) {
        for (i in 1..20) {
            val t = i / 20f
            val punto = desde.first + (hasta.first - desde.first) * t to desde.second + (hasta.second - desde.second) * t
            puntero(MotionEvent.ACTION_MOVE, punto, inicio, raton = false)
            SystemClock.sleep(40)
        }
    }

    private fun tocarConDosDedos(punto: Pair<Float, Float>) {
        val inicio = SystemClock.uptimeMillis()
        val segundo = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val levantar = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        for ((accion, dedos) in listOf(MotionEvent.ACTION_DOWN to 1, segundo to 2, levantar to 2, MotionEvent.ACTION_UP to 1)) {
            val propiedades = Array(dedos) { i ->
                MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER }
            }
            val coordenadas = Array(dedos) { i ->
                MotionEvent.PointerCoords().apply { x = punto.first + i * 120; y = punto.second; pressure = 1f; size = 1f }
            }
            val evento = MotionEvent.obtain(
                inicio, SystemClock.uptimeMillis(), accion, dedos, propiedades, coordenadas, 0, 0, 1f, 1f, 0, 0,
                android.view.InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
            automatizacion.injectInputEvent(evento, true)
            evento.recycle()
            SystemClock.sleep(40)
        }
    }
}
