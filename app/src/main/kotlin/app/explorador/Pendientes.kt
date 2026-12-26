package app.explorador

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.UUID
import java.util.concurrent.Executor

/** Lo que no se ha llegado a copiar o mover. Sin [motivo], es que la aplicación se cerró antes de acabar. */
class Pendiente(val clave: String, val origenes: List<Elemento>, val destino: Elemento, val mover: Boolean, val motivo: String?) {
    val titulo get() = "Sin ${if (mover) "mover" else "copiar"} a «${destino.nombre}»: " + (origenes.singleOrNull()?.nombre ?: Operaciones.contar(origenes.size))

    fun escribir() = (
        listOf(linea("P", if (mover) "m" else "c", destino.id, destino.nombre, motivo ?: "")) +
            origenes.map { linea("O", it.id, it.nombre, if (it.esCarpeta) "c" else "a") }
        ).joinToString("")

    companion object {
        fun linea(vararg campos: String) = campos.joinToString("\t", postfix = "\n", transform = Respaldo::escapar)

        /** Null si ya está todo hecho o no se entiende. La última línea puede estar a medias: se escribe mientras se copia. */
        fun leer(clave: String, texto: String): Pendiente? {
            val lineas = texto.substringBeforeLast('\n', "").split('\n').map { it.split('\t').map(Respaldo::desescapar) }
            val primera = lineas.first().takeIf { it.size == 5 && it[0] == "P" } ?: return null
            val hechos = lineas.filter { it[0] == "H" && it.size == 2 }.map { it[1] }.toSet()
            val faltan = lineas.filter { it[0] == "O" && it.size == 4 && it[1] !in hechos }.map { Elemento(it[1], it[2], esCarpeta = it[3] == "c") }
            if (faltan.isEmpty()) return null
            return Pendiente(clave, faltan, Elemento(primera[2], primera[3], esCarpeta = true), primera[1] == "m", primera[4].ifEmpty { null })
        }
    }
}

/**
 * Las copias que han fallado o se han interrumpido, hasta que se reintentan o se descartan. Cada una es un archivo
 * entre los datos de la aplicación, así que no se pierden al cerrarla.
 */
object Pendientes {
    private lateinit var carpeta: File
    private var leidas = false

    /** Las que se están haciendo ahora: no están interrumpidas. */
    private val enMarcha = HashSet<String>()

    /** De la más antigua a la más reciente. Solo se usa desde el hilo principal. */
    var lista = emptyList<Pendiente>()
        private set
    var alCambiar: () -> Unit = {}

    fun iniciar(contexto: Context) {
        carpeta = File(contexto.applicationContext.noBackupFilesDir, "copias-pendientes")
    }

    /** Busca, una sola vez, lo que quedó de otras veces. */
    fun leer(hilo: Executor) {
        if (leidas) return
        leidas = true
        hilo.execute {
            val viejas = carpeta.listFiles().orEmpty().sortedBy { it.lastModified() }
                .filter { archivo -> synchronized(enMarcha) { archivo.name !in enMarcha } }
                .mapNotNull { archivo ->
                    runCatching { Pendiente.leer(archivo.name, archivo.readText()) }.getOrNull().also { if (it == null) archivo.delete() }
                }
            if (viejas.isNotEmpty()) Handler(Looper.getMainLooper()).post { poner(viejas.filter { vieja -> lista.none { it.clave == vieja.clave } } + lista) }
        }
    }

    /** Anota lo que se va a hacer y, según se hace, lo que ya está. Se usa desde el hilo de la copia. */
    class Diario internal constructor(private val archivo: File) {
        fun hecho(elemento: Elemento) {
            runCatching { archivo.appendText(Pendiente.linea("H", elemento.id)) }
        }

        fun cerrar() {
            archivo.delete()
            synchronized(enMarcha) { enMarcha -= archivo.name }
        }
    }

    fun empezar(origenes: List<Elemento>, destino: Elemento, mover: Boolean): Diario {
        val nuevo = Pendiente(UUID.randomUUID().toString(), origenes, destino, mover, motivo = null)
        synchronized(enMarcha) { enMarcha += nuevo.clave }
        escribir(nuevo)
        return Diario(File(carpeta, nuevo.clave))
    }

    /** Lo que ha fallado y se puede volver a intentar, junto lo que iba a la misma carpeta. Se llama desde el hilo de la copia. */
    fun de(fallos: List<Fallo>, mover: Boolean): List<Pendiente> = fallos.filter { it.destino != null }.groupBy { it.destino!! }.map { (sitio, suyos) ->
        val motivos = suyos.map { it.motivo }.distinct()
        Pendiente(UUID.randomUUID().toString(), suyos.map { it.elemento }, sitio, mover, motivos.singleOrNull() ?: "por varios motivos")
    }

    /** Sin sitio para apuntarlo se sigue igual: solo se perdería al cerrar la aplicación. */
    fun escribir(pendiente: Pendiente) {
        runCatching {
            carpeta.mkdirs()
            File(carpeta, pendiente.clave).writeText(pendiente.escribir())
        }
    }

    fun anadir(nuevas: List<Pendiente>) = poner(lista + nuevas)

    /** Se olvida la copia. Los archivos no se tocan. */
    fun quitar(pendientes: Collection<Pendiente>) {
        pendientes.forEach { File(carpeta, it.clave).delete() }
        poner(lista - pendientes.toSet())
    }

    private fun poner(nuevas: List<Pendiente>) {
        lista = nuevas
        alCambiar()
    }
}
