package app.explorador

import java.io.IOException

class Cancelado : IOException("Cancelado")

/** Lo que se hace si en el destino ya hay algo con ese nombre. */
enum class Decision { REEMPLAZAR, COMBINAR, OMITIR, CONSERVAR, CANCELAR }

/** Dos elementos que se llaman igual. */
class Conflicto(val origen: Elemento, val existente: Elemento) {
    /** Las carpetas se combinan y los archivos se reemplazan. Una carpeta no puede ocupar el sitio de un archivo. */
    val alternativa: Decision? = when {
        origen.esCarpeta && existente.esCarpeta -> Decision.COMBINAR
        !origen.esCarpeta && !existente.esCarpeta -> Decision.REEMPLAZAR
        else -> null
    }
}

class Respuesta(val decision: Decision, val paraTodos: Boolean)

/** Relación de una operación larga con quien la ha pedido. Se usa desde el hilo de la operación. */
interface Guia {
    /** Si la operación está en pausa, espera aquí hasta que se reanude o se cancele. */
    val cancelado: Boolean
    fun progreso(hecho: Long, total: Long)

    /** Puede esperar a que alguien responda. */
    fun preguntar(conflicto: Conflicto): Respuesta
}

/** Sin nadie a quien preguntar: conserva siempre los dos. */
open class GuiaAutomatica : Guia {
    override val cancelado get() = false
    override fun progreso(hecho: Long, total: Long) = Unit
    override fun preguntar(conflicto: Conflicto) = Respuesta(Decision.CONSERVAR, paraTodos = false)
}

/** Un fallo que volvería a pasar aunque se intentase otra vez. */
class SinRemedio(mensaje: String) : IOException(mensaje)

/** Algo que no se ha podido hacer. Con [destino], se puede volver a intentar la copia. */
class Fallo(val elemento: Elemento, val motivo: String, val destino: Elemento? = null) {
    override fun toString() = "${elemento.nombre}: $motivo"
}

/**
 * Un paso ya hecho, con lo necesario para darle la vuelta. Deshacerlo produce otro [Cambio], que a su
 * vez se puede deshacer: así funciona también rehacer.
 */
sealed interface Cambio {
    class Creado(val elemento: Elemento) : Cambio
    class Eliminado(val borrado: Borrado) : Cambio

    /** [ahora] estaba antes en [carpeta] y se llamaba [nombre]. */
    class Movido(val ahora: Elemento, val carpeta: Elemento, val nombre: String) : Cambio {
        /** Dónde está ahora lo que tenía ese identificador, o null si no le afecta. En la nube los identificadores no cambian. */
        fun seguir(id: String): String? {
            if (!ahora.id.startsWith("/") || !carpeta.id.startsWith("/")) return null
            val antes = "${carpeta.id.trimEnd('/')}/$nombre"
            return if (id == antes || id.startsWith("$antes/")) ahora.id + id.removePrefix(antes) else null
        }
    }
}

class Resultado(
    val hechos: Int = 0,
    val fallos: List<Fallo> = emptyList(),
    val cambios: List<Cambio> = emptyList(),
    val cancelado: Boolean = false,
    val bytesCopiados: Long = 0,
    val msCopiando: Long = 0,
    /** Al deshacer, lo que ha quedado sin tocar por haberse cancelado. */
    val pendientes: List<Cambio> = emptyList(),
)

fun motivo(error: Throwable): String {
    val mensaje = error.message ?: return error.javaClass.simpleName
    return when {
        "EFBIG" in mensaje || "File too large" in mensaje -> "supera los 4 GB por archivo que admite la unidad de destino"
        "ENOSPC" in mensaje || "No space left" in mensaje -> "no queda espacio en el destino"
        "EROFS" in mensaje || "Read-only" in mensaje -> "la unidad es de solo lectura"
        "EACCES" in mensaje || "EPERM" in mensaje || "Permission denied" in mensaje || "not permitted" in mensaje ->
            "Android no permite hacerlo aquí"
        error is java.nio.file.AccessDeniedException -> "Android no permite hacerlo aquí"
        error is java.nio.file.NoSuchFileException || error is java.io.FileNotFoundException -> "ya no existe"
        else -> mensaje
    }
}
