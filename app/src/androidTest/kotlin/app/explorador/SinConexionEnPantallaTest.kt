package app.explorador

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.explorador.nube.Copias
import app.explorador.nube.Cuentas
import app.explorador.nube.EstadoNube
import app.explorador.nube.SinConexion
import app.explorador.nube.UnidadConCopias
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException

/** El botón de la nube y lo que se mantiene en el dispositivo, con una nube de mentira que es una carpeta. */
@RunWith(AndroidJUnit4::class)
class SinConexionEnPantallaTest : PruebaConVentanas() {
    private val servidor = File(contexto.cacheDir, "nube-de-prueba")
    private val nube = NubeEnCarpeta(servidor)

    @Before fun poner() {
        // Al mantener algo se pide este permiso, y la pregunta de Android taparía lo que viene después.
        orden("pm grant ${contexto.packageName} android.permission.POST_NOTIFICATIONS")
        servidor.deleteRecursively()
        File(servidor, "Viaje").mkdirs()
        File(servidor, "Viaje/nota.txt").writeText("hola")
        File(servidor, "Viaje/otra.txt").writeText("adiós")
        File(servidor, "suelto.txt").writeText("suelto")
        // Donde las copias de verdad, para que otra aplicación pueda guardar en ellas.
        val sitio = File(contexto.noBackupFilesDir, "sin-conexion/prueba").apply { deleteRecursively() }
        enPrincipal {
            Opciones.soloWifi = false
            Cuentas.iniciar(contexto)
            val copias = Copias(sitio)
            Cuentas.dePrueba = UnidadConCopias(nube, { copias }, { nube.conexion }, alTocar = SinConexion::repasar)
        }
    }

    @After fun quitar() = enPrincipal {
        Cuentas.dePrueba = null
        Opciones.soloWifi = true
    }

    @Test fun elBotonPreguntaDescargaYSeAbreSinConexion() {
        val v = abierta()
        assertFalse("En una carpeta normal no está", seVe(v))
        enPrincipal { zona(v).ir(nube.raiz) }
        esperarLista("la nube", "Viaje", "suelto.txt")
        assertTrue("En la nube, el botón", seVe(v))
        assertEquals(EstadoNube.NUBE.titulo, marca(v, "Viaje"))
        enPrincipal { zona(v).lista.run { seleccion.solo(archivos.first()); avisarSeleccion() } }
        enPrincipal { botonNube(v)!!.performClick() }
        SystemClock.sleep(1500)
        capturar("nube-pregunta")
        pulsarTexto(MainActivity.MANTENER)
        esperar("descargado") { marca(v, "Viaje") == EstadoNube.AQUI.titulo }
        assertEquals(EstadoNube.NUBE.titulo, marca(v, "suelto.txt"))
        capturar("nube-marcas")

        nube.conexion = false
        enPrincipal { zona(v).refrescar() }
        esperarLista("sin conexión, solo lo guardado", "Viaje")
        capturar("nube-sin-conexion")
        enPrincipal { zona(v).ir(zona(v).lista.archivos.first()) }
        esperarLista("lo de dentro", "nota.txt", "otra.txt")
        val nota = enPrincipal { zona(v).lista.archivos.first() }
        assertEquals("hola", SinConexion.archivo(nota)!!.readText())

        // Como haría un editor de texto al que se le ha abierto el archivo.
        val copia = SinConexion.archivo(nota)!!
        assertTrue(SinConexion.sePuedeCambiar(nota, copia))
        contexto.contentResolver.openFileDescriptor(ProveedorArchivos.uri(contexto, copia), "rwt")!!.use {
            ParcelFileDescriptor.AutoCloseOutputStream(it).use { salida -> salida.write("hola desde la tablet".toByteArray()) }
        }
        esperar("por subir") { marca(v, "nota.txt") == EstadoNube.POR_SUBIR.titulo }
        capturar("nube-por-subir")
        nube.conexion = true
        enPrincipal { SinConexion.repasar(yaMismo = true) }
        esperar("subido") { File(servidor, "Viaje/nota.txt").readText() == "hola desde la tablet" }
        esperar("al día") { marca(v, "nota.txt") == EstadoNube.AQUI.titulo }

        // De lo que se añade allí nadie avisa: se pide a mano.
        esperar("nada en marcha") { enPrincipal { !SinConexion.ocupada } }
        val antes = Cuentas.dePrueba!!.copias.ultimaVez
        assertTrue("Se sabe cuándo fue la última", antes > 0)
        File(servidor, "Viaje/nueva.txt").writeText("nueva")
        enPrincipal { botonNube(v)!!.performClick() }
        SystemClock.sleep(1500)
        capturar("nube-sincronizar")
        pulsarTexto(MainActivity.SINCRONIZAR)
        esperar("la nueva, descargada") { Cuentas.dePrueba!!.copias.run { estado("prueba:Viaje/nueva.txt") == EstadoNube.AQUI && ultimaVez > antes } }

        // Sin nada seleccionado, la carpeta abierta.
        enPrincipal { zona(v).quitarSeleccion() }
        enPrincipal { botonNube(v)!!.performClick() }
        SystemClock.sleep(1500)
        capturar("nube-pregunta-mantenida")
        pulsarTexto(MainActivity.NO_MANTENER)
        esperar("liberado") { marca(v, "nota.txt") == EstadoNube.NUBE.titulo && !copia.exists() }
        assertEquals("hola desde la tablet", File(servidor, "Viaje/nota.txt").readText())
    }

