package app.explorador

import android.os.Environment
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.GridView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** La fase 2 en pantalla: carpetas, nombres, papelera, deshacer, nombres repetidos y pausa. */
@RunWith(AndroidJUnit4::class)
class OperacionesEnPantallaTest : PruebaConVentanas() {
    private val interno = Environment.getExternalStorageDirectory()

    @Before @After fun sinPapelera() {
        // Si no, la primera copia pide permiso para avisar y tapa la ventana.
        orden("pm grant ${contexto.packageName} android.permission.POST_NOTIFICATIONS")
        enPrincipal { Registro.vaciar(); Portapapeles.vaciar() }
        File(interno, Papelera.CARPETA).deleteRecursively()
    }

    @Test fun creaUnaCarpetaYLeCambiaElNombre() {
        val v = ventanaEn(origen, 1)
        pulsar(v, "Nueva carpeta")
        escribirNombre("Fotos")
        esperar("carpeta creada") { File(origen, "Fotos").isDirectory }
        esperar("la nueva queda elegida") { marcados(v) == setOf("Fotos") }
        pulsar(v, "Cambiar nombre")
        capturar("cambiar-nombre")
        escribirNombre("Viajes")
        esperar("nombre cambiado") { File(origen, "Viajes").isDirectory && !File(origen, "Fotos").exists() }
        esperar("avisos") { Registro.ultimo != null }
        capturar("aviso-deshacer")
        repeat(2) { deshacer(v) }
        esperar("todo deshecho") { origen.list()!!.toList() == listOf("a.txt") }
    }

    @Test fun ocultaUnArchivoLoMuestraYLoDejaDeOcultar() {
        val v = ventanaEn(origen, 1)
        elegir(v, "a.txt")
        menuDe(v, "a.txt")
        pulsarTexto("Ocultar")
        esperar("a.txt oculto") { File(origen, ".a.txt").exists() && !File(origen, "a.txt").exists() }
        esperar("ya no se ve") { cuantos(v) == 0 }
        pulsar(v, Partes.OCULTOS)
        esperar("se vuelve a ver") { enPrincipal { lista(v).archivos.map { it.nombre } } == listOf(".a.txt") }
        capturar("archivos-ocultos")
        menuDe(v, ".a.txt")
        pulsarTexto("Dejar de ocultar")
        esperar("a.txt sin ocultar") { File(origen, "a.txt").exists() && !File(origen, ".a.txt").exists() }
        esperar("se puede deshacer") { enPrincipal { Registro.ultimo } != null }
        deshacer(v)
        esperar("otra vez oculto") { File(origen, ".a.txt").exists() }
        pulsar(v, Partes.OCULTOS)
        esperar("sin verlo") { cuantos(v) == 0 }
        assertFalse(enPrincipal { Opciones.ocultos })
    }

    @Test fun eliminarVaALaPapeleraYSeRestaura() {
        val v = ventanaEn(origen, 1)
        elegir(v, "a.txt")
        teclaDe(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_FORWARD_DEL)
        teclaDe(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_FORWARD_DEL)
        esperar("a.txt fuera de su carpeta") { !File(origen, "a.txt").exists() }
        ir(v, UnidadPapelera.RAIZ)
        esperar("a.txt en la papelera") { enPapelera(v) == listOf("a.txt") }
        elegir(v, "a.txt")
        capturar("papelera")
        pulsar(v, "Restaurar")
        esperar("a.txt de vuelta") { File(origen, "a.txt").exists() }
        assertEquals("hola", File(origen, "a.txt").readText())
        esperar("papelera vacía") { cuantos(v) == 0 }
    }

