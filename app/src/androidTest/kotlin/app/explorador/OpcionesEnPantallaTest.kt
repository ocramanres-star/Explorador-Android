package app.explorador

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.GridView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Favoritos, menú contextual, letra, página de inicio y cierre de todas las ventanas. */
@RunWith(AndroidJUnit4::class)
class OpcionesEnPantallaTest : PruebaConVentanas() {
    @Test fun ningunApartadoDeLasOpcionesSaleCortado() {
        val v = abrir()
        val interfaz = PaginaInterfaz.TITULO
        val rutas = listOf(
            emptyList(), listOf(interfaz), listOf("Menú contextual"), listOf("Al abrir la aplicación"), listOf("Cuentas y servicios"),
            listOf("Tema"), listOf("Pruebas"), listOf("Controles"), listOf("Controles", "Atajos de teclado"),
            listOf(interfaz, Barra.PANEL.titulo, Partes.FAVORITOS), listOf(interfaz, Barra.LISTA.titulo, "Fuente"),
        ) + Barra.entries.map { listOf(interfaz, it.titulo) } + TipoMenu.entries.map { listOf("Menú contextual", it.titulo) }
        for (ruta in rutas) {
            enPrincipal { v.abrirOpciones(*ruta.toTypedArray()) }
            SystemClock.sleep(700)
            capturar("opciones-${ruta.joinToString("-").ifEmpty { "inicio" }.replace(' ', '_')}")
            enPrincipal {
                assertEquals(ruta, rutaOpciones(v))
                comprobarTextos(opciones(v)!!.window!!.decorView, "$ruta")
            }
        }
    }

