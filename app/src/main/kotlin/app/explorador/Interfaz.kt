package app.explorador

/** Cuándo se ve una barra. */
enum class Visibilidad(val titulo: String) {
    FIJA("Siempre visible"), AL_PASAR("Al llevar el cursor al borde o tocarlo"), OCULTA("Oculta")
}

/** Los elementos de una barra que se pueden ordenar entre sí. */
class Grupito(val titulo: String, vararg val partes: String)

/** Qué se puede configurar de cada barra. Las medidas están en dp. */
enum class Barra(
    val titulo: String,
    val lado: Lado,
    /** Grosor cuando está arriba o abajo. */
    val altos: IntRange,
    val alto: Int,
    /** Grosor cuando está a un lado; en vistas estrechas, el segundo. */
    val anchos: IntRange,
    val ancho: Int,
    val anchoEstrecho: Int,
    /** Tamaño de los iconos; nulo si no lleva. */
    val iconos: Int?,
    vararg val grupos: Grupito,
) {
    PESTANAS(
        "Barra de pestañas", Lado.ARRIBA, 32..88, 44, 44..320, 178, 52, 20,
        Grupito("En la barra", Partes.PESTANAS, Partes.PESTANA_NUEVA),
        Grupito("Dentro de cada pestaña", Partes.ICONO, Partes.NOMBRE, Partes.CERRAR),
    ),
    DIRECCIONES(
        "Barra de direcciones", Lado.ARRIBA, 36..88, 52, 96..320, 180, 136, 24,
        Grupito(
            "Elementos", Partes.PANEL, Partes.ATRAS, Partes.ADELANTE, Partes.SUBIR, Partes.ACTUALIZAR, Partes.DIRECCION,
        ),
    ),
    COMANDOS(
        "Barra de herramientas", Lado.ARRIBA, 36..88, 46, 44..320, 56, 56, 22,
        Grupito(
            "Elementos", "Nueva carpeta", "Cortar", "Copiar", "Pegar", "Cambiar nombre", "Eliminar", "Restaurar",
            "Vaciar papelera", "Deshacer", "Rehacer", "Ver", "Ordenar", "Vista doble", "Ventana nueva", "Ventana al lado",
        ),
    ),
    ESTADO(
        "Barra de estado", Lado.ABAJO, 28..72, 44, 72..240, 132, 96, null,
        Grupito("Elementos", Partes.CUENTA, Partes.QUITAR, Partes.LIBRE),
    ),
    PANEL(
        "Panel de navegación", Lado.IZQUIERDA, 0..0, 0, 140..400, 220, 220, 20,
        Grupito("Apartados", Partes.RAPIDO, Partes.DISPOSITIVO, Partes.EXTERNO),
    );

    /** El panel es una lista larga: solo cabe a los lados. */
    val lados get() = if (this == PANEL) listOf(Lado.IZQUIERDA, Lado.DERECHA) else Lado.entries
}

/** Nombres de los elementos: se ven en la configuración y así se guardan. */
object Partes {
    const val PESTANAS = "Pestañas"
    const val PESTANA_NUEVA = "Botón de pestaña nueva"
    const val ICONO = "Icono"
    const val NOMBRE = "Nombre"
    const val CERRAR = "Botón de cerrar"
    const val PANEL = "Botón del panel de navegación"
    const val ATRAS = "Atrás"
    const val ADELANTE = "Adelante"
    const val SUBIR = "Subir"
    const val ACTUALIZAR = "Actualizar"
    const val DIRECCION = "Dirección"
    const val CUENTA = "Número de elementos"
    const val QUITAR = "Quitar selección"
    const val LIBRE = "Espacio libre"
    const val RAPIDO = "Acceso rápido"
    const val DISPOSITIVO = "Este dispositivo"
    const val EXTERNO = "Almacenamiento externo"
}

