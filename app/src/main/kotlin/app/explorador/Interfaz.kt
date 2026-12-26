package app.explorador

/** Cuándo se ve una barra. */
enum class Visibilidad(val titulo: String) {
    FIJA("Siempre visible"), AL_PASAR("Al llevar el cursor al borde o tocarlo"), OCULTA("Oculta")
}

/** Qué llevan los botones de la barra de herramientas. */
enum class Rotulos(val titulo: String) {
    PRINCIPALES("Icono, y texto en los principales"), ICONO("Solo icono"), TEXTO("Icono y texto")
}

/** Los elementos de una barra que se pueden ordenar entre sí. */
class Grupito(val titulo: String, vararg val partes: String)

/** Qué se puede configurar de cada elemento de la interfaz. Las medidas están en dp. */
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
            "Elementos", Partes.PANEL, Partes.ATRAS, Partes.ADELANTE, Partes.SUBIR, Partes.ACTUALIZAR, Partes.DIRECCION, Partes.BUSCAR,
        ),
    ),
    COMANDOS(
        "Barra de herramientas", Lado.ARRIBA, 36..88, 46, 44..320, 56, 56, 22,
        Grupito("En la papelera, en Recientes y en la nube", *Partes.DE_SU_SITIO.toTypedArray()),
        Grupito(
            "En las carpetas", "Nueva carpeta", "Cortar", "Copiar", "Pegar", "Cambiar nombre", "Eliminar", Partes.IMPRIMIR, "Deshacer", "Rehacer", "Ver", Partes.OCULTOS, "Ordenar",
            "Vista previa", "Historial de recientes", "Vista doble", "Ventana nueva", "Cerrar todas las ventanas", Partes.CERRAR_VENTANA,
        ),
    ),
    ESTADO(
        "Barra de estado", Lado.ABAJO, 28..72, 44, 72..240, 132, 96, null,
        Grupito("Elementos", Partes.CUENTA, Partes.QUITAR, Partes.LIBRE),
    ),
    PANEL(
        "Panel de navegación", Lado.IZQUIERDA, 100..500, 220, 140..400, 220, 220, 20,
        Grupito("Apartados", Partes.INICIO, Partes.RECIENTES, Partes.FAVORITOS, Partes.DISPOSITIVO, Partes.EXTERNO),
    ),
    PREVIA(
        "Panel de vista previa", Lado.DERECHA, 120..600, 240, 180..700, 300, 300, null,
        Grupito("Elementos", Partes.MUESTRA, Partes.NOMBRE_ARCHIVO, Partes.DATOS, Partes.ABRIR, Partes.IMPRIMIR_PREVIA),
    ),
    RECIENTES("Historial de recientes", Lado.DERECHA, 120..600, 200, 180..500, 280, 280, 28),
    LISTA("Lista de archivos", 28),
    INICIO("Página de inicio", 28, Grupito("Elementos", Partes.FAVORITOS, Partes.DISPOSITIVO, Partes.EXTERNO, Partes.RECIENTES, Partes.UNIDAD));

    /** Lo que ocupa el centro de la ventana: no tiene grosor ni se cambia de sitio. */
    constructor(titulo: String, iconos: Int, vararg grupos: Grupito) : this(titulo, Lado.ARRIBA, 0..0, 0, 0..0, 0, 0, iconos, *grupos)

    /** Los paneles que se abren cuando hacen falta empiezan ocultos. */
    val visibilidad get() = if (this == PREVIA || this == RECIENTES) Visibilidad.OCULTA else Visibilidad.FIJA

    /** Dónde se puede poner. */
    val lados get() = when (this) {
        LISTA, INICIO -> emptyList()
        else -> Lado.entries
    }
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
    const val BUSCAR = "Buscar"
    const val CUENTA = "Número de elementos"
    const val QUITAR = "Quitar selección"
    const val LIBRE = "Espacio libre"
    const val INICIO = "Inicio"
    const val RECIENTES = "Recientes"
    const val FAVORITOS = "Favoritos"
    const val DISPOSITIVO = "Este dispositivo"
    const val EXTERNO = "Almacenamiento externo"

    const val OCULTOS = "Archivos ocultos"
    const val UNIDAD = "Unidad abierta"
    const val MUESTRA = "Vista previa"
    const val NOMBRE_ARCHIVO = "Nombre del archivo"
    const val DATOS = "Datos"
    const val ABRIR = "Botón de abrir"
    const val IMPRIMIR = "Imprimir"
    const val IMPRIMIR_PREVIA = "Botón de imprimir"

    /** Mientras sea la última, se queda en el extremo de la barra aunque las demás no quepan. */
    const val CERRAR_VENTANA = "Cerrar ventana"

    /** Elegir si los archivos de la nube se mantienen en el dispositivo. */
    const val NUBE = "Disponible sin conexión"

    /** Las herramientas que solo tienen sentido en la papelera, en Recientes o en la nube. */
    val DE_SU_SITIO = setOf("Restaurar", "Vaciar papelera", "Quitar del historial", "Limpiar historial", NUBE)

    /** No se pueden quitar: sin ellos la barra, la papelera, Recientes o la nube no servirían para nada. */
    val FIJAS = setOf(PESTANAS, NOMBRE, DIRECCION) + DE_SU_SITIO

    /** Solo están si se añaden. */
    val APARTE = setOf(UNIDAD, IMPRIMIR)
}

