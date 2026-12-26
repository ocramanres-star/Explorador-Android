package app.explorador

import android.os.SystemClock
import android.widget.GridView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Los accesos directos guardados como archivos. */
@RunWith(AndroidJUnit4::class)
class AccesosEnPantallaTest : PruebaConVentanas() {
    @Test fun creaVariosEnUnaCarpetaYLlevanADondeDicen() {
        File(origen, "dentro").mkdirs()
        File(origen, "dentro/uno.txt").writeText("1")
        val v = unaVentana(2)
        enPrincipal { llamar(v, "seleccionarTodo") }
        enPrincipal { llamar(v, "crearAccesos", listOf(Elemento.de(File(origen, "a.txt")), Elemento.de(File(origen, "dentro"))), Elemento.de(destino)) }
        val aCarpeta = File(destino, "dentro - Acceso directo.acceso")
        esperar("los dos accesos: ${destino.list()?.toList()}") { aCarpeta.exists() && File(destino, "a.txt - Acceso directo.acceso").exists() }
        enPrincipal { llamar(v, "ir", Elemento.de(destino)) }
        esperar("los dos en la lista") { cuantos(v) == 2 }
        SystemClock.sleep(1000)
        capturar("accesos-directos")
        enPrincipal { v.abrir(Elemento.de(aCarpeta)) }
        esperar("la carpeta a la que lleva") { enPrincipal { v.carpetaVisible?.id } == File(origen, "dentro").path }
        assertEquals("El destino no cambia", listOf("uno.txt"), File(origen, "dentro").list()!!.toList())
    }

    @Test fun siElDestinoYaNoEstaLoDiceYDejaEliminarlo() {
        val perdido = File(destino, "nada.txt - Acceso directo.acceso")
        perdido.writeText(Acceso.escribir(Acceso.Destino(File(origen, "nada.txt").path, "nada.txt", esCarpeta = false)))
        val v = unaVentana(1)
        enPrincipal { llamar(v, "ir", Elemento.de(destino)) }
        SystemClock.sleep(1000)
        enPrincipal { v.abrir(Elemento.de(perdido)) }
        pulsarTexto("Eliminar el acceso directo")
        esperar("eliminado") { !perdido.exists() }
        assertTrue(File(origen, "a.txt").exists())
    }

    private fun llamar(v: MainActivity, nombre: String, vararg datos: Any) {
        MainActivity::class.java.declaredMethods.first { it.name == nombre && it.parameterCount == datos.size }.apply { isAccessible = true }.invoke(v, *datos)
    }

    private fun cuantos(v: MainActivity) = enPrincipal { v.window.decorView.buscar { it.contentDescription == "Lista de archivos" }?.let { (it as GridView).count } }

    private fun unaVentana(archivos: Int): MainActivity {
        abrirEn(origen)
        esperar("ventana con $archivos elementos") { enPrincipal { MainActivity.visibles.singleOrNull() }?.let(::cuantos) == archivos }
        SystemClock.sleep(1000)
        return enPrincipal { MainActivity.visibles.single() }
    }
}
