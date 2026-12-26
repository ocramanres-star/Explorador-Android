package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Test

class ReglaArrastreTest {
    private fun raton(ctrl: Boolean = false, mayus: Boolean = false, misma: Boolean) =
        decidirAccion(ctrl, mayus, misma, preguntar = false)

    @Test fun sinTeclasDependeDeLaUnidad() {
        assertEquals(Accion.MOVER, raton(misma = true))
        assertEquals(Accion.COPIAR, raton(misma = false))
    }

    @Test fun lasTeclasMandanSobreLaUnidad() {
        assertEquals(Accion.COPIAR, raton(ctrl = true, misma = true))
        assertEquals(Accion.MOVER, raton(mayus = true, misma = false))
    }

    @Test fun conElDedoSePreguntaSalvoTecla() {
        assertEquals(Accion.PREGUNTAR, decidirAccion(ctrl = false, mayus = false, mismaUnidad = true, preguntar = true))
        assertEquals(Accion.COPIAR, decidirAccion(ctrl = true, mayus = false, mismaUnidad = true, preguntar = true))
    }
}
