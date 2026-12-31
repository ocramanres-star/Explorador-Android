package app.explorador.nube

import app.explorador.Cancelado
import app.explorador.ComoCopia
import app.explorador.Control
import app.explorador.Elemento
import app.explorador.Respaldo
import app.explorador.UnidadNube
import app.explorador.Unidades
import app.explorador.nombreLibre
import app.explorador.nombreValido
import app.explorador.partir
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Cómo está un archivo o una carpeta de la nube en este dispositivo. */
enum class EstadoNube(val titulo: String) {
    NUBE("Solo en la nube"), PENDIENTE("Pendiente de descargar"), AQUI("Disponible sin conexión"), POR_SUBIR("Con cambios sin subir")
}

/** Lo que se sabe de un archivo o una carpeta de la nube que se mantiene aquí, o que lleva hasta uno que se mantiene. */
internal data class Apunte(
    val id: String,
    /** Null si es la raíz o si todavía no se sabe. */
    val padre: String?,
    val nombre: String,
    val esCarpeta: Boolean,
    /** Como está en la nube, según lo último que se ha visto. */
    val tamano: Long,
    val modificado: Long,
    val como: ComoCopia = ComoCopia.IGUAL,
    /** La copia que hay aquí, o null. */
    val copia: Copia? = null,
) {
    val alDia get() = copia != null && copia.deTamano == tamano && copia.deModificado == modificado
}

/** De qué versión de la nube salió una copia, y cómo quedó aquí. Si el archivo ya no está así, es que se ha modificado. */
internal data class Copia(val deTamano: Long, val deModificado: Long, val tamano: Long, val modificado: Long)

/**
 * Los archivos de una cuenta que se mantienen en el dispositivo, dentro de [carpeta]. Lo que se elige es un archivo o
 * una carpeta con todo lo que tenga, y dentro de ella se puede exceptuar algo. Una copia modificada aquí no se borra
 * nunca antes de subirla. Se puede usar desde cualquier hilo.
 */
class Copias(private val carpeta: File) {
    private val apuntes = LinkedHashMap<String, Apunte>()
    private val hijos = HashMap<String, LinkedHashSet<String>>()
    private val fijos = LinkedHashSet<String>()
    private val exceptuados = LinkedHashSet<String>()

    /** Las copias que se han modificado aquí, según la última vez que se miró. */
    private val cambiados = LinkedHashSet<String>()
    private val estados = HashMap<String, EstadoNube>()
    private val indice = File(carpeta, "indice")
    private var sinGuardar = false

    /** Cuándo se comprobó por última vez que no faltaba nada, o 0. */
    @get:Synchronized var ultimaVez = 0L
        private set

    /** Las carpetas de las que ya se sabe qué tienen. */
    private val vistas = HashSet<String>()

    init {
        leer()
    }

    // ---- Qué se mantiene ----

    @get:Synchronized val hayAlgo get() = fijos.isNotEmpty() || cambiados.isNotEmpty()

    @Synchronized fun conoce(id: String) = id in apuntes

    @Synchronized fun mantiene(id: String): Boolean = marca(id)?.let { it in fijos } ?: false

    /** El más cercano hacia arriba, contando él mismo, que se ha elegido o exceptuado. */
    private fun marca(id: String) = generateSequence(id) { apuntes[it]?.padre }.take(MAXIMO_NIVELES).firstOrNull { it in fijos || it in exceptuados }

    /** Los elegidos, para enseñarlos. */
    @Synchronized fun elegidos(): List<Elemento> = fijos.mapNotNull { apuntes[it] }.map(::elementoDe)

    @Synchronized fun mantener(elemento: Elemento) {
        // Lo que se hubiera elegido o exceptuado dentro ya no cuenta.
        dentroDe(elemento.id).forEach {
            fijos -= it
            exceptuados -= it
        }
        exceptuados -= elemento.id
        if (elemento.id !in apuntes) poner(Apunte(elemento.id, null, elemento.nombre, elemento.esCarpeta, elemento.tamano, elemento.modificado))
        if (!mantiene(elemento.id)) fijos += elemento.id
        haCambiado()
    }

