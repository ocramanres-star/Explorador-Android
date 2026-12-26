package app.explorador

import android.os.SystemClock
import android.widget.GridView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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

    @Test fun borrarLaCacheOlvidaTodoYNoTocaLoDemas() {
        val v = abierta()
        val copia = File(contexto.cacheDir, "abiertos/1-1/x.txt").apply { parentFile!!.mkdirs(); writeText("x") }
        val fin = CountDownLatch(1)
        enPrincipal {
            zona(v).ponerVista(Vista.ICONOS)
            Opciones.busquedas = listOf("hola")
            Opciones.favoritos = listOf(Favorito(origen.path, "mío"))
            Recientes.poner(Recientes.con(emptyList(), Reciente(File(origen, "a.txt").path, "a.txt", 4, 1, 1), 10))
        }
        assertEquals("1 carpeta", Guardado.FORMAS.cuanto(contexto))
        enPrincipal { Guardado.borrarCache(v) { fin.countDown() } }
        assertTrue("Termina", fin.await(10, TimeUnit.SECONDS))
        Guardado.deCache.filter { it != Guardado.MINIATURAS && it != Guardado.REGISTRO }.forEach { assertEquals("$it", Guardado.NADA, it.cuanto(contexto)) }
        esperarLista("como al principio", Vista.DETALLES, "a.txt")
        assertTrue(!copia.exists() && File(origen, "a.txt").exists())
        assertEquals(listOf(Favorito(origen.path, "mío")), enPrincipal { Opciones.favoritos })
        enPrincipal { v.abrirOpciones(PaginaCache.TITULO) }
        SystemClock.sleep(1500)
        capturar("cache")
    }

    /** Restaurar de fábrica cerraría también la prueba: solo se comprueba lo que pregunta. */
    @Test fun laPapeleraYLasOpcionesSeBorranDesdeLaCache() {
        val v = abierta()
        File(origen, "fuera.txt").writeText("fuera")
        val interna = Unidades.locales(contexto).first { !it.extraible }
        interna.papelera.meter(File(origen, "fuera.txt"))
        assertTrue(Guardado.PAPELERA.cuanto(contexto) != Guardado.NADA)
        enPrincipal { v.abrirOpciones(PaginaCache.TITULO) }
        SystemClock.sleep(1500)
        capturar("cache-y-datos")
        enPrincipal { Guardado.PAPELERA.borrar(v) {} }
        esperar("vacía") { Guardado.PAPELERA.cuanto(contexto) == Guardado.NADA }
        assertTrue("Lo demás sigue", File(origen, "a.txt").exists())
        enPrincipal {
            Opciones.favoritos = listOf(Favorito(origen.path, "mío"))
            Guardado.OPCIONES.borrar(v) {}
        }
        assertEquals(Favoritos.normales, enPrincipal { Opciones.favoritos })
        esperar("la ventana, otra vez") { enPrincipal { MainActivity.visibles.singleOrNull()?.let { it !== v } == true } }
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
