package app.explorador

import android.app.NotificationManager
import android.os.SystemClock
import android.view.View
import android.widget.GridView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** El reproductor de audio, con canciones de verdad. */
@RunWith(AndroidJUnit4::class)
class AudioEnPantallaTest : PruebaConVentanas() {
    @After fun parar() = enPrincipal { Audio.cerrar() }

    @Test fun suenaLaCarpetaYSigueAlCerrarElReproductor() {
        listOf("c1.wav", "c2.wav", "c10.wav").forEach { cancion(it, 30) }
        val v = unaVentana(4)
        enPrincipal { v.abrir(elemento("c2.wav")) }
        val reproductor = esperarReproductor()
        esperar("suena") { enPrincipal { Audio.enMarcha && Audio.posicion > 300 } }
        capturar("audio")
        assertEquals("En el orden de la carpeta", listOf("c1.wav", "c2.wav", "c10.wav"), cola())
        assertEquals("c2.wav", suena())
        assertTrue(enPrincipal { reproductor.window.decorView.buscar { it is TextView && it.text == "Cola: 2 de 3" } } != null)

        pulsar(reproductor.window.decorView, "Siguiente")
        esperar("la siguiente") { suena() == "c10.wav" && enPrincipal { Audio.posicion > 100 } }
        pulsar(reproductor.window.decorView, "Orden aleatorio")
        assertEquals("La que suena pasa a ser la primera", "c10.wav", cola().first())
        pulsar(reproductor.window.decorView, "Orden aleatorio")
        assertEquals(listOf("c1.wav", "c2.wav", "c10.wav"), cola())

        enPrincipal { reproductor.finish() }
        esperar("la barra de la música") { enPrincipal { v.hasWindowFocus() && barra(v)?.isShown == true } }
        assertTrue("Sigue sonando", enPrincipal { Audio.enMarcha })
        capturar("audio-barra")
        val avisos = contexto.getSystemService(NotificationManager::class.java)
        esperar("los controles en la notificación") { avisos.activeNotifications.any { it.notification.channelId == "audio" } }

        pulsar(barra(v)!!, "Parar un momento la música")
        esperar("en pausa") { enPrincipal { !Audio.enMarcha } }
        pulsar(barra(v)!!, "Parar la música")
        esperar("sin barra") { enPrincipal { barra(v)?.isShown != true } }
        esperar("sin notificación") { avisos.activeNotifications.none { it.notification.channelId == "audio" } }
    }

    @Test fun laColaPasaSolaYAdmiteCarpetas() {
        listOf("c1.wav", "c2.wav").forEach { cancion(it, 2) }
        File(origen, "disco").mkdirs()
        listOf("disco/d1.wav", "disco/d2.wav").forEach { cancion(it, 30) }
        val v = unaVentana(4)
        enPrincipal { v.abrir(elemento("c1.wav")) }
        esperarReproductor().let { enPrincipal { it.finish() } }
        esperar("pasa sola") { suena() == "c2.wav" }
        enPrincipal { Audio.enMarcha = false }
        enPrincipal { aLaCola(v, "disco", aContinuacion = false) }
        esperar("la carpeta en la cola") { cola() == listOf("c1.wav", "c2.wav", "d1.wav", "d2.wav") }
        enPrincipal { aLaCola(v, "c1.wav", aContinuacion = true) }
        esperar("a continuación") { cola() == listOf("c1.wav", "c2.wav", "c1.wav", "d1.wav", "d2.wav") }
        enPrincipal { Audio.quitar(Audio.cola.canciones[2]) }
        enPrincipal { Audio.mover(Audio.cola.canciones[3], 0) }
        assertEquals(listOf("d2.wav", "c1.wav", "c2.wav", "d1.wav"), cola())
        assertEquals("c2.wav", suena())
    }

    @Test fun elEcualizadorCambiaElSonido() {
        cancion("c1.wav", 30)
        val v = unaVentana(2)
        enPrincipal { v.abrir(elemento("c1.wav")) }
        val reproductor = esperarReproductor()
        esperar("suena") { enPrincipal { Audio.posicion > 100 } }
        val ecualizador = enPrincipal { Audio.ecualizador }
        // No todos los dispositivos lo tienen: entonces se explica, y nada más.
        pulsar(reproductor.window.decorView, "Ecualizador")
        SystemClock.sleep(1000)
        capturar("ecualizador")
        if (ecualizador == null) return
        enPrincipal {
            Opciones.ecualizador = true
            Opciones.ecualizacion = Ecualizacion.GRAVES
            ecualizador.aplicar()
        }
        val puesto = enPrincipal { niveles(ecualizador) }
        assertTrue("Suben los graves: $puesto", puesto.first() > 300)
        assertTrue("Sigue sonando", enPrincipal { Audio.enMarcha })
    }

    private fun niveles(ecualizador: Ecualizador): List<Int> {
        val bandas = Ecualizador::class.java.getDeclaredField("bandas").apply { isAccessible = true }.get(ecualizador) as android.media.audiofx.Equalizer
        assertTrue(bandas.enabled)
        return ecualizador.todas.map { bandas.getBandLevel(it.numero).toInt() }
    }

    private fun aLaCola(v: MainActivity, nombre: String, aContinuacion: Boolean) {
        MainActivity::class.java.getDeclaredMethod("aLaCola", List::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
            .invoke(v, listOf(elemento(nombre)), aContinuacion)
    }

    private fun elemento(nombre: String) = Elemento.de(File(origen, nombre))
    private fun cola() = enPrincipal { Audio.cola.canciones.map { it.elemento.nombre } }
    private fun suena() = enPrincipal { Audio.cola.actual?.elemento?.nombre }
    private fun barra(v: MainActivity) = v.window.decorView.buscar { it is BarraAudio }

    private fun pulsar(raiz: View, nombre: String) = enPrincipal {
        val boton = raiz.buscar { it.isShown && (it.contentDescription == nombre || it is TextView && it.text.toString() == nombre) }
        checkNotNull(boton) { "No está «$nombre»" }.performClick()
        Unit
    }

    private fun esperarReproductor(): VentanaAudio {
        esperar("el reproductor") { enPrincipal { VentanaAudio.abierta?.hasWindowFocus() } == true }
        return enPrincipal { VentanaAudio.abierta!! }
    }

    private fun unaVentana(archivos: Int): MainActivity {
        abrirEn(origen)
        esperar("ventana con $archivos elementos") {
            enPrincipal {
                MainActivity.visibles.singleOrNull()?.window?.decorView?.buscar { it.contentDescription == "Lista de archivos" }?.let { (it as GridView).count }
            } == archivos
        }
        SystemClock.sleep(1000)
        return enPrincipal { MainActivity.visibles.single() }
    }

    /** Un tono suave, sin comprimir. */
    private fun cancion(nombre: String, segundos: Int) {
        val muestras = RITMO * segundos
        val datos = ByteBuffer.allocate(44 + muestras * 2).order(ByteOrder.LITTLE_ENDIAN)
        datos.put("RIFF".toByteArray()).putInt(36 + muestras * 2).put("WAVEfmt ".toByteArray())
        datos.putInt(16).putShort(1).putShort(1).putInt(RITMO).putInt(RITMO * 2).putShort(2).putShort(16)
        datos.put("data".toByteArray()).putInt(muestras * 2)
        repeat(muestras) { datos.putShort((sin(2 * PI * 220 * it / RITMO) * 3000).toInt().toShort()) }
        File(origen, nombre).writeBytes(datos.array())
    }

    private companion object {
        const val RITMO = 16000
    }
}
