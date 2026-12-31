package app.explorador.nube

import app.explorador.Borrado
import app.explorador.Cancelado
import app.explorador.ComoCopia
import app.explorador.Contenido
import app.explorador.Control
import app.explorador.Elemento
import app.explorador.UnidadNube
import app.explorador.nombreLibre
import app.explorador.nombreValido
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Los archivos de una cuenta de Google Drive u otro [Servicio] parecido, como una unidad más. */
class UnidadServicio(
    val servicio: Servicio,
    /** Donde se guardan un rato los documentos convertidos. */
    private val convertidos: () -> File,
) : UnidadNube {
    override val nombre get() = servicio.nombre
    override val raiz = Elemento(servicio.prefijo, servicio.nombre, esCarpeta = true)
    override val extraible = false
    override val conPapelera get() = servicio.conPapelera

    /** Lo último que se sabe de cada uno, para no volver a preguntarlo al abrirlo. */
    private val fichas = ConcurrentHashMap<String, Ficha>()

    /** Lo que el servicio ha confirmado, archivo a archivo, de las carpetas que se acaban de subir. */
    private val subidas = ConcurrentHashMap<String, Contenido>()

    override fun contiene(id: String) = id.startsWith(servicio.prefijo)

    private fun clave(elemento: Elemento) =
        if (elemento.id == raiz.id) servicio.raiz() else elemento.id.removePrefix(servicio.prefijo)

    private fun elementoDe(ficha: Ficha) = if (ficha.id == servicio.raiz()) raiz else
        Elemento(servicio.prefijo + ficha.id, ficha.nombre, ficha.esCarpeta, ficha.tamano, ficha.modificado)

    private fun apuntar(ficha: Ficha) = ficha.also { fichas[it.id] = it }

    private fun ficha(elemento: Elemento) = clave(elemento).let { fichas[it] ?: servicio.ficha(it)?.let(::apuntar) }
        ?: throw IOException("ya no existe en ${servicio.nombre}")

    private fun hijos(carpeta: Ficha) = servicio.hijos(carpeta.real).onEach(::apuntar)

    override fun elemento(id: String): Elemento? {
        if (id == raiz.id) return raiz
        // Si no está, puede ser que esté en la papelera: lo que se sabía de él sirve para recuperarlo.
        return servicio.ficha(id.removePrefix(servicio.prefijo))?.let(::apuntar)?.let(::elementoDe)
    }

    override fun listar(carpeta: Elemento): List<Elemento> {
        val todos = hijos(ficha(carpeta))
        // Estos servicios admiten varios con el mismo nombre. Se ven todos.
        return todos.map(::elementoDe)
    }

    override fun mismoNombre(uno: String, otro: String) = servicio.mismoNombre(uno, otro)

    override fun hijo(carpeta: Elemento, nombre: String) = elQueSeLlama(listar(carpeta), nombre)

    override fun padre(elemento: Elemento): Elemento? {
        if (elemento.id == raiz.id) return null
        val arriba = ficha(elemento).padre ?: return raiz
        if (arriba == servicio.raiz()) return raiz
        return (fichas[arriba] ?: servicio.ficha(arriba)?.let(::apuntar))?.let(::elementoDe) ?: raiz
    }

    override fun libre(carpeta: Elemento) = runCatching { servicio.libre() }.getOrNull()

    // ---- Contar y bajar. Los dos recorren lo mismo, para que las cuentas salgan ----

    override fun contenido(elemento: Elemento): Contenido {
        subidas.remove(clave(elemento))?.let { return it }
        return contar(ficha(elemento))
    }

    private fun contar(ficha: Ficha): Contenido {
        if (!ficha.esCarpeta) {
            if (!ficha.bajable) throw IOException(noBajable(ficha))
            return Contenido(1, if (ficha.conversion == null) ficha.tamano else convertido(ficha).length())
        }
        return bajables(ficha).fold(Contenido(0, 0)) { suma, hijo ->
            contar(hijo).let { Contenido(suma.archivos + it.archivos, suma.bytes + it.bytes) }
        }
    }

    /** Un acceso a otra carpeta puede llevar a la misma en la que está: dentro de una copia no se siguen. */
    private fun bajables(carpeta: Ficha) = hijos(carpeta).filter { it.bajable && !(it.esCarpeta && it.esAcceso) }

    private fun noBajable(ficha: Ficha) = "«${ficha.nombre}» solo se puede abrir en la aplicación de ${servicio.nombre}"

    private fun convertido(ficha: Ficha): File {
        val carpeta = convertidos().apply { mkdirs() }
        val archivo = File(carpeta, "${nombreValido(ficha.real)}-${ficha.modificado}.${ficha.conversion!!.extension}")
        if (archivo.exists()) return archivo
        val limite = System.currentTimeMillis() - UN_DIA
        carpeta.listFiles()?.filter { it.lastModified() < limite }?.forEach { it.delete() }
        val provisional = File(carpeta, "${archivo.name}.${Thread.currentThread().id}")
        try {
            servicio.bajar(ficha, provisional) {}
            if (!provisional.renameTo(archivo)) throw IOException("no se puede guardar «${ficha.nombre}»")
        } finally {
            provisional.delete()
        }
        return archivo
    }

    private class Cuenta(val control: Control) {
        private var total = 0L

        fun sumar(bytes: Long) {
            if (control.cancelado) throw Cancelado()
            total += bytes
            if (bytes > 0) control.avance(total)
        }
    }

    override fun descargar(origen: Elemento, carpeta: File, nombre: String, control: Control) =
        bajar(ficha(origen), File(carpeta, nombre), Cuenta(control))

    private fun bajar(ficha: Ficha, destino: File, cuenta: Cuenta) {
        cuenta.sumar(0)
        if (ficha.esCarpeta) {
            if (!destino.mkdirs() && !destino.isDirectory) throw IOException("no se puede crear la carpeta «${destino.name}»")
            bajables(ficha).forEach { hijo ->
                val libre = nombreLibre(nombreValido(hijo.nombre), hijo.esCarpeta) { File(destino, it).exists() }
                bajar(hijo, File(destino, libre), cuenta)
            }
            return
        }
        if (!ficha.bajable) throw IOException(noBajable(ficha))
        if (ficha.conversion == null) {
            servicio.bajar(ficha, destino, cuenta::sumar)
        } else {
            convertido(ficha).copyTo(destino)
            cuenta.sumar(destino.length())
        }
        if (ficha.modificado > 0) destino.setLastModified(ficha.modificado)
    }

    // ---- Subir y copiar ----

    override fun subir(origen: File, destino: Elemento, nombre: String, control: Control): Elemento {
        var archivos = 0
        var bytes = 0L
        val cuenta = Cuenta(control)
        var primera: Ficha? = null
        fun llevar(archivo: File, padre: String, suyo: String) {
            cuenta.sumar(0)
            if (!archivo.isDirectory) {
                val ficha = apuntar(servicio.subir(archivo, padre, suyo, cuenta::sumar))
                if (primera == null) primera = ficha
                archivos++
                bytes += ficha.tamano
                return
            }
            val carpeta = apuntar(servicio.crearCarpeta(padre, suyo))
            if (primera == null) primera = carpeta
            val dentro = archivo.listFiles() ?: throw IOException("no se puede leer «${archivo.name}»")
            val nombres = dentro.map { it.name }.sorted()
            // En la tablet no puede pasar, pero en otras unidades sí.
            nombres.groupBy { it.lowercase() }.values.filter { it.size > 1 }.forEach { (uno, otro) ->
                if (servicio.mismoNombre(uno, otro)) throw IOException("«$uno» y «$otro» serían el mismo archivo en ${servicio.nombre}")
            }
            dentro.forEach { llevar(it, carpeta.id, it.name) }
        }
        val padre = ficha(destino).real
        libre(destino, nombre)
        try {
            llevar(origen, padre, nombre)
        } catch (e: Exception) {
            // Lo que ha quedado a medias lo ha creado esta copia.
            primera?.let { runCatching { servicio.borrar(it) } }
            throw e
        }
        return primera!!.let {
            // La lista de una carpeta recién creada puede tardar unos segundos en estar completa.
            subidas[it.id] = Contenido(archivos, bytes)
            elementoDe(it)
        }
    }

    override fun reemplazar(elemento: Elemento, origen: File, control: Control): Elemento {
        val ficha = ficha(elemento)
        if (ficha.esCarpeta || !ficha.bajable || ficha.conversion != null) throw IOException("no se puede guardar en ${servicio.nombre}")
        return elementoDe(apuntar(servicio.sustituir(ficha, origen, Cuenta(control)::sumar)))
    }

    override fun comoCopia(elemento: Elemento): ComoCopia {
        val ficha = fichas[clave(elemento)] ?: return ComoCopia.IGUAL
        return when {
            // Un acceso a otra carpeta puede llevar a la misma en la que está.
            !ficha.bajable || ficha.esCarpeta && ficha.esAcceso -> ComoCopia.IMPOSIBLE
            ficha.conversion != null -> ComoCopia.CONVERTIDA
            else -> ComoCopia.IGUAL
        }
    }

    override fun copiar(origen: Elemento, destino: Elemento, nombre: String): Elemento {
        libre(destino, nombre)
        return elementoDe(duplicar(ficha(origen), ficha(destino).real, nombre))
    }

    private fun duplicar(ficha: Ficha, padre: String, nombre: String): Ficha {
        if (!ficha.esCarpeta) return apuntar(servicio.copiar(ficha, padre, sinExtension(ficha, nombre)))
        // Se mira antes de crear la copia: si va dentro de la misma carpeta, no debe copiarse a sí misma.
        val dentro = hijos(ficha).filter { !(it.esCarpeta && it.esAcceso) }
        val carpeta = apuntar(servicio.crearCarpeta(padre, nombre))
        try {
            dentro.forEach { duplicar(it, carpeta.id, it.nombre) }
        } catch (e: Exception) {
            runCatching { servicio.borrar(carpeta) }
            throw e
        }
        return carpeta
    }

    // ---- Cambiar ----

    private fun libre(carpeta: Elemento, nombre: String, menos: Elemento? = null) {
        val ocupa = hijo(carpeta, nombre) ?: return
        if (ocupa != menos) throw IOException("ya existe un elemento con ese nombre")
    }

    /** La extensión añadida al nombre solo existe en la app. */
    private fun sinExtension(ficha: Ficha, nombre: String) =
        ficha.conversion?.let { nombre.removeSuffix(".${it.extension}") } ?: nombre

    override fun crearCarpeta(padre: Elemento, nombre: String): Elemento {
        libre(padre, nombre)
        return elementoDe(apuntar(servicio.crearCarpeta(ficha(padre).real, nombre)))
    }

    override fun renombrar(elemento: Elemento, nombre: String): Elemento {
        val carpeta = padre(elemento) ?: throw IOException("no se le puede cambiar el nombre")
        return mover(elemento, carpeta, nombre)
    }

    override fun mover(origen: Elemento, destino: Elemento, nombre: String): Elemento {
        val ficha = ficha(origen)
        libre(destino, nombre, menos = origen)
        return elementoDe(apuntar(servicio.cambiar(ficha, sinExtension(ficha, nombre), ficha(destino).real)))
    }

    override fun aPapelera(elemento: Elemento): Borrado {
        val carpeta = padre(elemento) ?: throw IOException("no se puede eliminar")
        val guardado = apuntar(servicio.aPapelera(ficha(elemento)))
        return Borrado(elementoDe(guardado), carpeta, elemento.nombre)
    }

    override fun restaurar(borrado: Borrado): Elemento {
        val ficha = fichas[clave(borrado.guardado)] ?: (if (conPapelera) null else servicio.ficha(clave(borrado.guardado))) ?: throw IOException("ya no se puede recuperar desde aquí; mira en la papelera de ${servicio.nombre}")
        val nombre = nombreLibre(borrado.nombre, ficha.esCarpeta) { hijo(borrado.carpeta, it) != null }
        return elementoDe(apuntar(servicio.restaurar(ficha, ficha(borrado.carpeta).real, nombre)))
    }

    override fun borrar(elemento: Elemento) {
        servicio.borrar(ficha(elemento))
        fichas.remove(clave(elemento))
    }

    /** Las transferencias preguntan al [Control] antes de cada trozo, y él espera mientras dura la pausa. */
    override fun pausar(pausa: Boolean) = Unit

    private companion object {
        const val UN_DIA = 24 * 60 * 60 * 1000L
    }
}
