package app.explorador

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.GridView
import android.widget.ImageButton
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** La fase 3 en pantalla: pestañas, vista doble, arrastres entre ellas y recuperarlas al volver. */
@RunWith(AndroidJUnit4::class)
class PestanasEnPantallaTest : PruebaConVentanas() {
    @After fun restaurar() {
        orden("wm size reset")
        orden("wm density reset")
        SystemClock.sleep(1000)
    }

    @Test fun conElTecladoSeAbrenSeRecorrenYSeCierran() {
        val v = ventanaEn(origen)
        elegir(v, "a.txt")
        teclas(KeyEvent.KEYCODE_T, ctrl = true)
        esperar("dos pestañas en Interno") { pestanas(v) == listOf(listOf("ci-origen", "Interno")) && titulo(v) == "Interno" }
        teclas(KeyEvent.KEYCODE_TAB, ctrl = true)
        esperar("volver a la primera") { titulo(v) == "ci-origen" && cuantos(v) == 1 }
        esperar("conserva lo elegido") { marcados(v) == setOf("a.txt") }
        capturar("pestanas")
        teclas(KeyEvent.KEYCODE_W, ctrl = true)
        esperar("queda una") { pestanas(v) == listOf(listOf("Interno")) }
    }

    @Test fun conRatonSeArrastraUnArchivoDeUnaVistaAOtra() {
        val v = enDosVistas()
        capturar("vista-doble")
        enPrincipal { comprobarBotones(v) }
        arrastrarConRaton(centro(casilla(v, 0, "a.txt")), centro(lista(v, 1)))
        esperarArchivo()
        assertFalse("En la misma unidad se mueve", File(origen, "a.txt").exists())
        esperar("las dos vistas al día") { enPrincipal { (0..1).map { (lista(v, it) as GridView).count } } == listOf(0, 1) }
    }

    @Test fun unArchivoSeSueltaSobreUnaPestana() {
        val v = ventanaEn(origen)
        enPrincipal { llamar(v, "nuevaPestana", Elemento.de(destino), false) }
        esperar("dos pestañas") { titulo(v) == "ci-destino" }
        pulsar(centro(pestana(v, "ci-origen")))
        esperar("la primera") { titulo(v) == "ci-origen" && cuantos(v) == 1 }
        arrastrarConRaton(centro(casilla(v, 0, "a.txt")), centro(pestana(v, "ci-destino")))
        esperarArchivo()
    }

    @Test fun unaPestanaSeArrastraALaOtraVistaYLaVistaVaciaSeCierra() {
        val v = enDosVistas()
        arrastrarConRaton(centro(pestana(v, "ci-origen")), centro(lista(v, 1)))
        esperar("todo en una vista") { pestanas(v) == listOf(listOf("ci-destino", "ci-origen")) }
        assertEquals("ci-origen", titulo(v))
        // Sobre los archivos de su propia vista se convierte en una ventana.
        arrastrarConRaton(centro(pestana(v, "ci-destino")), centro(lista(v, 0)))
        esperar("otra ventana") { enPrincipal { MainActivity.abiertas.size } == 2 }
        esperar("con su carpeta") { enPrincipal { MainActivity.abiertas.last().title } == "ci-destino" }
        assertEquals(listOf(listOf("ci-origen")), pestanas(v))
    }

