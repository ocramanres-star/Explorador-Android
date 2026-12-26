package app.explorador

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.GridView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.lang.reflect.Proxy
import kotlin.math.abs

/** El visor de imágenes y vídeos, con fotos y un vídeo de verdad. */
@RunWith(AndroidJUnit4::class)
class VisorEnPantallaTest : PruebaConVentanas() {
    @Test fun elBrilloAclaraLaFotoYVuelveAComoEstaba() {
        foto("foto1.png", 0)
        val v = unaVentana(2)
        enPrincipal { v.abrir(elemento("foto1.png")) }
        val visor = esperarVisor("foto1.png")
        esperar("la foto") { enPrincipal { lienzo(visor).actual.conImagen } }
        SystemClock.sleep(800)
        // Un punto del fondo de la foto, lejos de las barras y de las letras.
        val (x, y) = punto(visor, 0.5f, 0.75f)
        fun claridad(): Int = automatizacion.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false).getPixel(x.toInt(), y.toInt())
            .let { (it shr 16 and 255) + (it shr 8 and 255) + (it and 255) }
        val antes = claridad()
        repeat(4) { tecla(KeyEvent.KEYCODE_B) }
        esperar("más clara que $antes") { claridad() > antes + 60 }
        capturar("visor-brillo")
        assertTrue(enPrincipal { visor.window.decorView.buscar { it is TextView && it.text == "Imagen: +40 %" }?.isShown == true })
        enPrincipal { visor.window.decorView.buscar { it is TextView && it.text == "Restablecer" }!!.performClick() }
        esperar("como estaba") { abs(claridad() - antes) < 8 }
        tecla(KeyEvent.KEYCODE_ESCAPE)
        esperar("sin mandos") { enPrincipal { visor.window.decorView.buscar { it is BrilloVisor }?.isShown == false } }
        assertFalse("Escape cierra primero los mandos", enPrincipal { visor.isFinishing })
    }

    @Test fun pasaDeUnaFotoAOtraYSeAmplia() {
        listOf("foto1.png", "foto2.png", "foto10.jpg").forEachIndexed { i, nombre -> foto(nombre, i) }
        File(origen, "foto3").mkdirs()
        // Como quien viene de una versión en la que esta opción no existía.
        contexto.getSharedPreferences("opciones", Context.MODE_PRIVATE).edit().remove("visorEnRecientes").commit()
        val v = unaVentana(5)
        enPrincipal { v.abrir(elemento("foto2.png")) }
        val visor = esperarVisor("foto2.png")
        esperar("la foto") { enPrincipal { lienzo(visor).actual.conImagen } }
        capturar("visor-foto")
        assertTrue(enPrincipal { visor.window.decorView.buscar { it is TextView && it.text == "2 de 3" } } != null)

        deslizar(visor, 0.7f, 0.3f)
        esperarVisor("foto10.jpg")
        deslizar(visor, 0.7f, 0.3f)
        SystemClock.sleep(600)
        assertEquals("No hay más", "foto10.jpg", enPrincipal { actual(visor) })
        tecla(KeyEvent.KEYCODE_DPAD_LEFT)
        esperarVisor("foto2.png")
        rueda(visor, 1f)
        esperarVisor("foto1.png")
        rueda(visor, -1f)
        esperarVisor("foto2.png")

        tocar(punto(visor, 0.98f, 0.5f))
        esperarVisor("foto10.jpg")
        // Hay que detenerse un momento para que llegue a Recientes.
        SystemClock.sleep(1500)
        tocar(punto(visor, 0.02f, 0.5f))
        esperarVisor("foto2.png")

        dobleToque(punto(visor, 0.4f, 0.4f))
        esperar("ampliada") { enPrincipal { lienzo(visor).actual.encuadre.escala } == 2.5f }
        val antes = enPrincipal { lienzo(visor).actual.encuadre.x }
        deslizar(visor, 0.6f, 0.4f)
        SystemClock.sleep(500)
        assertEquals("Ampliada, deslizar mueve la foto", "foto2.png", enPrincipal { actual(visor) })
        assertTrue(enPrincipal { lienzo(visor).actual.encuadre.x } < antes)
        capturar("visor-ampliada")
        tecla(KeyEvent.KEYCODE_0)
        esperar("entera") { enPrincipal { !lienzo(visor).actual.encuadre.ampliado } }

        tecla(KeyEvent.KEYCODE_BACK)
        esperar("la carpeta otra vez") { enPrincipal { visor.isDestroyed && v in MainActivity.visibles } }
        esperar("en Recientes, con lo último primero") { enPrincipal { Recientes.lista }.map { it.nombre }.take(2) == listOf("foto2.png", "foto10.jpg") }
        enPrincipal { MainActivity::class.java.getDeclaredMethod("ir", Elemento::class.java).apply { isAccessible = true }.invoke(v, UnidadRecientes.raiz) }
        esperar("la foto en la carpeta de Recientes") { enPrincipal { v.window.decorView.buscar { it.contentDescription == "foto2.png" && it.isShown } } != null }
        capturar("recientes-tras-el-visor")
    }

    @Test fun reproduceUnVideoConGestos() {
        foto("a1.png", 1)
        video("a2.mp4")
        video("a3.mp4")
        enPrincipal { Opciones.visorEnRecientes = false }
        val v = unaVentana(4)
        enPrincipal { v.abrir(elemento("a2.mp4")) }
        val visor = esperarVisor("a2.mp4")
        esperar("reproducirse") { enPrincipal { (motor(visor)?.posicion ?: 0) > 700 } }
        esperar("que se vayan los controles") { enPrincipal { !visible(visor, "Tiempo") } }
        capturar("visor-video")
        tocar(punto(visor, 0.5f, 0.5f))
        esperar("los controles") { enPrincipal { visible(visor, "Tiempo") && visible(visor, "Siguiente") } }
        assertTrue("Un toque no lo para", enPrincipal { motor(visor)!!.enMarcha })
        capturar("visor-video-controles")
        enPrincipal { visor.window.decorView.buscar { it.contentDescription == "Pausa" }!!.performClick() }
        esperar("pausa") { enPrincipal { !motor(visor)!!.enMarcha } }

        // El reproductor tarda un momento en pararse y afina entonces por dónde iba.
        SystemClock.sleep(500)
        val parado = enPrincipal { motor(visor)!!.posicion }
        fun cercaDe(posicion: Long) = abs(enPrincipal { motor(visor)!!.posicion } - posicion) < 200
        dobleToque(punto(visor, 0.75f, 0.4f))
        esperar("10 s más") { cercaDe(parado + 10_000) }
        SystemClock.sleep(1000)
        dobleToque(punto(visor, 0.25f, 0.4f))
        esperar("10 s menos") { cercaDe(parado) }
        SystemClock.sleep(1000)
        deslizar(visor, 0.4f, 0.8f, quieto = 1500)
        esperar("haber avanzado al deslizar") { enPrincipal { motor(visor)!!.posicion } > parado + 2000 }
        assertEquals("a2.mp4", enPrincipal { actual(visor) })
        assertFalse("Sigue en pausa", enPrincipal { motor(visor)!!.enMarcha })

        fun boton(nombre: String) = visor.window.decorView.buscar { it.contentDescription == nombre }!!
        enPrincipal {
            boton("Repetir en bucle").performClick()
            assertTrue(motor(visor)!!.enBucle && boton("Repetir en bucle").isSelected)
            boton("Seguir con el siguiente vídeo").performClick()
            assertTrue("Seguir apaga el bucle", Opciones.videoSiguiente && !motor(visor)!!.enBucle && !boton("Repetir en bucle").isSelected)
            boton("Repetir en bucle").performClick()
            assertTrue("El bucle apaga seguir", motor(visor)!!.enBucle && !Opciones.videoSiguiente && !boton("Seguir con el siguiente vídeo").isSelected)
        }
        capturar("visor-bucle")
        tocar(punto(visor, 0.97f, 0.5f))
        esperarVisor("a3.mp4")
        esperar("que el bucle fuera solo del otro") { enPrincipal { !motor(visor)!!.enBucle && !boton("Repetir en bucle").isSelected } }
        esperar("que empiece el otro") { enPrincipal { motor(visor)?.run { enMarcha && posicion in 300..9_000 } == true } }
        tocar(punto(visor, 0.03f, 0.5f))
        esperarVisor("a2.mp4")
        tecla(KeyEvent.KEYCODE_DPAD_LEFT)
        esperarVisor("a1.png")
        assertFalse("Al pasar a una foto, calla", enPrincipal { motor(visor)!!.enMarcha && motor(visor)!!.duracion > 0 })
        tecla(KeyEvent.KEYCODE_ESCAPE)
        esperar("cerrarse") { enPrincipal { visor.isDestroyed } }
        sinRegistro()
    }

    @Test fun losBotonesYLosGestosDelVisorSeEligen() {
        video("a2.mp4")
        video("a3.mp4")
        enPrincipal {
            Opciones.botonesVisor = listOf(BotonVisor.MARCHA, BotonVisor.AVANZAR, BotonVisor.VELOCIDAD)
            Opciones.iconosVisor = 40
            Opciones.barraVisor = 72
            Opciones.dobleVideo = DobleVisor.AMPLIAR
            Opciones.deslizarAvanza = false
        }
        val v = unaVentana(3)
        enPrincipal { v.abrir(elemento("a2.mp4")) }
        val visor = esperarVisor("a2.mp4")
        esperar("reproducirse") { enPrincipal { (motor(visor)?.posicion ?: 0) > 300 } }
        capturar("visor-botones-elegidos")
        enPrincipal {
            assertTrue("Los que no se han elegido no están", visor.window.decorView.buscar { it.contentDescription == "Repetir en bucle" } == null)
            assertEquals((72 * visor.resources.displayMetrics.density).toInt(), visor.window.decorView.buscar { it.contentDescription == "Pausa" }!!.height)
            visor.window.decorView.buscar { it.contentDescription == "Velocidad: 1×" }!!.performClick()
        }
        pulsarTexto("2×")
        esperar("el doble de velocidad") { enPrincipal { motor(visor)!!.velocidad } == 2f }
        SystemClock.sleep(800)

        // El dedo se deja quieto y después se mueve hacia arriba y hacia abajo.
        fun escala() = enPrincipal { lienzo(visor).actual.encuadre.escala }
        val (x, y) = punto(visor, 0.5f, 0.6f)
        val inicio = SystemClock.uptimeMillis()
        val densidad = visor.resources.displayMetrics.density
        puntero(MotionEvent.ACTION_DOWN, x to y, inicio, raton = false)
        SystemClock.sleep(900)
        for (i in 1..10) puntero(MotionEvent.ACTION_MOVE, x to y - i * 12 * densidad, inicio, raton = false).also { SystemClock.sleep(30) }
        esperar("más cerca") { escala() > 2.5f }
        capturar("visor-mantener")
        for (i in 10 downTo -15) puntero(MotionEvent.ACTION_MOVE, x to y - i * 12 * densidad, inicio, raton = false).also { SystemClock.sleep(30) }
        esperar("entero otra vez") { escala() == 1f }
        puntero(MotionEvent.ACTION_UP, x to y + 180 * densidad, inicio, raton = false)

        dobleToque(punto(visor, 0.7f, 0.4f))
        esperar("dos toques acercan") { escala() == 2.5f }
        SystemClock.sleep(800)
        dobleToque(punto(visor, 0.7f, 0.4f))
        esperar("y otros dos lo dejan entero") { escala() == 1f }
        SystemClock.sleep(800)
        deslizar(visor, 0.7f, 0.2f)
        esperarVisor("a3.mp4")
        esperar("la misma velocidad en el siguiente") { enPrincipal { motor(visor)?.velocidad } == 2f }
    }

    @Test fun desdeRecientesTambienPasaALosDeSuCarpeta() {
        foto("uno.png", 1)
        foto("dos.png", 2)
        File(origen, ".oculta.png").writeText("x")
        val v = unaVentana(3)
        enPrincipal {
            Visor.abrir(v, v.almacenamientos().first { it.contiene(origen.path) }, elemento("dos.png"), emptyList())
        }
        val visor = esperarVisor("dos.png")
        esperar("las dos de la carpeta") { enPrincipal { lienzo(visor).total } == 2 }
        tecla(KeyEvent.KEYCODE_DPAD_RIGHT)
        esperarVisor("uno.png")
    }

    @Test fun loQueNoSePuedeVerSeOfreceAOtraAplicacion() {
        File(origen, "roto.mp4").writeText("esto no es un vídeo")
        File(origen, "roto.png").writeText("esto no es una foto")
        val v = unaVentana(3)
        enPrincipal { v.abrir(elemento("roto.mp4")) }
        val visor = esperarVisor("roto.mp4")
        fun ofrecido() = enPrincipal { lienzo(visor).actual.buscar { it is Button && it.text == "Abrir con otra aplicación" && it.isShown } } != null
        esperar("el aviso del vídeo", ::ofrecido)
        capturar("visor-no-puede")
        tecla(KeyEvent.KEYCODE_DPAD_RIGHT)
        esperarVisor("roto.png")
        esperar("el aviso de la foto", ::ofrecido)
    }

    @Test fun losVideosDeMovilesAntiguosSeVenOSeExplica() {
        video("pequeno.3gp", "h263-352x288.3gp")
        video("grande.3gp", "h263-704x576.3gp")
        val v = unaVentana(3)
        enPrincipal { v.abrir(elemento("grande.3gp")) }
        val visor = esperarVisor("grande.3gp")
        fun seVe() = enPrincipal { (motor(visor)?.posicion ?: 0) > 700 }
        fun seExplica() = enPrincipal { lienzo(visor).actual.buscar { it is Button && it.text == "Abrir con otra aplicación" && it.isShown } } != null
        esperar("verse o el aviso") { seVe() || seExplica() }
        capturar("visor-h263-grande")
        tecla(KeyEvent.KEYCODE_DPAD_RIGHT)
        esperarVisor("pequeno.3gp")
        // Android no obliga a que el dispositivo traiga este códec.
        val formato = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_H263, 352, 288)
        val hayCodec = MediaCodecList(MediaCodecList.ALL_CODECS).findDecoderForFormat(formato) != null
        esperar(if (hayCodec) "verse" else "el aviso") { if (hayCodec) seVe() else seExplica() }
        capturar("visor-h263-pequeno")
    }

    @Test fun loDescargadoSeBorraAlCerrar() {
        listOf("n1.png", "n2.png", "n3.png").forEachIndexed { i, nombre -> foto(nombre, i) }
        val v = unaVentana(4)
        val nube = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(UnidadNube::class.java)) { _, metodo, datos ->
            when (metodo.name) {
                "getNombre" -> "la nube"
                "descargar" -> {
                    val (pedido, carpeta, nombre) = datos
                    File(origen, (pedido as Elemento).nombre).copyTo(File(carpeta as File, nombre as String))
                    null
                }
                else -> throw UnsupportedOperationException(metodo.name)
            }
        } as UnidadNube
        val copias = File(contexto.cacheDir, "visor")
        val elementos = (1..3).map { Elemento("nube:$it", "n$it.png", esCarpeta = false, tamano = 1000) }
        enPrincipal { Visor.abrir(v, nube, elementos[1], elementos) }
        val visor = esperarVisor("n2.png")
        esperar("la foto descargada") { enPrincipal { lienzo(visor).actual.conImagen } }
        esperar("las de los lados") { copias.walk().count { it.isFile } == 3 }
        tecla(KeyEvent.KEYCODE_ESCAPE)
        esperar("que no quede nada") { copias.walk().none { it.isFile } }
        sinRegistro()
    }

    // ---- Ayudas ----

    private fun sinRegistro() {
        SystemClock.sleep(500)
        assertEquals("Nada en Recientes", emptyList<Reciente>(), enPrincipal { Recientes.lista })
        val datos = File(contexto.dataDir, "shared_prefs").listFiles().orEmpty().joinToString { it.readText() } + Pruebas.informe(contexto)
        listOf("foto2.png", "foto10.jpg", "a2.mp4", "a3.mp4", "n2.png").forEach { assertFalse("Ha quedado apuntado $it", it in datos) }
    }

    private fun elemento(nombre: String) = Elemento.de(File(origen, nombre))

    private fun foto(nombre: String, numero: Int) {
        val imagen = Bitmap.createBitmap(3200, 2400, Bitmap.Config.ARGB_8888)
        Canvas(imagen).run {
            drawColor(listOf(0xFF1F5FBF, 0xFF1C7A3E, 0xFFB4470B)[numero % 3].toInt())
            drawText(nombre, 300f, 1300f, Paint().apply { color = -1; textSize = 500f })
        }
        val formato = if (nombre.endsWith("png")) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        File(origen, nombre).outputStream().use { imagen.compress(formato, 80, it) }
        imagen.recycle()
    }

    private fun video(nombre: String, muestra: String = "prueba.mp4") = instrumentacion.context.assets.open(muestra).use { datos -> File(origen, nombre).outputStream().use(datos::copyTo) }

    private fun unaVentana(archivos: Int): MainActivity {
        abrirEn(origen)
        esperar("ventana con $archivos elementos") {
            enPrincipal {
                MainActivity.visibles.singleOrNull()?.window?.decorView?.buscar { it.contentDescription == "Lista de archivos" }?.let { (it as GridView).count }
            } == archivos
        }
        SystemClock.sleep(1500)
        return enPrincipal { MainActivity.visibles.single() }
    }

    private fun esperarVisor(nombre: String): VentanaVisor {
        var visor: VentanaVisor? = null
        esperar("$nombre en el visor") {
            visor = enPrincipal { ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).filterIsInstance<VentanaVisor>().singleOrNull() }
            visor?.let { enPrincipal { it.hasWindowFocus() && actual(it) == nombre } } == true
        }
        return visor!!
    }

    private fun lienzo(visor: VentanaVisor) = campo(visor, "lienzo") as LienzoVisor
    private fun motor(visor: VentanaVisor) = campo(visor, "motor") as Reproductor?
    private fun actual(visor: VentanaVisor) = lienzo(visor).actual.elemento?.nombre
    private fun campo(visor: VentanaVisor, nombre: String) = VentanaVisor::class.java.getDeclaredField(nombre).apply { isAccessible = true }.get(visor)
    private fun visible(visor: VentanaVisor, descripcion: String) = visor.window.decorView.buscar { it.contentDescription == descripcion }?.isShown == true

    private fun punto(visor: VentanaVisor, x: Float, y: Float): Pair<Float, Float> = enPrincipal {
        val vista: View = lienzo(visor)
        val sitio = IntArray(2).also(vista::getLocationOnScreen)
        sitio[0] + vista.width * x to sitio[1] + vista.height * y
    }

    private fun tocar(punto: Pair<Float, Float>) {
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = false)
        SystemClock.sleep(50)
        puntero(MotionEvent.ACTION_UP, punto, inicio, raton = false)
    }

    private fun dobleToque(punto: Pair<Float, Float>) {
        val primero = SystemClock.uptimeMillis()
        for (inicio in listOf(primero, primero + 120)) {
            SystemClock.sleep(maxOf(0L, inicio - SystemClock.uptimeMillis()))
            puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = false, hora = inicio)
            SystemClock.sleep(40)
            puntero(MotionEvent.ACTION_UP, punto, inicio, raton = false, hora = inicio + 40)
        }
    }

    private fun deslizar(visor: VentanaVisor, desde: Float, hasta: Float, quieto: Long = 0) {
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, punto(visor, desde, 0.5f), inicio, raton = false)
        for (i in 1..12) {
            SystemClock.sleep(20)
            puntero(MotionEvent.ACTION_MOVE, punto(visor, desde + (hasta - desde) * i / 12, 0.5f), inicio, raton = false)
        }
        SystemClock.sleep(quieto)
        puntero(MotionEvent.ACTION_UP, punto(visor, hasta, 0.5f), inicio, raton = false)
    }

    private fun rueda(visor: VentanaVisor, cuanto: Float) {
        SystemClock.sleep(300)
        val (x, y) = punto(visor, 0.5f, 0.5f)
        val ahora = SystemClock.uptimeMillis()
        val quien = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val donde = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; setAxisValue(MotionEvent.AXIS_VSCROLL, cuanto) }
        val evento = MotionEvent.obtain(ahora, ahora, MotionEvent.ACTION_SCROLL, 1, arrayOf(quien), arrayOf(donde), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
        automatizacion.injectInputEvent(evento, false)
        evento.recycle()
    }

    private fun tecla(codigo: Int) {
        teclaDe(KeyEvent.ACTION_DOWN, codigo)
        teclaDe(KeyEvent.ACTION_UP, codigo)
    }
}
