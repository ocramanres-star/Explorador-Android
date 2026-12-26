package app.explorador.mega

import app.explorador.Borrado
import app.explorador.Cancelado
import app.explorador.Contenido
import app.explorador.Control
import app.explorador.Elemento
import app.explorador.UnidadNube
import app.explorador.nombreLibre
import nz.mega.sdk.MegaApiJava
import nz.mega.sdk.MegaCancelToken
import nz.mega.sdk.MegaError
import nz.mega.sdk.MegaNode
import nz.mega.sdk.MegaRequest
import nz.mega.sdk.MegaRequestListenerInterface
import nz.mega.sdk.MegaTransfer
import nz.mega.sdk.MegaTransferListenerInterface
import nz.mega.sdk.MegaUploadOptions
import java.io.File
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Los archivos de MEGA, a través de su SDK oficial. Necesita una sesión ya abierta. */
class UnidadMega(
    /** Abrir el SDK tarda: no se hace hasta que se usa, y siempre fuera del hilo principal. */
    private val abrirApi: () -> MegaApiJava,
    private val conectada: () -> Boolean = { true },
    private val espacioLibre: () -> Long? = { null },
) : UnidadNube {
    private val api get() = abrirApi()
    override val nombre = "MEGA"
    override val raiz = RAIZ
    override val extraible = false

    override fun contiene(id: String) = id.startsWith(PREFIJO)

    override fun elemento(id: String) = if (id == RAIZ.id) RAIZ else nodoDe(id)?.let(::elementoDe)

    override fun listar(carpeta: Elemento): List<Elemento> = api.getChildren(nodo(carpeta)).orEmpty().map(::elementoDe)

    override fun padre(elemento: Elemento): Elemento? {
        if (elemento == RAIZ) return null
        return nodoDe(elemento.id)?.let(api::getParentNode)?.let(::elementoDe)
    }

    override fun libre(carpeta: Elemento) = espacioLibre()

    override fun contenido(elemento: Elemento): Contenido {
        val nodo = nodo(elemento)
        if (nodo.isFile) return Contenido(1, nodo.size)
        return pedir({ api.getFolderInfo(nodo, it) }) { peticion ->
            // Sin contar las versiones anteriores que guarda MEGA: no se descargan.
            peticion.megaFolderInfo.let { Contenido(it.numFiles, it.currentSize) }
        }
    }

    override fun descargar(origen: Elemento, carpeta: File, nombre: String, control: Control) {
        val nodo = nodo(origen)
        transferir(control) { testigo, oyente ->
            api.startDownload(
                nodo, carpeta.path + "/", nombre, null, false, testigo,
                MegaTransfer.COLLISION_CHECK_ASSUMEDIFFERENT, MegaTransfer.COLLISION_RESOLUTION_NEW_WITH_N, oyente,
            )
        }
    }

    override fun subir(origen: File, destino: Elemento, nombre: String, control: Control): Elemento {
        val carpeta = nodo(destino)
        val opciones = MegaUploadOptions.createInstance().apply { fileName = nombre }
        transferir(control) { testigo, oyente -> api.startUpload(origen.path, carpeta, testigo, opciones, oyente) }
        return api.getChildNode(carpeta, nombre)?.let(::elementoDe)
            ?: throw IOException("MEGA no muestra el archivo subido")
    }

    override fun copiar(origen: Elemento, destino: Elemento, nombre: String): Elemento {
        val (nodo, carpeta) = nodo(origen) to nodo(destino)
        val nuevo = pedir({ api.copyNode(nodo, carpeta, nombre, it) }) { it.nodeHandle }
        return hecho(nuevo)
    }

    override fun mover(origen: Elemento, destino: Elemento, nombre: String): Elemento {
        val (nodo, carpeta) = nodo(origen) to nodo(destino)
        pedir({ api.moveNode(nodo, carpeta, nombre, it) }) {}
        // Al moverlo o cambiarle el nombre conserva su identificador.
        return Elemento(origen.id, nombre, origen.esCarpeta, origen.tamano, origen.modificado)
    }

    override fun crearCarpeta(padre: Elemento, nombre: String): Elemento {
        val carpeta = nodo(padre)
        // MEGA permite dos carpetas con el mismo nombre; aquí no.
        if (api.getChildNode(carpeta, nombre) != null) throw IOException("ya existe un elemento con ese nombre")
        return hecho(pedir({ api.createFolder(nombre, carpeta, it) }) { it.nodeHandle })
    }

    override fun renombrar(elemento: Elemento, nombre: String): Elemento {
        val nodo = nodo(elemento)
        val ocupado = api.getParentNode(nodo)?.let { api.getChildNode(it, nombre) }
        if (ocupado != null && ocupado.handle != nodo.handle) throw IOException("ya existe un elemento con ese nombre")
        pedir({ api.renameNode(nodo, nombre, it) }) {}
        return Elemento(elemento.id, nombre, elemento.esCarpeta, elemento.tamano, elemento.modificado)
    }

    override fun aPapelera(elemento: Elemento): Borrado {
        val papelera = api.rubbishNode ?: throw IOException("no se encuentra la papelera de MEGA")
        val nodo = nodo(elemento)
        val carpeta = padre(elemento) ?: throw IOException("no se puede eliminar")
        pedir({ api.moveNode(nodo, papelera, it) }) {}
        return Borrado(elemento, carpeta, elemento.nombre)
    }

    override fun restaurar(borrado: Borrado): Elemento {
        val nombre = nombreLibre(borrado.nombre, borrado.guardado.esCarpeta) { hijo(borrado.carpeta, it) != null }
        return mover(borrado.guardado, borrado.carpeta, nombre)
    }

    override fun borrar(elemento: Elemento) {
        val nodo = nodo(elemento)
        pedir({ api.remove(nodo, it) }) {}
    }

    override fun vigente(id: String): Elemento? {
        val nodo = nodoDe(id) ?: return null
        val papelera = api.rubbishNode?.handle
        val borrado = generateSequence(nodo) { api.getParentNode(it) }.any { it.handle == papelera }
        return if (borrado) null else elementoDe(nodo)
    }

    /** MEGA guarda como otra versión lo que se sube con el mismo nombre. */
    override fun reemplazar(elemento: Elemento, origen: File, control: Control): Elemento {
        val carpeta = padre(elemento) ?: throw IOException("ya no existe en MEGA")
        return subir(origen, carpeta, elemento.nombre, control)
    }

    override fun pausar(pausa: Boolean) = api.pauseTransfers(pausa)

    private fun hecho(clave: Long) =
        api.getNodeByHandle(clave)?.let(::elementoDe) ?: throw IOException("MEGA no muestra el elemento nuevo")

    // ---- Nodos ----

    private fun elementoDe(nodo: MegaNode): Elemento {
        if (nodo.handle == api.rootNode?.handle) return RAIZ
        // MEGA solo guarda la fecha de modificación de los archivos; de las carpetas, la de creación.
        val segundos = if (nodo.isFile) nodo.modificationTime else nodo.creationTime
        return Elemento(PREFIJO + nodo.base64Handle, nodo.name.orEmpty(), nodo.isFolder, nodo.size, segundos * 1000)
    }

    private fun nodoDe(id: String): MegaNode? {
        if (!conectada()) throw IOException("MEGA no está conectado")
        if (id == RAIZ.id) return api.rootNode
        val pedido: MegaNode = api.getNodeByHandle(MegaApiJava.base64ToHandle(id.removePrefix(PREFIJO))) ?: return null
        // Al guardar otra versión de un archivo, la anterior pasa a estar dentro de la nueva: interesa la última.
        return generateSequence(pedido) { nodo -> api.getParentNode(nodo)?.takeIf { it.isFile } }.last()
    }

    private fun nodo(elemento: Elemento) = nodoDe(elemento.id) ?: throw IOException("ya no existe en MEGA")

    // ---- Esperas: el SDK avisa por el hilo principal y aquí se espera desde uno de trabajo ----

    private fun <T> pedir(lanzar: (MegaRequestListenerInterface) -> Unit, leer: (MegaRequest) -> T): T {
        val futuro = CompletableFuture<T>()
        lanzar(
            AlTerminar { peticion, error ->
                if (error.errorCode == MegaError.API_OK) {
                    runCatching { leer(peticion) }.fold(futuro::complete, futuro::completeExceptionally)
                } else {
                    futuro.completeExceptionally(IOException(mensaje(error)))
                }
            },
        )
        try {
            return futuro.get(ESPERA_SEGUNDOS, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            throw e.cause as? IOException ?: IOException(e.cause)
        } catch (_: TimeoutException) {
            throw IOException("MEGA no responde; comprueba la conexión y el resultado antes de repetirlo")
        }
    }

    private fun transferir(control: Control, lanzar: (MegaCancelToken, MegaTransferListenerInterface) -> Unit) {
        val testigo = MegaCancelToken.createInstance()
        val fin = CompletableFuture<MegaError>()
        val cupo = AvisoDeCupo()
        // En una carpeta, la falta de cupo solo se avisa por cada archivo: hay que escucharlos todos.
        api.addTransferListener(cupo)
        try {
            lanzar(testigo, object : OyenteTransferencia() {
                override fun onTransferUpdate(api: MegaApiJava, transfer: MegaTransfer) = control.avance(transfer.transferredBytes)

                override fun onTransferFinish(api: MegaApiJava, transfer: MegaTransfer, e: MegaError) {
                    fin.complete(e)
                }
            })
            var parando = false
            // Tras cancelar hay que seguir esperando: el SDK usa el testigo hasta que avisa del final.
            while (!fin.isDone) {
                try {
                    fin.get(200, TimeUnit.MILLISECONDS)
                } catch (_: TimeoutException) {
                    if (!parando && (control.cancelado || cupo.motivo != null)) {
                        parando = true
                        testigo.cancel()
                    }
                }
            }
            val error = fin.get()
            if (error.errorCode == MegaError.API_OK) return
            cupo.motivo?.let { throw IOException(it) }
            if (parando) throw Cancelado()
            throw IOException(mensaje(error))
        } finally {
            api.removeTransferListener(cupo)
        }
    }

    private open class OyenteTransferencia : MegaTransferListenerInterface {
        override fun onTransferStart(api: MegaApiJava, transfer: MegaTransfer) = Unit
        override fun onTransferUpdate(api: MegaApiJava, transfer: MegaTransfer) = Unit
        override fun onTransferFinish(api: MegaApiJava, transfer: MegaTransfer, e: MegaError) = Unit
        override fun onTransferTemporaryError(api: MegaApiJava, transfer: MegaTransfer, e: MegaError) = Unit
        override fun onTransferData(api: MegaApiJava, transfer: MegaTransfer, buffer: ByteArray) = true
        override fun onFolderTransferUpdate(
            api: MegaApiJava, transfer: MegaTransfer, stage: Int, folderCount: Long, createdFolderCount: Long,
            fileCount: Long, currentFolder: String?, currentFileLeafName: String?,
        ) = Unit
    }

    /** Sin cupo, el SDK esperaría horas sin decir nada: mejor parar y explicarlo. */
    private class AvisoDeCupo : OyenteTransferencia() {
        @Volatile var motivo: String? = null

        override fun onTransferTemporaryError(api: MegaApiJava, transfer: MegaTransfer, e: MegaError) {
            motivo = when {
                e.errorCode == MegaError.API_EGOINGOVERQUOTA -> SIN_ESPACIO
                e.errorCode != MegaError.API_EOVERQUOTA -> return
                transfer.type == MegaTransfer.TYPE_UPLOAD -> SIN_ESPACIO
                e.value > 0 -> "has llegado al límite de descarga de MEGA; podrás seguir en ${(e.value + 59) / 60} min"
                else -> "has llegado al límite de descarga de MEGA"
            }
        }
    }

    companion object {
        private const val PREFIJO = "mega:"
        private const val ESPERA_SEGUNDOS = 60L
        private const val SIN_ESPACIO = "no queda espacio en tu cuenta de MEGA"
        val RAIZ = Elemento(PREFIJO, "MEGA", esCarpeta = true)

        fun mensaje(error: MegaError): String = when (error.errorCode) {
            MegaError.API_ENOENT -> "ya no existe en MEGA"
            MegaError.API_EACCESS -> "no tienes permiso en MEGA"
            MegaError.API_EOVERQUOTA, MegaError.API_EGOINGOVERQUOTA -> SIN_ESPACIO
            MegaError.API_EINCOMPLETE -> "no se ha completado"
            MegaError.API_EWRITE -> "no se puede escribir en el destino"
            MegaError.API_EREAD -> "no se puede leer el original"
            MegaError.API_ESID -> "la sesión de MEGA ha caducado"
            MegaError.API_EBLOCKED -> "MEGA ha bloqueado el acceso"
            MegaError.API_EBUSINESSPASTDUE -> "la cuenta de empresa de MEGA está caducada"
            else -> "error de MEGA ${error.errorCode} (${error.errorString})"
        }
    }
}

/** Para las peticiones de las que solo interesa el final. */
class AlTerminar(private val accion: (MegaRequest, MegaError) -> Unit) : MegaRequestListenerInterface {
    override fun onRequestStart(api: MegaApiJava, request: MegaRequest) = Unit
    override fun onRequestUpdate(api: MegaApiJava, request: MegaRequest) = Unit
    override fun onRequestTemporaryError(api: MegaApiJava, request: MegaRequest, e: MegaError) = Unit
    override fun onRequestFinish(api: MegaApiJava, request: MegaRequest, e: MegaError) = accion(request, e)
}
