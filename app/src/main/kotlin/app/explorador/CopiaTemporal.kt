package app.explorador

import android.content.Context
import app.explorador.nube.SinConexion
import java.io.File
import java.io.IOException

/** Copias de archivos de la nube para dárselas a otras aplicaciones, que no pueden leerlos de allí. */
object CopiaTemporal {
    /** Tarda lo que tarde la descarga, salvo que ya se hubiera traído y no haya cambiado. */
    @Synchronized fun traer(contexto: Context, elemento: Elemento, nube: UnidadDescargable, control: Control): File {
        lista(contexto, elemento)?.let { return it }
        val copia = sitio(contexto, elemento)
        val carpeta = requireNotNull(copia.parentFile)
        try {
            carpeta.deleteRecursively()
            if (!carpeta.mkdirs()) throw IOException("no hay sitio para la copia temporal")
            nube.descargar(elemento, carpeta, copia.name, control)
        } catch (e: Exception) {
            carpeta.deleteRecursively()
            throw e
        }
        return copia
    }

    /** La que ya está hecha, o la que se mantiene en el dispositivo, o null. */
    fun lista(contexto: Context, elemento: Elemento) = SinConexion.archivo(elemento)
        ?: sitio(contexto, elemento).takeIf { it.isFile && it.length() == elemento.tamano }

    fun ocupan(contexto: Context): Long = raiz(contexto).walk().filter { it.isFile }.sumOf { it.length() }

    /** Todas. Si se está trayendo una, espera a que termine. */
    @Synchronized fun borrar(contexto: Context) {
        raiz(contexto).deleteRecursively()
    }

    /** Borra las de hace más de un día. */
    fun limpiar(contexto: Context) {
        val limite = System.currentTimeMillis() - 24 * 60 * 60 * 1000
        raiz(contexto).listFiles().orEmpty().filter { it.lastModified() < limite }.forEach { it.deleteRecursively() }
    }

    private fun sitio(contexto: Context, elemento: Elemento) =
        File(File(raiz(contexto), "${elemento.id.hashCode().toUInt()}-${elemento.modificado}"), elemento.nombre.replace('/', '_'))

    private fun raiz(contexto: Context) = File(contexto.cacheDir, "abiertos")
}
