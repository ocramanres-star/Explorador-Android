package app.explorador

/** Lo que puede llevar un menú contextual. */
enum class AccionMenu(val titulo: String) {
    ABRIR("Abrir"),
    ABRIR_PESTANA("Abrir en pestaña nueva"),
    ABRIR_OTRA_VISTA("Abrir en la otra vista"),
    ABRIR_VENTANA("Abrir en ventana nueva"),
    CORTAR("Cortar"),
    COPIAR("Copiar"),
    COMPARTIR("Compartir"),
    PEGAR("Pegar"),
    COPIAR_RUTA("Copiar la ruta"),
    FAVORITO("Añadir a favoritos"),
    CARPETA_NUEVA("Nueva carpeta"),
    RENOMBRAR("Cambiar nombre"),
    ELIMINAR("Eliminar"),
    BORRAR("Borrar para siempre"),
    DESHACER("Deshacer"),
    REHACER("Rehacer"),
    TODO("Seleccionar todo"),
    VER("Ver"),
    ORDENAR("Ordenar"),
    PESTANA_NUEVA("Pestaña nueva"),
    VENTANA_NUEVA("Ventana nueva"),
    VISTA_DOBLE("Vista doble"),
    PANEL("Panel de navegación"),
    VISTA_PREVIA("Vista previa"),
    RECIENTES("Historial de recientes"),
    CERRAR_VENTANAS("Cerrar todas las ventanas"),
    OPCIONES("Opciones"),
    ACTUALIZAR("Actualizar"),
    PROPIEDADES("Propiedades"),
}

enum class TipoMenu(val titulo: String, val normales: List<AccionMenu>, val otras: List<AccionMenu>) {
    ARCHIVOS(
        "Sobre archivos y carpetas",
        listOf(
            AccionMenu.ABRIR, AccionMenu.ABRIR_PESTANA, AccionMenu.ABRIR_OTRA_VISTA, AccionMenu.ABRIR_VENTANA,
            AccionMenu.CORTAR, AccionMenu.COPIAR, AccionMenu.COMPARTIR, AccionMenu.PEGAR, AccionMenu.FAVORITO,
            AccionMenu.RENOMBRAR, AccionMenu.ELIMINAR, AccionMenu.DESHACER, AccionMenu.TODO, AccionMenu.PROPIEDADES,
        ),
        listOf(AccionMenu.COPIAR_RUTA, AccionMenu.BORRAR, AccionMenu.REHACER, AccionMenu.CARPETA_NUEVA, AccionMenu.ACTUALIZAR, AccionMenu.VISTA_PREVIA, AccionMenu.OPCIONES),
    ),
    HUECO(
        "En un hueco de la carpeta",
        listOf(
            AccionMenu.PEGAR, AccionMenu.CARPETA_NUEVA, AccionMenu.OPCIONES, AccionMenu.DESHACER, AccionMenu.TODO, AccionMenu.ACTUALIZAR,
        ),
        listOf(
            AccionMenu.VER, AccionMenu.ORDENAR, AccionMenu.FAVORITO, AccionMenu.COPIAR_RUTA, AccionMenu.REHACER,
            AccionMenu.PESTANA_NUEVA, AccionMenu.VENTANA_NUEVA, AccionMenu.VISTA_DOBLE, AccionMenu.PANEL,
            AccionMenu.VISTA_PREVIA, AccionMenu.RECIENTES,
            AccionMenu.CERRAR_VENTANAS, AccionMenu.PROPIEDADES,
        ),
    );

    val todas get() = normales + otras

    /** Con el panel y las barras ocultas, sería la única forma de volver a las opciones. */
    fun sePuedeQuitar(accion: AccionMenu) = this != HUECO || accion != AccionMenu.OPCIONES

    fun escribir(acciones: List<AccionMenu>) = acciones.joinToString(",") { it.name }

    /** Lo que ya no exista se deja fuera. */
    fun leer(texto: String?): List<AccionMenu> {
        if (texto == null) return normales
        val puestas = texto.split(",").mapNotNull { nombre -> todas.firstOrNull { it.name == nombre } }.distinct()
        return puestas + todas.filter { !sePuedeQuitar(it) && it !in puestas }
    }
}
