package app.explorador

import android.view.KeyEvent

/** Lo que puede hacer un gesto sobre un archivo. */
enum class AccionGesto(val titulo: String) {
    SELECCIONAR("Seleccionar"), ABRIR("Abrir"), PESTANA("Abrir en una pestaña nueva"),
    ARRASTRAR("Arrastrar, o marcar el intervalo"), RECUADRO("Seleccionar con un recuadro"), MENU("Menú contextual"),
    PROPIEDADES("Propiedades"), RENOMBRAR("Cambiar nombre"), ELIMINAR("Eliminar"), NADA("Nada")
}

/** Cuándo se pregunta si copiar o mover al soltar. */
enum class Preguntar(val titulo: String) {
    DEDO("Solo con el dedo"), SIEMPRE("Siempre"), NUNCA("Nunca, como en Windows")
}

/** Cómo responden los archivos a un puntero: ratón, dedo o lápiz. Tiempos en milisegundos y distancias en dp. */
data class Gestos(
    val toque: AccionGesto = AccionGesto.SELECCIONAR,
    val doble: AccionGesto = AccionGesto.ABRIR,
    val mantener: AccionGesto = AccionGesto.NADA,
    /** Botón derecho del ratón, dos dedos o tocar con el botón del lápiz pulsado. */
    val secundario: AccionGesto = AccionGesto.MENU,
    val central: AccionGesto = AccionGesto.PESTANA,
    /** Arrastrar con el botón del lápiz pulsado. */
    val conBoton: AccionGesto = AccionGesto.RECUADRO,
    /** Un clic elige solo ese archivo, y arrastrar lo lleva sin tener que mantenerlo pulsado. */
    val comoRaton: Boolean = true,
    /** El lápiz, al acercarse, hace de cursor. */
    val alAcercar: Boolean = true,
    val tiempoDoble: Int = 300,
    val tiempoMantener: Int = 400,
    val distancia: Int = 8,
) {
    /** Si un toque ya abre, antes hay que saber si llega el segundo, que hace otra cosa. */
    val esperaAlSegundo get() = toque == AccionGesto.ABRIR && doble != AccionGesto.ABRIR && doble != AccionGesto.NADA

    fun escribir() = listOf(
        toque, doble, mantener, secundario, central, conBoton, comoRaton, alAcercar, tiempoDoble, tiempoMantener, distancia,
    ).joinToString(";")

    companion object {
        val TIEMPOS_DOBLE = 150..900
        val TIEMPOS_MANTENER = 200..1500
        val DISTANCIAS = 3..40
        private val SOBRE_UNO = listOf(
            AccionGesto.MENU, AccionGesto.ABRIR, AccionGesto.PESTANA, AccionGesto.SELECCIONAR,
            AccionGesto.PROPIEDADES, AccionGesto.RENOMBRAR, AccionGesto.ELIMINAR, AccionGesto.NADA,
        )
        val AL_TOCAR = listOf(AccionGesto.SELECCIONAR, AccionGesto.ABRIR)
        val AL_DOBLE = SOBRE_UNO
        val AL_MANTENER = listOf(AccionGesto.ARRASTRAR, AccionGesto.SELECCIONAR, AccionGesto.MENU, AccionGesto.NADA)
        val AL_SECUNDARIO = SOBRE_UNO
        val AL_ARRASTRAR = listOf(AccionGesto.RECUADRO, AccionGesto.ARRASTRAR)

        /** De fábrica: el ratón y la punta del lápiz, como en Windows; el dedo, con los gestos que pidió Ocram. */
        fun normal(puntero: Puntero) =
            if (puntero == Puntero.DEDO) Gestos(mantener = AccionGesto.ARRASTRAR, comoRaton = false) else Gestos()

        fun leer(puntero: Puntero, texto: String?): Gestos {
            val normal = normal(puntero)
            val campos = texto?.split(";")?.takeIf { it.size == 11 } ?: return normal
            fun accion(i: Int, admitidas: List<AccionGesto>, defecto: AccionGesto) =
                admitidas.firstOrNull { it.name == campos[i] } ?: defecto
            return Gestos(
                accion(0, AL_TOCAR, normal.toque), accion(1, AL_DOBLE, normal.doble),
                accion(2, AL_MANTENER, normal.mantener), accion(3, AL_SECUNDARIO, normal.secundario),
                accion(4, AL_SECUNDARIO, normal.central), accion(5, AL_ARRASTRAR, normal.conBoton),
                campos[6].toBooleanStrictOrNull() ?: normal.comoRaton, campos[7].toBooleanStrictOrNull() ?: normal.alAcercar,
                campos[8].toIntOrNull()?.coerceIn(TIEMPOS_DOBLE) ?: normal.tiempoDoble,
                campos[9].toIntOrNull()?.coerceIn(TIEMPOS_MANTENER) ?: normal.tiempoMantener,
                campos[10].toIntOrNull()?.coerceIn(DISTANCIAS) ?: normal.distancia,
            )
        }
    }
}

