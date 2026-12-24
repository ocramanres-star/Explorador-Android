package app.explorador

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Reproduce en un emulador de tablet lo que Ocram probará a mano: dos ventanas y arrastre real. */
@RunWith(AndroidJUnit4::class)
class VentanasYArrastreTest {
    private val instrumentacion = InstrumentationRegistry.getInstrumentation()
    private val automatizacion = instrumentacion.uiAutomation
    private val contexto: Context = instrumentacion.targetContext
    private val descargas = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    private val origen = File(descargas, "ci-origen")
    private val destino = File(descargas, "ci-destino")

    @Before fun preparar() {
        // Sin esto, la automatización no ve las ventanas emergentes, como el menú al soltar.
        automatizacion.serviceInfo = automatizacion.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        orden("appops set ${contexto.packageName} MANAGE_EXTERNAL_STORAGE allow")
        esperar("permiso de archivos") { Environment.isExternalStorageManager() }
        listOf(origen, destino).forEach { it.deleteRecursively(); it.mkdirs() }
        File(origen, "a.txt").writeText("hola")
        enPrincipal { Pruebas.reiniciar(contexto) }
    }

    @After fun cerrar() {
        enPrincipal { MainActivity.abiertas.toList().forEach { it.finishAndRemoveTask() } }
        esperar("cierre de ventanas") { enPrincipal { MainActivity.abiertas.isEmpty() } }
    }

    @Test fun elIconoAbreSiempreOtraVentana() {
        repeat(3) { n ->
            abrirDesdeIcono()
            esperar("ventana ${n + 1}") { enPrincipal { MainActivity.abiertas.size } == n + 1 }
            SystemClock.sleep(1500)
        }
        assertEquals(3, enPrincipal { MainActivity.abiertas.map { it.taskId }.toSet().size })
        capturar("icono")
    }

    @Test fun ratonConCtrlCopiaEntreVentanas() {
        val (a, b) = dosVentanas()
        arrastrar(a, b, raton = true, tecla = KeyEvent.KEYCODE_CTRL_LEFT)
        esperarArchivo()
        assertTrue("Ctrl debe conservar el original", File(origen, "a.txt").exists())
        assertSuperada(Pruebas.Prueba.RATON, Pruebas.Prueba.CTRL)
    }

    @Test fun ratonConMayusMueveEntreVentanas() {
        val (a, b) = dosVentanas()
        arrastrar(a, b, raton = true, tecla = KeyEvent.KEYCODE_SHIFT_LEFT)
        esperarArchivo()
        assertFalse("Mayús debe mover", File(origen, "a.txt").exists())
        assertSuperada(Pruebas.Prueba.RATON, Pruebas.Prueba.MAYUS)
    }

    @Test fun ratonSinTeclasMueveEnLaMismaUnidad() {
        val (a, b) = dosVentanas()
        arrastrar(a, b, raton = true, tecla = null)
        esperarArchivo()
        assertFalse(File(origen, "a.txt").exists())
    }

    @Test fun conElDedoPreguntaAlSoltar() {
        val (a, b) = dosVentanas()
        arrastrar(a, b, raton = false, tecla = null)
        SystemClock.sleep(1500)
        capturar("menu-dedo")
        assertTrue("No debe hacer nada sin preguntar", File(origen, "a.txt").exists())
        assertFalse(File(destino, "a.txt").exists())
        assertSuperada(Pruebas.Prueba.DEDO)
        pulsarTexto("Copiar aquí")
        esperarArchivo()
        assertTrue(File(origen, "a.txt").exists())
    }

    // ---- Ayudas ----

    private fun abrirDesdeIcono() = orden(
        "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER " +
            "-n ${contexto.packageName}/app.explorador.MainActivity",
    )

    private fun abrirEn(carpeta: File, extra: String = "") = orden(
        "am start $extra -n ${contexto.packageName}/app.explorador.MainActivity --es carpeta ${carpeta.path}",
    )

    private fun dosVentanas(): Pair<MainActivity, MainActivity> {
        abrirEn(origen)
        esperar("primera ventana con a.txt") { ventana(origen)?.let { fila(it) } != null }
        val a = ventana(origen)!!
        SystemClock.sleep(1500)
        enPrincipal { boton(a, "Ventana al lado").performClick() }
        esperar("dos ventanas visibles") { enPrincipal { MainActivity.visibles.size } == 2 }
        val b = enPrincipal { MainActivity.visibles.first { it !== a } }
        enPrincipal {
            MainActivity::class.java.getDeclaredMethod("ir", Elemento::class.java).apply { isAccessible = true }.invoke(b, Elemento.de(destino))
        }
        SystemClock.sleep(2500)
        capturar("dos-ventanas")
        return a to b
    }

