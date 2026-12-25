package app.explorador

import java.io.IOException

/** Un sitio que no es una carpeta de verdad: dentro no se puede crear, pegar ni cambiar nada. */
abstract class UnidadVirtual(final override val raiz: Elemento) : Unidad {
    override val nombre = raiz.nombre
    override val extraible = false

    override fun contiene(id: String) = id.startsWith(raiz.id)
    override fun elemento(id: String): Elemento? = raiz.takeIf { it.id == id }
    override fun listar(carpeta: Elemento): List<Elemento> = emptyList()
    override fun padre(elemento: Elemento) = if (elemento == raiz) null else raiz
    override fun libre(carpeta: Elemento): Long? = null

    override fun crearCarpeta(padre: Elemento, nombre: String): Elemento = noSePuede()
    override fun renombrar(elemento: Elemento, nombre: String): Elemento = noSePuede()
    override fun mover(origen: Elemento, destino: Elemento, nombre: String): Elemento = noSePuede()
    override fun aPapelera(elemento: Elemento): Borrado = noSePuede()
    override fun restaurar(borrado: Borrado): Elemento = noSePuede()
    override fun borrar(elemento: Elemento): Unit = noSePuede()

    private fun noSePuede(): Nothing = throw IOException("no se puede hacer dentro de «$nombre»")
}

/** La página de inicio. Su contenido lo pone [PaginaInicio]. */
object UnidadInicio : UnidadVirtual(Elemento("inicio:", "Inicio", esCarpeta = true))

/** Qué se ve al abrir la aplicación. */
enum class Arranque(val titulo: String) {
    RECUPERAR("Lo último que tenías abierto"), INICIO("La página de inicio"), ALMACENAMIENTO("Un almacenamiento")
}
