package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VigiaVideoTest {
    /** El segundo en el que se da por parado, o null si no ocurre. */
    private fun parado(enMarcha: (Int) -> Boolean = { true }, posicion: (Int) -> Long, enviadas: (Int) -> Int, vistas: (Int) -> Int): Int? {
        val vigia = VigiaVideo()
        return (0..60).firstOrNull { vigia.revisar(it * 1000L, enMarcha(it), posicion(it), enviadas(it), vistas(it)) }
    }

    @Test fun unVideoNormalNoSePara() = assertNull(parado(posicion = { it * 1000L }, enviadas = { it * 25 }, vistas = { it * 25 }))

    @Test fun elSonidoAvanzaPeroSoloSeVeLaPrimeraImagen() =
        assertEquals(6, parado(posicion = { it * 1000L }, enviadas = { it * 25 }, vistas = { 1 }))

    @Test fun niSiquieraAvanza() = assertEquals(6, parado(posicion = { 0L }, enviadas = { 4 }, vistas = { 1 }))

    @Test fun sePuedeDejarEnPausa() = assertNull(parado(enMarcha = { false }, posicion = { 0L }, enviadas = { 30 }, vistas = { 1 }))

    @Test fun despuesDeUnaPausaSeVuelveAContar() =
        assertEquals(16, parado(enMarcha = { it >= 10 }, posicion = { 0L }, enviadas = { 4 }, vistas = { 1 }))

    @Test fun unaSolaImagenConSonidoEsNormal() = assertNull(parado(posicion = { it * 1000L }, enviadas = { 1 }, vistas = { 1 }))
}
