package app.explorador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class RespaldoTest {
    @Test fun loGuardadoVuelveIgual() {
        val datos = mapOf("a" to "con\ttabulador\\n, barra \\ y\nsalto ñ 📁", "b" to true, "c" to -5, "vacía" to "")
        assertEquals(datos, Respaldo.leer(Respaldo.escribir(datos)))
        assertEquals("Con los finales de línea de Windows", mapOf("b" to true), Respaldo.leer(Respaldo.escribir(mapOf("b" to true)).replace("\n", "\r\n")))
    }

    @Test fun loDelMomentoNoSeLleva() {
        assertEquals(mapOf("b" to true), Respaldo.leer(Respaldo.escribir(mapOf("sesion" to "x", "b" to true))))
        assertEquals("Ni aunque venga en el archivo", mapOf("b" to true), Respaldo.leer(Respaldo.escribir(mapOf("b" to true)) + "sesion\ts\tx\n"))
    }

    @Test fun loQueNoEsUnRespaldoSeRechaza() {
        val bueno = Respaldo.escribir(mapOf("b" to true))
        for (malo in listOf("", "hola", "$bueno\nsuelto", bueno + "x\ti\tdoce\n", bueno + "x\tz\t1\n")) {
            assertThrows(malo, IOException::class.java) { Respaldo.leer(malo) }
        }
    }

    @Test fun elAspectoDeLasCarpetasSeGuardaYLasSigue() {
        val todos = mapOf("/a/b" to Aspecto(0xFF112233.toInt(), "🎵;x"), "/a/b/c" to Aspecto(simbolo = "ic_casa"), "/otra" to Aspecto(color = 0xFF000001.toInt()))
        assertEquals(todos, Aspecto.leerTodos(Aspecto.escribir(todos)))
        assertEquals(emptyMap<String, Aspecto>(), Aspecto.leerTodos(null))
        val movido = Cambio.Movido(Elemento("/z/nueva", "nueva", true), Elemento("/a", "a", true), "b")
        assertEquals(setOf("/z/nueva", "/z/nueva/c", "/otra"), Aspecto.seguir(todos, movido).keys)
    }

    @Test fun losTemasPropiosSeGuardan() {
        val mio = TemaConNombre("Mío\t1", ColorTema.ACENTO.con(Tema.OSCURO, 0xFF123456.toInt()))
        assertEquals(listOf(mio), Temas.leer(Temas.escribir(listOf(mio))))
        assertEquals(mio.tema, Temas.buscar("Mío\t1", oscuro = true, listOf(mio)))
        assertEquals("Uno oscuro no vale para el modo claro", Tema.CLARO, Temas.buscar("Mío\t1", oscuro = false, listOf(mio)))
        assertEquals("Lo que no se entiende es como siempre", listOf(TemaConNombre("x", Tema.CLARO)), Temas.leer("x\tclaro\tACENTO=zz\tNADA=#112233\n\n"))
        assertEquals(null, Temas.leerColor("-12345"))
    }
}
