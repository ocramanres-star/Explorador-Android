package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InterfazTest {
    @Test fun lasHerramientasDeLaPapeleraYDeRecientesVanDelanteYNoSeQuitan() {
        // Como se guardaba hasta la 0.14.0: por en medio, y con una quitada.
        val deAntes = Ajuste(Barra.COMANDOS).copy(
            orden = listOf("Ver", "Cortar", "Limpiar historial", "Restaurar", "Copiar"), quitadas = setOf("Limpiar historial", "Cortar"),
        ).escribir()
        val leida = Ajuste.leer(Barra.COMANDOS, deAntes)
        assertEquals(Partes.DE_SU_SITIO, leida.visibles.take(4).toSet())
        assertEquals("Lo que solo está si se añade tampoco aparece", setOf("Cortar", Partes.IMPRIMIR), leida.quitadas)
        assertEquals(leida, leida.quitar("Restaurar"))
        assertEquals("Lo nuevo no se cuela en medio de lo ya ordenado", Partes.CERRAR_VENTANA, leida.orden.last())
    }

    @Test fun loGuardadoVuelveIgual() {
        for (barra in Barra.entries) for (lado in barra.lados) {
            val ajuste = Ajuste(barra, lado, visibilidad = Visibilidad.AL_PASAR).conGrosor(Ajuste(barra, lado).grosores.last)
                .let { ajuste -> barra.grupos.firstOrNull()?.let { ajuste.mover(it.partes.last(), 0) } ?: ajuste }
            assertEquals(ajuste, Ajuste.leer(barra, ajuste.escribir()))
        }
        assertEquals(Ajuste(Barra.COMANDOS), Ajuste.leer(Barra.COMANDOS, Ajuste(Barra.COMANDOS).escribir()))
    }

    @Test fun loQueNoSeEntiendeTomaSuValorNormal() {
        val normal = Ajuste(Barra.PANEL)
        assertEquals(normal, Ajuste.leer(Barra.PANEL, null))
        assertEquals(normal, Ajuste.leer(Barra.PANEL, "cualquier cosa"))
        assertEquals("La lista no se cambia de sitio", Ajuste(Barra.LISTA), Ajuste.leer(Barra.LISTA, "ABAJO;;;x;NADA;"))
    }

    @Test fun losElementosQueFaltanVanDetrasDelQueLosPrecede() {
        val guardado = "ABAJO;44;;20;FIJA;Espacio libre,Ya no existe,Número de elementos,Número de elementos"
        assertEquals(listOf("Espacio libre", "Número de elementos", "Quitar selección"), Ajuste.leer(Barra.ESTADO, guardado).orden)
    }

    @Test fun loQuitadoConservaSuSitioYLaLetraSeGuarda() {
        val barra = Ajuste(Barra.COMANDOS).quitar("Cortar").quitar("Copiar").copy(fuente = Fuente.REMATES, letra = 20)
        assertEquals(barra, Ajuste.leer(Barra.COMANDOS, barra.escribir()))
        assertEquals(listOf("Nueva carpeta", "Pegar"), (barra.visibles - Partes.DE_SU_SITIO).take(2))
        assertEquals(Ajuste(Barra.COMANDOS).visibles, barra.poner("Cortar").poner("Copiar").visibles)
        // Entre lo que se ve, «Pegar» pasa a ser lo primero; lo quitado no cuenta.
        assertEquals(listOf("Pegar", "Nueva carpeta", "Cambiar nombre"), (barra.moverVisible("Pegar", 0).visibles - Partes.DE_SU_SITIO).take(3))
        assertEquals("Pegar", barra.moverVisible("Pegar", 99).visibles.last())
        assertTrue("La letra grande cabe", barra.copy(letra = 28).grosor() >= 60)
        assertEquals("Sin pestañas no hay barra", Ajuste(Barra.PESTANAS), Ajuste(Barra.PESTANAS).quitar(Partes.PESTANAS))
        for (centro in listOf(Barra.LISTA, Barra.INICIO)) {
            val ajuste = Ajuste(centro).conIconos(40).copy(letra = 12)
            assertEquals(ajuste, Ajuste.leer(centro, ajuste.escribir()))
        }
    }

    @Test fun loGuardadoPorLaVersionAnteriorSigueValiendo() {
        val antes = "DERECHA;;300;24;AL_PASAR;Este dispositivo,Acceso rápido,Almacenamiento externo"
        val leido = Ajuste.leer(Barra.PANEL, antes)
        assertEquals(Ajuste(Barra.PANEL, Lado.DERECHA).conGrosor(300).lado, leido.lado)
        assertEquals(300, leido.grosor())
        assertEquals(listOf(Partes.INICIO, Partes.RECIENTES, Partes.DISPOSITIVO, Partes.FAVORITOS, Partes.EXTERNO), leido.visibles)
        assertEquals(Ajuste.LETRA, leido.letra)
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

    @Test fun lasFuentesDelSistemaSeGuardanYLasDeAntesSeEntienden() {
        val propia = Fuente("Dancing Script", archivo = "/system/fonts/DancingScript-Regular.ttf", indice = 2)
        for (fuente in Fuente.DE_ANDROID + propia) {
            val ajuste = Ajuste(Barra.LISTA).copy(fuente = fuente)
            assertEquals(ajuste, Ajuste.leer(Barra.LISTA, ajuste.escribir()))
        }
        assertEquals("Así se guardaba en la 0.9.0", Fuente.REMATES, Fuente.leer("REMATES"))
        assertEquals(Fuente.NORMAL, Fuente.leer("no existe"))
    }

    @Test fun losRotulosSeGuardanYALosLadosLesHaceSitio() {
        val conTexto = Ajuste(Barra.COMANDOS, Lado.IZQUIERDA, rotulos = Rotulos.TEXTO)
        assertEquals(conTexto, Ajuste.leer(Barra.COMANDOS, conTexto.escribir()))
        assertTrue(conTexto.grosor() >= Ajuste.CON_NOMBRE && conTexto.conGrosor(60).grosor() >= Ajuste.CON_NOMBRE)
        assertEquals(60, conTexto.copy(rotulos = Rotulos.ICONO).conGrosor(60).grosor())
        // Lo que guardaba la 0.11.1 no los llevaba.
        val deAntes = Ajuste(Barra.COMANDOS, Lado.ABAJO).escribir().substringBeforeLast(";")
        assertEquals(Ajuste(Barra.COMANDOS, Lado.ABAJO), Ajuste.leer(Barra.COMANDOS, deAntes))
    }

    @Test fun laUnidadAbiertaSoloEstaSiSeAnade() {
        val normal = Ajuste(Barra.INICIO)
        assertTrue(Partes.UNIDAD !in normal.visibles)
        val puesta = normal.poner(Partes.UNIDAD)
        assertEquals(puesta, Ajuste.leer(Barra.INICIO, puesta.escribir()))
        assertTrue(Partes.UNIDAD in Ajuste.leer(Barra.INICIO, puesta.escribir()).visibles)
        // Lo guardado antes de que existiera no la enciende.
        val deAntes = normal.escribir().replace(",${Partes.UNIDAD}", "").replace(";${Partes.UNIDAD};", ";;")
        assertEquals(normal.visibles, Ajuste.leer(Barra.INICIO, deAntes).visibles)
    }
}
