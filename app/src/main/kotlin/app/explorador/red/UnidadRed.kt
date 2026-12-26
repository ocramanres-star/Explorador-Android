package app.explorador.red

import app.explorador.Borrado
import app.explorador.Cancelado
import app.explorador.Contenido
import app.explorador.Control
import app.explorador.Elemento
import app.explorador.UnidadNube
import app.explorador.nombreLibre
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msdtyp.FileTime
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileAllInformation
import com.hierynomus.msfscc.fileinformation.FileBasicInformation
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.transport.TransportException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.common.SMBRuntimeException
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskEntry
import com.hierynomus.smbj.share.DiskShare
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.transport.SMBTransportFactories
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.EnumSet
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Las carpetas compartidas de un servidor de la red local. Habla SMB 2 y 3, los de Windows, Samba y los discos de red. */
class UnidadRed(val servidor: Servidor, private val contrasena: () -> String) : UnidadNube {
    override val nombre get() = servidor.nombre
    override val raiz = Elemento(servidor.prefijo, servidor.nombre, esCarpeta = true)
    override val extraible = false
    override val conPapelera get() = false

    private var cliente: SMBClient? = null
    private var conexion: Connection? = null
    private var sesion: Session? = null
    private val compartidas = HashMap<String, DiskShare>()

    // ---- Direcciones: «smb:clave/compartida/carpeta/archivo» ----

    /** Una ruta dentro de una carpeta compartida. [ruta] va separada por «\», como la quiere el servidor. */
    private class Sitio(val compartida: String, val ruta: String)

    override fun contiene(id: String) = id.startsWith(servidor.prefijo)

    private fun sitio(elemento: Elemento) = sitio(elemento.id)

    private fun sitio(id: String): Sitio {
        val partes = id.removePrefix(servidor.prefijo).split('/')
        if (partes.first().isEmpty()) throw IOException("aquí solo hay carpetas compartidas")
        if (partes.any { it == ".." || it == "." }) throw IOException("esa dirección no es válida")
        return Sitio(partes.first(), partes.drop(1).joinToString("\\"))
    }

    private fun dentro(carpeta: Elemento, nombre: String) = "${carpeta.id.trimEnd('/')}/$nombre"

    private fun esRaiz(elemento: Elemento) = elemento.id == servidor.prefijo

    private fun esCompartida(elemento: Elemento) = '/' !in elemento.id.removePrefix(servidor.prefijo)

    override fun padre(elemento: Elemento): Elemento? {
        if (esRaiz(elemento)) return null
        val arriba = elemento.id.substringBeforeLast('/')
        return if (esCompartida(elemento)) raiz else Elemento(arriba, arriba.substringAfterLast('/'), esCarpeta = true)
    }

    // ---- Mirar ----

    override fun elemento(id: String): Elemento? {
        if (id == servidor.prefijo) return raiz
        val sitio = sitio(id)
        if (sitio.ruta.isEmpty()) return con(sitio.compartida) { Elemento(id, sitio.compartida, esCarpeta = true) }
        return con(sitio.compartida) { datos(it, sitio.ruta)?.let { suyos -> elementoDe(id, suyos) } }
    }

    private fun elementoDe(id: String, datos: FileAllInformation): Elemento {
        val estandar = datos.standardInformation
        return Elemento(
            id, id.substringAfterLast('/'), estandar.isDirectory,
            if (estandar.isDirectory) 0 else estandar.endOfFile, datos.basicInformation.lastWriteTime.toEpochMillis(),
        )
    }

    /** Null si no existe. */
    private fun datos(disco: DiskShare, ruta: String): FileAllInformation? = try {
        disco.getFileInformation(ruta)
    } catch (e: SMBApiException) {
        if (e.status in NO_ESTA) null else throw e
    }