    @Test fun vaciarLaPapeleraPideConfirmacion() {
        val v = ventanaEn(origen, 1)
        elegir(v, "a.txt")
        pulsar(v, "Eliminar")
        esperar("a.txt fuera de su carpeta") { !File(origen, "a.txt").exists() }
        ir(v, UnidadPapelera.RAIZ)
        esperar("a.txt en la papelera") { enPapelera(v) == listOf("a.txt") }
        pulsar(v, "Vaciar papelera")
        esperar("la pregunta") { hayTexto("¿Borrar para siempre?") }
        assertEquals("No borra sin confirmar", 1, cuantos(v))
        capturar("vaciar-papelera")
        botonDeDialogo("Borrar")
        esperar("papelera vacía") { cuantos(v) == 0 }
        assertTrue(File(interno, "${Papelera.CARPETA}/papelera").list().orEmpty().isEmpty())
    }

    @Test fun preguntaSiElNombreYaExisteYSePuedeDeshacer() {
        File(destino, "a.txt").writeText("antiguo")
        val v = ventanaEn(origen, 1)
        elegir(v, "a.txt")
        pulsar(v, "Copiar")
        ir(v, Elemento.de(destino))
        esperar("la otra carpeta") { enPrincipal { v.title } == destino.name }
        pulsar(v, "Pegar")
        esperar("la pregunta") { hayTexto("Ya existe «a.txt»") }
        capturar("nombre-repetido")
        assertEquals("antiguo", File(destino, "a.txt").readText())
        botonDeDialogo("Reemplazar")
        // Entre que el antiguo se va a la papelera y llega el nuevo, no hay ninguno.
        esperar("reemplazado") { runCatching { File(destino, "a.txt").readText() }.getOrNull() == "hola" }
        esperar("se puede deshacer") { enPrincipal { Registro.ultimo } != null }
        deshacer(v)
        esperar("vuelve el antiguo") { File(destino, "a.txt").let { it.exists() && it.readText() == "antiguo" } }
        assertEquals(listOf("a.txt"), destino.list()!!.toList())
        assertTrue(File(origen, "a.txt").exists())
    }

    @Test fun unaCopiaSePausaSigueYSeCancela() {
        val grande = File(origen, "grande.bin")
        val bloque = ByteArray(1 shl 20)
        grande.outputStream().use { salida -> repeat(600) { salida.write(bloque) } }
        val v = ventanaEn(origen, 2)
        elegir(v, "grande.bin")
        pulsar(v, "Copiar")
        ir(v, Elemento.de(destino))
        esperar("la otra carpeta") { enPrincipal { v.title } == destino.name }
        pulsar(v, "Pegar")
        esperar("copia en marcha") { enPrincipal { Operaciones.tareas.singleOrNull()?.let { it.empezada && it.hecho > 0 } == true } }
        enPrincipal { boton(v, "Pausar").performClick() }
        android.os.SystemClock.sleep(700)
        val parada = enPrincipal { Operaciones.tareas.single().hecho }
        capturar("copia-en-pausa")
        android.os.SystemClock.sleep(1200)
        assertEquals("En pausa no avanza", parada, enPrincipal { Operaciones.tareas.single().hecho })
        assertFalse("A medias no aparece en el destino", File(destino, "grande.bin").exists())
        enPrincipal { boton(v, "Cancelar").performClick() }
        esperar("cancelada") { enPrincipal { Operaciones.tareas.isEmpty() } }
        assertEquals(0, destino.list()!!.size)
        assertTrue(File(interno, "${Papelera.CARPETA}/parcial").list().orEmpty().isEmpty())
        assertEquals(600L shl 20, grande.length())
    }

    // ---- Ayudas ----

    private fun ventanaEn(carpeta: File, elementos: Int): MainActivity {
        abrirEn(carpeta)
        esperar("ventana con $elementos elementos") {
            enPrincipal { MainActivity.visibles.singleOrNull()?.takeIf { it.hasWindowFocus() } }?.let(::cuantos) == elementos
        }
        android.os.SystemClock.sleep(1500)
        return enPrincipal { MainActivity.visibles.single() }
    }

    private fun lista(v: MainActivity) =
        (v.window.decorView.buscar { it.contentDescription == "Lista de archivos" } as GridView).adapter as ListaArchivos

