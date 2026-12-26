package app.explorador

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.explorador.red.DialogoServidor
import app.explorador.red.Redes
import app.explorador.red.Servidor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Contra un servidor Samba de verdad que «.github/servidor-samba.sh» arranca en el ordenador del emulador. */
@RunWith(AndroidJUnit4::class)
class RedEnPantallaTest : PruebaConVentanas() {
    @After fun olvidar() = enPrincipal { Redes.unidades.toList().forEach(Redes::quitar) }

    @Test fun seAnadeUnServidorYSeVenSusCarpetas() {
        val v = ventanaAbierta()
        enPrincipal { DialogoServidor.abrir(v) { MainActivity::class.java.getDeclaredMethod("ir", Elemento::class.java).apply { isAccessible = true }.invoke(v, it.raiz) } }
        esperarTexto("Conectar")
        escribir("Dirección", SITIO)
        escribir("Nombre", "Mi servidor")
        escribir("Usuario", "ana")
        escribir("Contraseña", "equivocada")
        capturar("servidor-nuevo")
        pulsarTexto("Conectar")
        esperarTexto("No se ha podido entrar")
        capturar("servidor-rechaza")
        assertTrue("No se guarda lo que no funciona", enPrincipal { Redes.unidades.isEmpty() })
        escribir("Contraseña", "secreta")
        pulsarTexto("Conectar")
        esperar("el servidor guardado") { enPrincipal { Redes.unidades.isNotEmpty() } }
        esperarTexto("DATOS")
        SystemClock.sleep(1000)
        capturar("servidor-carpetas")
        assertEquals("Mi servidor", enPrincipal { Redes.unidades.single().nombre })
    }

    @Test fun losArchivosVanYVuelvenIguales() {
        ventanaAbierta()
        val servidor = Servidor(enPrincipal { Redes.claveNueva() }, "Servidor", SITIO, "", "ana")
        val respuesta = CompletableFuture<String>()
        enPrincipal { Redes.probar(servidor, "secreta") { respuesta.complete(it.orEmpty()) } }
        assertEquals("", respuesta.get(30, TimeUnit.SECONDS))
        enPrincipal { Redes.guardar(servidor, "secreta") }
        val unidad = enPrincipal { Redes.unidades.single() }
        val datos = unidad.listar(unidad.raiz).first { it.nombre == "DATOS" }
        val local = MainActivity.interna.let { UnidadLocal("Interno", File(it.id), extraible = false) }

        val grande = File(origen, "grande ñ.bin").apply { writeBytes(ByteArray(3_000_000) { (it % 251).toByte() }) }
        val ida = Traslado().transferir(listOf(Elemento.de(origen)), local, datos, unidad, mover = false)
        assertEquals(emptyList<String>(), ida.fallos.map { it.toString() })
        val subida = unidad.listar(datos).first { it.nombre == origen.name }
        val vuelta = Traslado().transferir(listOf(subida), unidad, Elemento.de(destino), local, mover = false)
        assertEquals(emptyList<String>(), vuelta.fallos.map { it.toString() })
        assertTrue(grande.readBytes().contentEquals(File(destino, "${origen.name}/${grande.name}").readBytes()))

        unidad.borrar(subida)
        assertNull(unidad.elemento(subida.id))
        assertFalse(unidad.conPapelera)
    }

    private fun ventanaAbierta(): MainActivity {
        abrirEn(origen)
        esperar("la ventana") { ventana(origen)?.let { fila(it) } != null }
        return ventana(origen)!!
    }

    private fun nodo(texto: String) = automatizacion.windows.firstNotNullOfOrNull { it.root?.findAccessibilityNodeInfosByText(texto)?.firstOrNull() }

    private fun esperarTexto(texto: String) = esperar("«$texto»") { nodo(texto) != null }

    private fun escribir(campo: String, texto: String) {
        var puesto = false
        esperar("el campo «$campo»") {
            puesto = automatizacion.windows.any { ventana ->
                val nodo = ventana.root?.findAccessibilityNodeInfosByText(campo).orEmpty().firstOrNull { it.isEditable } ?: return@any false
                val datos = android.os.Bundle().apply {
                    putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, texto)
                }
                nodo.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, datos)
            }
            puesto
        }
    }

    private companion object {
        /** El ordenador en el que corre el emulador. */
        const val SITIO = "10.0.2.2:4450"
    }
}