    /** Borra las copias, salvo las que tienen cambios sin subir: esas se borran al subirlas. */
    @Synchronized fun noMantener(id: String) {
        val suyos = dentroDe(id) + id
        fijos -= suyos.toSet()
        exceptuados -= suyos.toSet()
        if (mantiene(id)) exceptuados += id
        podar()
        haCambiado()
    }

    @Synchronized fun noMantenerNada() {
        ultimaVez = 0
        fijos.clear()
        exceptuados.clear()
        podar()
        haCambiado()
    }

    // ---- Cómo está ----

    @Synchronized fun estado(id: String): EstadoNube = estados.getOrPut(id) {
        val apunte = apuntes[id]
        when {
            apunte == null -> EstadoNube.NUBE
            id in cambiados -> EstadoNube.POR_SUBIR
            !mantiene(id) || apunte.como == ComoCopia.IMPOSIBLE -> EstadoNube.NUBE
            !apunte.esCarpeta -> if (apunte.alDia) EstadoNube.AQUI else EstadoNube.PENDIENTE
            else -> hijos[id].orEmpty().filter(::mantiene).map(::estado).filter { it != EstadoNube.NUBE }.let { dentro ->
                when {
                    // De una carpeta recién elegida todavía no se sabe qué tiene.
                    id !in vistas || EstadoNube.PENDIENTE in dentro -> EstadoNube.PENDIENTE
                    EstadoNube.POR_SUBIR in dentro -> EstadoNube.POR_SUBIR
                    else -> EstadoNube.AQUI
                }
            }
        }
    }

    @Synchronized fun ocupa(id: String): Long = (dentroDe(id) + id).sumOf { apuntes[it]?.copia?.tamano ?: 0 }

    @Synchronized fun ocupaTodo(): Long = apuntes.values.sumOf { it.copia?.tamano ?: 0 }

    /** Cuántos archivos faltan por descargar, y cuántos por subir. */
    @Synchronized fun faltan(id: String? = null): Pair<Int, Int> {
        val suyos = if (id == null) apuntes.keys.toSet() else (dentroDe(id) + id).toSet()
        return porBajar().count { it.id in suyos } to cambiados.count { it in suyos }
    }

    // ---- Usarlos ----

    private fun archivoDe(apunte: Apunte) = File(File(carpeta, "archivos/${huella(apunte.id)}"), nombreValido(apunte.nombre))

    private fun archivo(apunte: Apunte) = archivoDe(apunte).takeIf { apunte.copia != null && it.isFile }

    private fun estaCambiado(apunte: Apunte): Boolean {
        val copia = apunte.copia ?: return false
        val archivo = archivo(apunte) ?: return false
        return archivo.length() != copia.tamano || archivo.lastModified() != copia.modificado
    }

    /** La copia de [elemento] si es la de esa versión o una posterior hecha aquí. Con [cualquiera], aunque en la nube haya otra más nueva. */
    @Synchronized fun paraUsar(elemento: Elemento, cualquiera: Boolean = false): File? {
        val apunte = apuntes[elemento.id] ?: return null
        val copia = apunte.copia ?: return null
        val archivo = archivo(apunte) ?: return null
        val vale = cualquiera || estaCambiado(apunte) || copia.deModificado == elemento.modificado && copia.deTamano == elemento.tamano ||
            archivo.length() == elemento.tamano && archivo.lastModified() == elemento.modificado
        return archivo.takeIf { vale }
    }

    /** Lo que otra aplicación guarde en esa copia se puede subir. */
    @Synchronized fun sePuedeCambiar(elemento: Elemento) = apuntes[elemento.id]?.let { it.copia != null && it.como == ComoCopia.IGUAL } == true