    private fun cuantos(v: MainActivity) = enPrincipal { lista(v).count }

    /** Hasta que se lee la papelera, la lista sigue enseñando la carpeta de antes. */
    private fun enPapelera(v: MainActivity) = enPrincipal {
        lista(v).archivos.filter { it.id.startsWith(UnidadPapelera.RAIZ.id) }.map { it.nombre }
    }

    private fun marcados(v: MainActivity) = enPrincipal { lista(v).seleccion.elementos.map { it.nombre }.toSet() }

    private fun elegir(v: MainActivity, nombre: String) = enPrincipal {
        val lista = lista(v)
        lista.seleccion.solo(lista.archivos.first { it.nombre == nombre })
        lista.avisarSeleccion()
    }

    private fun ir(v: MainActivity, sitio: Elemento) = enPrincipal {
        MainActivity::class.java.getDeclaredMethod("ir", Elemento::class.java).apply { isAccessible = true }.invoke(v, sitio)
    }

    /** Un botón de la barra de comandos, por su texto o por su descripción. */
    private fun pulsar(v: MainActivity, nombre: String) {
        val barra = enPrincipal { v.window.decorView.buscar { it is BarraComandos }!! }
        fun suyo(vista: View) = vista.visibility == View.VISIBLE && vista.isClickable &&
            (vista.contentDescription == nombre || (vista as? android.widget.Button)?.text == nombre)
        esperar("botón «$nombre» disponible") { enPrincipal { barra.buscar(::suyo)?.isEnabled == true } }
        enPrincipal { barra.buscar(::suyo)!!.performClick() }
    }

    private fun deshacer(v: MainActivity) {
        esperar("nada en marcha") { enPrincipal { Operaciones.tareas.isEmpty() } }
        pulsar(v, "Deshacer")
        esperar("deshecho") { enPrincipal { Operaciones.tareas.isEmpty() } }
    }

    private fun escribirNombre(nombre: String) {
        esperar("el campo del nombre") { nodo { it.className == EditText::class.java.name && it.contentDescription == "Nombre" } != null }
        val datos = android.os.Bundle().apply {
            putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, nombre)
        }
        nodo { it.className == EditText::class.java.name }!!
            .performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, datos)
        android.os.SystemClock.sleep(500)
        teclaDe(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)
        teclaDe(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)
    }

    /** El menú contextual, como si se hubiera pulsado con el botón derecho encima. */
    private fun menuDe(v: MainActivity, nombre: String) {
        SystemClock.sleep(500)
        val fila = enPrincipal { v.window.decorView.buscar { it.contentDescription == nombre && it.width > 0 }!! }
        val (x, y) = centro(fila)
        val inicio = SystemClock.uptimeMillis()
        puntero(MotionEvent.ACTION_DOWN, x to y, inicio, raton = true, botones = MotionEvent.BUTTON_SECONDARY)
        puntero(MotionEvent.ACTION_UP, x to y, inicio, raton = true, botones = 0)
    }

    private fun hayTexto(texto: String) = nodo { it.text?.toString() == texto } != null

    private fun botonDeDialogo(texto: String) {
        esperar("botón «$texto»") { nodo { it.isClickable && it.text?.toString().equals(texto, ignoreCase = true) } != null }
        nodo { it.isClickable && it.text?.toString().equals(texto, ignoreCase = true) }!!
            .performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun nodo(cumple: (android.view.accessibility.AccessibilityNodeInfo) -> Boolean): android.view.accessibility.AccessibilityNodeInfo? {
        fun buscar(n: android.view.accessibility.AccessibilityNodeInfo?): android.view.accessibility.AccessibilityNodeInfo? {
            if (n == null || cumple(n)) return n
            for (i in 0 until n.childCount) buscar(n.getChild(i))?.let { return it }
            return null
        }
        return automatizacion.windows.firstNotNullOfOrNull { buscar(it.root) }
    }
}