    override fun listar(carpeta: Elemento): List<Elemento> {
        if (esRaiz(carpeta)) return listarCompartidas()
        val sitio = sitio(carpeta)
        return con(sitio.compartida) { disco -> hijos(disco, sitio.ruta).map { Elemento(dentro(carpeta, it.fileName), it.fileName, it.esCarpeta, it.tamano, it.lastWriteTime.toEpochMillis()) } }
    }

    private fun hijos(disco: DiskShare, ruta: String) = disco.list(ruta).filter { it.fileName != "." && it.fileName != ".." && it.fileName != APARTE }

    private val FileIdBothDirectoryInformation.esCarpeta get() = fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
    private val FileIdBothDirectoryInformation.tamano get() = if (esCarpeta) 0 else endOfFile

    private fun listarCompartidas(): List<Elemento> {
        val nombres = if (servidor.compartida.isNotEmpty()) listOf(servidor.compartida) else conectado { sesion ->
            val servicio = ServerService(SMBTransportFactories.SRVSVC.getTransport(sesion))
            // Ni impresoras ni las que Windows reserva para administrar, que acaban en «$».
            servicio.shares1.filter { it.type and TIPO == DISCO && !it.netName.endsWith("$") }.map { it.netName }
        }
        return nombres.map { Elemento(servidor.prefijo + it, it, esCarpeta = true) }
    }

    override fun libre(carpeta: Elemento): Long? =
        if (esRaiz(carpeta)) null else runCatching { con(sitio(carpeta).compartida) { it.shareInformation.callerFreeSpace } }.getOrNull()

    override fun hijo(carpeta: Elemento, nombre: String): Elemento? =
        if (esRaiz(carpeta)) listar(carpeta).firstOrNull { it.nombre.equals(nombre, ignoreCase = true) } else elemento(dentro(carpeta, nombre))

    /** Para el servidor, «Foto» y «foto» son lo mismo. */
    override fun esElMismo(a: Elemento, b: Elemento) = a.id.equals(b.id, ignoreCase = true)

    override fun contenido(elemento: Elemento): Contenido {
        val sitio = sitio(elemento)
        return con(sitio.compartida) { disco ->
            val suyos = datos(disco, sitio.ruta)?.standardInformation
            when {
                sitio.ruta.isNotEmpty() && suyos == null -> throw IOException("ya no existe")
                suyos != null && !suyos.isDirectory -> Contenido(1, suyos.endOfFile)
                else -> contar(disco, sitio.ruta)
            }
        }
    }

    private fun contar(disco: DiskShare, ruta: String): Contenido = hijos(disco, ruta).fold(Contenido(0, 0)) { suma, hijo ->
        val suyo = if (hijo.esCarpeta) contar(disco, unir(ruta, hijo.fileName)) else Contenido(1, hijo.endOfFile)
        Contenido(suma.archivos + suyo.archivos, suma.bytes + suyo.bytes)
    }

    // ---- Traer y llevar ----

    override fun descargar(origen: Elemento, carpeta: File, nombre: String, control: Control) {
        val sitio = sitio(origen)
        con(sitio.compartida) { disco -> bajar(disco, sitio.ruta, origen.esCarpeta, File(carpeta, nombre), Cuenta(control)) }
    }

    private class Cuenta(val control: Control) {
        private var total = 0L

        fun sumar(bytes: Int) {
            if (control.cancelado) throw Cancelado()
            total += bytes
            control.avance(total)
        }
    }

