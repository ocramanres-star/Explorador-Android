package app.explorador

import android.os.SystemClock
import android.widget.GridView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** El color y el símbolo de las carpetas, y guardar y restaurar las opciones. */
@RunWith(AndroidJUnit4::class)
class PersonalizarEnPantallaTest : PruebaConVentanas() {
    @Test fun unaCarpetaCambiaDeColorYDeSimbolo() {
        val carpeta = File(origen, "viajes").apply { mkdirs() }
        val v = unaVentana(2)
        enPrincipal { DialogoAspecto.abrir(v, Piezas(v, Tema.actual(v)), listOf(Elemento.de(carpeta))) }
        pulsarTexto("Azul")
        pulsarTexto("Cámara")
        SystemClock.sleep(500)
        capturar("aspecto-dialogo")
        pulsarTexto("Aceptar")
        val azul = Aspecto.COLORES.first { it.first == "Azul" }.second
        esperar("el aspecto") { enPrincipal { Opciones.aspectos } == mapOf(carpeta.path to Aspecto(azul, "ic_camara")) }
        SystemClock.sleep(500)
        capturar("aspecto-lista")
        // Al cambiar de nombre desde la app, lo conserva.
        enPrincipal {
            val lista = (v.window.decorView.buscar { it.contentDescription == "Lista de archivos" } as GridView).adapter as ListaArchivos
            lista.seleccion.solo(lista.archivos.first { it.nombre == "viajes" })
            lista.avisarSeleccion()
            MainActivity::class.java.getDeclaredMethod("renombrar").apply { isAccessible = true }.invoke(v)
        }
        SystemClock.sleep(1000)
        automatizacion.windows.firstNotNullOf { it.root?.findAccessibilityNodeInfosByText("Nombre")?.firstOrNull { nodo -> nodo.isEditable } }
            .performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
                putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "verano")
            })
        SystemClock.sleep(300)
        pulsarTexto(Dialogos.RENOMBRAR)
        esperar("el nombre nuevo") { File(origen, "verano").exists() }
        esperar("con su aspecto") { enPrincipal { Opciones.aspectos.keys } == setOf(File(origen, "verano").path) }
    }

    @Test fun variosCambianDeExtensionSiSePide() {
        File(origen, "b.log").writeText("b")
        val v = unaVentana(2)
        enPrincipal {
            listOf("seleccionarTodo", "renombrar").forEach { orden ->
                MainActivity::class.java.getDeclaredMethod(orden).apply { isAccessible = true }.invoke(v)
            }
        }
        pulsarTexto("Cambiar también la extensión")
        SystemClock.sleep(500)
        capturar("cambiar-extension")
        fun escribir(campo: String, texto: String) = automatizacion.windows
            .firstNotNullOf { it.root?.findAccessibilityNodeInfosByText(campo)?.firstOrNull { nodo -> nodo.isEditable && nodo.contentDescription == campo } }
            .performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
                putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, texto)
            })
        escribir("Extensión", "md")
        escribir("Nombre", "")
        SystemClock.sleep(300)
        pulsarTexto(Dialogos.RENOMBRAR)
        esperar("las extensiones nuevas") { origen.list()!!.toSet() == setOf("a.md", "b.md") }
    }

    @Test fun lasOpcionesSeGuardanYSeRestauranConLasMismasPestanas() {
        descargas.listFiles().orEmpty().filter { it.extension == Respaldo.EXTENSION }.forEach { it.delete() }
        val v = unaVentana(1)
        enPrincipal {
            MainActivity.ajustar(Opciones.ajuste(Barra.COMANDOS).quitar("Copiar"))
            Opciones.saltoVideo = 25
            v.guardarOpciones {}
        }
        esperar("el archivo") { descargas.listFiles().orEmpty().any { it.extension == Respaldo.EXTENSION && it.length() > 0 } }
        val guardado = descargas.listFiles().orEmpty().first { it.extension == Respaldo.EXTENSION }
        enPrincipal {
            MainActivity.ajustar(Ajuste(Barra.COMANDOS))
            Opciones.saltoVideo = 5
            v.abrir(Elemento.de(guardado))
        }
        pulsarTexto("Restaurar")
        esperar("las opciones de antes") { enPrincipal { Opciones.saltoVideo == 25 && "Copiar" in Opciones.ajuste(Barra.COMANDOS).quitadas } }
        esperar("la ventana hecha de nuevo, en la misma carpeta") {
            enPrincipal { MainActivity.visibles.singleOrNull()?.let { it !== v && it.title == "ci-origen" && it.hasWindowFocus() } } == true
        }
        enPrincipal {
            val nueva = MainActivity.visibles.single()
            assertTrue("Sin el botón quitado", nueva.window.decorView.buscar { it.contentDescription == "Barra de herramientas" }!!.buscar { it.contentDescription == "Copiar" } == null)
        }
        // Un archivo que no entiende no cambia nada.
        val error = runCatching { enPrincipal { Opciones.restaurar(mapOf("saltoVideo" to "veinte")) } }.exceptionOrNull()
        assertTrue("$error", error is java.io.IOException)
        assertEquals(25, enPrincipal { Opciones.saltoVideo })
        guardado.delete()
    }

    @Test fun unTemaPropioSeVeAlMomentoYLasOpcionesSiguenAbiertas() {
        val v = unaVentana(1)
        val antes = enPrincipal { Tema.actual(v) }
        enPrincipal { v.abrirOpciones(PaginaTema.TITULO) }
        pulsarTexto("Crear uno a partir del de ahora")
        esperar("el editor") { rutaOpciones(v) == listOf(PaginaTema.TITULO, "Mi tema") }
        SystemClock.sleep(500)
        capturar("tema-editor")
        pulsarTexto("Destacado")
        SystemClock.sleep(800)
        capturar("tema-color")
        automatizacion.windows.firstNotNullOf { it.root?.findAccessibilityNodeInfosByText("Código del color")?.firstOrNull { nodo -> nodo.isEditable } }
            .performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
                putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "#B00020")
            })
        SystemClock.sleep(300)
        pulsarTexto("Aceptar")
        esperar("la ventana repintada, con las opciones en su sitio") {
            enPrincipal { MainActivity.abiertas.singleOrNull()?.let { it !== v && rutaOpciones(it) == listOf(PaginaTema.TITULO, "Mi tema") } } == true
        }
        assertEquals(antes.copy(acento = 0xFFB00020.toInt()), enPrincipal { Tema.actual(MainActivity.abiertas.single()) })
        SystemClock.sleep(800)
        capturar("tema-propio")
    }

    private fun unaVentana(archivos: Int): MainActivity {
        abrirEn(origen)
        esperar("ventana con $archivos elementos") {
            enPrincipal {
                MainActivity.visibles.singleOrNull()?.takeIf { it.hasWindowFocus() }
                    ?.let { (it.window.decorView.buscar { vista -> vista.contentDescription == "Lista de archivos" } as GridView).count }
            } == archivos
        }
        SystemClock.sleep(1500)
        return enPrincipal { MainActivity.visibles.single() }
    }
}
