package app.explorador.nube

import app.explorador.Borrado
import app.explorador.Cancelado
import app.explorador.Contenido
import app.explorador.Control
import app.explorador.Elemento
import app.explorador.UnidadNube
import app.explorador.nombreValido
import java.io.File
import java.io.IOException

/**
 * Una nube de la que algunos archivos se mantienen en el dispositivo. Es la misma unidad, pero sin conexión, o si el
 * servicio falla, enseña y abre lo que hay aquí. Para cambiar algo sigue haciendo falta la conexión, salvo lo que hay dentro de un archivo.
 */
class UnidadConCopias(
    val base: UnidadNube,
    /** Las de la cuenta abierta ahora. */
    private val lasCopias: () -> Copias,
    /** Si el servicio puede decir qué hay. */
    private val enLinea: () -> Boolean = { true },
    /** Si además se puede descargar y subir: MEGA recuerda qué hay aunque se pierda la conexión. */
    private val conRed: () -> Boolean = enLinea,
    /** Ha cambiado algo que puede tocar a lo que se mantiene. */
    private val alTocar: () -> Unit = {},
) : UnidadNube by base {
    val copias get() = lasCopias()
    val conectada get() = conRed()

    /** Lo último que se ha enseñado no viene del servicio, sino de lo que hay aquí. */
    @Volatile var desdeAqui = false
        private set

    private fun <T> oAqui(id: String, aqui: () -> T, alli: () -> T): T {
        val conocido = copias.conoce(id)
        if (conocido && !enLinea()) {
            desdeAqui = true
            return aqui()
        }
        return try {
            alli().also { desdeAqui = false }
        } catch (e: IOException) {
            if (e is Cancelado || !conocido) throw e
            desdeAqui = true
            aqui()
        }
    }

    override fun elemento(id: String): Elemento? = oAqui(id, { copias.elemento(id) }) { base.elemento(id)?.let(copias::comoSeVe) }

    override fun listar(carpeta: Elemento): List<Elemento> = oAqui(carpeta.id, { copias.listar(carpeta.id) }) {
        val dentro = base.listar(carpeta)
        if (copias.mantiene(carpeta.id)) {
            val antes = copias.faltan()
            copias.anotarCarpeta(carpeta.id, dentro, base::comoCopia)
            if (copias.faltan() != antes) alTocar()
        }
        dentro.map(copias::comoSeVe)
    }

    override fun hijo(carpeta: Elemento, nombre: String) = elQueSeLlama(listar(carpeta), nombre)

    override fun padre(elemento: Elemento): Elemento? = oAqui(elemento.id, { copias.padre(elemento.id) }) { base.padre(elemento) }

    override fun libre(carpeta: Elemento) = if (enLinea()) base.libre(carpeta) else null

    // ---- Sacar copias. Las dos eligen de dónde de la misma manera, para que las cuentas salgan ----

    /** La copia de aquí, si sirve lo mismo que descargarlo. */
    private fun suelto(elemento: Elemento) = if (elemento.esCarpeta) null else copias.paraUsar(elemento, cualquiera = !conRed())

    private fun carpetaDeAqui(elemento: Elemento) = elemento.esCarpeta && !conRed() && copias.conoce(elemento.id)

    override fun contenido(elemento: Elemento): Contenido {
        suelto(elemento)?.let { return Contenido(1, it.length()) }
        if (!carpetaDeAqui(elemento)) return base.contenido(elemento)
        return copias.listar(elemento.id).filter(::sirve).map(::contenido).fold(Contenido(0, 0)) { suma, otro ->
            Contenido(suma.archivos + otro.archivos, suma.bytes + otro.bytes)
        }
    }

    /** Sin conexión, una carpeta solo se copia si está entera. */
    private fun sirve(elemento: Elemento): Boolean {
        if (elemento.esCarpeta || copias.paraUsar(elemento, cualquiera = true) != null) return true
        throw IOException("«${elemento.nombre}» no está en este dispositivo y no hay conexión con $nombre")
    }

    override fun descargar(origen: Elemento, carpeta: File, nombre: String, control: Control) {
        var hecho = 0L
        fun llevar(elemento: Elemento, destino: File) {
            if (control.cancelado) throw Cancelado()
            if (elemento.esCarpeta) {
                if (!destino.mkdirs() && !destino.isDirectory) throw IOException("no se puede crear la carpeta «${destino.name}»")
                copias.listar(elemento.id).filter(::sirve).forEach { llevar(it, File(destino, nombreValido(it.nombre))) }
                return
            }
            val copia = copias.paraUsar(elemento, cualquiera = true) ?: throw IOException("«${elemento.nombre}» no está en este dispositivo")
            copia.inputStream().use { entrada ->
                destino.outputStream().use { salida ->
                    val trozo = ByteArray(TROZO)
                    while (true) {
                        if (control.cancelado) throw Cancelado()
                        val leidos = entrada.read(trozo)
                        if (leidos < 0) break
                        salida.write(trozo, 0, leidos)
                        hecho += leidos
                        control.avance(hecho)
                    }
                }
            }
            destino.setLastModified(copia.lastModified())
        }
        if (suelto(origen) != null || carpetaDeAqui(origen)) llevar(origen, File(carpeta, nombre)) else base.descargar(origen, carpeta, nombre, control)
    }

    // ---- Cambios ----

    private fun <T> tocar(accion: () -> T): T = accion().also { if (copias.hayAlgo) alTocar() }

    private fun sinCambios(elemento: Elemento) {
        if (copias.hayCambiosEn(elemento.id)) throw IOException("tiene cambios de este dispositivo sin subir: espera a que se suban a $nombre")
    }

    override fun crearCarpeta(padre: Elemento, nombre: String) = tocar { base.crearCarpeta(padre, nombre) }
    override fun renombrar(elemento: Elemento, nombre: String) = tocar { base.renombrar(elemento, nombre).also { copias.seHaMovido(elemento.id, it.id) } }
    override fun mover(origen: Elemento, destino: Elemento, nombre: String) = tocar { base.mover(origen, destino, nombre).also { copias.seHaMovido(origen.id, it.id) } }
    override fun copiar(origen: Elemento, destino: Elemento, nombre: String) = tocar { base.copiar(origen, destino, nombre) }
    override fun subir(origen: File, destino: Elemento, nombre: String, control: Control) = tocar { base.subir(origen, destino, nombre, control) }
    override fun restaurar(borrado: Borrado) = tocar { base.restaurar(borrado) }

    override fun aPapelera(elemento: Elemento): Borrado {
        sinCambios(elemento)
        return tocar { base.aPapelera(elemento) }
    }

    override fun borrar(elemento: Elemento) {
        sinCambios(elemento)
        tocar { base.borrar(elemento) }
    }

    private companion object {
        const val TROZO = 256 * 1024
    }
}