    private fun bajar(disco: DiskShare, ruta: String, esCarpeta: Boolean, destino: File, cuenta: Cuenta) {
        if (esCarpeta) {
            if (!destino.mkdirs() && !destino.isDirectory) throw IOException("no se puede crear la carpeta «${destino.name}»")
            hijos(disco, ruta).forEach { hijo ->
                // El nombre lo pone el servidor: no puede sacar nada de la carpeta elegida.
                if ('/' in hijo.fileName || '\\' in hijo.fileName) throw IOException("«${hijo.fileName}» no es un nombre válido")
                bajar(disco, unir(ruta, hijo.fileName), hijo.esCarpeta, File(destino, hijo.fileName), cuenta)
            }
            return
        }
        val fecha = abrir(disco, ruta, LEER, SMB2CreateDisposition.FILE_OPEN).use { archivo ->
            destino.outputStream().use { salida ->
                val trozo = ByteArray(TROZO)
                val largo = archivo.length
                var sitio = 0L
                while (sitio < largo) {
                    cuenta.sumar(0)
                    val leidos = archivo.read(trozo, sitio, 0, trozo.size)
                    if (leidos <= 0) break
                    salida.write(trozo, 0, leidos)
                    sitio += leidos
                    cuenta.sumar(leidos)
                }
            }
            archivo.fileInformation.basicInformation.lastWriteTime.toEpochMillis()
        }
        destino.setLastModified(fecha)
    }

    override fun subir(origen: File, destino: Elemento, nombre: String, control: Control): Elemento {
        val nuevo = dentro(destino, nombre)
        val sitio = sitio(nuevo)
        if (sitio.ruta.isEmpty()) throw IOException("elige una carpeta compartida")
        con(sitio.compartida) { llevar(it, origen, sitio.ruta, Cuenta(control)) }
        return elemento(nuevo) ?: throw IOException("el servidor no muestra lo que se ha copiado")
    }

    private fun llevar(disco: DiskShare, origen: File, ruta: String, cuenta: Cuenta) {
        if (origen.isDirectory) {
            disco.mkdir(ruta)
            val dentro = origen.listFiles() ?: throw IOException("no se puede leer «${origen.name}»")
            dentro.forEach { llevar(disco, it, unir(ruta, it.name), cuenta) }
            return
        }
        val archivo = abrir(disco, ruta, ESCRIBIR, SMB2CreateDisposition.FILE_CREATE)
        try {
            archivo.use {
                origen.inputStream().use { entrada ->
                    val trozo = ByteArray(TROZO)
                    var sitio = 0L
                    while (true) {
                        cuenta.sumar(0)
                        val leidos = entrada.read(trozo)
                        if (leidos < 0) break
                        var puestos = 0
                        while (puestos < leidos) puestos += archivo.write(trozo, sitio + puestos, puestos, leidos - puestos).toInt()
                        sitio += leidos
                        cuenta.sumar(leidos)
                    }
                }
                // No todos los servidores dejan poner la fecha, y sin ella la copia sirve igual.
                runCatching { ponerFecha(archivo, origen.lastModified()) }
            }
        } catch (e: Exception) {
            // Este archivo lo ha creado esta copia: a medias no sirve.
            runCatching { disco.rm(ruta) }
            throw e
        }
    }

    private fun ponerFecha(archivo: DiskEntry, fecha: Long) = archivo.setFileInformation(
        FileBasicInformation(
            FileBasicInformation.DONT_SET, FileBasicInformation.DONT_SET, FileTime.ofEpochMillis(fecha), FileBasicInformation.DONT_SET,
            FileAttributes.FILE_ATTRIBUTE_NORMAL.value,
        ),
    )

    override fun copiar(origen: Elemento, destino: Elemento, nombre: String): Elemento {
        val (desde, nuevo) = sitio(origen) to dentro(destino, nombre)
        val hasta = sitio(nuevo)
        if (hasta.ruta.isEmpty()) throw IOException("elige una carpeta compartida")
        con(desde.compartida) { disco -> con(hasta.compartida) { otro -> duplicar(disco, desde.ruta, origen.esCarpeta, otro, hasta.ruta) } }
        return elemento(nuevo) ?: throw IOException("el servidor no muestra la copia")
    }