/** Cómo quiere ver alguien una barra. Sin dependencias de Android. */
data class Ajuste(
    val barra: Barra,
    val lado: Lado = barra.lado,
    /** Nulos mientras no se cambien: entonces se adaptan a los iconos y al sitio que haya. */
    val alto: Int? = null,
    val ancho: Int? = null,
    val iconos: Int = barra.iconos ?: 0,
    val visibilidad: Visibilidad = Visibilidad.FIJA,
    /** Orden de los elementos de todos los grupos. */
    val orden: List<String> = barra.grupos.flatMap { it.partes.toList() },
) {
    val lateral get() = lado == Lado.IZQUIERDA || lado == Lado.DERECHA
    val grosores get() = if (lateral) barra.anchos else barra.altos

    fun grosor(estrecho: Boolean = false): Int {
        val normal = when {
            !lateral -> barra.alto
            estrecho -> barra.anchoEstrecho
            else -> barra.ancho
        }
        return (if (lateral) ancho else alto) ?: maxOf(normal, iconos + MARGEN)
    }

    /** El icono que cabe en una barra de [grosor]. */
    fun icono(grosor: Int) = iconos.coerceAtMost(maxOf(MENOR_ICONO, grosor - MARGEN))

    fun conGrosor(valor: Int) = valor.coerceIn(grosores).let { if (lateral) copy(ancho = it) else copy(alto = it) }

    /** Si hace falta, la barra crece para que quepan. */
    fun conIconos(valor: Int): Ajuste {
        val nuevo = copy(iconos = valor)
        return if (nuevo.grosor() < valor + MARGEN) nuevo.conGrosor(valor + MARGEN) else nuevo
    }

    fun partes(grupo: Grupito) = orden.filter { it in grupo.partes }

    /** Pone [parte] en el puesto [indice] de su grupo. */
    fun mover(parte: String, indice: Int): Ajuste {
        val grupo = barra.grupos.first { parte in it.partes }
        val nuevas = partes(grupo).toMutableList()
        nuevas.remove(parte)
        nuevas.add(indice.coerceIn(0, nuevas.size), parte)
        return copy(orden = barra.grupos.flatMap { if (it === grupo) nuevas else partes(it) })
    }

    fun escribir() = listOf(lado.name, alto ?: "", ancho ?: "", iconos, visibilidad.name, orden.joinToString(",")).joinToString(";")

    companion object {
        const val MENOR_ICONO = 14
        const val MAYOR_ICONO = 48
        private const val MARGEN = 16

        /** Lo guardado puede ser de otra versión, con más o menos elementos: lo que no cuadre toma su valor normal. */
        fun leer(barra: Barra, texto: String?): Ajuste {
            val normal = Ajuste(barra)
            val campos = texto?.split(";")?.takeIf { it.size == 6 } ?: return normal
            return Ajuste(
                barra,
                barra.lados.firstOrNull { it.name == campos[0] } ?: normal.lado,
                campos[1].toIntOrNull()?.coerceIn(barra.altos),
                campos[2].toIntOrNull()?.coerceIn(barra.anchos),
                if (barra.iconos == null) 0 else campos[3].toIntOrNull()?.coerceIn(MENOR_ICONO, MAYOR_ICONO) ?: normal.iconos,
                Visibilidad.entries.firstOrNull { it.name == campos[4] } ?: normal.visibilidad,
                completar(campos[5].split(","), barra),
            )
        }

        /** Un elemento nuevo se pone detrás del que lo precede normalmente. */
        private fun completar(guardado: List<String>, barra: Barra) = barra.grupos.flatMap { grupo ->
            val partes = guardado.filter { it in grupo.partes }.distinct().toMutableList()
            grupo.partes.forEachIndexed { i, parte ->
                if (parte !in partes) partes.add(if (i == 0) 0 else partes.indexOf(grupo.partes[i - 1]) + 1, parte)
            }
            partes
        }
    }
}