/** Cómo quiere ver alguien un elemento de la interfaz. Sin dependencias de Android. */
data class Ajuste(
    val barra: Barra,
    val lado: Lado = barra.lado,
    /** Nulos mientras no se cambien: entonces se adaptan a los iconos y al sitio que haya. */
    val alto: Int? = null,
    val ancho: Int? = null,
    val iconos: Int = barra.iconos ?: 0,
    val visibilidad: Visibilidad = barra.visibilidad,
    /** Orden de los elementos de todos los grupos. */
    val orden: List<String> = barra.grupos.flatMap { it.partes.toList() },
    /** Elementos quitados; conservan su puesto en [orden]. */
    val quitadas: Set<String> = orden.filter { it in Partes.APARTE }.toSet(),
    val fuente: Fuente = Fuente.NORMAL,
    /** Tamaño de la letra, en sp. */
    val letra: Int = LETRA,
    /** Solo para la barra de herramientas. */
    val rotulos: Rotulos = Rotulos.PRINCIPALES,
) {
    val lateral get() = lado == Lado.IZQUIERDA || lado == Lado.DERECHA
    val grosores get() = if (lateral) barra.anchos else barra.altos

    fun grosor(estrecho: Boolean = false): Int {
        val normal = when {
            !lateral -> barra.alto
            estrecho -> barra.anchoEstrecho
            else -> barra.ancho
        }
        val elegido = (if (lateral) ancho else alto) ?: maxOf(normal, iconos + MARGEN, if (lateral || letra == LETRA) 0 else letra * 2 + 14)
        // A un lado, el texto necesita sitio.
        return if (lateral && rotulos == Rotulos.TEXTO) maxOf(elegido, if (ancho == null) CON_NOMBRE + 50 else CON_NOMBRE) else elegido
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

    /** Las que se ven, en su orden. */
    val visibles get() = orden.filter { it !in quitadas }

    fun quitar(parte: String) = if (parte in Partes.FIJAS) this else copy(quitadas = quitadas + parte)
    fun poner(parte: String) = copy(quitadas = quitadas - parte)

    /** Pone [parte] en el puesto [indice] de su grupo. */
    fun mover(parte: String, indice: Int): Ajuste {
        val grupo = barra.grupos.first { parte in it.partes }
        val nuevas = partes(grupo).conEn(parte, indice)
        return copy(orden = barra.grupos.flatMap { if (it === grupo) nuevas else partes(it) })
    }

    /** Como [mover], pero contando solo las que se ven. */
    fun moverVisible(parte: String, indice: Int): Ajuste {
        val grupo = barra.grupos.first { parte in it.partes }
        val resto = partes(grupo) - parte
        val siguiente = resto.filter { it !in quitadas }.getOrNull(indice)
        return mover(parte, if (siguiente == null) resto.size else resto.indexOf(siguiente))
    }

    fun escribir() = listOf(
        lado.name, alto ?: "", ancho ?: "", iconos, visibilidad.name, orden.joinToString(","),
        quitadas.joinToString(","), fuente.escribir(), letra, rotulos.name,
    ).joinToString(";")

    companion object {
        const val MENOR_ICONO = 14
        const val MAYOR_ICONO = 48
        const val LETRA = 15
        val LETRAS = 10..28
        private const val MARGEN = 16

        /** Desde este ancho, en dp, a un lado también caben los nombres. */
        const val CON_NOMBRE = 150

        /** Lo guardado puede ser de otra versión, con más o menos elementos: lo que no cuadre toma su valor normal. */
        fun leer(barra: Barra, texto: String?): Ajuste {
            val normal = Ajuste(barra)
            // Hasta la 0.7.0 no había elementos quitados, fuente ni letra; hasta la 0.11.1, rótulos.
            val campos = texto?.split(";")?.takeIf { it.size in listOf(6, 9, 10) } ?: return normal
            return Ajuste(
                barra,
                barra.lados.firstOrNull { it.name == campos[0] } ?: normal.lado,
                campos[1].toIntOrNull()?.coerceIn(barra.altos),
                campos[2].toIntOrNull()?.coerceIn(barra.anchos),
                if (barra.iconos == null) 0 else campos[3].toIntOrNull()?.coerceIn(MENOR_ICONO, MAYOR_ICONO) ?: normal.iconos,
                Visibilidad.entries.firstOrNull { it.name == campos[4] } ?: normal.visibilidad,
                completar(campos[5].split(",").map { if (it == "Acceso rápido") Partes.FAVORITOS else it }, barra),
                // Lo que solo está si se añade, y aún no existía al guardar, sigue sin estar.
                campos.getOrNull(6).orEmpty().split(",").filter { it in normal.orden && it !in Partes.FIJAS }.toSet() +
                    normal.quitadas.filter { it !in campos[5].split(",") },
                Fuente.leer(campos.getOrNull(7)),
                campos.getOrNull(8)?.toIntOrNull()?.coerceIn(LETRAS) ?: normal.letra,
                Rotulos.entries.firstOrNull { it.name == campos.getOrNull(9) } ?: normal.rotulos,
            )
        }

        /** Un elemento nuevo se pone detrás del que lo precede normalmente; el de cerrar la ventana, al final. */
        private fun completar(guardado: List<String>, barra: Barra) = barra.grupos.flatMap { grupo ->
            val partes = guardado.filter { it in grupo.partes }.distinct().toMutableList()
            grupo.partes.forEachIndexed { i, parte ->
                val sitio = when {
                    parte == Partes.CERRAR_VENTANA -> partes.size
                    i == 0 -> 0
                    else -> partes.indexOf(grupo.partes[i - 1]) + 1
                }
                if (parte !in partes) partes.add(sitio, parte)
            }
            partes
        }
    }
}
