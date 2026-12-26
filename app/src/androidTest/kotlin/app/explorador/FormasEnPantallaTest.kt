package app.explorador

import android.os.SystemClock
import android.widget.GridView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Cada carpeta recuerda su vista y su orden. */
@RunWith(AndroidJUnit4::class)
class FormasEnPantallaTest : PruebaConVentanas() {
    @Test fun cadaCarpetaRecuerdaLoSuyoAlSalirYAlVolverAAbrirLaAplicacion() {
        listOf("b.txt", "c.txt").forEach { File(origen, it).writeText(it) }
        listOf("x.txt", "y.txt").forEach { File(destino, it).writeText(it) }
        val v = abierta()
        enPrincipal {
            zona(v).ponerVista(Vista.ICONOS)
            zona(v).ordenarPor(Orden(Criterio.NOMBRE, descendente = true))
        }
        esperarLista("cambiada", Vista.ICONOS, "c.txt", "b.txt", "a.txt")
        capturar("forma-iconos")
        enPrincipal { zona(v).ir(Elemento.de(destino)) }
        esperarLista("la otra, como siempre", Vista.DETALLES, "x.txt", "y.txt")
        enPrincipal { zona(v).ir(Elemento.de(origen)) }
        esperarLista("al volver", Vista.ICONOS, "c.txt", "b.txt", "a.txt")

        enPrincipal { v.finishAndRemoveTask() }
        esperar("cerrada") { enPrincipal { MainActivity.abiertas.isEmpty() } }
        // Lo que se leería de nuevo al arrancar.
        enPrincipal { Opciones::class.java.getDeclaredField("formasLeidas").apply { isAccessible = true }.set(Opciones, null) }
        abierta()
        esperarLista("al abrir otra vez", Vista.ICONOS, "c.txt", "b.txt", "a.txt")
    }

    @Test fun siSePideCambiaEnTodas() {
        File(destino, "x.txt").writeText("x")
        File(destino, "y.txt").writeText("y")
        val v = abierta()
        enPrincipal {
            Opciones.formaPorCarpeta = false
            zona(v).ponerVista(Vista.LISTA)
            zona(v).ordenarPor(Orden(Criterio.NOMBRE, descendente = true))
            zona(v).ir(Elemento.de(destino))
        }
        esperarLista("la otra también", Vista.LISTA, "y.txt", "x.txt")
        assertEquals(emptyMap<String, Forma>(), enPrincipal { Opciones.formas })
    }

    private fun abierta(): MainActivity {
        abrirEn(origen)
        esperar("la ventana") { enPrincipal { MainActivity.visibles.singleOrNull()?.let { zona(it).lista.archivos.isNotEmpty() } == true } }
        SystemClock.sleep(1000)
        return enPrincipal { MainActivity.visibles.single() }
    }

    @Suppress("UNCHECKED_CAST")
    private fun zona(v: MainActivity) =
        (MainActivity::class.java.getDeclaredField("zonas").apply { isAccessible = true }.get(v) as Map<Grupo, Zona>).values.first()

    private fun esperarLista(que: String, vista: Vista, vararg nombres: String) = esperar("$que: $vista ${nombres.toList()}") {
        enPrincipal {
            val zona = MainActivity.visibles.singleOrNull()?.let(::zona)
            val lista = zona?.lista
            lista?.archivos?.map { it.nombre } == nombres.toList() && lista.vista == vista &&
                (vista == Vista.DETALLES) == ((zona.vistaLista as GridView).numColumns == 1)
        }
    }
}
