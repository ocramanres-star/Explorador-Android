package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisorTest {
    private fun archivo(nombre: String) = Elemento("/x/$nombre", nombre, esCarpeta = false)

    @Test fun abreLoQueAndroidSabeLeer() {
        listOf("a.jpg", "a.HEIC", "a.gif", "a.mp4", "a.mkv", "a.avi").forEach { assertTrue(it, Visor.puede(archivo(it))) }
        listOf("a.svg", "a.tiff", "a.pdf", "a.mp3", "jpg").forEach { assertFalse(it, Visor.puede(archivo(it))) }
        assertFalse(Visor.puede(Elemento("/x/fotos.jpg", "fotos.jpg", esCarpeta = true)))
    }

    @Test fun ajustaSinDeformar() {
        assertEquals(1000 to 500, Encuadre.ajustar(4000, 2000, 1000, 800, ampliar = false))
        assertEquals(400 to 800, Encuadre.ajustar(2000, 4000, 1000, 800, ampliar = false))
        // Una foto pequeña se queda como es; un vídeo se agranda.
        assertEquals(100 to 50, Encuadre.ajustar(100, 50, 1000, 800, ampliar = false))
        assertEquals(1000 to 500, Encuadre.ajustar(100, 50, 1000, 800, ampliar = true))
        assertEquals(1000 to 800, Encuadre.ajustar(0, 0, 1000, 800, ampliar = true))
    }

    @Test fun ampliaDebajoDelDedo() {
        val encuadre = Encuadre().apply { medir(1000, 800, 1000, 800) }
        encuadre.ampliar(2f, 200f, -100f)
        assertEquals(2f, encuadre.escala)
        // Lo que estaba en 200 sigue en 200: 200 · 2 + x.
        assertEquals(-200f, encuadre.x)
        assertEquals(100f, encuadre.y)
        encuadre.ampliar(0.1f, 0f, 0f)
        assertEquals(1f, encuadre.escala)
        assertEquals(0f, encuadre.x, 0f)
        encuadre.ampliar(1000f, 0f, 0f)
        assertEquals(Encuadre.MAYOR, encuadre.escala)
    }

    @Test fun alMoverNoDejaHuecos() {
        val encuadre = Encuadre().apply { medir(1000, 800, 1000, 300) }
        encuadre.ampliar(2f, 0f, 0f)
        encuadre.mover(5000f, 5000f)
        assertEquals(500f, encuadre.x)
        // De alto aún cabe entera: 600 de 800.
        assertEquals(0f, encuadre.y, 0.001f)
        // Al girar la pantalla, los límites son otros.
        encuadre.medir(800, 1000, 800, 240)
        assertEquals(400f, encuadre.x)
    }

    @Test fun cuentaLosToquesSeguidos() {
        val toques = Toques()
        assertEquals(1, toques.otro("izquierda", 0, 50, 300))
        assertEquals(2, toques.otro("izquierda", 349, 400, 300))
        assertEquals(3, toques.otro("izquierda", 600, 650, 300))
        assertEquals(1, toques.otro("derecha", 700, 750, 300))
        assertEquals("justo el tiempo ya es tarde", 1, toques.otro("derecha", 1050, 1100, 300))
        toques.olvidar()
        assertEquals(1, toques.otro("derecha", 1110, 1150, 300))
    }

    @Test fun cuantoMasLejosMasDeprisa() {
        val hora = 3_600_000L
        val velocidades = listOf(20f, 200f, 400f, 600f).map { velocidadAlDeslizar(it, 1000, hora) }
        assertEquals(velocidades.sorted(), velocidades)
        assertTrue(velocidades.first() < 2f)
        assertEquals(180f, velocidades.last(), 0.1f)
        assertEquals(-180f, velocidadAlDeslizar(-900f, 1000, hora), 0.1f)
        // Un vídeo corto no se acaba en un instante.
        assertEquals(5f, velocidadAlDeslizar(900f, 1000, 10_000), 0.1f)
    }

    @Test fun losBotonesSeGuardanEnSuOrden() {
        assertEquals(BotonVisor.normales, BotonVisor.leer(null))
        val puestos = listOf(BotonVisor.VELOCIDAD, BotonVisor.MARCHA)
        assertEquals(puestos, BotonVisor.leer(BotonVisor.escribir(puestos)))
        assertEquals("Se pueden quitar todos", emptyList<BotonVisor>(), BotonVisor.leer(BotonVisor.escribir(emptyList())))
        assertEquals(puestos, BotonVisor.leer("VELOCIDAD,DE_OTRA_VERSION,MARCHA,MARCHA"))
    }

    @Test fun lasVelocidadesSeLeenBien() = assertEquals(listOf("0,25×", "1×", "1,5×"), listOf(0.25f, 1f, 1.5f).map(Velocidades::nombre))
}
