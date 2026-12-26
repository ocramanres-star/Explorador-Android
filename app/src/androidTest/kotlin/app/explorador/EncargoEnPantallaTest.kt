package app.explorador

import android.app.Activity
import android.app.Instrumentation
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.widget.Button
import android.widget.GridView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Elegir y guardar archivos desde otras aplicaciones. */
@RunWith(AndroidJUnit4::class)
class EncargoEnPantallaTest : PruebaConVentanas() {
    private val documentos = "${contexto.packageName}.documentos"

    @Test fun seEligeUnArchivoDelTipoPedido() {
        foto()
        val resultado = pedir(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), origen) { v ->
            esperar("solo las fotos") { archivos(v) == listOf("foto.png") }
            pulsar(v, "Ver todos los archivos")
            esperar("todos") { archivos(v) == listOf("a.txt", "foto.png") }
            capturar("elegir-para-otra-app")
            elegir(v, "foto.png")
            pulsar(v, "Elegir")
        }
        assertEquals(Activity.RESULT_OK, resultado.resultCode)
        val uri = resultado.resultData.data!!
        assertEquals("image/png", contexto.contentResolver.getType(uri))
        assertEquals(File(origen, "foto.png").length(), contexto.contentResolver.openInputStream(uri)!!.use { it.readBytes() }.size.toLong())
        assertTrue("Con permiso de lectura", resultado.resultData.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test fun seEligenVariosYTambienSePuedeCancelar() {
        File(origen, "b.txt").writeText("adiós")
        val pedido = { Intent(Intent.ACTION_GET_CONTENT).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true) }
        val varios = pedir(pedido(), origen) { v ->
            esperar("los archivos") { archivos(v) == listOf("a.txt", "b.txt") }
            elegir(v, "a.txt", "b.txt")
            pulsar(v, "Elegir 2")
        }
        val datos = varios.resultData.clipData!!
        assertEquals(listOf("hola", "adiós"), (0 until datos.itemCount).map { leer(datos.getItemAt(it).uri) })
        val ninguno = pedir(pedido(), origen) { v ->
            esperar("los archivos") { archivos(v).size == 2 }
            pulsar(v, "Cancelar")
        }
        assertEquals(Activity.RESULT_CANCELED, ninguno.resultCode)
    }