/**
 * Distingue un toque de dos seguidos sobre lo mismo. El tiempo es el elegido en las opciones, y cuenta desde que
 * se levanta el primero hasta que baja el segundo: da igual lo que dure cada uno o lo que tarde la app en atenderlos.
 */
class DosToques {
    private var ultimo: Any? = null
    private var hora = 0L

    /** Se llama con cada toque terminado. */
    fun esElSegundo(sobre: Any, bajada: Long, subida: Long, tiempo: Int): Boolean {
        val segundo = ultimo == sobre && bajada - hora < tiempo
        ultimo = if (segundo) null else sobre
        hora = subida
        return segundo
    }

    fun olvidar() {
        ultimo = null
    }
}

/** Una combinación de teclas. */
data class Atajo(val codigo: Int, val ctrl: Boolean = false, val alt: Boolean = false, val mayus: Boolean = false) {
    val nombre
        get() = listOfNotNull("Ctrl".takeIf { ctrl }, "Alt".takeIf { alt }, "Mayús".takeIf { mayus }, tecla(codigo)).joinToString(" + ")

    fun escribir() = "$codigo:${if (ctrl) "c" else ""}${if (alt) "a" else ""}${if (mayus) "m" else ""}"

    companion object {
        fun leer(texto: String): Atajo? {
            val (codigo, teclas) = texto.split(":").takeIf { it.size == 2 } ?: return null
            return Atajo(codigo.toIntOrNull() ?: return null, 'c' in teclas, 'a' in teclas, 'm' in teclas)
        }

        private val NOMBRES = mapOf(
            KeyEvent.KEYCODE_FORWARD_DEL to "Supr", KeyEvent.KEYCODE_DEL to "Retroceso", KeyEvent.KEYCODE_ENTER to "Intro",
            KeyEvent.KEYCODE_ESCAPE to "Esc", KeyEvent.KEYCODE_TAB to "Tabulador", KeyEvent.KEYCODE_SPACE to "Espacio",
            KeyEvent.KEYCODE_DPAD_UP to "Flecha arriba", KeyEvent.KEYCODE_DPAD_DOWN to "Flecha abajo",
            KeyEvent.KEYCODE_DPAD_LEFT to "Flecha izquierda", KeyEvent.KEYCODE_DPAD_RIGHT to "Flecha derecha",
            KeyEvent.KEYCODE_FORWARD to "Tecla Adelante", KeyEvent.KEYCODE_MOVE_HOME to "Inicio", KeyEvent.KEYCODE_MOVE_END to "Fin",
            KeyEvent.KEYCODE_PAGE_UP to "Re Pág", KeyEvent.KEYCODE_PAGE_DOWN to "Av Pág", KeyEvent.KEYCODE_INSERT to "Insert",
            KeyEvent.KEYCODE_MENU to "Menú", KeyEvent.KEYCODE_COMMA to "Coma", KeyEvent.KEYCODE_PERIOD to "Punto",
            KeyEvent.KEYCODE_MINUS to "Guion", KeyEvent.KEYCODE_PLUS to "Más", KeyEvent.KEYCODE_NUMPAD_ENTER to "Intro (numérico)",
            KeyEvent.KEYCODE_EQUALS to "Igual", KeyEvent.KEYCODE_NUMPAD_ADD to "Más (numérico)", KeyEvent.KEYCODE_NUMPAD_SUBTRACT to "Menos (numérico)",
        )

        private fun tecla(codigo: Int) = when (codigo) {
            in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> ('A' + (codigo - KeyEvent.KEYCODE_A)).toString()
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> ('0' + (codigo - KeyEvent.KEYCODE_0)).toString()
            in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> "F${codigo - KeyEvent.KEYCODE_F1 + 1}"
            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> "${codigo - KeyEvent.KEYCODE_NUMPAD_0} (numérico)"
            else -> NOMBRES[codigo] ?: "Tecla $codigo"
        }
    }
}

/** Algo que se puede hacer con el teclado. */
interface ConAtajo {
    val name: String
    val titulo: String
    val normales: Array<out Atajo>
}