    /** [elemento], que viene de la nube, con el tamaño y la fecha de lo que se ha modificado aquí. */
    @Synchronized fun comoSeVe(elemento: Elemento): Elemento {
        val apunte = apuntes[elemento.id]?.takeIf(::estaCambiado) ?: return elemento
        val archivo = archivoDe(apunte)
        return Elemento(elemento.id, elemento.nombre, esCarpeta = false, archivo.length(), archivo.lastModified())
    }

    /** Lo que se sabe sin preguntar a la nube. */
    @Synchronized fun elemento(id: String): Elemento? = apuntes[id]?.let(::elementoDe)

    @Synchronized fun padre(id: String): Elemento? = apuntes[id]?.padre?.let { apuntes[it] }?.let(::elementoDe)

    @Synchronized fun listar(id: String): List<Elemento> = hijos[id].orEmpty().mapNotNull { apuntes[it] }.map(::elementoDe)

    private fun elementoDe(apunte: Apunte): Elemento {
        val copia = apunte.copia ?: return Elemento(apunte.id, apunte.nombre, apunte.esCarpeta, apunte.tamano, apunte.modificado)
        return comoSeVe(Elemento(apunte.id, apunte.nombre, esCarpeta = false, copia.deTamano, copia.deModificado))
    }

    @Synchronized fun hayCambiosEn(id: String): Boolean = (dentroDe(id) + id).any { suyo -> apuntes[suyo]?.let(::estaCambiado) == true }

    // ---- Ponerlo al día ----

    /** Mira qué copias se han modificado y cuáles faltan. Lee el disco. */
    @Synchronized fun revisar() {
        val antes = cambiados.toList()
        cambiados.clear()
        apuntes.values.filter { it.copia != null }.forEach {
            if (archivo(it) == null) apuntes[it.id] = it.copy(copia = null)
            else if (estaCambiado(it)) cambiados += it.id
        }
        if (antes != cambiados.toList()) podar()
        haCambiado()
    }

    @Synchronized internal fun idsElegidos() = fijos.toList()

    @Synchronized internal fun porBajar() = apuntes.values.filter {
        !it.esCarpeta && !it.alDia && it.id !in cambiados && it.como != ComoCopia.IMPOSIBLE && mantiene(it.id)
    }

    @Synchronized internal fun porSubir() = cambiados.mapNotNull { apuntes[it] }

    /** El camino desde la raíz hasta uno de los elegidos, que puede haber cambiado de sitio o de identificador. */
    @Synchronized internal fun anotarCamino(antes: String, camino: List<Elemento>, como: ComoCopia) {
        val suyo = camino.last()
        if (suyo.id != antes) cambiarId(antes, suyo.id)
        camino.forEachIndexed { i, elemento -> anotar(elemento, camino.getOrNull(i - 1)?.id, if (i == camino.lastIndex) como else ComoCopia.IGUAL) }
        haCambiado()
    }

    /** Lo que hay ahora en una carpeta que se mantiene. Lo que ya no está deja de guardarse. */
    @Synchronized internal fun anotarCarpeta(id: String, dentro: List<Elemento>, como: (Elemento) -> ComoCopia) {
        if (id !in apuntes) return
        val ids = dentro.map { it.id }.toSet()
        val faltan = hijos[id].orEmpty().filter { it !in ids }.toMutableList()
        dentro.forEach { nuevo ->
            if (nuevo.id !in apuntes && !nuevo.esCarpeta) {
                // En MEGA, cada versión de un archivo tiene otro identificador.
                val viejo = faltan.firstOrNull { apuntes.getValue(it).run { !esCarpeta && nombre == nuevo.nombre } }
                if (viejo != null) {
                    faltan -= viejo
                    cambiarId(viejo, nuevo.id)
                }
            }
            anotar(nuevo, id, como(nuevo))
        }
        // Lo elegido aparte puede estar en otro sitio: se mira por su cuenta.
        faltan.filter { it !in fijos }.forEach(::perder)
        vistas += id
        haCambiado()
    }

