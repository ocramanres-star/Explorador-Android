package app.explorador

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import java.io.File

/** Abre ventanas de verdad y simula ratón, dedos y teclado. */
abstract class PruebaConVentanas {
    protected val instrumentacion = InstrumentationRegistry.getInstrumentation()
    protected val automatizacion = instrumentacion.uiAutomation
    protected val contexto: Context = instrumentacion.targetContext
    protected val descargas = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    protected val origen = File(descargas, "ci-origen")
    protected val destino = File(descargas, "ci-destino")

    @Before fun preparar() {
        // Sin esto, la automatización no ve las ventanas emergentes, como el menú al soltar.
        automatizacion.serviceInfo = automatizacion.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        orden("appops set ${contexto.packageName} MANAGE_EXTERNAL_STORAGE allow")
        // La primera vez que algo ocupa toda la pantalla, Android lo explica con un aviso que se queda con el foco.
        orden("settings put secure immersive_mode_confirmations confirmed")
        esperar("permiso de archivos") { Environment.isExternalStorageManager() }
        listOf(origen, destino).forEach { it.deleteRecursively(); it.mkdirs() }
        File(origen, "a.txt").writeText("hola")
        enPrincipal {
            Pruebas.reiniciar(contexto)
            Opciones.iniciar(contexto)
            Opciones.vista = Vista.DETALLES
            Opciones.orden = Orden()
            Opciones.formaPorCarpeta = true
            Opciones.formas = emptyMap()
            Opciones.ocultos = false
            Opciones.sesion = null
            Opciones.arranque = Arranque.RECUPERAR
            Opciones.todasLasPestanas = true
            Opciones.almacen = null
            Opciones.favoritos = Favoritos.normales
            Opciones.maximoRecientes = Recientes.MAXIMO
            Opciones.recientesEnInicio = 6
            Opciones.recientesOcultos = false
            Opciones.busquedas = emptyList()
            Opciones.guardarBusquedas = true
            Opciones.unidadesInicio = listOf(Favorito(MainActivity.interna.id, "Interno"))
            Opciones.altoUnidades = 420
            Recientes.iniciar(contexto)
            Recientes.poner(emptyList())
            TipoMenu.entries.forEach { Opciones.ponerMenu(it, it.normales) }
            Barra.entries.forEach { Opciones.ajustar(Ajuste(it)) }
            Opciones.ponerEnPila(estrecha = false, valor = false)
            Opciones.ponerEnPila(estrecha = true, valor = true)
            Opciones.aparte = Aparte.PESTANA
            Opciones.alPulsarIcono = AlPulsarIcono.VENTANA
            Opciones.pestanaNueva = AlAbrirNueva.ARRANQUE
            Opciones.ventanaNueva = AlAbrirNueva.MISMA
            Opciones.olvidarPanel()
            Puntero.entries.forEach { Opciones.ponerGestos(it, Gestos.normal(it)) }
            Opciones.atajos = Atajos()
            Opciones.atajosVisor = AtajosVisor()
            Opciones.preguntar = Preguntar.DEDO
            Opciones.visorEnRecientes = true
            Opciones.abreImagenes = AbreCon.VISOR
            Opciones.abreVideos = AbreCon.VISOR
            Opciones.visorAparte = false
            Opciones.abreAudio = AbreCon.VISOR
            Opciones.audioCarpeta = true
            Opciones.audioSigue = true
            Opciones.audioAleatorio = false
            Opciones.audioRepetir = Repetir.NO
            Opciones.ecualizador = false
            Opciones.ecualizacion = Ecualizacion.PLANA
            Opciones.curvaPropia = Curva(emptyMap())
            Opciones.refuerzoGraves = 0
            Opciones.saltoVideo = Opciones.SALTO_VIDEO
            Opciones.videoSiguiente = false
            Opciones.botonesVisor = BotonVisor.normales
            Opciones.iconosVisor = Opciones.ICONOS_VISOR
            Opciones.barraVisor = Opciones.BARRA_VISOR
            Opciones.dobleVideo = DobleVisor.SALTAR
            Opciones.dobleFoto = DobleVisor.AMPLIAR
            Opciones.mantenerVisor = MantenerVisor.AMPLIAR
            Opciones.deslizarAvanza = true
            Opciones.bordesPasan = true
            Opciones.encerrar = false
            Opciones.temasPropios = emptyList()
            listOf(true, false).forEach { Opciones.elegirTema(it, null) }
            Opciones.aspectos = emptyMap()
            Opciones.abreZip = AbreZip.CARPETA
            Opciones.opcionesFijas = false
            Opciones.sitioOpciones = null
        }
    }

    @After fun cerrar() {
        enPrincipal { MainActivity.abiertas.toList().forEach { it.finishAndRemoveTask() } }
        esperar("cierre de ventanas") { enPrincipal { MainActivity.abiertas.isEmpty() } }
    }

    // ---- Ayudas ----

    protected fun abrirDesdeIcono() = orden(
        "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER " +
            "-n ${contexto.packageName}/app.explorador.MainActivity",
    )

