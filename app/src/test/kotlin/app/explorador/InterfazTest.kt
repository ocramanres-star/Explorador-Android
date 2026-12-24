package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InterfazTest {
    @Test fun loGuardadoVuelveIgual() {
        for (barra in Barra.entries) for (lado in barra.lados) {
            val ajuste = Ajuste(barra, lado, visibilidad = Visibilidad.AL_PASAR).conGrosor(Ajuste(barra, lado).grosores.last)
                .mover(barra.grupos[0].partes.last(), 0)
            assertEquals(ajuste, Ajuste.leer(barra, ajuste.escribir()))
        }
        assertEquals(Ajuste(Barra.COMANDOS), Ajuste.leer(Barra.COMANDOS, Ajuste(Barra.COMANDOS).escribir()))
    }

    @Test fun loQueNoSeEntiendeTomaSuValorNormal() {
        val normal = Ajuste(Barra.PANEL)
        assertEquals(normal, Ajuste.leer(Barra.PANEL, null))
        assertEquals(normal, Ajuste.leer(Barra.PANEL, "cualquier cosa"))
        assertEquals("El panel no va arriba", normal, Ajuste.leer(Barra.PANEL, "ARRIBA;;;x;NADA;"))
    }

    @Test fun losElementosQueFaltanVanDetrasDelQueLosPrecede() {
        val guardado = "ABAJO;44;;20;FIJA;Espacio libre,Ya no existe,Número de elementos,Número de elementos"
        assertEquals(listOf("Espacio libre", "Número de elementos", "Quitar selección"), Ajuste.leer(Barra.ESTADO, guardado).orden)
    }

    @Test fun moverSoloCambiaSuGrupo() {
        val pestanas = Ajuste(Barra.PESTANAS).mover(Partes.CERRAR, 0)
        assertEquals(listOf(Partes.PESTANAS, Partes.PESTANA_NUEVA, Partes.CERRAR, Partes.ICONO, Partes.NOMBRE), pestanas.orden)
        assertEquals(pestanas, pestanas.mover(Partes.CERRAR, -1))
    }

    @Test fun elGrosorEsElDeSuPosicion() {
        val arriba = Ajuste(Barra.DIRECCIONES).conGrosor(70)
        val lado = arriba.copy(lado = Lado.DERECHA)
        assertEquals(Barra.DIRECCIONES.ancho, lado.grosor())
        assertEquals(200, lado.conGrosor(200).grosor())
        assertEquals(70, lado.conGrosor(200).copy(lado = Lado.ABAJO).grosor())
    }

    @Test fun laBarraCreceParaSusIconos() {
        assertTrue(Ajuste(Barra.COMANDOS).conIconos(48).grosor() >= 60)
        assertTrue(Ajuste(Barra.COMANDOS).conGrosor(36).conIconos(48).grosor() >= 60)
        assertEquals(Barra.COMANDOS.alto, Ajuste(Barra.COMANDOS).conIconos(16).grosor())
    }
}