    @Test fun mantenerPulsadaUnaPestanaAbreSuMenu() {
        val v = ventanaEn(origen)
        val punto = centro(pestana(v, "ci-origen"))
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = false)
        SystemClock.sleep(1200)
        puntero(MotionEvent.ACTION_UP, punto, inicio, raton = false)
        SystemClock.sleep(800)
        capturar("menu-pestana")
        pulsarTexto("Añadir a vista doble")
        esperar("vista doble") { pestanas(v) == listOf(listOf("ci-origen"), listOf("ci-origen")) }
    }

    @Test fun vuelvenAlAbrirLaApp() {
        val v = enDosVistas()
        enPrincipal { v.finishAndRemoveTask() }
        esperar("ventana cerrada") { enPrincipal { MainActivity.abiertas.isEmpty() } }
        SystemClock.sleep(1000)
        abrirDesdeIcono()
        esperar("las mismas pestañas") {
            enPrincipal { MainActivity.visibles.singleOrNull() }?.let(::pestanas) == listOf(listOf("ci-origen"), listOf("ci-destino"))
        }
    }

    @Test fun lasPestanasVanEnCualquierBorde() {
        val v = enDosVistas()
        for (lado in Lado.entries) {
            enPrincipal {
                aplicar(v, Ajuste(Barra.PESTANAS, lado))
            }
            SystemClock.sleep(1000)
            capturar("pestanas-${lado.name.lowercase()}")
            enPrincipal {
                comprobarBotones(v)
                val (x, y) = IntArray(2).also(pestana(v, "ci-origen")::getLocationInWindow).let { it[0] to it[1] }
                val (listaX, listaY) = IntArray(2).also(lista(v, 0)::getLocationInWindow).let { it[0] to it[1] }
                val bien = when (lado) {
                    Lado.ARRIBA -> y < listaY
                    Lado.ABAJO -> y >= listaY + lista(v, 0).height
                    Lado.IZQUIERDA -> x < listaX
                    Lado.DERECHA -> x >= listaX + lista(v, 0).width
                }
                assertTrue("$lado: pestaña en $x,$y; lista en $listaX,$listaY", bien)
            }
        }
    }

    @Test fun enUnMovilLasVistasVanUnaEncimaDeOtra() {
        orden("wm size 1080x2400")
        orden("wm density 440")
        SystemClock.sleep(3000)
        val v = enDosVistas()
        SystemClock.sleep(1000)
        capturar("movil-vista-doble")
        enPrincipal {
            comprobarBotones(v)
            val (primera, segunda) = (0..1).map { n -> IntArray(2).also(lista(v, n)::getLocationInWindow) }
            assertEquals("Alineadas", primera[0], segunda[0])
            assertTrue("Una debajo de otra", segunda[1] >= primera[1] + lista(v, 0).height)
            (0..1).forEach { assertTrue("Sin sitio: ${lista(v, it).height}", lista(v, it).height > 100 * v.resources.displayMetrics.density) }
        }
    }

    @Test fun cadaBarraVaEnCualquierBorde() {
        val v = enDosVistas()
        for (lado in Lado.entries) {
            enPrincipal { for (barra in Barra.entries) if (lado in barra.lados) aplicar(v, Ajuste(barra, lado)) }
            SystemClock.sleep(1500)
            capturar("todo-${lado.name.lowercase()}")
            enPrincipal {
                comprobarBotones(v)
                for (nombre in listOf("Barra de herramientas", "Barra de direcciones", "Barra de estado")) {
                    val barra = v.window.decorView.buscar { it.contentDescription == nombre }!!
                    assertTrue("$nombre en $lado: ${barra.width}x${barra.height}", barra.isShown && barra.width > 0 && barra.height > 0)
                    val fuera = when (lado) {
                        Lado.ARRIBA -> donde(barra).second < donde(lista(v, 0)).second
                        Lado.ABAJO -> donde(barra).second >= donde(lista(v, 0)).second + lista(v, 0).height
                        Lado.IZQUIERDA -> donde(barra).first < donde(lista(v, 0)).first
                        Lado.DERECHA -> donde(barra).first >= donde(lista(v, 0)).first + lista(v, 0).width
                    }
                    assertTrue("$nombre no está en $lado", fuera)
                }
                assertTrue("Sin sitio para los archivos", lista(v, 0).width > 100 * v.resources.displayMetrics.density)
            }
        }
    }

    @Test fun elGrosorElOrdenYLosIconosSeAplican() {
        val v = ventanaEn(origen)
        enPrincipal {
            aplicar(v, Ajuste(Barra.COMANDOS).conGrosor(70).mover("Vista doble", 0))
            aplicar(v, Ajuste(Barra.PESTANAS).conIconos(40))
        }
        SystemClock.sleep(1000)
        capturar("gruesa")
        enPrincipal {
            val densidad = v.resources.displayMetrics.density
            val barra = v.window.decorView.buscar { it.contentDescription == "Barra de herramientas" }!!
            assertEquals(70 * densidad, barra.height.toFloat(), 2f)
            assertTrue(donde(boton(v, "Vista doble")).first < donde(boton(v, "Nueva carpeta")).first)
            assertTrue(pestana(v, "ci-origen").height >= 50 * densidad)
            comprobarBotones(v)
        }
    }

    @Test fun unaBarraEscondidaSeAsomaConElCursorYConElDedo() {
        val v = ventanaEn(origen)
        enPrincipal { aplicar(v, Ajuste(Barra.COMANDOS, visibilidad = Visibilidad.AL_PASAR)) }
        SystemClock.sleep(800)
        capturar("escondida")
        fun seVe() = enPrincipal { v.window.decorView.buscar { it.contentDescription == "Barra de herramientas" }!!.isShown }
        assertFalse("Empieza escondida", seVe())
        val tirador = centro(enPrincipal { v.window.decorView.buscar { it.contentDescription == "Mostrar: Barra de herramientas" }!! })
        val lista = centro(lista(v, 0))
        cursor(tirador)
        esperar("se asoma con el cursor") { seVe() }
        cursor(lista)
        esperar("se esconde al apartarlo") { !seVe() }
        SystemClock.sleep(500)
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, tirador, inicio, raton = false)
        SystemClock.sleep(60)
        puntero(MotionEvent.ACTION_UP, tirador, inicio, raton = false)
        esperar("se abre con el dedo") { seVe() }
        SystemClock.sleep(1500)
        assertTrue("Con el dedo se queda abierta", seVe())
        val fuera = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, lista, fuera, raton = false)
        SystemClock.sleep(60)
        puntero(MotionEvent.ACTION_UP, lista, fuera, raton = false)
        esperar("se esconde al tocar fuera") { !seVe() }
    }

    @Test fun dobleClicEnUnaPestanaLaCierra() {
        val v = ventanaEn(origen)
        enPrincipal { llamar(v, "nuevaPestana", Elemento.de(destino), false) }
        esperar("dos pestañas") { titulo(v) == "ci-destino" }
        SystemClock.sleep(1000)
        val punto = centro(pestana(v, "ci-origen"))
        pulsar(punto)
        SystemClock.sleep(60)
        pulsar(punto)
        esperar("queda una") { pestanas(v) == listOf(listOf("ci-destino")) }
    }

    @Test fun elBotonDelDivisorGiraYCierraLaVistaDoble() {
        val v = enDosVistas()
        fun divisor() = centro(enPrincipal { v.window.decorView.buscar { it.contentDescription == "Opciones de la vista doble" }!! })
        pulsar(divisor())
        SystemClock.sleep(600)
        capturar("botones-divisor")
        pulsarTexto("Poner una encima de la otra")
        esperar("una encima de la otra") { enPrincipal { donde(lista(v, 0)).first == donde(lista(v, 1)).first && donde(lista(v, 1)).second > donde(lista(v, 0)).second } }
        SystemClock.sleep(800)
        pulsar(divisor())
        SystemClock.sleep(600)
        pulsarTexto("Cerrar la vista doble")
        esperar("todas juntas") { pestanas(v) == listOf(listOf("ci-origen", "ci-destino")) }
    }

    @Test fun laInterfazSeConfiguraDesdeElPanel() {
        val v = ventanaEn(origen)
        pulsar(centro(enPrincipal { boton(v, "Opciones") }))
        pulsarTexto("Configurar la interfaz")
        SystemClock.sleep(600)
        pulsarTexto("Barra de estado")
        SystemClock.sleep(600)
        capturar("configurar")
        pulsarTexto("A la derecha")
        esperar("guardado") { enPrincipal { Opciones.ajuste(Barra.ESTADO).lado } == Lado.DERECHA }
        pulsarTexto("Restablecer")
        esperar("como al principio") { enPrincipal { Opciones.ajuste(Barra.ESTADO) == Ajuste(Barra.ESTADO) } }
        // Atrás sube de nivel en nivel y, en el primero, sale.
        for (quedan in listOf(listOf(PaginaInterfaz.TITULO), emptyList(), null)) {
            SystemClock.sleep(600)
            automatizacion.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            esperar("opciones en $quedan") { enPrincipal { rutaOpciones(v) } == quedan }
        }
        assertEquals("La carpeta no ha cambiado", "ci-origen", titulo(v))
        SystemClock.sleep(600)
        pulsar(centro(enPrincipal { boton(v, "Opciones") }))
        esperar("abiertas otra vez") { enPrincipal { rutaOpciones(v) } == emptyList<String>() }
        SystemClock.sleep(600)
        pulsar(centro(lista(v, 0)))
        esperar("tocar fuera las cierra") { enPrincipal { rutaOpciones(v) } == null }
    }

    // ---- Ayudas ----

    private fun aplicar(v: MainActivity, ajuste: Ajuste) {
        Opciones.ajustar(ajuste)
        MainActivity::class.java.getDeclaredMethod("aplicarInterfaz", Barra::class.java).apply { isAccessible = true }.invoke(v, ajuste.barra)
    }

    private fun donde(vista: View) = IntArray(2).also(vista::getLocationInWindow).let { it[0] to it[1] }

    private fun cursor(punto: Pair<Float, Float>) {
        repeat(3) {
            puntero(MotionEvent.ACTION_HOVER_MOVE, punto.first + it to punto.second, SystemClock.uptimeMillis(), raton = true, botonPulsado = false)
            SystemClock.sleep(50)
        }
    }

    private fun ventanaEn(carpeta: File): MainActivity {
        abrirEn(carpeta)
        esperar("ventana lista") {
            enPrincipal { MainActivity.visibles.singleOrNull()?.takeIf { it.hasWindowFocus() } }?.let { titulo(it) == carpeta.name && cuantos(it) == 1 } == true
        }
        SystemClock.sleep(2000)
        return enPrincipal { MainActivity.visibles.single() }
    }

    /** ci-origen en la primera vista y ci-destino en la segunda, que queda activa. */
    private fun enDosVistas(): MainActivity {
        val v = ventanaEn(origen)
        enPrincipal { llamar(v, "nuevaPestana", Elemento.de(destino), true) }
        esperar("dos vistas") { pestanas(v) == listOf(listOf("ci-origen"), listOf("ci-destino")) && titulo(v) == "ci-destino" }
        esperar("a.txt en la primera") { enPrincipal { (lista(v, 0) as GridView).count } == 1 }
        SystemClock.sleep(1500)
        return v
    }

    private fun llamar(v: MainActivity, nombre: String, destino: Elemento, enLaOtra: Boolean) {
        MainActivity::class.java.getDeclaredMethod(nombre, Elemento::class.java, Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(v, destino, enLaOtra)
    }

    private fun distribucion(v: MainActivity) =
        MainActivity::class.java.getDeclaredField("distribucion").apply { isAccessible = true }.get(v) as Distribucion

    private fun zonas(v: MainActivity): List<Zona> {
        val todas = MainActivity::class.java.getDeclaredField("zonas").apply { isAccessible = true }.get(v) as Map<*, *>
        return distribucion(v).grupos.map { todas[it] as Zona }
    }

    private fun pestanas(v: MainActivity) =
        enPrincipal { distribucion(v).grupos.map { grupo -> grupo.pestanas.map { it.carpeta.nombre } } }

    private fun titulo(v: MainActivity) = enPrincipal { v.title.toString() }

    private fun activa(v: MainActivity) = zonas(v)[distribucion(v).grupos.indexOf(distribucion(v).actual)]

    private fun cuantos(v: MainActivity) = enPrincipal { activa(v).lista.count }

    private fun marcados(v: MainActivity) = enPrincipal { activa(v).lista.seleccion.elementos.map { it.nombre }.toSet() }

    private fun elegir(v: MainActivity, nombre: String) = enPrincipal {
        val lista = activa(v).lista
        lista.seleccion.solo(lista.archivos.first { it.nombre == nombre })
        lista.avisarSeleccion()
    }

    private fun lista(v: MainActivity, n: Int): View = zonas(v)[n].vistaLista

    private fun casilla(v: MainActivity, n: Int, nombre: String) = enPrincipal {
        lista(v, n).buscar { it.contentDescription == nombre && it.width > 0 }.also { assertNotNull("No está $nombre", it) }!!
    }

    private fun pestana(v: MainActivity, nombre: String) =
        v.window.decorView.buscar { it.contentDescription == "Pestaña $nombre" }.also { assertNotNull("No está la pestaña $nombre", it) }!!

    private fun teclas(codigo: Int, ctrl: Boolean) {
        val meta = if (ctrl) KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON else 0
        for (accion in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val ahora = SystemClock.uptimeMillis()
            automatizacion.injectInputEvent(
                KeyEvent(ahora, ahora, accion, codigo, 0, meta, -1, 0, 0, android.view.InputDevice.SOURCE_KEYBOARD), true,
            )
        }
    }

    private fun pulsar(punto: Pair<Float, Float>) {
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = true)
        SystemClock.sleep(60)
        puntero(MotionEvent.ACTION_UP, punto, inicio, raton = true)
    }

    /** Lo que se ve de cada barra debe caber en la ventana, sin textos cortados ni botones diminutos. */
    private fun comprobarBotones(v: MainActivity) {
        val raiz = v.window.decorView
        val minimo = 35 * v.resources.displayMetrics.density
        fun revisar(vista: View) {
            if (!vista.isShown || vista is GridView || vista is android.widget.HorizontalScrollView || vista is android.widget.ScrollView) return
            if (vista.hasOnClickListeners() && vista is TextView || vista is ImageButton) {
                val nombre = vista.contentDescription ?: (vista as? TextView)?.text
                val sitio = IntArray(2).also(vista::getLocationInWindow)
                assertTrue("«$nombre» es bajo: ${vista.height}", vista.height >= minimo)
                assertTrue("«$nombre» se sale: ${sitio[0]} + ${vista.width} de ${raiz.width}", sitio[0] >= 0 && sitio[0] + vista.width <= raiz.width)
                val linea = (vista as? TextView)?.layout
                assertTrue("«$nombre» sale cortado", linea == null || (0 until linea.lineCount).all { linea.getEllipsisCount(it) == 0 })
            }
            if (vista is android.view.ViewGroup) for (i in 0 until vista.childCount) revisar(vista.getChildAt(i))
        }
        revisar(raiz)
    }
}
