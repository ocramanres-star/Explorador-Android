package app.explorador

import android.os.SystemClock
import android.widget.GridView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Cambiar el nombre a muchos y el análisis del espacio. */
@RunWith(AndroidJUnit4::class)
class LoteYEspacioTest : PruebaConVentanas() {
    @Test fun cambiaElNombreAVariosConNumeroYLoDeshace() {
        listOf("b.txt", "c.txt").forEach { File(origen, it).writeText(it) }
        val v = unaVentana(3)
        enPrincipal { llamar(v, "seleccionarTodo") }
        enPrincipal { llamar(v, "renombrar") }
        pulsarTexto(Dialogos.MAS)
        SystemClock.sleep(1000)
        pulsarTexto("+ Número")
        capturar("nombres-en-lote")
        pulsarTexto(Dialogos.RENOMBRAR)
        esperar("los nombres nuevos: ${origen.list()?.toList()}") { origen.list()!!.toSet() == setOf("a1.txt", "b2.txt", "c3.txt") || origen.list()!!.toSet() == setOf("1a.txt", "2b.txt", "3c.txt") }
        SystemClock.sleep(500)
        enPrincipal { MainActivity::class.java.getDeclaredMethod("deshacer", Boolean::class.javaPrimitiveType).apply { isAccessible = true }.invoke(v, false) }
        esperar("los de antes") { origen.list()!!.toSet() == setOf("a.txt", "b.txt", "c.txt") }
    }

    @Test fun encuentraLosRepetidosYEliminaLosQueSobran() {
        File(origen, "a.txt").setLastModified(1_600_000_000_000)
        File(origen, "copia").mkdirs()
        File(origen, "copia/otra.txt").writeText("hola")
        File(origen, "grande.bin").writeBytes(ByteArray(300_000))
        val v = unaVentana(3)
        enPrincipal { MainActivity::class.java.getDeclaredMethod("analizar", Elemento::class.java).apply { isAccessible = true }.invoke(v, Elemento.de(origen)) }
        esperarTexto("grande.bin")
        capturar("espacio-carpetas")
        pulsarTexto(PanelEspacio.Modo.REPETIDOS.titulo)
        esperarTexto("otra.txt")
        pulsarTexto("Marcar las que sobran")
        SystemClock.sleep(500)
        capturar("espacio-repetidos")
        val boton = automatizacion.rootInActiveWindow.findAccessibilityNodeInfosByText("Eliminar 1").first()
        boton.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
        esperarTexto("Cancelar")
        // El diálogo aún se está abriendo: si se toca ya, su botón no está todavía en su sitio.
        SystemClock.sleep(700)
        pulsarTexto("Eliminar")
        esperar("eliminada la copia") { !File(origen, "copia/otra.txt").exists() }
        assertTrue("Se queda la más antigua", File(origen, "a.txt").exists())
        esperarTexto("No hay archivos repetidos.")
        assertEquals("hola", File(origen, "a.txt").readText())
    }

    private fun esperarTexto(texto: String) = esperar("«$texto»") {
        automatizacion.rootInActiveWindow?.findAccessibilityNodeInfosByText(texto).orEmpty().isNotEmpty()
    }

    private fun llamar(v: MainActivity, nombre: String) {
        MainActivity::class.java.getDeclaredMethod(nombre).apply { isAccessible = true }.invoke(v)
    }

    private fun unaVentana(archivos: Int): MainActivity {
        abrirEn(origen)
        esperar("ventana con $archivos elementos") {
            enPrincipal {
                MainActivity.visibles.singleOrNull()?.window?.decorView?.buscar { it.contentDescription == "Lista de archivos" }?.let { (it as GridView).count }
            } == archivos
        }
        SystemClock.sleep(1000)
        return enPrincipal { MainActivity.visibles.single() }
    }
}