/** Todo lo que se puede hacer con el teclado, con sus combinaciones de fábrica: las de Windows. */
enum class AccionTecla(override val titulo: String, override vararg val normales: Atajo) : ConAtajo {
    ABRIR("Abrir", Atajo(KeyEvent.KEYCODE_ENTER), Atajo(KeyEvent.KEYCODE_NUMPAD_ENTER)),
    ABRIR_APARTE("Abrir la carpeta aparte", Atajo(KeyEvent.KEYCODE_ENTER, ctrl = true)),
    PROPIEDADES("Propiedades", Atajo(KeyEvent.KEYCODE_ENTER, alt = true)),
    SUBIR("Subir un nivel", Atajo(KeyEvent.KEYCODE_DPAD_UP, alt = true)),
    ATRAS("Atrás", Atajo(KeyEvent.KEYCODE_DPAD_LEFT, alt = true)),
    ADELANTE("Adelante", Atajo(KeyEvent.KEYCODE_DPAD_RIGHT, alt = true), Atajo(KeyEvent.KEYCODE_FORWARD)),
    DIRECCION("Escribir la dirección", Atajo(KeyEvent.KEYCODE_L, ctrl = true), Atajo(KeyEvent.KEYCODE_D, alt = true)),
    BUSCAR("Buscar", Atajo(KeyEvent.KEYCODE_F, ctrl = true), Atajo(KeyEvent.KEYCODE_F3), Atajo(KeyEvent.KEYCODE_SEARCH)),
    ACTUALIZAR("Actualizar", Atajo(KeyEvent.KEYCODE_F5)),
    COPIAR("Copiar", Atajo(KeyEvent.KEYCODE_C, ctrl = true)),
    CORTAR("Cortar", Atajo(KeyEvent.KEYCODE_X, ctrl = true)),
    PEGAR("Pegar", Atajo(KeyEvent.KEYCODE_V, ctrl = true)),
    RENOMBRAR("Cambiar nombre", Atajo(KeyEvent.KEYCODE_F2)),
    ELIMINAR("Eliminar", Atajo(KeyEvent.KEYCODE_FORWARD_DEL)),
    BORRAR("Borrar para siempre", Atajo(KeyEvent.KEYCODE_FORWARD_DEL, mayus = true)),
    DESHACER("Deshacer", Atajo(KeyEvent.KEYCODE_Z, ctrl = true)),
    REHACER("Rehacer", Atajo(KeyEvent.KEYCODE_Y, ctrl = true), Atajo(KeyEvent.KEYCODE_Z, ctrl = true, mayus = true)),
    CARPETA_NUEVA("Nueva carpeta", Atajo(KeyEvent.KEYCODE_N, ctrl = true, mayus = true)),
    TODO("Seleccionar todo", Atajo(KeyEvent.KEYCODE_A, ctrl = true)),
    QUITAR_SELECCION("Quitar selección", Atajo(KeyEvent.KEYCODE_ESCAPE)),
    PESTANA_NUEVA("Pestaña nueva", Atajo(KeyEvent.KEYCODE_T, ctrl = true)),
    CERRAR_PESTANA("Cerrar la pestaña", Atajo(KeyEvent.KEYCODE_W, ctrl = true)),
    PESTANA_SIGUIENTE("Pestaña siguiente", Atajo(KeyEvent.KEYCODE_TAB, ctrl = true)),
    PESTANA_ANTERIOR("Pestaña anterior", Atajo(KeyEvent.KEYCODE_TAB, ctrl = true, mayus = true)),
    VISTA_DOBLE("Abrir o cerrar la vista doble"),
    OTRA_VISTA("Ir a la otra vista", Atajo(KeyEvent.KEYCODE_F6)),
    VENTANA_NUEVA("Ventana nueva", Atajo(KeyEvent.KEYCODE_N, ctrl = true)),
    CERRAR_VENTANA("Cerrar la ventana", Atajo(KeyEvent.KEYCODE_F4, alt = true)),
    CERRAR_VENTANAS("Cerrar todas las ventanas", Atajo(KeyEvent.KEYCODE_W, ctrl = true, mayus = true)),
    VISTA_PREVIA("Mostrar u ocultar la vista previa", Atajo(KeyEvent.KEYCODE_P, alt = true)),
    RECIENTES("Mostrar u ocultar el historial de recientes", Atajo(KeyEvent.KEYCODE_H, ctrl = true)),
    PANEL("Mostrar u ocultar el panel de navegación"),
    VER_OCULTOS("Mostrar o no los archivos ocultos", Atajo(KeyEvent.KEYCODE_H, ctrl = true, mayus = true)),
    OCULTAR("Ocultar o dejar de ocultar lo elegido"),
    VER_ICONOS("Ver iconos", Atajo(KeyEvent.KEYCODE_2, ctrl = true, mayus = true)),
    VER_LISTA("Ver lista", Atajo(KeyEvent.KEYCODE_5, ctrl = true, mayus = true)),
    VER_DETALLES("Ver detalles", Atajo(KeyEvent.KEYCODE_6, ctrl = true, mayus = true)),
    // La última: si ya se ha dado esta combinación a otra cosa, sigue siendo de esa.
    IMPRIMIR("Imprimir", Atajo(KeyEvent.KEYCODE_P, ctrl = true)),
}