    @Test fun unaCarpetaSeArrastraAFavoritosSeOrdenaYSeQuita() {
        val v = abrir()
        val titulo = centro(enPrincipal { panel(v).buscar { it is TextView && it.text == Partes.FAVORITOS }!! })
        arrastrarConRaton(centro(casilla(v, "carpeta")), titulo)
        esperar("añadida") { enPrincipal { Opciones.favoritos.last().nombre } == "carpeta" }
        assertTrue("No se ha movido", File(origen, "carpeta").isDirectory)
        SystemClock.sleep(800)
        arrastrarConRaton(centro(entrada(v, "carpeta")), centro(entrada(v, "Descargas")))
        esperar("la primera") { enPrincipal { Opciones.favoritos.first().nombre } == "carpeta" }
        capturar("favoritos")
        SystemClock.sleep(800)
        clic(centro(entrada(v, "carpeta")), MotionEvent.BUTTON_SECONDARY)
        pulsarTexto("Quitar de favoritos")
        esperar("quitada") { enPrincipal { Opciones.favoritos == Favoritos.normales } }
        assertTrue("La carpeta sigue", File(origen, "carpeta").isDirectory)
        SystemClock.sleep(800)
        // Con el dedo, mantener pulsado sin mover abre el mismo menú.
        val punto = centro(entrada(v, "Descargas"))
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = false)
        SystemClock.sleep(1200)
        puntero(MotionEvent.ACTION_UP, punto, inicio, raton = false)
        pulsarTexto("Quitar de favoritos")
        esperar("sin Descargas") { enPrincipal { Opciones.favoritos.none { it.nombre == "Descargas" } } }
        assertTrue(descargas.isDirectory)
    }

    @Test fun elMenuContextualLlevaLoElegido() {
        val v = abrir()
        enPrincipal { Opciones.ponerMenu(TipoMenu.ARCHIVOS, listOf(AccionMenu.COPIAR_RUTA, AccionMenu.FAVORITO)) }
        clic(centro(casilla(v, "carpeta")), MotionEvent.BUTTON_SECONDARY)
        SystemClock.sleep(800)
        capturar("menu-propio")
        assertFalse("«Compartir» no se ha elegido", seLee("Propiedades"))
        pulsarTexto("Añadir a favoritos")
        esperar("en favoritos") { enPrincipal { Opciones.favoritos.last().nombre } == "carpeta" }
    }

    @Test fun laLetraDeCadaElementoCambiaSinPerderLoElegido() {
        val v = abrir()
        enPrincipal {
            val lista = lista(v).adapter as ListaArchivos
            lista.seleccion.solo(lista.archivos.first { it.nombre == "a.txt" })
            lista.avisarSeleccion()
            MainActivity.ajustar(Ajuste(Barra.PANEL).copy(letra = 22, fuente = Fuente.REMATES))
            MainActivity.ajustar(Ajuste(Barra.LISTA).copy(letra = 24))
            MainActivity.ajustar(Ajuste(Barra.COMANDOS).copy(letra = 24))
        }
        esperar("la lista otra vez") { enPrincipal { lista(v).count } == 3 }
        SystemClock.sleep(1000)
        capturar("letra-grande")
        enPrincipal {
            fun tamano(vista: TextView) = vista.textSize / v.resources.displayMetrics.scaledDensity
            val enPanel = panel(v).buscar { it is TextView && it.text == "Descargas" } as TextView
            val enLista = lista(v).buscar { it is TextView && it.text == "a.txt" } as TextView
            assertEquals(22f, tamano(enPanel), 0.5f)
            assertEquals(24f, tamano(enLista), 0.5f)
            assertEquals(24f, tamano(boton(v, "Nueva carpeta") as TextView), 0.5f)
            comprobarTextos(v.window.decorView.buscar { it.contentDescription == "Barra de herramientas" }!!, "herramientas")
            assertEquals(listOf("a.txt"), (lista(v).adapter as ListaArchivos).seleccion.elementos.map { it.nombre })
        }
    }

    @Test fun laPaginaDeInicioSeAbreAlEmpezar() {
        enPrincipal { Opciones.arranque = Arranque.INICIO }
        abrirDesdeIcono()
        val v = ventanaEn("Inicio")
        capturar("inicio")
        val interno = centro(enPrincipal { pagina(v).buscar { it.contentDescription == "Interno" }!! })
        enPrincipal { comprobarTextos(pagina(v), "inicio") }
        clic(interno, MotionEvent.BUTTON_PRIMARY)
        esperar("Interno") { enPrincipal { v.title.toString() } == "Interno" }
        esperar("sin la página") { enPrincipal { !pagina(v).isShown && lista(v).isShown } }
    }

    @Test fun unaUnidadSeExploraDentroDeLaPaginaDeInicio() {
        enPrincipal {
            Opciones.arranque = Arranque.INICIO
            Opciones.altoUnidades = 560
            val normal = Ajuste(Barra.INICIO)
            MainActivity.ajustar(normal.visibles.fold(normal.poner(Partes.UNIDAD), Ajuste::quitar))
        }
        abrirDesdeIcono()
        val v = ventanaEn("Inicio")
        fun unidad() = pagina(v).buscar { it.contentDescription == "Unidad abierta: Interno" }!!
        fun archivos() = unidad().buscar { it.contentDescription == "Lista de archivos" } as GridView
        fun hay(nombre: String) = esperar("$nombre en la unidad") {
            enPrincipal { archivos().buscar { it.contentDescription == nombre && it.width > 0 } } != null
        }
        fun punto(nombre: String) = centro(enPrincipal { archivos().buscar { it.contentDescription == nombre }!! })
        fun entrar(nombre: String) {
            hay(nombre)
            SystemClock.sleep(600)
            val sitio = punto(nombre)
            repeat(2) { clic(sitio, MotionEvent.BUTTON_PRIMARY) }
        }
        entrar("Download")
        entrar("ci-origen")
        hay("a.txt")
        capturar("inicio-unidad")
        enPrincipal {
            assertEquals("Sigue en la página de inicio", "Inicio", v.title.toString())
            assertTrue(pagina(v).isShown)
        }
        // Al rehacer la ventana, sigue donde estaba.
        enPrincipal { MainActivity.ajustar(Opciones.ajuste(Barra.LISTA).copy(letra = 18)) }
        SystemClock.sleep(1500)
        hay("a.txt")
        // Las órdenes actúan sobre lo elegido dentro de la unidad.
        clic(punto("a.txt"), MotionEvent.BUTTON_PRIMARY)
        SystemClock.sleep(600)
        listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach { teclaDe(it, KeyEvent.KEYCODE_FORWARD_DEL) }
        esperar("a.txt en la papelera") { !File(origen, "a.txt").exists() }
        SystemClock.sleep(1000)
        automatizacion.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        hay("ci-destino")
        enPrincipal { assertEquals("Inicio", v.title.toString()) }
    }

    @Test fun seEligeUnaFuenteDelSistema() {
        val v = abrir()
        enPrincipal { v.abrirOpciones(PaginaInterfaz.TITULO, Barra.LISTA.titulo, "Fuente") }
        esperar("las fuentes del sistema") { enPrincipal { Fuentes.sistema } != null }
        val fuentes = enPrincipal { Fuentes.sistema!! }
        assertTrue("$fuentes", fuentes.size > 1 && fuentes.any { it.nombre == "Dancing Script" })
        val elegida = fuentes.first { it.nombre == "Dancing Script" }
        SystemClock.sleep(700)
        capturar("fuentes")
        enPrincipal {
            opciones(v)!!.window!!.decorView.buscar { it is TextView && it.text == elegida.nombre }!!.performClick()
            assertEquals(elegida, Opciones.ajuste(Barra.LISTA).fuente)
        }
        SystemClock.sleep(1500)
        capturar("letra-del-sistema")
        enPrincipal {
            val nombre = lista(v).buscar { it is TextView && it.text == "a.txt" } as TextView
            assertEquals(Fuentes.tipografia(elegida), nombre.typeface)
        }
    }

    @Test fun loQueYaNoEstaSeCambiaPorLaPaginaDeInicio() {
        enPrincipal {
            Opciones.sesion = Sesion.escribir(Pestana(Elemento("/storage/0000-0000/Fotos", "Fotos", esCarpeta = true)))
        }
        abrirDesdeIcono()
        ventanaEn("Inicio")
        assertTrue("Lo explica", seLee("«Fotos» ya no está disponible"))
    }

    @Test fun cerrarTodasLasVentanasRecuerdaLaUltima() {
        abrirEn(origen)
        esperar("la primera") { ventana(origen)?.hasWindowFocus() == true }
        SystemClock.sleep(1000)
        abrirEn(destino, "-f 0x18080000")
        esperar("la segunda") { ventana(destino)?.hasWindowFocus() == true }
        SystemClock.sleep(1500)
        val v = ventana(destino)!!
        clic(centro(enPrincipal { v.window.decorView.buscar { it.contentDescription == "Cerrar todas las ventanas" }!! }), MotionEvent.BUTTON_PRIMARY)
        esperar("ninguna") { enPrincipal { MainActivity.abiertas.isEmpty() } }
        SystemClock.sleep(1500)
        abrirDesdeIcono()
        ventanaEn("ci-destino")
    }

    // ---- Ayudas ----

    private fun abrir(): MainActivity {
        File(origen, "b.txt").writeText("hola")
        File(origen, "carpeta").mkdirs()
        abrirEn(origen)
        val v = ventanaEn("ci-origen")
        esperar("tres elementos") { enPrincipal { lista(v).count } == 3 }
        return v
    }

    private fun ventanaEn(titulo: String): MainActivity {
        esperar("ventana en $titulo") {
            enPrincipal { MainActivity.visibles.singleOrNull()?.let { it.hasWindowFocus() && it.title.toString() == titulo } } == true
        }
        SystemClock.sleep(1500)
        return enPrincipal { MainActivity.visibles.single() }
    }

    private fun lista(v: MainActivity) = v.window.decorView.buscar { it.contentDescription == "Lista de archivos" } as GridView
    private fun panel(v: MainActivity) = v.window.decorView.buscar { it.contentDescription == "Panel de navegación" && it is PanelNavegacion }!!
    private fun pagina(v: MainActivity) = v.window.decorView.buscar { it is PaginaInicio }!!
    private fun entrada(v: MainActivity, nombre: String) = enPrincipal { panel(v).buscar { it.contentDescription == nombre }!! }
    private fun casilla(v: MainActivity, nombre: String) = enPrincipal { lista(v).buscar { it.contentDescription == nombre && it.width > 0 }!! }

    private fun seLee(texto: String) =
        automatizacion.windows.any { it.root?.findAccessibilityNodeInfosByText(texto).orEmpty().isNotEmpty() }

    private fun clic(punto: Pair<Float, Float>, boton: Int) {
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, punto, inicio, raton = true, botones = boton)
        SystemClock.sleep(60)
        puntero(MotionEvent.ACTION_UP, punto, inicio, raton = true, botones = 0)
    }

    private fun comprobarTextos(raiz: View, donde: String) {
        if (!raiz.isShown) return
        val lineas = (raiz as? TextView)?.layout
        if (lineas != null) {
            val cortado = (0 until lineas.lineCount).any { lineas.getEllipsisCount(it) > 0 }
            assertFalse("$donde: «${raiz.text}» sale cortado", cortado)
        }
        if (raiz is android.view.ViewGroup) for (i in 0 until raiz.childCount) comprobarTextos(raiz.getChildAt(i), donde)
    }
}
