package app.explorador

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Un archivo o una carpeta con todo lo que ocupa. */
class Peso(val elemento: Elemento, val padre: Peso?) {
    var bytes = if (elemento.esCarpeta) 0L else elemento.tamano
    var archivos = if (elemento.esCarpeta) 0 else 1

    /** De mayor a menor. */
    var hijos = emptyList<Peso>()

    /** Android no deja mirar dentro. */
    var cerrada = false

    fun todos(): Sequence<Peso> = sequence {
        val pendientes = ArrayDeque(listOf(this@Peso))
        while (pendientes.isNotEmpty()) pendientes.removeLast().let { peso ->
            if (peso.elemento.esCarpeta) pendientes += peso.hijos else yield(peso)
        }
    }

    /** Sin [ids], que se han eliminado. */
    fun quitar(ids: Set<String>) {
        if (!elemento.esCarpeta) return
        hijos = hijos.filter { it.elemento.id !in ids }.onEach { it.quitar(ids) }.sortedByDescending(Peso::bytes)
        sumar()
    }

    fun sumar() {
        bytes = hijos.sumOf(Peso::bytes)
        archivos = hijos.sumOf(Peso::archivos)
    }
}

/** Archivos con el mismo contenido, del más antiguo al más reciente. */
class Iguales(val copias: List<Peso>) {
    val sobra get() = copias.first().bytes * (copias.size - 1)
}

/** Qué ocupa el espacio y qué está repetido. Puede tardar: nunca desde el hilo principal. */
class Espacio(private val cancelado: () -> Boolean, private val alAvanzar: (archivos: Int, bytes: Long) -> Unit) {
    private var vistos = 0
    private var sumados = 0L

    /** Null si se cancela. */
    fun medir(unidad: Unidad, elemento: Elemento, padre: Peso? = null): Peso? {
        if (cancelado()) return null
        val peso = Peso(elemento, padre)
        if (!elemento.esCarpeta) {
            vistos++
            sumados += peso.bytes
            alAvanzar(vistos, sumados)
            return peso
        }
        val dentro = runCatching { unidad.listar(elemento) }.onFailure { peso.cerrada = true }.getOrDefault(emptyList())
        peso.hijos = dentro.map { medir(unidad, it, peso) ?: return null }.sortedByDescending(Peso::bytes)
        peso.sumar()
        return peso
    }

    /** Los repetidos dentro de [raiz], de los que más espacio desperdician a los que menos. Null si se cancela. */
    fun repetidos(raiz: Peso): List<Iguales>? {
        // Solo pueden ser iguales los que ocupan lo mismo. De esos se mira el principio y, si coincide, todo.
        val candidatos = raiz.todos().filter { it.bytes > 0 }.groupBy(Peso::bytes).values.filter { it.size > 1 }
        return candidatos.flatMap { delMismoTamano ->
            separar(delMismoTamano, PRINCIPIO).flatMap { if (it.first().bytes <= PRINCIPIO) listOf(it) else separar(it, Long.MAX_VALUE) }
                .also { if (cancelado()) return null }
        }.map { copias -> Iguales(copias.sortedWith(compareBy({ it.elemento.modificado }, { it.elemento.id }))) }.sortedByDescending(Iguales::sobra)
    }

    private fun separar(pesos: List<Peso>, hasta: Long): List<List<Peso>> =
        pesos.groupBy { peso -> if (cancelado()) null else runCatching { File(peso.elemento.id).inputStream().use { resumen(it, hasta) } }.getOrNull() }
            .filter { (resumen, iguales) -> resumen != null && iguales.size > 1 }.values.toList()

    private fun resumen(datos: InputStream, hasta: Long): String? {
        val resumen = MessageDigest.getInstance("SHA-256")
        val trozo = ByteArray(128 * 1024)
        var quedan = hasta
        while (quedan > 0) {
            if (cancelado()) return null
            val leidos = datos.read(trozo, 0, minOf(quedan, trozo.size.toLong()).toInt())
            if (leidos < 0) break
            resumen.update(trozo, 0, leidos)
            quedan -= leidos
            sumados += leidos
            alAvanzar(vistos, sumados)
        }
        return resumen.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val PRINCIPIO = 64 * 1024L
    }
}
