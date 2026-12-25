package app.explorador

import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Reproduce en un emulador de tablet lo que Ocram probará a mano: dos ventanas y arrastre real. */
@RunWith(AndroidJUnit4::class)
class VentanasYArrastreTest : PruebaConVentanas() {
    @Test fun elIconoAbreSiempreOtraVentana() {
        repeat(3) { n ->
            abrirDesdeIcono()
            esperar("ventana ${n + 1}") { enPrincipal { MainActivity.abiertas.size } == n + 1 }
            SystemClock.sleep(1500)
        }
        assertEquals(3, enPrincipal { MainActivity.abiertas.map { it.taskId }.toSet().size })
        capturar("icono")
    }

    @Test fun elIconoPuedeIrALaVentanaAbierta() {
        enPrincipal { Opciones.alPulsarIcono = AlPulsarIcono.ACTIVAR }
        abrirEn(origen)
        esperar("la primera") { ventana(origen)?.hasWindowFocus() == true }
        val tarea = ventana(origen)!!.taskId
        fun volver(pestanas: Int) {
            automatizacion.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
            esperar("en segundo plano") { enPrincipal { MainActivity.visibles.isEmpty() } }
            SystemClock.sleep(1500)
            abrirDesdeIcono()
            esperar("la misma ventana con $pestanas pestañas") {
                enPrincipal {
                    val v = MainActivity.visibles.singleOrNull()
                    v?.taskId == tarea && v.hasWindowFocus() && MainActivity.abiertas.size == 1 && cuantas(v) == pestanas
                }
            }
            SystemClock.sleep(1000)
            assertEquals(tarea, enPrincipal { MainActivity.visibles.single().taskId })
        }
        volver(1)
        enPrincipal { Opciones.alPulsarIcono = AlPulsarIcono.PESTANA }
        volver(2)
    }

    private fun cuantas(v: MainActivity) =
        (MainActivity::class.java.getDeclaredField("distribucion").apply { isAccessible = true }.get(v) as Distribucion).grupos.sumOf { it.pestanas.size }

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
}
