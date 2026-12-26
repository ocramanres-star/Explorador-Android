package app.explorador

import android.os.SystemClock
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
            emptyList(), listOf(interfaz), listOf("Menú contextual"), listOf("Al abrir la aplicación"), listOf("Cuentas y servicios"), listOf(PaginaVentanas.TITULO),
            listOf(PaginaPrivacidad.TITULO), listOf(PaginaCache.TITULO), listOf(PaginaFormas.TITULO), listOf(PaginaVisor.TITULO), listOf(PaginaVisor.TITULO, PaginaTecladoVisor.TITULO), listOf(PaginaAudio.TITULO), listOf("Tema"), listOf("Pruebas"), listOf("Controles"), listOf("Controles", "Atajos de teclado"),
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

    @Test fun alEntrarEnUnaCarpetaDeLaUnidadSeDejaLaPaginaDeInicio() {
        enPrincipal {
            Opciones.arranque = Arranque.INICIO
            Opciones.altoUnidades = 560
            val normal = Ajuste(Barra.INICIO)
            MainActivity.ajustar(normal.visibles.fold(normal.poner(Partes.UNIDAD), Ajuste::quitar))
        }
        abrirDesdeIcono()
        val v = ventanaEn("Inicio")
        fun archivos() = pagina(v).buscar { it.contentDescription == "Unidad abierta: Interno" }!!
            .buscar { it.contentDescription == "Lista de archivos" } as GridView
        fun descargas() = enPrincipal { archivos().buscar { it.contentDescription == "Download" && it.width > 0 } }
        esperar("Download en la unidad") { descargas() != null }
        SystemClock.sleep(600)
        capturar("inicio-unidad")
        // Las órdenes actúan sobre lo elegido dentro de la unidad.
        clic(centro(descargas()!!), MotionEvent.BUTTON_PRIMARY)
        esperar("Download elegida") { enPrincipal { (archivos().adapter as ListaArchivos).seleccion.elementos.map { it.nombre } } == listOf("Download") }
        assertTrue("La barra de estado lo dice", seLee("1 de "))
        SystemClock.sleep(1000)
        val sitio = centro(descargas()!!)
        repeat(2) { clic(sitio, MotionEvent.BUTTON_PRIMARY) }
        esperar("la carpeta en lugar de la página") { enPrincipal { v.title.toString() == "Download" && !pagina(v).isShown && listaPrincipal(v).count > 0 } }
        SystemClock.sleep(800)
        // «Atrás» vuelve a la página de inicio.
        clic(centro(enPrincipal { v.window.decorView.buscar { it.contentDescription == "Atrás" && it.isShown }!! }), MotionEvent.BUTTON_PRIMARY)
        esperar("de nuevo la página") { enPrincipal { v.title.toString() == "Inicio" && pagina(v).isShown } && descargas() != null }
    }

    @Test fun laBarraEnsenaTodoLoQueTienePuesto() {
        val v = abrir()
        fun seVen() = enPrincipal {
            val barra = v.window.decorView.buscar { it.contentDescription == "Barra de herramientas" }!!
            Ajuste(Barra.COMANDOS).visibles.filter { nombre ->
                barra.buscar { (it.contentDescription == nombre || (it as? TextView)?.text == nombre) && it.visibility == View.VISIBLE } != null
            }
        }
        val todas = Ajuste(Barra.COMANDOS).visibles
        assertEquals("En una carpeta no estorban", todas - Partes.DE_SU_SITIO, seVen())
        irA(v, UnidadPapelera.RAIZ)
        esperar("las de la papelera, las primeras") { seVen().take(2) == listOf("Restaurar", "Vaciar papelera") }
        capturar("herramientas-papelera")
        enPrincipal { MainActivity.ponerRecientes(listOf(Reciente(File(origen, "a.txt").path, "a.txt", 4, 0, System.currentTimeMillis()))) }
        irA(v, UnidadRecientes.raiz)
        esperar("las del historial, las primeras") { seVen().take(2) == listOf("Quitar del historial", "Limpiar historial") }
        capturar("herramientas-recientes")
        irA(v, Elemento.de(origen))
        esperar("sin ellas otra vez") { seVen() == todas - Partes.DE_SU_SITIO }
        assertEquals("De fábrica, la última", Partes.CERRAR_VENTANA, seVen().last())
        enPrincipal { MainActivity.ajustar(Opciones.ajuste(Barra.COMANDOS).moverVisible(Partes.CERRAR_VENTANA, 0)) }
        enPrincipal {
            fun izquierda(nombre: String) = v.window.decorView.buscar { it.contentDescription == nombre }!!.let { vista -> IntArray(2).also(vista::getLocationInWindow)[0] }
            v.window.decorView.buscar { it.contentDescription == "Barra de herramientas" }!!.run { measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)); layout(left, top, right, bottom) }
            assertTrue("Cambia de sitio como las demás", izquierda(Partes.CERRAR_VENTANA) < izquierda("Cortar"))
        }
        enPrincipal { MainActivity.ajustar(Opciones.ajuste(Barra.COMANDOS).quitar(Partes.CERRAR_VENTANA)) }
        assertEquals("Y se puede quitar", todas - Partes.DE_SU_SITIO - Partes.CERRAR_VENTANA, seVen())
    }

    private fun irA(v: MainActivity, sitio: Elemento) = enPrincipal {
        MainActivity::class.java.getDeclaredMethod("ir", Elemento::class.java).apply { isAccessible = true }.invoke(v, sitio)
    }

    @Test fun losBotonesLlevanSoloIconoOTambienTexto() {
        val v = abrir()
        fun botones() = mutableListOf<View>().also { lista ->
            fun mirar(vista: View) {
                if (vista is android.widget.Button || vista is android.widget.ImageButton) lista += vista
                if (vista is android.view.ViewGroup) for (i in 0 until vista.childCount) mirar(vista.getChildAt(i))
            }
            mirar(v.window.decorView.buscar { it.contentDescription == "Barra de herramientas" }!!)
        }
        for (rotulos in listOf(Rotulos.ICONO, Rotulos.TEXTO)) for (lado in listOf(Lado.ARRIBA, Lado.IZQUIERDA)) {
            enPrincipal { MainActivity.ajustar(Ajuste(Barra.COMANDOS, lado, rotulos = rotulos)) }
            SystemClock.sleep(800)
            capturar("rotulos-${rotulos.name.lowercase()}-${lado.name.lowercase()}")
            enPrincipal {
                assertTrue("$rotulos $lado", botones().isNotEmpty() && botones().all { (it is TextView) == (rotulos == Rotulos.TEXTO) })
            }
        }
    }

    @Test fun elPanelSeQuedaAbiertoEnElLadoElegido() {
        val v = abrir()
        for (lado in Lado.entries) {
            enPrincipal { MainActivity.ajustar(Ajuste(Barra.PANEL, lado)) }
            SystemClock.sleep(900)
            capturar("panel-${lado.name.lowercase()}")
            enPrincipal {
                val (x, y) = IntArray(2).also(panel(v)::getLocationInWindow).let { it[0] to it[1] }
                val (listaX, listaY) = IntArray(2).also(lista(v)::getLocationInWindow).let { it[0] to it[1] }
                val bien = when (lado) {
                    Lado.ARRIBA -> y + panel(v).height <= listaY
                    Lado.ABAJO -> y >= listaY + lista(v).height
                    Lado.IZQUIERDA -> x + panel(v).width <= listaX
                    Lado.DERECHA -> x >= listaX + lista(v).width
                }
                assertTrue("$lado: panel en $x,$y; lista en $listaX,$listaY", bien && panel(v).isShown && lista(v).height > 100)
                comprobarTextos(panel(v), "panel $lado")
            }
        }
        // Oculto de fábrica, se abre con el botón y sigue abierto al navegar por él.
        enPrincipal { MainActivity.ajustar(Ajuste(Barra.PANEL, Lado.ARRIBA, visibilidad = Visibilidad.OCULTA)) }
        SystemClock.sleep(900)
        assertFalse(enPrincipal { panel(v).isShown })
        val boton = centro(enPrincipal { v.window.decorView.buscar { it is android.widget.ImageButton && it.contentDescription == "Panel de navegación" }!! })
        clic(boton, MotionEvent.BUTTON_PRIMARY)
        esperar("abierto") { enPrincipal { panel(v).isShown } }
        SystemClock.sleep(600)
        clic(centro(entrada(v, "Descargas")), MotionEvent.BUTTON_PRIMARY)
        esperar("en Descargas") { enPrincipal { v.title.toString() } != "ci-origen" }
        SystemClock.sleep(1500)
        assertTrue("Sigue abierto", enPrincipal { panel(v).isShown })
        clic(boton, MotionEvent.BUTTON_PRIMARY)
        esperar("cerrado") { enPrincipal { !panel(v).isShown } }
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
        pulsarHerramienta(v, "Cerrar todas las ventanas")
        pulsarTexto("No cerrar")
        SystemClock.sleep(1000)
        assertEquals("Siguen las dos", 2, enPrincipal { MainActivity.abiertas.size })
        pulsarHerramienta(v, "Cerrar todas las ventanas")
        esperar("la pregunta") { seLee("¿Cerrar las ") }
        capturar("cerrar-todas")
        val boton = automatizacion.windows.firstNotNullOf { ventana ->
            ventana.root?.findAccessibilityNodeInfosByText("Cerrar todas").orEmpty().firstOrNull { it.className == "android.widget.Button" && it.text.toString().equals("Cerrar todas", ignoreCase = true) }
        }
        boton.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
        esperar("ninguna") { enPrincipal { MainActivity.abiertas.isEmpty() } }
        SystemClock.sleep(1500)
        abrirDesdeIcono()
        ventanaEn("ci-destino")
    }

    @Test fun lasHerramientasDeLosPanelesSeMarcanMientrasEstanAbiertos() {
        val v = abrir()
        fun herramienta(nombre: String) = v.window.decorView.buscar { it.contentDescription == "Barra de herramientas" }!!
            .buscar { it.contentDescription == nombre || (it as? TextView)?.text == nombre }!!
        for ((nombre, barra) in listOf("Vista previa" to Barra.PREVIA, "Historial de recientes" to Barra.RECIENTES, "Vista doble" to null)) {
            fun marcada() = enPrincipal { herramienta(nombre).stateDescription == "Activado" }
            assertFalse("$nombre empieza cerrada", marcada())
            // Sin tocar su botón, como desde un menú o con el teclado.
            enPrincipal {
                if (barra != null) MainActivity.ajustar(Ajuste(barra).copy(visibilidad = Visibilidad.FIJA))
                else MainActivity::class.java.getDeclaredMethod("alternarVistaDoble").apply { isAccessible = true }.invoke(v)
            }
            esperar("$nombre marcada", ::marcada)
            SystemClock.sleep(500)
            capturar("marcada-${nombre.replace(' ', '-').lowercase()}")
            enPrincipal { herramienta(nombre).performClick() }
            esperar("$nombre cerrada") { !marcada() }
        }
        enPrincipal {
            assertTrue(!v.enDoble && listOf(Barra.PREVIA, Barra.RECIENTES).all { Opciones.ajuste(it).visibilidad == Visibilidad.OCULTA })
        }
    }

    @Test fun cerrarVentanaSoloCierraEsa() {
        abrirEn(origen)
        esperar("la primera") { ventana(origen)?.hasWindowFocus() == true }
        SystemClock.sleep(1000)
        abrirEn(destino, "-f 0x18080000")
        esperar("la segunda") { ventana(destino)?.hasWindowFocus() == true }
        SystemClock.sleep(1500)
        val v = ventana(destino)!!
        pulsarHerramienta(v, Partes.CERRAR_VENTANA)
        esperar("solo la primera") { enPrincipal { v.isDestroyed && MainActivity.abiertas.size == 1 } && ventana(origen) != null }
    }

    @Test fun conUnaCopiaEnMarchaSePreguntaAntesDeCerrar() {
        val v = abrir()
        val tarea = Tarea("Copia de prueba", conDatos = true)
        enPrincipal {
            Operaciones.lanzar(contexto, tarea, {
                while (!it.parada) SystemClock.sleep(50)
                Resultado(cancelado = true)
            }) {}
        }
        SystemClock.sleep(800)
        try {
            pulsarHerramienta(v, "Cerrar todas las ventanas")
            pulsarTexto("No cerrar")
            SystemClock.sleep(1000)
            assertTrue("Sigue abierta", enPrincipal { v in MainActivity.visibles })
            pulsarHerramienta(v, Partes.CERRAR_VENTANA)
            SystemClock.sleep(600)
            capturar("cerrar-con-copia")
            pulsarTexto("Cerrar y seguir copiando")
            esperar("cerrada") { enPrincipal { MainActivity.abiertas.isEmpty() } }
            SystemClock.sleep(1000)
            assertTrue("La copia sigue", enPrincipal { tarea in Operaciones.tareas && !tarea.parada })
            abrirEn(origen)
            val otra = ventanaEn("ci-origen")
            pulsarHerramienta(otra, "Cerrar todas las ventanas")
            pulsarTexto("Cerrar y cancelar la copia")
            esperar("cancelada y cerrada") { enPrincipal { tarea.parada && MainActivity.abiertas.isEmpty() } }
        } finally {
            tarea.cancelar()
        }
    }

    // ---- Ayudas ----

    private fun pulsarHerramienta(v: MainActivity, nombre: String) {
        val boton = enPrincipal { v.window.decorView.buscar { it.contentDescription == nombre }!! }
        // Si la barra no cabe, hay que desplazarla.
        enPrincipal { boton.requestRectangleOnScreen(android.graphics.Rect(0, 0, boton.width, boton.height), true) }
        SystemClock.sleep(300)
        clic(centro(boton), MotionEvent.BUTTON_PRIMARY)
    }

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
    private fun listaPrincipal(v: MainActivity) = v.window.decorView.buscar { it.contentDescription == "Lista de archivos" && it.isShown } as GridView
    private fun panel(v: MainActivity) = v.window.decorView.buscar { it.contentDescription == "Panel de navegación" && it is PanelNavegacion }!!
    private fun pagina(v: MainActivity) = v.window.decorView.buscar { it is PaginaInicio }!!
    private fun entrada(v: MainActivity, nombre: String) = enPrincipal { panel(v).buscar { it.contentDescription == nombre }!! }
    private fun casilla(v: MainActivity, nombre: String) = enPrincipal { lista(v).buscar { it.contentDescription == nombre && it.width > 0 }!! }

    @Test fun laVersionEstaALaVistaEnOpciones() {
        val v = abrir()
        enPrincipal { v.abrirOpciones() }
        esperar("la versión") { seLee("Versión ${Pruebas.version(contexto)}") }
        SystemClock.sleep(500)
        capturar("opciones-version")
    }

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