    @Test fun loCompartidoSeGuardaDondeSeElija() {
        val archivo = ProveedorArchivos.uri(contexto, File(origen, "a.txt"))
        pedir(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, archivo), destino) { v ->
            esperar("la carpeta") { enPrincipal { v.title.toString() } == "ci-destino" }
            SystemClock.sleep(1000)
            capturar("guardar-desde-otra-app")
            pulsar(v, "Guardar aquí")
        }
        assertEquals("hola", File(destino, "a.txt").readText())
        val texto = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "leche").putExtra(Intent.EXTRA_SUBJECT, "Compra")
        // Como hacen los navegadores al compartir un enlace: la imagen es solo la miniatura.
        texto.clipData = ClipData.newRawUri(null, archivo)
        pedir(texto, destino) { v -> pulsar(v, "Guardar aquí") }
        assertEquals("leche", File(destino, "Compra.txt").readText())
    }

    @Test fun nadiePuedeSacarLosDatosPrivados() {
        val secreto = File(contexto.filesDir, "secreto.txt").apply { writeText("clave") }
        for (uri in listOf(ProveedorArchivos.uri(contexto, secreto), Uri.fromFile(secreto))) {
            assertNull("$uri", Encargo.de(contexto, Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)))
        }
        for (id in listOf(secreto.path, "${origen.path}/../../../../../..${secreto.path}")) {
            assertTrue(id, runCatching { leer(DocumentsContract.buildDocumentUri(documentos, id)) }.isFailure)
        }
    }

    @Test fun elSelectorDeAndroidVeLosArchivosYPuedeCrearlos() {
        val raices = consultar(DocumentsContract.buildRootsUri(documentos), Root.COLUMN_TITLE)
        assertTrue("$raices", "PiExplorer" in raices)
        val sitios = consultar(DocumentsContract.buildChildDocumentsUri(documentos, ProveedorDocumentos.TODO), Document.COLUMN_DISPLAY_NAME)
        assertTrue("$sitios", "Interno" in sitios && "Descargas" in sitios)
        assertEquals(listOf("a.txt"), consultar(DocumentsContract.buildChildDocumentsUri(documentos, origen.path), Document.COLUMN_DISPLAY_NAME))
        assertEquals("hola", leer(DocumentsContract.buildDocumentUri(documentos, File(origen, "a.txt").path)))
        val carpeta = DocumentsContract.buildDocumentUri(documentos, destino.path)
        val nuevo = DocumentsContract.createDocument(contexto.contentResolver, carpeta, "text/plain", "nuevo")!!
        contexto.contentResolver.openOutputStream(nuevo)!!.use { it.write("escrito".toByteArray()) }
        assertEquals("escrito", File(destino, "nuevo.txt").readText())
    }

    @Test fun piExplorerSaleEnElSelectorDeAndroid() {
        val pedido = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        val selector = pedido.resolveActivity(contexto.packageManager)?.packageName ?: contexto.packageManager.resolveActivity(pedido, 0)!!.activityInfo.packageName
        try {
            contexto.startActivity(pedido.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            esperar("PiExplorer en la lista de sitios de $selector") { enAlgunaVentana("PiExplorer") }
            capturar("selector-de-android")
        } finally {
            orden("am force-stop $selector")
        }
    }

    // ---- Ayudas ----

    private fun foto() = File(origen, "foto.png").outputStream().use {
        Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
    }

    /** Abre la ventana como lo haría otra aplicación, empezando en [carpeta], y espera a que termine. */
    private fun pedir(pedido: Intent, carpeta: File, hacer: (MainActivity) -> Unit): Instrumentation.ActivityResult {
        enPrincipal {
            Opciones.ultimaAlElegir = Favorito(carpeta.path, carpeta.name)
            Opciones.ultimaAlGuardar = Favorito(carpeta.path, carpeta.name)
        }
        ActivityScenario.launchActivityForResult<VentanaEncargo>(pedido.setClass(contexto, VentanaEncargo::class.java)).use { escena ->
            esperar("la ventana") { enPrincipal { MainActivity.visibles.any { it.encargo != null && it.hasWindowFocus() } } }
            hacer(enPrincipal { MainActivity.visibles.first { it.encargo != null } })
            return escena.result
        }
    }

    private fun lista(v: MainActivity) = (v.window.decorView.buscar { it.contentDescription == "Lista de archivos" } as GridView).adapter as ListaArchivos
    private fun archivos(v: MainActivity) = enPrincipal { lista(v).archivos.map { it.nombre } }

    private fun elegir(v: MainActivity, vararg nombres: String) = enPrincipal {
        lista(v).run {
            seleccion.vaciar()
            seleccion.todo(archivos.filter { it.nombre in nombres })
            avisarSeleccion()
        }
    }

    private fun pulsar(v: MainActivity, titulo: String) {
        fun suyo() = v.window.decorView.buscar { it is BarraEncargo }!!.buscar { it is Button && it.text == titulo && it.isEnabled && it.isShown }
        esperar("botón «$titulo»") { enPrincipal { suyo() } != null }
        enPrincipal { suyo()!!.performClick() }
    }

    private fun leer(uri: Uri) = contexto.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }

    private fun consultar(uri: Uri, columna: String) = contexto.contentResolver.query(uri, null, null, null, null)!!.use {
        buildList { while (it.moveToNext()) add(it.getString(it.getColumnIndexOrThrow(columna))) }
    }

    private fun enAlgunaVentana(texto: String): Boolean {
        val raices = automatizacion.windows.mapNotNull { it.root }
        if (raices.any { it.findAccessibilityNodeInfosByText(texto).isNotEmpty() }) return true
        // En pantallas estrechas, la lista de sitios está detrás de un botón.
        raices.flatMap { it.findAccessibilityNodeInfosByText("Show roots") }.firstOrNull()
            ?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
        return false
    }
}