    private fun anotar(elemento: Elemento, padre: String?, como: ComoCopia) {
        val antes = apuntes[elemento.id]
        val nuevo = (antes ?: Apunte(elemento.id, padre, elemento.nombre, elemento.esCarpeta, 0, 0))
            .copy(padre = padre, nombre = elemento.nombre, tamano = elemento.tamano, modificado = elemento.modificado, como = como)
        if (antes == nuevo) return
        if (antes?.copia != null && antes.nombre != nuevo.nombre) archivoDe(antes).renameTo(archivoDe(nuevo))
        poner(nuevo)
    }

    private fun poner(apunte: Apunte) {
        val antes = apuntes.put(apunte.id, apunte)
        if (antes != null && antes.padre != apunte.padre) hijos[antes.padre]?.remove(apunte.id)
        apunte.padre?.let { hijos.getOrPut(it) { LinkedHashSet() } += apunte.id }
    }

    private fun cambiarId(antes: String, ahora: String) {
        val viejo = apuntes[antes] ?: return
        val nuevo = viejo.copy(id = ahora)
        val (de, a) = archivoDe(viejo).parentFile!! to archivoDe(nuevo).parentFile!!
        if (de.exists()) {
            a.deleteRecursively()
            de.renameTo(a)
        }
        for (cuales in listOf(fijos, exceptuados, cambiados)) if (cuales.remove(antes)) cuales += ahora
        quitar(antes)
        poner(nuevo)
    }

    /** Se ha cambiado de sitio o de nombre desde aquí. En las nubes en las que el identificador es la ruta, cambia también el de lo que tiene dentro. */
    @Synchronized fun seHaMovido(antes: String, ahora: String) {
        if (antes == ahora || antes !in apuntes) return
        val suyos = (listOf(antes) + dentroDe(antes)).map(apuntes::getValue)
        fun nuevo(id: String) = if (id == antes) ahora else if (id.startsWith("$antes/")) ahora + id.removePrefix(antes) else id
        val vistos = suyos.map { it.id }.filter { it in vistas }
        val marcados = listOf(fijos, exceptuados, cambiados).map { cuales -> cuales to suyos.map { it.id }.filter { it in cuales } }
        suyos.asReversed().forEach { quitar(it.id) }
        suyos.forEach { viejo ->
            val apunte = viejo.copy(id = nuevo(viejo.id), padre = if (viejo.id == antes) viejo.padre else viejo.padre?.let(::nuevo))
            val (de, a) = archivoDe(viejo).parentFile!! to archivoDe(apunte).parentFile!!
            if (de != a && de.exists()) {
                a.deleteRecursively()
                de.renameTo(a)
            }
            poner(apunte)
        }
        marcados.forEach { (cuales, ids) ->
            cuales -= ids.toSet()
            cuales += ids.map(::nuevo)
        }
        vistas += vistos.map(::nuevo)
        haCambiado()
    }

    /** Ya no está en la nube. Lo que se haya modificado aquí se queda, para subirlo. */
    @Synchronized internal fun perder(id: String) {
        val suyos = (dentroDe(id) + id).toSet()
        fijos -= suyos
        exceptuados -= suyos
        suyos.forEach { suyo ->
            val apunte = apuntes[suyo] ?: return@forEach
            if (!apunte.esCarpeta && !estaCambiado(apunte)) {
                archivoDe(apunte).parentFile?.deleteRecursively()
                quitar(suyo)
            }
        }
        podar()
        haCambiado()
    }

    /** Dónde se descarga antes de darlo por bueno. */
    internal fun obra() = File(carpeta, "bajando").apply {
        deleteRecursively()
        if (!mkdirs()) throw IOException("no se puede guardar en el dispositivo")
    }