    private fun duplicar(disco: DiskShare, ruta: String, esCarpeta: Boolean, otro: DiskShare, nueva: String) {
        if (esCarpeta) {
            otro.mkdir(nueva)
            return hijos(disco, ruta).forEach { duplicar(disco, unir(ruta, it.fileName), it.esCarpeta, otro, unir(nueva, it.fileName)) }
        }
        abrir(disco, ruta, LEER, SMB2CreateDisposition.FILE_OPEN).use { original ->
            val copia = abrir(otro, nueva, ESCRIBIR, SMB2CreateDisposition.FILE_CREATE)
            try {
                copia.use {
                    val fecha = original.fileInformation.basicInformation.lastWriteTime.toEpochMillis()
                    // Si el servidor sabe copiar por su cuenta, los datos no viajan. Si no, pasan por aquí.
                    if (disco !== otro || runCatching { original.remoteCopyTo(copia) }.isFailure || copia.length != original.length) {
                        val trozo = ByteArray(TROZO)
                        val largo = original.length
                        var sitio = 0L
                        while (sitio < largo) {
                            val leidos = original.read(trozo, sitio, 0, trozo.size)
                            if (leidos <= 0) break
                            var puestos = 0
                            while (puestos < leidos) puestos += copia.write(trozo, sitio + puestos, puestos, leidos - puestos).toInt()
                            sitio += leidos
                        }
                    }
                    runCatching { ponerFecha(copia, fecha) }
                }
            } catch (e: Exception) {
                runCatching { otro.rm(nueva) }
                throw e
            }
        }
    }

    // ---- Cambiar ----

    override fun crearCarpeta(padre: Elemento, nombre: String): Elemento {
        val nueva = dentro(padre, nombre)
        val sitio = sitio(nueva)
        if (sitio.ruta.isEmpty()) throw IOException("las carpetas compartidas se crean en el propio servidor")
        con(sitio.compartida) { it.mkdir(sitio.ruta) }
        return elemento(nueva) ?: throw IOException("el servidor no muestra la carpeta nueva")
    }

    override fun renombrar(elemento: Elemento, nombre: String): Elemento {
        if (esRaiz(elemento) || esCompartida(elemento)) throw IOException("el nombre de una carpeta compartida se cambia en el propio servidor")
        return llevarA(elemento, "${elemento.id.substringBeforeLast('/')}/$nombre")
    }

    override fun mover(origen: Elemento, destino: Elemento, nombre: String): Elemento {
        if (esCompartida(origen)) throw IOException("no se puede mover una carpeta compartida entera")
        val nuevo = dentro(destino, nombre)
        if (sitio(nuevo).ruta.isEmpty()) throw IOException("elige una carpeta compartida")
        if (sitio(origen).compartida.equals(sitio(nuevo).compartida, ignoreCase = true)) return llevarA(origen, nuevo)
        // Entre dos carpetas compartidas hay que copiar. El original solo se quita si la copia está entera.
        val copia = copiar(origen, destino, nombre)
        if (contenido(copia) != contenido(origen)) throw IOException("la copia no está completa; se conserva el original")
        borrar(origen)
        return copia
    }

    private fun llevarA(elemento: Elemento, nuevo: String): Elemento {
        val (antes, despues) = sitio(elemento) to sitio(nuevo)
        con(antes.compartida) { disco ->
            entrada(disco, antes.ruta, elemento.esCarpeta).use { it.rename(despues.ruta, false) }
        }
        return Elemento(nuevo, nuevo.substringAfterLast('/'), elemento.esCarpeta, elemento.tamano, elemento.modificado)
    }

    /** Lo que se reemplaza o se mueve a otra unidad se aparta unos días, para poder deshacerlo. */
    override fun aPapelera(elemento: Elemento): Borrado {
        if (esRaiz(elemento) || esCompartida(elemento)) throw IOException("no se puede eliminar una carpeta compartida")
        val carpeta = padre(elemento) ?: throw IOException("no se puede eliminar")
        val compartida = sitio(elemento).compartida
        val lugar = "$APARTE\\${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(8)}"
        con(compartida) { disco ->
            if (datos(disco, APARTE) == null) disco.mkdir(APARTE)
            limpiar(disco)
            disco.mkdir(lugar)
        }
        val guardado = llevarA(elemento, "${servidor.prefijo}$compartida/${lugar.replace('\\', '/')}/${elemento.nombre}")
        return Borrado(guardado, carpeta, elemento.nombre)
    }