    private fun arrastrar(a: MainActivity, b: MainActivity, raton: Boolean, tecla: Int?) {
        val desde = centro(enPrincipal { fila(a)!! })
        val hasta = centro(enPrincipal { b.window.decorView.buscar { it.contentDescription == "Lista de archivos" }!! })
        val inicio = SystemClock.uptimeMillis()
        // Un clic previo da el foco a la ventana de origen, como al usar el ratón de verdad.
        puntero(MotionEvent.ACTION_DOWN, desde, inicio, raton)
        if (raton) SystemClock.sleep(80) else SystemClock.sleep(1200)
        for (i in 1..30) {
            val t = i / 30f
            val punto = desde.first + (hasta.first - desde.first) * t to desde.second + (hasta.second - desde.second) * t
            puntero(MotionEvent.ACTION_MOVE, punto, inicio, raton)
            SystemClock.sleep(40)
            // Como en Windows, la tecla puede pulsarse con el arrastre ya empezado.
            if (i == 15 && tecla != null) teclaDe(KeyEvent.ACTION_DOWN, tecla)
        }
        SystemClock.sleep(500)
        capturar("arrastre-${if (raton) "raton" else "dedo"}-${tecla ?: 0}")
        puntero(MotionEvent.ACTION_UP, hasta, inicio, raton)
        SystemClock.sleep(400)
        if (tecla != null) teclaDe(KeyEvent.ACTION_UP, tecla)
    }

    private fun puntero(accion: Int, punto: Pair<Float, Float>, inicio: Long, raton: Boolean) {
        val propiedades = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = if (raton) MotionEvent.TOOL_TYPE_MOUSE else MotionEvent.TOOL_TYPE_FINGER
        }
        val coordenadas = MotionEvent.PointerCoords().apply {
            x = punto.first
            y = punto.second
            pressure = 1f
            size = 1f
        }
        val botones = if (raton && accion != MotionEvent.ACTION_UP) MotionEvent.BUTTON_PRIMARY else 0
        val evento = MotionEvent.obtain(
            inicio, SystemClock.uptimeMillis(), accion, 1, arrayOf(propiedades), arrayOf(coordenadas), 0, botones,
            1f, 1f, 0, 0, if (raton) InputDevice.SOURCE_MOUSE else InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        automatizacion.injectInputEvent(evento, false)
        evento.recycle()
    }

    private fun teclaDe(accion: Int, codigo: Int) {
        val pulsada = if (codigo == KeyEvent.KEYCODE_CTRL_LEFT) {
            KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        } else {
            KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        }
        val ahora = SystemClock.uptimeMillis()
        val meta = if (accion == KeyEvent.ACTION_DOWN) pulsada else 0
        automatizacion.injectInputEvent(
            KeyEvent(ahora, ahora, accion, codigo, 0, meta, -1, 0, 0, InputDevice.SOURCE_KEYBOARD), false,
        )
    }

    private fun pulsarTexto(texto: String) {
        // El menú se abre en su propia ventana: se busca por accesibilidad en todas.
        var pulsado = false
        esperar("opción «$texto»") {
            pulsado = automatizacion.windows.any { ventana ->
                val nodo = ventana.root?.findAccessibilityNodeInfosByText(texto)?.firstOrNull()
                val zona = android.graphics.Rect().also { nodo?.getBoundsInScreen(it) }
                if (nodo != null) {
                    val punto = zona.exactCenterX() to zona.exactCenterY()
                    val inicio = SystemClock.uptimeMillis()
                    puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = false)
                    SystemClock.sleep(60)
                    puntero(MotionEvent.ACTION_UP, punto, inicio, raton = false)
                }
                nodo != null
            }
            pulsado
        }
    }

    private fun ventana(carpeta: File) = enPrincipal {
        MainActivity.abiertas.firstOrNull { it.intent.getStringExtra("carpeta") == carpeta.path }
    }

    private fun fila(ventana: MainActivity) = ventana.window.decorView.buscar { it.contentDescription == "a.txt" && it.width > 0 }

    private fun boton(ventana: MainActivity, titulo: String) =
        ventana.window.decorView.buscar { it is android.widget.Button && it.text == titulo }!!

    private fun View.buscar(condicion: (View) -> Boolean): View? {
        if (condicion(this)) return this
        if (this is android.view.ViewGroup) {
            for (i in 0 until childCount) getChildAt(i).buscar(condicion)?.let { return it }
        }
        return null
    }

    private fun centro(vista: View): Pair<Float, Float> = enPrincipal {
        val posicion = IntArray(2).also(vista::getLocationOnScreen)
        posicion[0] + vista.width / 2f to posicion[1] + vista.height / 2f
    }

    private fun esperarArchivo() = esperar("a.txt en el destino\n${Pruebas.informe(contexto)}") { File(destino, "a.txt").exists() }

    private fun assertSuperada(vararg pruebas: Pruebas.Prueba) {
        val guardadas = contexto.getSharedPreferences("pruebas", Context.MODE_PRIVATE)
        pruebas.forEach { assertTrue("$it\n${Pruebas.informe(contexto)}", guardadas.contains(it.name)) }
    }

    private fun esperar(que: String, condicion: () -> Boolean) {
        val limite = SystemClock.uptimeMillis() + 15_000
        while (!condicion()) {
            if (SystemClock.uptimeMillis() > limite) {
                capturar("fallo-${System.currentTimeMillis()}")
                throw AssertionError("No llegó: $que")
            }
            SystemClock.sleep(200)
        }
    }

    private fun <T> enPrincipal(bloque: () -> T): T {
        var resultado: Result<T>? = null
        instrumentacion.runOnMainSync { resultado = runCatching(bloque) }
        return resultado!!.getOrThrow()
    }

    private fun orden(texto: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(automatizacion.executeShellCommand(texto)).bufferedReader().use { it.readText() }

    private fun capturar(nombre: String) {
        val carpeta = File(descargas, "capturas").apply { mkdirs() }
        val imagen = automatizacion.takeScreenshot() ?: return
        File(carpeta, "$nombre.png").outputStream().use { imagen.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