    /** [pedido] es como estaba apuntado al empezar a descargarlo. Mientras tanto se ha podido dejar de mantener, o modificar aquí. */
    @Synchronized internal fun guardar(pedido: Apunte, bajado: File) {
        val ahora = apuntes[pedido.id] ?: return
        if (!mantiene(ahora.id) || estaCambiado(ahora)) return
        val sitio = archivoDe(ahora)
        sitio.parentFile!!.mkdirs()
        if (!bajado.renameTo(sitio)) throw IOException("no se puede guardar en el dispositivo")
        apuntes[ahora.id] = ahora.copy(copia = Copia(pedido.tamano, pedido.modificado, sitio.length(), sitio.lastModified()))
        haCambiado()
    }

    /** Se ha subido la copia que medía [tamano] y era de [modificado]. Si ha vuelto a cambiar mientras se subía, sigue pendiente. */
    @Synchronized internal fun subido(id: String, nuevo: Elemento, tamano: Long, modificado: Long) {
        if (id !in apuntes) return
        if (nuevo.id != id) cambiarId(id, nuevo.id)
        val apunte = apuntes.getValue(nuevo.id)
        val despues = apunte.copy(
            nombre = nuevo.nombre, tamano = nuevo.tamano, modificado = nuevo.modificado, copia = Copia(nuevo.tamano, nuevo.modificado, tamano, modificado),
        )
        if (apunte.nombre != nuevo.nombre) archivoDe(apunte).renameTo(archivoDe(despues))
        poner(despues)
        if (!estaCambiado(despues)) cambiados -= nuevo.id
        podar()
        haCambiado()
    }

    /** Lo de aquí ya está en la nube con otro nombre: esta copia vuelve a ser la de la nube. */
    @Synchronized internal fun ceder(id: String, tamano: Long, modificado: Long) {
        val apunte = apuntes[id] ?: return
        val copia = apunte.copia ?: return
        // De una versión que no es ninguna: así se vuelve a descargar.
        apuntes[id] = apunte.copy(copia = copia.copy(deTamano = -1, tamano = tamano, modificado = modificado))
        if (!estaCambiado(apuntes.getValue(id))) cambiados -= id
        podar()
        haCambiado()
    }

    internal fun archivoPorSubir(id: String): File? = synchronized(this) { apuntes[id]?.let(::archivo) }

    @Synchronized internal fun estaAlDia(cuando: Long) {
        ultimaVez = cuando
        sinGuardar = true
    }

    // ---- Ayudas ----

    private fun dentroDe(id: String): List<String> = buildList {
        val porVer = ArrayDeque(hijos[id].orEmpty())
        while (porVer.isNotEmpty()) {
            val uno = porVer.removeFirst()
            add(uno)
            porVer += hijos[uno].orEmpty()
        }
    }

    private fun quitar(id: String) {
        val apunte = apuntes.remove(id) ?: return
        hijos[apunte.padre]?.remove(id)
        cambiados -= id
        vistas -= id
    }

    /** Quita lo que ya no se mantiene ni lleva a nada que se mantenga. */
    private fun podar() {
        val hacen = HashSet<String>()
        for (id in apuntes.keys) {
            val apunte = apuntes.getValue(id)
            if (mantiene(id) || id in exceptuados || id in cambiados || estaCambiado(apunte)) generateSequence(id) { apuntes[it]?.padre }.takeWhile(hacen::add).forEach { _ -> }
        }
        val sobran = apuntes.keys.filter { it !in hacen }
        sobran.forEach { id ->
            archivoDe(apuntes.getValue(id)).parentFile?.deleteRecursively()
            quitar(id)
        }
        // Lo que solo está de paso no guarda copia. Lo modificado espera a subirse.
        apuntes.values.filter { it.copia != null && !mantiene(it.id) && !estaCambiado(it) }.forEach {
            archivoDe(it).parentFile?.deleteRecursively()
            apuntes[it.id] = it.copy(copia = null)
        }
        exceptuados.retainAll(apuntes.keys)
    }

    private fun haCambiado() {
        estados.clear()
        sinGuardar = true
    }

    // ---- El índice ----