    private fun limpiar(disco: DiskShare) {
        val limite = System.currentTimeMillis() - DIAS * 24 * 60 * 60 * 1000L
        disco.list(APARTE).filter { suyo -> suyo.fileName.substringBefore('-').toLongOrNull()?.let { it < limite } == true }
            .forEach { runCatching { disco.rmdir("$APARTE\\${it.fileName}", true) } }
    }

    override fun restaurar(borrado: Borrado): Elemento {
        val nombre = nombreLibre(borrado.nombre, borrado.guardado.esCarpeta) { hijo(borrado.carpeta, it) != null }
        val vuelto = mover(borrado.guardado, borrado.carpeta, nombre)
        runCatching { sitio(padre(borrado.guardado)!!).let { sitio -> con(sitio.compartida) { it.rmdir(sitio.ruta, false) } } }
        return vuelto
    }

    override fun borrar(elemento: Elemento) {
        if (esRaiz(elemento) || esCompartida(elemento)) throw IOException("no se puede eliminar una carpeta compartida")
        val sitio = sitio(elemento)
        con(sitio.compartida) { if (elemento.esCarpeta) it.rmdir(sitio.ruta, true) else it.rm(sitio.ruta) }
    }

    /** Las copias se paran entre un trozo y otro. */
    override fun pausar(pausa: Boolean) = Unit

