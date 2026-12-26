package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendientesTest {
    private val destino = Elemento("/sd/Fotos", "Fotos", esCarpeta = true)
    private val raro = Elemento("/a/con\ttabulador\ny línea.txt", "con\ttabulador\ny línea.txt", esCarpeta = false)
    private val carpeta = Elemento("/a/viaje", "viaje", esCarpeta = true)

    @Test fun loQueFaltaEsLoQueNoSeHaApuntadoComoHecho() {
        val escrito = Pendiente("x", listOf(raro, carpeta), destino, mover = true, motivo = null).escribir()
        val todo = Pendiente.leer("x", escrito)!!
        assertEquals(listOf(raro, carpeta), todo.origenes)
        assertEquals(listOf(raro.nombre, "viaje"), todo.origenes.map { it.nombre })
        assertEquals(listOf(false, true), todo.origenes.map { it.esCarpeta })
        assertEquals(destino, todo.destino)
        assertTrue(todo.mover)
        assertNull(todo.motivo)
        assertEquals(listOf(carpeta), Pendiente.leer("x", escrito + Pendiente.linea("H", raro.id))!!.origenes)
        assertNull("Ya está todo", Pendiente.leer("x", escrito + Pendiente.linea("H", raro.id) + Pendiente.linea("H", carpeta.id)))
    }

    @Test fun siSeCortaAlEscribirCuentaLoAnterior() {
        val escrito = Pendiente("x", listOf(raro, carpeta), destino, mover = false, motivo = "no queda espacio").escribir()
        val leido = Pendiente.leer("x", escrito + "H\t/a/via")!!
        assertEquals(2, leido.origenes.size)
        assertEquals("no queda espacio", leido.motivo)
        assertNull(Pendiente.leer("x", ""))
        assertNull(Pendiente.leer("x", "cualquier cosa\n"))
    }

    @Test fun losFallosSeJuntanPorCarpetaYSinLosQueNoTienenRemedio() {
        val otra = Elemento("/sd/Otra", "Otra", esCarpeta = true)
        val juntos = Pendientes.de(
            listOf(Fallo(raro, "uno", destino), Fallo(carpeta, "dos", destino), Fallo(raro, "tres", otra), Fallo(carpeta, "nunca")), mover = false,
        )
        assertEquals(listOf(destino, otra), juntos.map { it.destino })
        assertEquals(listOf("por varios motivos", "tres"), juntos.map { it.motivo })
    }
}
