package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PestanasTest {
    private fun p(nombre: String) = Pestana(Elemento("/$nombre", nombre, esCarpeta = true))
    private val a = p("a")
    private val b = p("b")
    private val c = p("c")
    private val d = p("d")

    /** «a [b] c | [d]»: la activa entre corchetes; la vista en la que se trabaja lleva *. */
    private fun Distribucion.dibujo() = grupos.joinToString(" | ") { grupo ->
        grupo.pestanas.joinToString(" ") { if (it === grupo.activa) "[${it.carpeta.nombre}]" else it.carpeta.nombre } +
            if (grupo === actual) "*" else ""
    }

    private fun una(vararg pestanas: Pestana, activa: Int = 0) = Distribucion(listOf(Grupo(pestanas.toList(), activa)))
    private fun dos() = Distribucion(listOf(Grupo(listOf(a, b)), Grupo(listOf(c, d))))

    @Test fun laNuevaSeAbreAlLadoDeLaActiva() {
        val v = una(a, b)
        v.abrir(c)
        assertEquals("a [c] b*", v.dibujo())
    }

    @Test fun alCerrarLaActivaPasaALaDeAlLado() {
        val v = una(a, b, c, activa = 1)
        v.quitar(b)
        assertEquals("a [c]*", v.dibujo())
        v.quitar(c)
        assertEquals("[a]*", v.dibujo())
        v.quitar(a)
        assertTrue(v.vacia)
    }

    @Test fun cerrarOtraNoCambiaLaActiva() {
        val v = una(a, b, c, activa = 1)
        v.quitar(a)
        assertEquals("[b] c*", v.dibujo())
    }

    @Test fun cambiarDeSitio() {
        val v = una(a, b, c)
        val grupo = v.grupos.single()
        v.mover(a, grupo, 3)
        assertEquals("b c [a]*", v.dibujo())
        v.mover(a, grupo, 0)
        assertEquals("[a] b c*", v.dibujo())
        v.mover(b, grupo, 2)
        assertEquals("Soltarla en su propio hueco no la mueve", "a [b] c*", v.dibujo())
    }

    @Test fun pasarALaOtraVistaLaCreaYAlVaciarseSeCierra() {
        val v = una(a, b)
        v.pasarALaOtra(b)
        assertEquals("[a] | [b]*", v.dibujo())
        v.pasarALaOtra(a)
        assertFalse(v.doble)
        assertEquals("b [a]*", v.dibujo())
    }

    @Test fun conUnaSolaPestanaLaVistaDobleAbreOtraIgual() {
        val v = una(a)
        v.pasarALaOtra(a)
        assertEquals("[a] | [a]*", v.dibujo())
        assertNotSame(v.grupos[0].activa, v.grupos[1].activa)
    }

    @Test fun cerrarLaVistaDobleConservaTodasLasPestanas() {
        val v = dos()
        v.enfocar(v.grupos[1])
        v.juntar()
        assertEquals("a b [c] d*", v.dibujo())
    }

    @Test fun abrirEnLaOtraVista() {
        val v = una(a, b)
        v.abrir(c, enLaOtra = true)
        assertEquals("[a] b | [c]*", v.dibujo())
        v.abrir(d, enLaOtra = true)
        assertEquals("a [d] b* | [c]", v.dibujo())
    }

    @Test fun quitarLaUltimaDeUnaVistaDejaLaOtra() {
        val v = dos()
        v.quitar(a)
        v.quitar(b)
        assertEquals("[c] d*", v.dibujo())
    }

    @Test fun moverEntreVistasEnUnHuecoConcreto() {
        val v = dos()
        v.mover(a, v.grupos[1], 1)
        assertEquals("[b] | c [a] d*", v.dibujo())
    }

    @Test fun recorrerlasDaLaVuelta() {
        val grupo = Grupo(listOf(a, b, c))
        grupo.siguiente(-1)
        assertEquals(c, grupo.activa)
        grupo.siguiente(1)
        assertEquals(a, grupo.activa)
    }

    @Test fun recibirUnaPestanaDeOtraVentana() {
        val v = una(a)
        v.mover(b, v.actual, 0)
        assertEquals("[b] a*", v.dibujo())
    }
}
