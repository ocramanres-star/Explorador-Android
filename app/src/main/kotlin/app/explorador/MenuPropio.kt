package app.explorador

/** Lo que puede llevar un menú contextual. */
enum class AccionMenu(val titulo: String) {
    ABRIR("Abrir"),
    ABRIR_CON("Abrir con"),
    REPRODUCIR_DESPUES("Reproducir a continuación"),
    A_LA_COLA("Añadir a la cola"),
    ABRIR_PESTANA("Abrir en pestaña nueva"),
    ABRIR_OTRA_VISTA("Abrir en la otra vista"),
    ABRIR_VENTANA("Abrir en ventana nueva"),
    CORTAR("Cortar"),
    COPIAR("Copiar"),
    COMPARTIR("Compartir"),
    IMPRIMIR("Imprimir"),
    EXTRAER("Extraer todo"),
    COMPRIMIR("Comprimir en un ZIP"),
    PEGAR("Pegar"),
    COPIAR_RUTA("Copiar la ruta"),
    FAVORITO("Añadir a favoritos"),
    ACCESO("Crear acceso directo"),
    PEGAR_ACCESO("Pegar como acceso directo"),
    ASPECTO("Cambiar color e icono"),
    PANTALLA_INICIO("Poner en la pantalla de inicio"),
    CARPETA_NUEVA("Nueva carpeta"),
    RENOMBRAR("Cambiar nombre"),
    OCULTAR("Ocultar o dejar de ocultar"),
    ELIMINAR("Eliminar"),
    BORRAR("Borrar para siempre"),
    DESHACER("Deshacer"),
    REHACER("Rehacer"),
    TODO("Seleccionar todo"),
    VER("Ver"),
    ORDENAR("Ordenar"),
    VER_OCULTOS("Mostrar o no los archivos ocultos"),
    PESTANA_NUEVA("Pestaña nueva"),
    VENTANA_NUEVA("Ventana nueva"),
    VISTA_DOBLE("Vista doble"),
    PANEL("Panel de navegación"),
    VISTA_PREVIA("Vista previa"),
    RECIENTES("Historial de recientes"),
    CERRAR_VENTANA("Cerrar ventana"),
    CERRAR_VENTANAS("Cerrar todas las ventanas"),
    OPCIONES("Opciones"),
    ACTUALIZAR("Actualizar"),
    BUSCAR("Buscar"),
    ESPACIO("Analizar el espacio"),
    PROPIEDADES("Propiedades"),
}

enum class TipoMenu(val titulo: String, val normales: List<AccionMenu>, val otras: List<AccionMenu>) {
    ARCHIVOS(
        "Sobre archivos y carpetas",
        listOf(
            AccionMenu.ABRIR, AccionMenu.ABRIR_CON, AccionMenu.REPRODUCIR_DESPUES, AccionMenu.A_LA_COLA, AccionMenu.ABRIR_PESTANA, AccionMenu.ABRIR_OTRA_VISTA, AccionMenu.ABRIR_VENTANA,
            AccionMenu.CORTAR, AccionMenu.COPIAR, AccionMenu.COMPARTIR, AccionMenu.IMPRIMIR, AccionMenu.EXTRAER, AccionMenu.COMPRIMIR, AccionMenu.PEGAR, AccionMenu.PEGAR_ACCESO, AccionMenu.ACCESO, AccionMenu.FAVORITO,
            AccionMenu.ASPECTO, AccionMenu.PANTALLA_INICIO, AccionMenu.RENOMBRAR, AccionMenu.OCULTAR, AccionMenu.ELIMINAR, AccionMenu.DESHACER, AccionMenu.TODO, AccionMenu.ESPACIO, AccionMenu.PROPIEDADES,
        ),
        listOf(AccionMenu.COPIAR_RUTA, AccionMenu.BORRAR, AccionMenu.REHACER, AccionMenu.CARPETA_NUEVA, AccionMenu.ACTUALIZAR, AccionMenu.VISTA_PREVIA, AccionMenu.OPCIONES),
    ),
    HUECO(
        "En un hueco de la carpeta",
        listOf(
            AccionMenu.PEGAR, AccionMenu.PEGAR_ACCESO, AccionMenu.CARPETA_NUEVA, AccionMenu.VER_OCULTOS, AccionMenu.OPCIONES, AccionMenu.DESHACER, AccionMenu.TODO, AccionMenu.ESPACIO, AccionMenu.ACTUALIZAR,
        ),
        listOf(
            AccionMenu.BUSCAR, AccionMenu.VER, AccionMenu.ORDENAR, AccionMenu.FAVORITO, AccionMenu.COPIAR_RUTA, AccionMenu.REHACER,
            AccionMenu.PESTANA_NUEVA, AccionMenu.VENTANA_NUEVA, AccionMenu.VISTA_DOBLE, AccionMenu.PANEL,
            AccionMenu.VISTA_PREVIA, AccionMenu.RECIENTES,
            AccionMenu.CERRAR_VENTANA, AccionMenu.CERRAR_VENTANAS, AccionMenu.PROPIEDADES,
        ),
    );

    val todas get() = normales + otras

    /** Con el panel y las barras ocultas, sería la única forma de volver a las opciones. */
    fun sePuedeQuitar(accion: AccionMenu) = this != HUECO || accion != AccionMenu.OPCIONES

    /** Añade a un menú ya cambiado lo que aún no existía al guardarlo, detrás de lo que lo precede normalmente. */
    fun conNuevas(puestas: List<AccionMenu>, nuevas: Set<AccionMenu>) = normales.filter { it in nuevas && it !in puestas }.fold(puestas) { menu, nueva ->
        val anteriores = normales.takeWhile { it != nueva }
        menu.toMutableList().apply { add(indexOfLast { it in anteriores } + 1, nueva) }
    }

    fun escribir(acciones: List<AccionMenu>) = acciones.joinToString(",") { it.name }

    /** Lo que ya no exista se deja fuera. */
    fun leer(texto: String?): List<AccionMenu> {
        if (texto == null) return normales
        val puestas = texto.split(",").mapNotNull { nombre -> todas.firstOrNull { it.name == nombre } }.distinct()
        return puestas + todas.filter { !sePuedeQuitar(it) && it !in puestas }
    }
}
