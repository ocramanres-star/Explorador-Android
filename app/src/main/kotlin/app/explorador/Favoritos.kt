package app.explorador

import android.os.Environment
import java.io.File

/** Una carpeta a la que se llega desde el panel de navegación. El nombre solo es el que se ve aquí. */
data class Favorito(val id: String, val nombre: String) {
    val destino get() = Elemento(id, nombre, esCarpeta = true)
}

/** Las carpetas favoritas, comunes a todas las ventanas. Quitar una de la lista nunca toca la carpeta. */
object Favoritos {
    private val iconos by lazy {
        val interno = Environment.getExternalStorageDirectory()
        listOf(
            Triple("Descargas", Environment.DIRECTORY_DOWNLOADS, R.drawable.ic_descargas),
            Triple("Documentos", Environment.DIRECTORY_DOCUMENTS, R.drawable.ic_documentos),
            Triple("Imágenes", Environment.DIRECTORY_PICTURES, R.drawable.ic_imagenes),
            Triple("Cámara", "${Environment.DIRECTORY_DCIM}/Camera", R.drawable.ic_camara),
            Triple("Vídeos", Environment.DIRECTORY_MOVIES, R.drawable.ic_videos),
            Triple("Música", Environment.DIRECTORY_MUSIC, R.drawable.ic_musica),
        ).map { (nombre, carpeta, icono) -> Favorito(File(interno, carpeta).path, nombre) to icono }
    }

    /** Los que trae la aplicación. */
    val normales get() = iconos.map { it.first }

    fun icono(favorito: Favorito) = iconos.firstOrNull { it.first.id == favorito.id }?.second ?: R.drawable.ic_carpeta

    fun anadidos(lista: List<Favorito>, carpetas: List<Elemento>): List<Favorito> {
        val nuevos = carpetas.filter { carpeta -> carpeta.esCarpeta && lista.none { it.id == carpeta.id } }
        return lista + nuevos.distinct().map { Favorito(it.id, it.nombre) }
    }

    /** Si una carpeta de la tablet cambia de sitio o de nombre desde la app, su favorito va detrás. */
    fun seguir(lista: List<Favorito>, cambio: Cambio.Movido): List<Favorito> {
        if (!cambio.ahora.id.startsWith("/")) return lista
        val antes = File(cambio.carpeta.id, cambio.nombre).path
        return lista.map { favorito ->
            when {
                favorito.id == antes ->
                    Favorito(cambio.ahora.id, if (favorito.nombre == cambio.nombre) cambio.ahora.nombre else favorito.nombre)
                favorito.id.startsWith("$antes/") -> favorito.copy(id = cambio.ahora.id + favorito.id.removePrefix(antes))
                else -> favorito
            }
        }.distinctBy { it.id }
    }
}