    /** Si no se puede escribir, al volver a abrir la aplicación se descarga otra vez lo que falte por apuntar. */
    @Synchronized fun guardarIndice() {
        if (!sinGuardar) return
        carpeta.mkdirs()
        val texto = StringBuilder()
        fun linea(vararg campos: Any?) = texto.append(campos.joinToString("\t", postfix = "\n") { Respaldo.escapar(it?.toString().orEmpty()) })
        linea("U", ultimaVez)
        fijos.forEach { linea("F", it) }
        exceptuados.forEach { linea("X", it) }
        vistas.forEach { linea("V", it) }
        apuntes.values.forEach { a ->
            val c = a.copia
            linea("A", a.id, a.padre, a.nombre, if (a.esCarpeta) "c" else "a", a.tamano, a.modificado, a.como.name, c?.deTamano, c?.deModificado, c?.tamano, c?.modificado)
        }
        val provisional = File(carpeta, "indice.nuevo")
        provisional.writeText(texto.toString())
        if (!provisional.renameTo(indice)) throw IOException("no se puede guardar en el dispositivo")
        sinGuardar = false
    }

    private fun leer() {
        val lineas = runCatching { indice.readLines() }.getOrDefault(emptyList()).map { it.split('\t').map(Respaldo::desescapar) }
        for (campos in lineas) when (campos[0]) {
            "U" -> ultimaVez = campos.getOrNull(1)?.toLongOrNull() ?: 0
            "F" -> fijos += campos[1]
            "X" -> exceptuados += campos[1]
            "V" -> vistas += campos[1]
            "A" -> runCatching {
                val copia = campos[11].toLongOrNull()?.let { Copia(campos[8].toLong(), campos[9].toLong(), campos[10].toLong(), it) }
                poner(Apunte(campos[1], campos[2].ifEmpty { null }, campos[3], campos[4] == "c", campos[5].toLong(), campos[6].toLong(), ComoCopia.valueOf(campos[7]), copia))
            }
        }
        fijos.retainAll(apuntes.keys)
        exceptuados.retainAll(apuntes.keys)
        revisar()
    }

