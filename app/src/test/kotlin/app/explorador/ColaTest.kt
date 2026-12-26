package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class ColaTest {
    private val unidad = UnidadLocal("Interno", File("/x"), extraible = false)
    private fun cancion(numero: Int) = Cancion(numero.toLong(), Elemento("/x/$numero.mp3", "$numero.mp3", esCarpeta = false), unidad)
    private fun cola(cuantas: Int, indice: Int = 0) = Cola.de((1..cuantas).map(::cancion), indice)
    private val Cola.orden get() = canciones.map { it.numero.toInt() }
    private val Cola.suena get() = actual?.numero?.toInt()

    @Test fun pasaYRepite() {
        assertEquals(2, cola(3).siguiente(Repetir.NO)?.suena)
        assertNull(cola(3, 2).siguiente(Repetir.NO))
        assertEquals(1, cola(3, 2).siguiente(Repetir.TODO)?.suena)
        assertNull(cola(3).anterior(Repetir.NO))
        assertEquals(3, cola(3).anterior(Repetir.TODO)?.suena)
        assertNull(Cola.VACIA.siguiente(Repetir.TODO))
    }

    @Test fun anadeDetrasDeLaQueSuenaOAlFinal() {
        val nuevas = listOf(cancion(8), cancion(9))
        assertEquals(listOf(1, 2, 8, 9, 3), cola(3, 1).anadir(nuevas, aContinuacion = true).orden)
        assertEquals(listOf(1, 2, 3, 8, 9), cola(3, 1).anadir(nuevas, aContinuacion = false).orden)
        val desdeCero = Cola.VACIA.anadir(nuevas, aContinuacion = true)
        assertEquals(8, desdeCero.suena)
        assertEquals(Cola.VACIA.orden, Cola.VACIA.anadir(emptyList(), aContinuacion = false).orden)
    }

    @Test fun quitarYMoverNoCambianLaQueSuena() {
        assertEquals(2, cola(3, 1).quitar(1).suena)
        assertEquals(3, cola(3, 1).quitar(2).suena)
        assertEquals("Era la última", 2, cola(3, 2).quitar(3).suena)
        assertTrue(cola(1).quitar(1).vacia)
        val movida = cola(4, 1).mover(1, 3)
        assertEquals(listOf(2, 3, 4, 1), movida.orden)
        assertEquals(2, movida.suena)
        assertEquals(listOf(1, 3, 4, 2), cola(4, 1).mover(2, 99).orden)
    }

    @Test fun mezclarEmpiezaPorLaQueSuenaYSePuedeDeshacer() {
        val mezclada = cola(20, 6).mezclar(Random(1))
        assertTrue(mezclada.mezclada)
        assertEquals(0, mezclada.indice)
        assertEquals(7, mezclada.suena)
        assertEquals((1..20).toList(), mezclada.orden.sorted())
        assertFalse(mezclada.orden.drop(1) == (1..20) - 7)
        // Lo que se añade y se quita con la cola mezclada también cuenta al ordenarla.
        val vuelta = mezclada.anadir(listOf(cancion(99)), aContinuacion = true).quitar(3).ordenar()
        assertEquals(listOf(1, 2, 4, 5, 6, 7, 99) + (8..20), vuelta.orden)
        assertEquals(7, vuelta.suena)
        assertFalse(vuelta.mezclada)
    }

    @Test fun laCurvaPasaPorSusPuntos() {
        val curva = Curva(mapOf(100 to -600, 1000 to 0, 10000 to 900))
        assertEquals(-600, curva.en(100))
        assertEquals("Fuera, la del extremo", -600, curva.en(20))
        assertEquals(900, curva.en(16000))
        assertEquals("A medio camino para el oído", 450, curva.en(3162))
        assertEquals(0, Curva(emptyMap()).en(500))
        assertEquals(curva, Curva.leer(curva.escribir()))
        assertEquals(Curva(mapOf(60 to 300)), Curva.leer("60:300,x,5:,0:9,::"))
        assertEquals(Curva(emptyMap()), Curva.leer(null))
        Ecualizacion.entries.filter { it != Ecualizacion.PROPIA }.forEach { assertEquals(it.titulo, 5, it.curva!!.puntos.size) }
    }

    @Test fun nombresDeLasFrecuencias() {
        assertEquals("60 Hz", Ecualizador.nombre(60))
        assertEquals("3,6 kHz", Ecualizador.nombre(3600))
        assertEquals("14 kHz", Ecualizador.nombre(14000))
        assertEquals(listOf("+3 dB", "0 dB", "-12 dB"), listOf(300, 0, -1200).map(Ecualizador::decibelios))
    }

    @Test fun elBrilloAclaraYOscurece() {
        fun gris(brillo: Int, valor: Int) = BrilloVisor.matriz(brillo).let { it[0] * valor + it[4] }
        assertEquals(100f, gris(0, 100), 0.01f)
        assertTrue(gris(50, 100) > 130)
        assertTrue(gris(-50, 100) < 70)
        assertTrue("No se queda en negro", gris(-100, 200) > 10)
        assertEquals("La transparencia no cambia", 1f, BrilloVisor.matriz(80)[18], 0f)
    }
}