    protected fun abrirEn(carpeta: File, extra: String = "") = orden(
        "am start $extra -n ${contexto.packageName}/app.explorador.MainActivity --es carpeta ${carpeta.path}",
    )

    protected fun dosVentanas(): Pair<MainActivity, MainActivity> {
        abrirEn(origen)
        esperar("primera ventana con a.txt") { ventana(origen)?.let { fila(it) } != null }
        val a = ventana(origen)!!
        SystemClock.sleep(1500)
        val b = ventanaAlLado(a)
        enPrincipal {
            MainActivity::class.java.getDeclaredMethod("ir", Elemento::class.java).apply { isAccessible = true }.invoke(b, Elemento.de(destino))
        }
        SystemClock.sleep(2500)
        capturar("dos-ventanas")
        return a to b
    }

    /**
     * Si el escritorio de Android aún está terminando otra animación, a veces no divide la pantalla y deja la
     * ventana nueva fuera de ella (x = 2560 de 2560). No hay nada que probar así: se cierra y se vuelve a pedir.
     */
    private fun ventanaAlLado(a: MainActivity): MainActivity {
        repeat(3) {
            enPrincipal {
                a.startActivity(
                    Intent(a, MainActivity::class.java).putExtra(MainActivity.CARPETA, origen.path).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT,
                    ),
                )
            }
            esperar("segunda ventana") { enPrincipal { MainActivity.abiertas.size } == 2 }
            val b = enPrincipal { MainActivity.abiertas.first { it !== a } }
            val limite = SystemClock.uptimeMillis() + 5_000
            while (SystemClock.uptimeMillis() < limite) {
                if (enPrincipal { enPantalla(a) && enPantalla(b) }) return b
                SystemClock.sleep(200)
            }
            enPrincipal { b.finishAndRemoveTask() }
            esperar("cierre de la ventana fuera de la pantalla") { enPrincipal { MainActivity.abiertas.size } == 1 }
            SystemClock.sleep(1500)
        }
        throw AssertionError("Android no divide la pantalla\n${situacion()}")
    }

    /** Visible y ocupando solo su parte de la pantalla. */
    private fun enPantalla(v: MainActivity): Boolean {
        val zona = v.windowManager.currentWindowMetrics.bounds
        val total = v.windowManager.maximumWindowMetrics.bounds
        return v in MainActivity.visibles && total.contains(zona) && zona.width() < total.width()
    }

    protected fun arrastrar(a: MainActivity, b: MainActivity, raton: Boolean, tecla: Int?) {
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

    protected fun puntero(accion: Int, punto: Pair<Float, Float>, inicio: Long, raton: Boolean, hora: Long = SystemClock.uptimeMillis(), botonPulsado: Boolean = raton, lapiz: Boolean = false, botones: Int? = null) {
        val propiedades = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = if (lapiz) MotionEvent.TOOL_TYPE_STYLUS else if (raton) MotionEvent.TOOL_TYPE_MOUSE else MotionEvent.TOOL_TYPE_FINGER
        }
        val coordenadas = MotionEvent.PointerCoords().apply {
            x = punto.first
            y = punto.second
            pressure = 1f
            size = 1f
        }
        val pulsados = botones ?: if (botonPulsado && accion != MotionEvent.ACTION_UP) MotionEvent.BUTTON_PRIMARY else 0
        val evento = MotionEvent.obtain(
            inicio, hora, accion, 1, arrayOf(propiedades), arrayOf(coordenadas), 0, pulsados,
            1f, 1f, 0, 0, if (lapiz) InputDevice.SOURCE_STYLUS else if (raton) InputDevice.SOURCE_MOUSE else InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        automatizacion.injectInputEvent(evento, false)
        evento.recycle()
    }

    protected fun arrastrarConRaton(desde: Pair<Float, Float>, hasta: Pair<Float, Float>) {
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, desde, inicio, raton = true)
        SystemClock.sleep(80)
        for (i in 1..25) {
            val t = i / 25f
            val punto = desde.first + (hasta.first - desde.first) * t to desde.second + (hasta.second - desde.second) * t
            puntero(MotionEvent.ACTION_MOVE, punto, inicio, raton = true)
            SystemClock.sleep(40)
        }
        SystemClock.sleep(400)
        puntero(MotionEvent.ACTION_UP, hasta, inicio, raton = true)
        SystemClock.sleep(600)
    }

    protected fun opciones(v: MainActivity) =
        MainActivity::class.java.getDeclaredField("opciones").apply { isAccessible = true }.get(v) as PanelOpciones?

    /** Los apartados abiertos de las opciones, o null si están cerradas. */
    protected fun rutaOpciones(v: MainActivity) = opciones(v)?.ruta

    protected fun teclaDe(accion: Int, codigo: Int) {
        val pulsada = when (codigo) {
            KeyEvent.KEYCODE_CTRL_LEFT -> KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
            KeyEvent.KEYCODE_SHIFT_LEFT -> KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
            else -> 0
        }
        val ahora = SystemClock.uptimeMillis()
        val meta = if (accion == KeyEvent.ACTION_DOWN) pulsada else 0
        automatizacion.injectInputEvent(
            KeyEvent(ahora, ahora, accion, codigo, 0, meta, -1, 0, 0, InputDevice.SOURCE_KEYBOARD), false,
        )
    }

    protected fun pulsarTexto(texto: String) {
        // El menú se abre en su propia ventana: se busca por accesibilidad en todas.
        var pulsado = false
        var antes: android.graphics.Rect? = null
        var desdeCuando = 0L
        esperar("opción «$texto»") {
            automatizacion.windows.any { ventana ->
                // Un diálogo puede llevar en el título las mismas palabras que en el botón.
                val nodos = ventana.root?.findAccessibilityNodeInfosByText(texto).orEmpty()
                val iguales = nodos.filter { it.text?.toString().equals(texto, ignoreCase = true) }
                val nodo = iguales.firstOrNull { it.isClickable } ?: iguales.firstOrNull() ?: nodos.firstOrNull()
                val zona = android.graphics.Rect().also { nodo?.getBoundsInScreen(it) }
                // Mientras un diálogo se abre o sube el teclado, su sitio cambia: se toca cuando ya está quieto.
                // El teclado puede tardar en empezar a subir más de lo que se tarda en mirar dos veces.
                if (nodo != null && zona != antes) {
                    antes = zona
                    desdeCuando = SystemClock.uptimeMillis()
                }
                val quieto = nodo != null && SystemClock.uptimeMillis() - desdeCuando >= 700
                if (quieto) {
                    val punto = zona.exactCenterX() to zona.exactCenterY()
                    val inicio = SystemClock.uptimeMillis()
                    puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = false)
                    SystemClock.sleep(60)
                    puntero(MotionEvent.ACTION_UP, punto, inicio, raton = false)
                    pulsado = true
                }
                nodo != null
            }
            pulsado
        }
    }

    protected fun ventana(carpeta: File) = enPrincipal {
        MainActivity.abiertas.firstOrNull { it.intent.getStringExtra("carpeta") == carpeta.path }
    }

    protected fun fila(ventana: MainActivity) = ventana.window.decorView.buscar { it.contentDescription == "a.txt" && it.width > 0 }

    protected fun boton(ventana: MainActivity, titulo: String) =
        ventana.window.decorView.buscar { it is android.widget.Button && it.text == titulo }!!

    protected fun View.buscar(condicion: (View) -> Boolean): View? {
        if (condicion(this)) return this
        if (this is android.view.ViewGroup) {
            for (i in 0 until childCount) getChildAt(i)?.buscar(condicion)?.let { return it }
        }
        return null
    }

    protected fun centro(vista: View): Pair<Float, Float> = enPrincipal {
        val posicion = IntArray(2).also(vista::getLocationOnScreen)
        posicion[0] + vista.width / 2f to posicion[1] + vista.height / 2f
    }

    protected fun esperarArchivo() = esperar("a.txt en el destino\n${Pruebas.informe(contexto)}") { File(destino, "a.txt").exists() }

    protected fun assertSuperada(vararg pruebas: Pruebas.Prueba) {
        val guardadas = contexto.getSharedPreferences("pruebas", Context.MODE_PRIVATE)
        pruebas.forEach { assertTrue("$it\n${Pruebas.informe(contexto)}", guardadas.contains(it.name)) }
    }

    protected fun esperar(que: String, condicion: () -> Boolean) {
        val limite = SystemClock.uptimeMillis() + 15_000
        while (!condicion()) {
            if (SystemClock.uptimeMillis() > limite) {
                capturar("fallo-${System.currentTimeMillis()}")
                throw AssertionError("No llegó: $que\n${situacion()}")
            }
            SystemClock.sleep(200)
        }
    }

    /** Para entender un fallo: qué ventanas hay, si alguna se ha vuelto a crear y qué muestran. */
    protected fun situacion() = enPrincipal {
        MainActivity.abiertas.joinToString("\n") {
            "ventana ${System.identityHashCode(it)}: «${it.title}», ${it.windowManager.currentWindowMetrics.bounds}, visible: ${it in MainActivity.visibles}, " +
                "con foco: ${it.hasWindowFocus()}, cerrada: ${it.isDestroyed}"
        } + "\n${Pruebas.informe(contexto)}"
    }

    protected fun <T> enPrincipal(bloque: () -> T): T {
        var resultado: Result<T>? = null
        instrumentacion.runOnMainSync { resultado = runCatching(bloque) }
        return resultado!!.getOrThrow()
    }

    protected fun orden(texto: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(automatizacion.executeShellCommand(texto)).bufferedReader().use { it.readText() }

    protected fun capturar(nombre: String) {
        val carpeta = File(descargas, "capturas").apply { mkdirs() }
        val imagen = automatizacion.takeScreenshot() ?: return
        File(carpeta, "$nombre.png").outputStream().use { imagen.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
