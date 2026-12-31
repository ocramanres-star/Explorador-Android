package app.explorador.nube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TipoNubeTest {
    private fun url(tipo: TipoNube, escrita: String) = tipo.preparar(mapOf("url" to escrita, "user" to "ana@ejemplo.com", "pass" to " clave ")).map { it["url"] }

    @Test fun completaLaDireccion() {
        assertEquals("https://ewebdav.pcloud.com", url(TipoNube.WEBDAV, " ewebdav.pcloud.com/ ").getOrThrow())
        assertEquals("https://nube.ejemplo.com/remote.php/dav/files/ana%40ejemplo.com", url(TipoNube.NEXTCLOUD, "https://nube.ejemplo.com").getOrThrow())
        assertEquals("https://nube.ejemplo.com/remote.php/dav/files/otra", url(TipoNube.NEXTCLOUD, "https://nube.ejemplo.com/remote.php/dav/files/otra/").getOrThrow())
    }

    @Test fun sinCifrarSoloDentroDeLaRed() {
        listOf("http://192.168.1.20:8080/dav", "http://nas", "http://nas.local", "http://127.0.0.1:80").forEach { assertTrue(it, url(TipoNube.WEBDAV, it).isSuccess) }
        listOf("http://nube.ejemplo.com", "http://8.8.8.8", "http://10.ejemplo.com", "ftp://nas", "https://", "una nube").forEach { assertFalse(it, url(TipoNube.WEBDAV, it).isSuccess) }
    }

    @Test fun diceLoQueFalta() {
        assertEquals("Falta: secreto de la aplicación.", TipoNube.BOX.preparar(mapOf("client_id" to "a")).exceptionOrNull()?.message)
        assertEquals(" clave ", TipoNube.WEBDAV.preparar(mapOf("url" to "a.com", "user" to "a", "pass" to " clave ")).getOrThrow()["pass"])
    }
}
