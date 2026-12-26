package app.explorador

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ControlesTest {
    @Test fun elTiempoEntreToquesEsJustoElElegido() {
        fun segundo(espera: Int, dura: Int, tiempo: Int) = DosToques().run {
            esElSegundo("a", 1000, 1080, tiempo)
            esElSegundo("a", 1080L + espera, 1080L + espera + dura, tiempo)
        }
        for (tiempo in listOf(150, 300, 900)) {
            assertEquals(true, segundo(tiempo - 1, 50, tiempo))
            assertEquals("Da igual lo que dure el segundo", true, segundo(tiempo - 1, 350, tiempo))
            assertEquals(false, segundo(tiempo, 50, tiempo))
        }
        val toques = DosToques()
        assertEquals(false, toques.esElSegundo("a", 0, 10, 300))
        assertEquals("Sobre otra cosa", false, toques.esElSegundo("b", 100, 110, 300))
        assertEquals(true, toques.esElSegundo("b", 200, 210, 300))
        assertEquals("El tercero vuelve a ser el primero", false, toques.esElSegundo("b", 300, 310, 300))
    }

    @Test fun soloSeEsperaAlSegundoToqueSiHaceOtraCosa() {
        val abre = Gestos(toque = AccionGesto.ABRIR)
        assertEquals(true, abre.copy(doble = AccionGesto.MENU).esperaAlSegundo)
        assertEquals(false, abre.copy(doble = AccionGesto.ABRIR).esperaAlSegundo)
        assertEquals(false, abre.copy(doble = AccionGesto.NADA).esperaAlSegundo)
        assertEquals(false, Gestos(doble = AccionGesto.MENU).esperaAlSegundo)
    }

    @Test fun deFabricaCadaCombinacionHaceUnaSolaCosa() {
        val todas = AccionTecla.entries.flatMap { it.normales.toList() }
        assertEquals(todas.size, todas.toSet().size)
    }

    @Test fun cambiarUnAtajoSeLoQuitaAlQueLoTenia() {
        val ctrlC = Atajo(KeyEvent.KEYCODE_C, ctrl = true)
        val atajos = Atajos().poner(AccionTecla.VISTA_DOBLE, ctrlC)
        assertEquals(AccionTecla.VISTA_DOBLE, atajos.accion(ctrlC))
        assertEquals(emptyList<Atajo>(), atajos.de(AccionTecla.COPIAR))
        assertNull(atajos.poner(AccionTecla.VISTA_DOBLE, null).accion(ctrlC))
    }

    @Test fun quitarUnoDeDosDejaElOtro() {
        val atajos = Atajos().poner(AccionTecla.PANEL, Atajo(KeyEvent.KEYCODE_L, ctrl = true))
        assertEquals(listOf(Atajo(KeyEvent.KEYCODE_D, alt = true)), atajos.de(AccionTecla.DIRECCION))
    }

    @Test fun losAtajosGuardadosVuelvenIguales() {
        val atajos = Atajos().poner(AccionTecla.PANEL, Atajo(KeyEvent.KEYCODE_F9, mayus = true)).poner(AccionTecla.COPIAR, null)
        val leidos = Atajos().leer(atajos.escribir())
        AccionTecla.entries.forEach { assertEquals(it.name, atajos.de(it), leidos.de(it)) }
        val visor = AtajosVisor().poner(AccionVisor.SONIDO, Atajo(KeyEvent.KEYCODE_K))
        assertEquals(listOf(Atajo(KeyEvent.KEYCODE_SPACE)), AtajosVisor().leer(visor.escribir()).de(AccionVisor.MARCHA))
        assertEquals(AccionVisor.SONIDO, visor.accion(Atajo(KeyEvent.KEYCODE_K)))
        val delVisor = AccionVisor.entries.flatMap { it.normales.toList() }
        assertEquals("Ninguna repetida", delVisor.size, delVisor.toSet().size)
        assertEquals(AccionTecla.COPIAR.normales.toList(), Atajos().leer(null).de(AccionTecla.COPIAR))
        assertEquals(AccionTecla.COPIAR.normales.toList(), Atajos().leer("NADA=1:c|basura").de(AccionTecla.COPIAR))
    }

    @Test fun nombresDeLasCombinaciones() {
        assertEquals("Ctrl + Mayús + N", Atajo(KeyEvent.KEYCODE_N, ctrl = true, mayus = true).nombre)
        assertEquals("Alt + Flecha arriba", Atajo(KeyEvent.KEYCODE_DPAD_UP, alt = true).nombre)
        assertEquals("F5", Atajo(KeyEvent.KEYCODE_F5).nombre)
    }

    @Test fun losGestosGuardadosVuelvenIguales() {
        for (puntero in Puntero.entries) {
            val gestos = Gestos.normal(puntero).copy(doble = AccionGesto.PROPIEDADES, tiempoDoble = 500, alAcercar = false)
            assertEquals(gestos, Gestos.leer(puntero, gestos.escribir()))
            assertEquals(Gestos.normal(puntero), Gestos.leer(puntero, "roto"))
        }
    }

    @Test fun losValoresImposiblesSeCorrigen() {
        val leidos = Gestos.leer(Puntero.DEDO, "ELIMINAR;ABRIR;ARRASTRAR;MENU;MENU;RECUADRO;false;true;5;99999;x")
        assertEquals("Un toque no puede eliminar", AccionGesto.SELECCIONAR, leidos.toque)
        assertEquals(Gestos.TIEMPOS_DOBLE.first, leidos.tiempoDoble)
        assertEquals(Gestos.TIEMPOS_MANTENER.last, leidos.tiempoMantener)
        assertEquals(Gestos.normal(Puntero.DEDO).distancia, leidos.distancia)
    }
}
