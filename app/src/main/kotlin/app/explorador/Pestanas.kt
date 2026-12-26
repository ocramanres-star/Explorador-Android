package app.explorador

/** En qué borde de su vista van las pestañas. */
enum class Lado(val titulo: String) { ARRIBA("Arriba"), ABAJO("Abajo"), IZQUIERDA("A la izquierda"), DERECHA("A la derecha") }

/** Dónde se abre una carpeta con Ctrl + doble clic o Ctrl + Intro. */
enum class Aparte(val titulo: String) {
    PESTANA("Una pestaña nueva"), OTRA_VISTA("Una pestaña en la otra vista"), VENTANA("Una ventana nueva")
}

/** Una carpeta abierta, con su historial y su forma de verla. */
class Pestana(
    var carpeta: Elemento,
    var historial: Historial<Elemento> = Historial(),
    var vista: Vista = Vista.DETALLES,
    var orden: Orden = Orden(),
) {
    /** Lo que estaba elegido y por dónde iba la lista cuando dejó de verse. */
    var elegidos: Set<String> = emptySet()
    var primera = 0

    /** Las unidades abiertas en la página de inicio, por su raíz: cada una con su vista, su orden y lo elegido. */
    val interiores = HashMap<String, Grupo>()

    /** El historial tiene su propio orden: lo último abierto, primero. */
    var ordenRecientes = Orden(Criterio.FECHA, descendente = true)

    /** Otra en la misma carpeta, como si se acabara de abrir. */
    fun duplicar(en: Elemento = carpeta) = Pestana(en, vista = vista, orden = orden)
}

/** Las pestañas de una vista. Siempre hay una activa, salvo que no quede ninguna. */
class Grupo(iniciales: List<Pestana>, activa: Int = 0) {
    private val lista = iniciales.toMutableList()
    val pestanas: List<Pestana> get() = lista
    var activa: Pestana = iniciales[activa.coerceIn(iniciales.indices)]
        private set

    fun activar(pestana: Pestana) {
        if (pestana in lista) activa = pestana
    }

    /** La pone en ese hueco, contado como se ven ahora, y la activa. Si ya estaba, la cambia de sitio. */
    fun insertar(pestana: Pestana, indice: Int = lista.indexOf(activa) + 1) {
        val antes = lista.indexOf(pestana)
        if (antes >= 0) lista.removeAt(antes)
        val hueco = if (antes in 0 until indice) indice - 1 else indice
        lista.add(hueco.coerceIn(0, lista.size), pestana)
        activa = pestana
    }

    /** Al quitar la activa pasa a serlo la de su derecha o, si era la última, la de su izquierda. */
    fun quitar(pestana: Pestana) {
        val sitio = lista.indexOf(pestana)
        if (sitio < 0) return
        lista.removeAt(sitio)
        if (pestana === activa && lista.isNotEmpty()) activa = lista[sitio.coerceAtMost(lista.lastIndex)]
    }

    fun siguiente(paso: Int) {
        activa = lista[Math.floorMod(lista.indexOf(activa) + paso, lista.size)]
    }
}

/** Cómo se reparte una ventana: una o dos vistas, cada una con sus pestañas. No depende de Android. */
class Distribucion(iniciales: List<Grupo>, foco: Int = 0) {
    private val lista = iniciales.toMutableList()
    val grupos: List<Grupo> get() = lista

    /** La vista en la que se está trabajando. */
    var actual: Grupo = iniciales[foco.coerceIn(iniciales.indices)]
        private set
    val doble get() = lista.size > 1

    /** Ya no queda ninguna pestaña: la ventana sobra. */
    val vacia get() = lista.all { it.pestanas.isEmpty() }

    val otra: Grupo? get() = lista.firstOrNull { it !== actual }

    fun grupoDe(pestana: Pestana) = lista.firstOrNull { pestana in it.pestanas }

    fun enfocar(grupo: Grupo) {
        if (grupo in lista) actual = grupo
    }

    fun abrir(pestana: Pestana, enLaOtra: Boolean = false) {
        val otro = otra
        when {
            !enLaOtra -> actual.insertar(pestana)
            otro != null -> {
                otro.insertar(pestana)
                actual = otro
            }
            else -> separar(pestana)
        }
    }

    /** La lleva a la otra vista, que crea si hace falta. Si era la única de la ventana, abre allí otra igual. */
    fun pasarALaOtra(pestana: Pestana) {
        val suyo = grupoDe(pestana) ?: return
        if (doble) return mover(pestana, lista.first { it !== suyo })
        if (suyo.pestanas.size == 1) return separar(pestana.duplicar())
        suyo.quitar(pestana)
        separar(pestana)
    }

    fun mover(pestana: Pestana, destino: Grupo, indice: Int = destino.pestanas.size) {
        if (destino !in lista) return
        val suyo = grupoDe(pestana)
        if (suyo !== destino) suyo?.quitar(pestana)
        destino.insertar(pestana, indice)
        actual = destino
        ajustar()
    }

    fun quitar(pestana: Pestana) {
        grupoDe(pestana)?.quitar(pestana)
        ajustar()
    }

    /** Cierra la vista doble sin cerrar ninguna pestaña. */
    fun juntar() {
        if (!doble) return
        val activa = actual.activa
        val primero = lista.first()
        lista.drop(1).flatMap { it.pestanas }.forEach { primero.insertar(it, primero.pestanas.size) }
        primero.activar(activa)
        lista.retainAll { it === primero }
        actual = primero
    }

    private fun separar(pestana: Pestana) {
        val nuevo = Grupo(listOf(pestana))
        lista += nuevo
        actual = nuevo
    }

    /** Una vista que se queda sin pestañas desaparece. */
    private fun ajustar() {
        if (lista.any { it.pestanas.isNotEmpty() }) lista.removeAll { it.pestanas.isEmpty() }
        if (actual !in lista) actual = lista.first()
    }
}