    private companion object {
        /** Por si un índice estropeado tuviera una carpeta dentro de sí misma. */
        const val MAXIMO_NIVELES = 1000

        fun huella(id: String) = MessageDigest.getInstance("SHA-1").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

/** Pone al día las [copias] con lo que hay en [nube], y al revés. Todo puede tardar. */
class Repaso(private val nube: UnidadNube, private val copias: Copias) {
    /** Apunta qué hay ahora en la nube de lo que se mantiene. Con cualquier fallo se deja: no saber si algo está no es que no esté. */
    @Throws(IOException::class)
    fun mirar() {
        copias.revisar()
        for (id in copias.idsElegidos()) {
            val ahora = nube.vigente(id)
            if (ahora == null) {
                copias.perder(id)
                continue
            }
            copias.anotarCamino(id, Unidades.cadena(nube, ahora), nube.comoCopia(ahora))
            if (ahora.esCarpeta) recorrer(ahora)
        }
        copias.guardarIndice()
    }

    private fun recorrer(carpeta: Elemento) {
        val dentro = nube.listar(carpeta)
        copias.anotarCarpeta(carpeta.id, dentro, nube::comoCopia)
        dentro.filter { it.esCarpeta && nube.comoCopia(it) != ComoCopia.IMPOSIBLE && copias.mantiene(it.id) }.forEach(::recorrer)
    }

    class Hecho(val fallos: List<Pair<String, String>>, val avisos: List<String>)

    /** Sube lo modificado y descarga lo que falta. Un fallo no detiene a los demás. [avance] recibe lo hecho y el total, en bytes. */
    fun transferir(control: Control, avance: (Long, Long) -> Unit): Hecho {
        val fallos = mutableListOf<Pair<String, String>>()
        val avisos = mutableListOf<String>()
        val (suben, bajan) = copias.porSubir() to copias.porBajar()
        val total = suben.sumOf { copias.archivoPorSubir(it.id)?.length() ?: 0 } + bajan.sumOf { it.tamano }
        var hecho = 0L
        var guardado = System.nanoTime()
        fun cada(apunte: Apunte, bytes: Long, accion: (Control) -> Unit) {
            if (control.cancelado) throw Cancelado()
            avance(hecho, total)
            try {
                accion(object : Control {
                    override val cancelado get() = control.cancelado
                    override fun avance(bytes: Long) = avance(hecho + bytes, total)
                })
            } catch (e: Cancelado) {
                throw e
            } catch (e: IOException) {
                fallos += apunte.nombre to (e.message ?: "error desconocido")
            }
            hecho += bytes
            if (System.nanoTime() - guardado > CADA_GUARDADO) {
                copias.guardarIndice()
                guardado = System.nanoTime()
            }
        }
        try {
            suben.forEach { apunte -> cada(apunte, copias.archivoPorSubir(apunte.id)?.length() ?: 0) { suyo -> subir(apunte, suyo)?.let(avisos::add) } }
            bajan.forEach { apunte -> cada(apunte, apunte.tamano) { bajar(apunte, it) } }
        } finally {
            copias.guardarIndice()
        }
        return Hecho(fallos, avisos)
    }

    private fun bajar(apunte: Apunte, control: Control) {
        // Mientras le llegaba el turno se ha podido dejar de mantener.
        if (!copias.mantiene(apunte.id)) return
        val obra = copias.obra()
        try {
            if (obra.usableSpace < apunte.tamano + HOLGURA) throw IOException("no queda espacio en el dispositivo")
            val nombre = nombreValido(apunte.nombre)
            nube.descargar(Elemento(apunte.id, apunte.nombre, esCarpeta = false, apunte.tamano, apunte.modificado), obra, nombre, control)
            val bajado = File(obra, nombre)
            if (apunte.como == ComoCopia.IGUAL && bajado.length() != apunte.tamano) throw IOException("no ha llegado entero")
            copias.guardar(apunte, bajado)
        } finally {
            obra.deleteRecursively()
        }
    }

    /** Devuelve qué hay que contar, si no ha ido a donde se esperaba. */
    private fun subir(apunte: Apunte, control: Control): String? {
        val archivo = copias.archivoPorSubir(apunte.id) ?: return null
        val copia = apunte.copia ?: return null
        val (tamano, modificado) = archivo.length() to archivo.lastModified()
        val ahora = nube.vigente(apunte.id)
        if (ahora == null) {
            val carpeta = apunte.padre?.let(nube::vigente)?.takeIf { it.esCarpeta } ?: nube.raiz
            val nuevo = nube.subir(archivo, carpeta, libre(carpeta, apunte.nombre), control)
            copias.subido(apunte.id, nuevo, tamano, modificado)
            return "«${apunte.nombre}» ya no estaba en ${nube.nombre}: se ha vuelto a subir con tus cambios a «${carpeta.nombre}»"
        }
        if (ahora.tamano == copia.deTamano && ahora.modificado == copia.deModificado) {
            copias.subido(apunte.id, nube.reemplazar(ahora, archivo, control), tamano, modificado)
            return null
        }
        // Ha cambiado aquí y allí: no se pierde ninguna de las dos.
        val carpeta = nube.padre(ahora) ?: nube.raiz
        val (base, extension) = partir(ahora.nombre, esCarpeta = false)
        val otro = libre(carpeta, "$base (de este dispositivo)$extension")
        nube.subir(archivo, carpeta, otro, control)
        copias.ceder(apunte.id, tamano, modificado)
        return "«${ahora.nombre}» también había cambiado en ${nube.nombre}: lo tuyo se ha guardado al lado, como «$otro»"
    }

    private fun libre(carpeta: Elemento, nombre: String): String {
        val ocupados = nube.listar(carpeta).map { it.nombre }.toSet()
        return nombreLibre(nombre, esCarpeta = false) { it in ocupados }
    }

    private companion object {
        const val CADA_GUARDADO = 3_000_000_000L
        const val HOLGURA = 200_000_000L
    }
}
