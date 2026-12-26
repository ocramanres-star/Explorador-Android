package app.explorador.red

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServidorTest {
    @Test fun entiendeLasFormasDeEscribirUnaDireccion() {
        assertEquals("nas" to "", Servidor.direccion(" nas "))
        assertEquals("nas" to "fotos", Servidor.direccion("\\\\nas\\fotos\\2024"))
        assertEquals("nas" to "Mis fotos", Servidor.direccion("smb://nas/Mis fotos"))
        assertEquals("192.168.1.20:4450" to "", Servidor.direccion("192.168.1.20:4450/"))
        assertNull(Servidor.direccion("  "))
        assertNull(Servidor.direccion("smb://"))
        assertNull(Servidor.direccion("mi servidor"))
    }

    @Test fun separaElPuerto() {
        assertEquals("nas" to 445, Servidor.puerto("nas"))
        assertEquals("nas" to 4450, Servidor.puerto("nas:4450"))
        assertEquals("fe80::1" to 445, Servidor.puerto("fe80::1"))
        assertEquals("fe80::1" to 4450, Servidor.puerto("[fe80::1]:4450"))
    }

    @Test fun seGuardaYSeLee() {
        val servidor = Servidor("k1", "El nas", "192.168.1.20", "", "OFICINA\\ana")
        assertEquals(servidor, Servidor.leer(servidor.escribir()))
        assertNull(Servidor.leer(""))
        assertNull(Servidor.leer("k1\tnas"))
    }

    @Test fun lasVecinasSonLasDemasDeSuTramo() {
        val vecinas = Buscador.vecinas("192.168.1.20")
        assertEquals(253, vecinas.size)
        assertTrue("192.168.1.1" in vecinas)
        assertFalse("192.168.1.20" in vecinas)
    }
}
