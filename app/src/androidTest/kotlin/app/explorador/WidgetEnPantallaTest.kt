package app.explorador

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** El widget de una carpeta, puesto dentro de una ventana en vez de en el escritorio. */
@RunWith(AndroidJUnit4::class)
class WidgetEnPantallaTest : PruebaConVentanas() {
    @Test fun elWidgetEnsenaLaCarpetaYAbreLoQueSePulsa() {
        File(origen, "viajes").mkdirs()
        File(origen, ".oculto.txt").writeText("no se ve")
        Bitmap.createBitmap(60, 60, Bitmap.Config.ARGB_8888).also { Canvas(it).drawColor(Color.RED) }
            .let { foto -> File(origen, "foto.png").outputStream().use { foto.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val v = unaVentana(3)
        orden("appwidget grantbind --package ${contexto.packageName} --user 0")
        val gestor = AppWidgetManager.getInstance(contexto)
        val escritorio = enPrincipal { AppWidgetHost(contexto, 7) }
        val cual = escritorio.allocateAppWidgetId()
        try {
            val quien = ComponentName(contexto, WidgetCarpeta::class.java)
            assertTrue("Android deja ponerlo", gestor.bindAppWidgetIdIfAllowed(cual, quien))
            val widget = enPrincipal {
                escritorio.startListening()
                escritorio.createView(v, cual, gestor.getAppWidgetInfo(cual)).also {
                    val densidad = v.resources.displayMetrics.density
                    v.findViewById<ViewGroup>(android.R.id.content).addView(it, FrameLayout.LayoutParams((420 * densidad).toInt(), (320 * densidad).toInt()))
                    // El escritorio de Android es quien dice cuánto mide.
                    it.updateAppWidgetSize(android.os.Bundle(), listOf(android.util.SizeF(420f, 320f)))
                }
            }
            MainActivity.lector.execute { WidgetCarpeta.elegir(contexto, cual, origen.path) }
            esperar("los archivos en el widget") { titulos(widget) == listOf("viajes", "a.txt", "foto.png") }
            assertEquals("ci-origen", enPrincipal { widget.findViewById<TextView>(R.id.widget_nombre).text.toString() })
            capturar("widget")

            // Lo que se crea desde fuera sale al actualizarlo.
            File(origen, "b.txt").writeText("nuevo")
            enPrincipal { widget.findViewById<View>(R.id.widget_actualizar).performClick() }
            esperar("el archivo nuevo") { "b.txt" in titulos(widget) }

            enPrincipal {
                val rejilla = widget.findViewById<GridView>(R.id.widget_lista)
                rejilla.performItemClick(rejilla.getChildAt(0), 0, rejilla.adapter.getItemId(0))
            }
            esperar("otra ventana con la carpeta") { enPrincipal { MainActivity.abiertas.any { it !== v && it.title == "viajes" } } }
        } finally {
            enPrincipal { escritorio.stopListening() }
            escritorio.deleteAppWidgetId(cual)
            orden("appwidget revokebind --package ${contexto.packageName} --user 0")
        }
    }

    @Test fun conLaVentanaAbiertaLoPulsadoVaAUnaPestana() {
        File(origen, "viajes").mkdirs()
        Bitmap.createBitmap(60, 60, Bitmap.Config.ARGB_8888).let { foto -> File(origen, "foto.png").outputStream().use { foto.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val v = unaVentana(3)
        enPrincipal {
            Opciones.alPulsarIcono = AlPulsarIcono.entries.first { it != AlPulsarIcono.VENTANA }
            pulsar(v, File(origen, "viajes"), null)
        }
        esperar("la pestaña con la carpeta") { enPrincipal { MainActivity.abiertas.singleOrNull() === v && v.title == "viajes" } }
        SystemClock.sleep(1000)
        enPrincipal { pulsar(v, origen, File(origen, "foto.png")) }
        esperar("la foto en el visor") { automatizacion.windows.any { it.root?.findAccessibilityNodeInfosByText("foto.png")?.isNotEmpty() == true } && enPrincipal { !v.hasWindowFocus() } }
        capturar("widget-foto")
        orden("input keyevent KEYCODE_BACK")
        esperar("vuelta a los archivos") { enPrincipal { v.hasWindowFocus() } }
    }

    private fun pulsar(v: MainActivity, carpeta: File, archivo: File?) = v.startActivity(
        Intent(v, AbrirDeFuera::class.java).putExtra(WidgetCarpeta.CARPETA, carpeta.path).putExtra(WidgetCarpeta.ARCHIVO, archivo?.path).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    private fun titulos(widget: AppWidgetHostView): List<String> = enPrincipal {
        val rejilla = widget.findViewById<GridView>(R.id.widget_lista) ?: return@enPrincipal emptyList()
        (0 until rejilla.childCount).mapNotNull { rejilla.getChildAt(it).findViewById<TextView>(R.id.widget_titulo)?.text?.toString() }
    }

    private fun unaVentana(archivos: Int): MainActivity {
        abrirEn(origen)
        esperar("ventana con $archivos elementos") {
            enPrincipal {
                MainActivity.visibles.singleOrNull()?.takeIf { it.hasWindowFocus() }
                    ?.let { (it.window.decorView.buscar { vista -> vista.contentDescription == "Lista de archivos" } as GridView).count }
            } == archivos
        }
        SystemClock.sleep(1500)
        return enPrincipal { MainActivity.visibles.single() }
    }
}