    private fun abrir(disco: DiskShare, ruta: String, acceso: Set<AccessMask>, como: SMB2CreateDisposition) = disco.openFile(
        ruta, acceso, EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL), EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ),
        como, EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
    )

    private fun entrada(disco: DiskShare, ruta: String, esCarpeta: Boolean): DiskEntry = disco.open(
        ruta, EnumSet.of(AccessMask.DELETE, AccessMask.FILE_READ_ATTRIBUTES), EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL), SMB2ShareAccess.ALL,
        SMB2CreateDisposition.FILE_OPEN, EnumSet.of(if (esCarpeta) SMB2CreateOptions.FILE_DIRECTORY_FILE else SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
    )

    private fun unir(ruta: String, nombre: String) = if (ruta.isEmpty()) nombre else "$ruta\\$nombre"

    // ---- Conexión ----

    private fun <T> con(compartida: String, hacer: (DiskShare) -> T): T = conectado { sesion ->
        val disco = synchronized(compartidas) {
            compartidas[compartida]?.takeIf { it.isConnected }
                ?: (sesion.connectShare(compartida) as? DiskShare ?: throw IOException("«$compartida» no es una carpeta")).also { compartidas[compartida] = it }
        }
        hacer(disco)
    }

    /** Los servidores cierran las conexiones que no se usan: si es eso, se abre otra antes de empezar. */
    private fun <T> conectado(hacer: (Session) -> T): T = try {
        hacer(abierta())
    } catch (e: Cancelado) {
        throw e
    } catch (e: Exception) {
        if (e.deRed()) cerrar()
        throw IOException(explicar(e), e)
    }

    @Synchronized private fun abierta(): Session {
        val actual = conexion
        sesion?.takeIf { actual?.isConnected == true && vive(it) }?.let { return it }
        cerrar()
        val (sitio, puerto) = Servidor.puerto(servidor.direccion)
        val nuevo = SMBClient(AJUSTES).also { cliente = it }
        val conectada = nuevo.connect(sitio, puerto).also { conexion = it }
        return conectada.authenticate(identidad()).also {
            sesion = it
            usada = System.nanoTime()
        }
    }

    private var usada = 0L

    /** Tras un rato sin usarla se comprueba, porque la tablet puede haber estado dormida. */
    private fun vive(sesion: Session): Boolean {
        val ahora = System.nanoTime()
        val reciente = ahora - usada < TimeUnit.SECONDS.toNanos(30)
        usada = ahora
        return reciente || runCatching { sesion.connectShare("IPC$").close() }.isSuccess
    }

    private fun identidad(): AuthenticationContext {
        if (servidor.usuario.isEmpty()) return AuthenticationContext.guest()
        val (dominio, usuario) = servidor.usuario.split('\\', limit = 2).let { if (it.size == 2) it[0] to it[1] else "" to it[0] }
        return AuthenticationContext(usuario, contrasena().toCharArray(), dominio)
    }

    @Synchronized fun cerrar() {
        synchronized(compartidas) { compartidas.clear() }
        sesion = null
        // Si la red se ha caído, despedirse esperaría en vano.
        runCatching { conexion?.close(true) }
        runCatching { cliente?.close() }
        conexion = null
        cliente = null
    }

    private fun Throwable.deRed() = generateSequence(this) { it.cause }.any { it is TransportException || it is java.net.SocketException || it is java.util.concurrent.TimeoutException }

    companion object {
        /** Donde se aparta lo reemplazado, en la raíz de cada carpeta compartida. */
        const val APARTE = ".piexplorer"
        private const val DIAS = 7
        private const val TROZO = 1024 * 1024

        /** De los tipos de recurso compartido, la parte que no son marcas, y el que es un disco. */
        private const val TIPO = 0xFFFF
        private const val DISCO = 0
        private val LEER = EnumSet.of(AccessMask.GENERIC_READ)
        private val ESCRIBIR = EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE)
        private val NO_ESTA = setOf(
            NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND, NtStatus.STATUS_NO_SUCH_FILE, NtStatus.STATUS_DELETE_PENDING,
        )
        private val AJUSTES: SmbConfig by lazy {
            SmbConfig.builder().withTimeout(20, TimeUnit.SECONDS).withSoTimeout(0).withMultiProtocolNegotiate(true).build()
        }

        fun explicar(error: Throwable): String {
            val causas = generateSequence(error) { it.cause }.toList()
            causas.firstNotNullOfOrNull { it as? SMBApiException }?.let { deServidor(it) }?.let { return it }
            return when {
                causas.any { it is UnknownHostException } -> "no se encuentra ese servidor en la red"
                causas.any { it is ConnectException || it is NoRouteToHostException || it is SocketTimeoutException } -> "el servidor no responde; comprueba que está encendido y en la misma red"
                causas.any { it is TransportException || it is java.util.concurrent.TimeoutException || it is java.net.SocketException } -> "se ha perdido la conexión con el servidor"
                error is IOException && error !is TransportException && error.message != null -> error.message!!
                error is SMBRuntimeException -> "el servidor ha respondido con un error"
                else -> error.message ?: "error de la red"
            }
        }

        private fun deServidor(error: SMBApiException): String = when (error.status) {
            NtStatus.STATUS_LOGON_FAILURE, NtStatus.STATUS_ACCOUNT_DISABLED, NtStatus.STATUS_LOGON_TYPE_NOT_GRANTED -> "el usuario o la contraseña no son correctos"
            NtStatus.STATUS_PASSWORD_EXPIRED -> "la contraseña ha caducado"
            NtStatus.STATUS_ACCESS_DENIED -> "no tienes permiso en el servidor"
            NtStatus.STATUS_BAD_NETWORK_NAME -> "esa carpeta compartida no existe"
            NtStatus.STATUS_OBJECT_NAME_COLLISION -> "ya existe un elemento con ese nombre"
            NtStatus.STATUS_SHARING_VIOLATION -> "otro programa lo está usando"
            NtStatus.STATUS_DISK_FULL -> "no queda espacio en el servidor"
            NtStatus.STATUS_OBJECT_NAME_INVALID -> "el servidor no admite ese nombre"
            in NO_ESTA -> "ya no existe"
            else -> "error del servidor (${error.status.name.removePrefix("STATUS_").lowercase().replace('_', ' ')})"
        }
    }
}
