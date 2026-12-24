package app.explorador

import android.os.Environment
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.explorador.mega.AlTerminar
import app.explorador.mega.CajaFuerte
import app.explorador.mega.Mega
import app.explorador.mega.UnidadMega
import nz.mega.sdk.MegaApiAndroid
import nz.mega.sdk.MegaError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Prueba el SDK de verdad contra los servidores de MEGA, sin usar ninguna cuenta: un intento de entrar
 * con datos inventados y una carpeta pública que MEGA usa en sus propias pruebas. Subir necesita cuenta.
 */
@RunWith(AndroidJUnit4::class)
class MegaTest {
    private val instrumentacion = InstrumentationRegistry.getInstrumentation()
    private val contexto = instrumentacion.targetContext

    @Test fun rechazaUnaCuentaInventada() {
        val respuesta = CompletableFuture<Mega.Rechazo?>()
        instrumentacion.runOnMainSync {
            Mega.iniciar(contexto)
            Mega.entrar("nadie-explorador@example.com", "no-es-una-clave", null) { respuesta.complete(it) }
        }
        assertEquals(Mega.Rechazo.CREDENCIALES, respuesta.get(60, TimeUnit.SECONDS))
        assertEquals(Mega.Estado.Desconectada, Mega.estado)
        assertNull("No debe guardar ninguna sesión", CajaFuerte(contexto).leer("mega-sesion"))
    }

    @Test fun listaYDescargaUnaCarpetaPublica() {
        orden("appops set ${contexto.packageName} MANAGE_EXTERNAL_STORAGE allow")
        val cache = File(contexto.cacheDir, "mega-prueba").apply { deleteRecursively(); mkdirs() }
        val api = MegaApiAndroid(null, "ExploradorAndroid", cache.path + "/")
        assertEquals("entrar", MegaError.API_OK, esperar { api.loginToFolder(CARPETA_PUBLICA, it) })
        assertEquals("leer", MegaError.API_OK, esperar { api.fetchNodes(it) })

        val mega = UnidadMega({ api })
        val archivos = generateSequence(mega.listar(mega.raiz)) { nivel ->
            nivel.filter { it.esCarpeta }.flatMap(mega::listar).ifEmpty { null }
        }.flatten().filter { !it.esCarpeta && it.tamano > 0 }.toList()
        assertTrue("La carpeta pública está vacía", archivos.isNotEmpty())
        val menor = archivos.minBy { it.tamano }
        assertEquals("MEGA", Unidades.ruta(mega, menor).first())

        val descargas = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val destino = File(descargas, "ci-mega").apply { deleteRecursively(); mkdirs() }
        val local = UnidadLocal("Interno", Environment.getExternalStorageDirectory(), extraible = false)
        repeat(2) {
            val resultado = Traslado().transferir(listOf(menor), mega, Elemento.de(destino), local, mover = false)
            assertEquals(emptyList<String>(), resultado.fallos.map { it.toString() })
        }
        val bajados = destino.listFiles()!!
        assertEquals("Una copia y otra con (2), sin restos", 2, bajados.size)
        bajados.forEach { assertEquals(menor.tamano, it.length()) }
        assertTrue(bajados[0].readBytes().contentEquals(bajados[1].readBytes()))
    }

    @Test fun laSesionSeGuardaCifrada() {
        val caja = CajaFuerte(contexto)
        caja.guardar("prueba", "secreto")
        assertEquals("secreto", CajaFuerte(contexto).leer("prueba"))
        val guardado = contexto.getSharedPreferences("caja-fuerte", 0).getString("prueba", "")!!
        assertTrue("secreto" !in guardado)
        caja.borrar("prueba")
        assertNull(caja.leer("prueba"))
    }

    private fun esperar(lanzar: (AlTerminar) -> Unit): Int {
        val codigo = CompletableFuture<Int>()
        lanzar(AlTerminar { _, error -> codigo.complete(error.errorCode) })
        return codigo.get(90, TimeUnit.SECONDS)
    }

    private fun orden(texto: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentacion.uiAutomation.executeShellCommand(texto)).use { it.readBytes() }

    private companion object {
        const val CARPETA_PUBLICA = "https://mega.nz/folder/eZx2TI7Z#g2qzUrS9ausRp0Ua7XD01w"
    }
}