/** Lo que se puede hacer con el teclado en el visor. */
enum class AccionVisor(override val titulo: String, val soloVideo: Boolean, val seguida: Boolean, override vararg val normales: Atajo) : ConAtajo {
    ANTERIOR("Archivo anterior", false, true, Atajo(KeyEvent.KEYCODE_DPAD_LEFT), Atajo(KeyEvent.KEYCODE_PAGE_UP)),
    SIGUIENTE("Archivo siguiente", false, true, Atajo(KeyEvent.KEYCODE_DPAD_RIGHT), Atajo(KeyEvent.KEYCODE_PAGE_DOWN)),
    PRIMERO("Primer archivo", false, false, Atajo(KeyEvent.KEYCODE_MOVE_HOME)),
    ULTIMO("Último archivo", false, false, Atajo(KeyEvent.KEYCODE_MOVE_END)),
    ACERCAR(
        "Acercar", false, true,
        Atajo(KeyEvent.KEYCODE_PLUS), Atajo(KeyEvent.KEYCODE_NUMPAD_ADD), Atajo(KeyEvent.KEYCODE_EQUALS), Atajo(KeyEvent.KEYCODE_EQUALS, mayus = true),
    ),
    ALEJAR("Alejar", false, true, Atajo(KeyEvent.KEYCODE_MINUS), Atajo(KeyEvent.KEYCODE_NUMPAD_SUBTRACT)),
    ENTERO("Ver entero", false, false, Atajo(KeyEvent.KEYCODE_0), Atajo(KeyEvent.KEYCODE_NUMPAD_0)),
    ACLARAR("Más brillo", false, true, Atajo(KeyEvent.KEYCODE_B)),
    OSCURECER("Menos brillo", false, true, Atajo(KeyEvent.KEYCODE_B, mayus = true)),
    IMPRIMIR("Imprimir", false, false, Atajo(KeyEvent.KEYCODE_P, ctrl = true)),
    SALIR("Salir del visor", false, false, Atajo(KeyEvent.KEYCODE_ESCAPE)),
    MARCHA("Reproducir o parar el vídeo", true, false, Atajo(KeyEvent.KEYCODE_SPACE), Atajo(KeyEvent.KEYCODE_K)),
    RETROCEDER("Retroceder en el vídeo", true, true, Atajo(KeyEvent.KEYCODE_J), Atajo(KeyEvent.KEYCODE_DPAD_LEFT, mayus = true)),
    AVANZAR("Avanzar en el vídeo", true, true, Atajo(KeyEvent.KEYCODE_L), Atajo(KeyEvent.KEYCODE_DPAD_RIGHT, mayus = true)),
    SUBIR_VOLUMEN("Subir el volumen", true, true, Atajo(KeyEvent.KEYCODE_DPAD_UP)),
    BAJAR_VOLUMEN("Bajar el volumen", true, true, Atajo(KeyEvent.KEYCODE_DPAD_DOWN)),
    SONIDO("Quitar o poner el sonido", true, false, Atajo(KeyEvent.KEYCODE_M)),
}

typealias Atajos = Combinaciones<AccionTecla>

fun Atajos(): Atajos = Combinaciones(AccionTecla.entries)

typealias AtajosVisor = Combinaciones<AccionVisor>

fun AtajosVisor(): AtajosVisor = Combinaciones(AccionVisor.entries)

/** Qué combinación hace cada cosa. Una combinación solo puede hacer una. */
class Combinaciones<A : ConAtajo>(private val todas: List<A>, private val cambiados: Map<A, List<Atajo>> = emptyMap()) {
    fun de(accion: A) = cambiados[accion] ?: accion.normales.toList()

    fun accion(atajo: Atajo) = todas.firstOrNull { atajo in de(it) }

    /** Deja [accion] solo con [atajo], o sin ninguno, y se lo quita a quien lo tuviera. */
    fun poner(accion: A, atajo: Atajo?): Combinaciones<A> {
        val nuevos = cambiados.toMutableMap()
        if (atajo != null) todas.filter { atajo in de(it) }.forEach { nuevos[it] = de(it) - atajo }
        nuevos[accion] = listOfNotNull(atajo)
        return Combinaciones(todas, nuevos)
    }

    fun escribir() = cambiados.entries.joinToString("|") { (accion, atajos) -> "${accion.name}=${atajos.joinToString(",", transform = Atajo::escribir)}" }

    /** Las de [texto], que viene de [escribir]. Lo que no se entiende se queda como estaba. */
    fun leer(texto: String?) = Combinaciones(
        todas,
        texto.orEmpty().split("|").mapNotNull { linea ->
            val accion = todas.firstOrNull { it.name == linea.substringBefore("=") } ?: return@mapNotNull null
            accion to linea.substringAfter("=").split(",").mapNotNull(Atajo::leer)
        }.toMap(),
    )
}
