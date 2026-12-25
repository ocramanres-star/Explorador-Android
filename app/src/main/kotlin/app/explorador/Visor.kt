package app.explorador

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Qué abre las imágenes o los vídeos. */
enum class AbreCon(val titulo: String) {
    VISOR("El visor de PiExplorer"),
    OTRA("La aplicación habitual de Android"),
}

/**
 * El visor de imágenes y vídeos. Lo que se ve en él solo se apunta en Recientes, si las opciones lo permiten: ni en el
 * informe de pruebas, ni por dónde iba cada vídeo. Lo demás que necesita está solo en la memoria y desaparece al cerrarlo.
 */
object Visor {
    /** [faltaCarpeta]: solo se sabe el archivo; los que tiene al lado hay que buscarlos. */
    class Peticion(val unidad: Unidad, var elementos: List<Elemento>, var indice: Int, var faltaCarpeta: Boolean)

    const val CUAL = "visor"
    private val peticiones = ConcurrentHashMap<Long, Peticion>()

    /** Android no sabe leer estas imágenes sin ayuda. */
    private val SIN_LECTOR = setOf("svg", "tif", "tiff")

    fun puede(elemento: Elemento) = !elemento.esCarpeta && when (Tipos.familia(elemento.nombre)) {
        Familia.IMAGEN -> Tipos.extension(elemento.nombre) !in SIN_LECTOR
        Familia.VIDEO -> true
        else -> false
    }

    fun esElElegido(elemento: Elemento) = puede(elemento) && AbreCon.VISOR ==
        if (Tipos.familia(elemento.nombre) == Familia.VIDEO) Opciones.abreVideos else Opciones.abreImagenes

    /** [carpeta] es lo que hay alrededor del archivo, en su orden; vacía si no se sabe. */
    fun abrir(actividad: Activity, unidad: Unidad, archivo: Elemento, carpeta: List<Elemento>) {
        val alrededor = carpeta.filter(::puede)
        val conocida = archivo in alrededor
        val elementos = if (conocida) alrededor else listOf(archivo)
        // Con la hora, una ventana de antes de cerrarse la aplicación no se confunde con otra nueva.
        val cual = SystemClock.elapsedRealtimeNanos()
        peticiones[cual] = Peticion(unidad, elementos, elementos.indexOf(archivo), !conocida)
        val ver = Intent(actividad, VentanaVisor::class.java).putExtra(CUAL, cual)
        if (Opciones.visorAparte) ver.addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        actividad.startActivity(ver)
    }

    fun peticion(cual: Long) = peticiones[cual]

    fun olvidar(cual: Long) {
        peticiones.remove(cual)
    }

    /** Donde se descarga lo que se ve de la nube. */
    fun copias(contexto: Context, cual: Long) = File(File(contexto.cacheDir, "visor"), cual.toString())

    /** Borra lo que quedara si Android cerró la aplicación con el visor abierto. */
    fun limpiar(contexto: Context) = File(contexto.cacheDir, "visor").listFiles().orEmpty()
        .filter { it.name.toLongOrNull() !in peticiones.keys }.forEach { it.deleteRecursively() }
}