    @Test fun enOpcionesSeVenYSeBorranDesdeLaCache() {
        val v = abierta()
        enPrincipal { zona(v).ir(nube.raiz) }
        esperarLista("la nube", "Viaje", "suelto.txt")
        enPrincipal { SinConexion.mantener(zona(v).lista.archivos.take(1)) }
        esperar("descargado") { marca(v, "Viaje") == EstadoNube.AQUI.titulo }
        enPrincipal { v.abrirOpciones("Cuentas y servicios") }
        SystemClock.sleep(1500)
        capturar("nube-opciones")
        assertTrue(Guardado.SIN_CONEXION.cuanto(contexto) != Guardado.NADA)
        enPrincipal { Guardado.SIN_CONEXION.borrar(v) {} }
        esperar("borrado") { marca(v, "Viaje") == EstadoNube.NUBE.titulo }
        assertTrue(File(servidor, "Viaje/nota.txt").exists())
    }

    private fun abierta(): MainActivity {
        abrirEn(origen)
        esperar("la ventana") { enPrincipal { MainActivity.visibles.singleOrNull()?.let { zona(it).lista.archivos.isNotEmpty() } == true } }
        SystemClock.sleep(1000)
        return enPrincipal { MainActivity.visibles.single() }
    }

    private fun botonNube(v: MainActivity) =
        v.window.decorView.buscar { (it.contentDescription == Partes.NUBE || it is android.widget.Button && it.text == Partes.NUBE) && it.visibility == View.VISIBLE }

    private fun seVe(v: MainActivity) = enPrincipal { botonNube(v) != null }

    private fun marca(v: MainActivity, nombre: String) = enPrincipal {
        zona(v).vistaLista.buscar { it.contentDescription == nombre }?.stateDescription?.toString()
    }

    @Suppress("UNCHECKED_CAST")
    private fun zona(v: MainActivity) =
        (MainActivity::class.java.getDeclaredField("zonas").apply { isAccessible = true }.get(v) as Map<Grupo, Zona>).values.first()

    private fun esperarLista(que: String, vararg nombres: String) = esperar("$que: ${nombres.toList()}") {
        enPrincipal { MainActivity.visibles.singleOrNull()?.let { zona(it).lista.archivos.map { uno -> uno.nombre } } == nombres.toList() }
    }

    private class NubeEnCarpeta(private val sitio: File) : UnidadNube {
        @Volatile var conexion = true
        override val nombre = "Nube de prueba"
        override val raiz = Elemento("prueba:", nombre, esCarpeta = true)
        override val extraible = false

        private fun archivo(id: String): File {
            if (!conexion) throw IOException("no hay conexión")
            return File(sitio, id.removePrefix("prueba:"))
        }

        private fun de(archivo: File) = if (archivo == sitio) raiz else
            Elemento("prueba:" + archivo.relativeTo(sitio).path, archivo.name, archivo.isDirectory, if (archivo.isDirectory) 0 else archivo.length(), archivo.lastModified())

        override fun contiene(id: String) = id.startsWith("prueba:")
        override fun elemento(id: String) = if (id == raiz.id) raiz else archivo(id).takeIf { it.exists() }?.let(::de)
        override fun listar(carpeta: Elemento) = archivo(carpeta.id).listFiles().orEmpty().map(::de)
        override fun padre(elemento: Elemento) = if (elemento == raiz) null else de(archivo(elemento.id).parentFile!!)
        override fun libre(carpeta: Elemento): Long? = null
        override fun contenido(elemento: Elemento): Contenido {
            val dentro = archivo(elemento.id).walk().filter { it.isFile }.toList()
            return Contenido(dentro.size, dentro.sumOf { it.length() })
        }

        override fun descargar(origen: Elemento, carpeta: File, nombre: String, control: Control) {
            archivo(origen.id).copyTo(File(carpeta, nombre))
        }

        override fun subir(origen: File, destino: Elemento, nombre: String, control: Control) = de(origen.copyTo(File(archivo(destino.id), nombre)))
        override fun reemplazar(elemento: Elemento, origen: File, control: Control) = de(origen.copyTo(archivo(elemento.id), overwrite = true))
        override fun pausar(pausa: Boolean) = Unit
        override fun copiar(origen: Elemento, destino: Elemento, nombre: String) = throw IOException()
        override fun crearCarpeta(padre: Elemento, nombre: String) = throw IOException()
        override fun renombrar(elemento: Elemento, nombre: String) = throw IOException()
        override fun mover(origen: Elemento, destino: Elemento, nombre: String) = throw IOException()
        override fun aPapelera(elemento: Elemento) = throw IOException()
        override fun restaurar(borrado: Borrado) = throw IOException()
        override fun borrar(elemento: Elemento) = throw IOException()
    }
}
