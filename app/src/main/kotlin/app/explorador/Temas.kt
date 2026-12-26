package app.explorador

import java.util.Locale
import kotlin.math.pow

/** Cada color que se puede cambiar en un tema. */
enum class ColorTema(val titulo: String, val donde: String, val de: (Tema) -> Int, val con: (Tema, Int) -> Tema) {
    ACENTO("Destacado", "Botones, iconos y la pestaña activa", Tema::acento, { tema, color -> tema.copy(acento = color) }),
    VENTANA("Fondo de las pestañas", "La franja de arriba", Tema::fondoVentana, { tema, color -> tema.copy(fondoVentana = color) }),
    PANEL("Fondo de las barras", "Barras, paneles y opciones", Tema::fondoPanel, { tema, color -> tema.copy(fondoPanel = color) }),
    LISTA("Fondo de los archivos", "", Tema::fondoLista, { tema, color -> tema.copy(fondoLista = color) }),
    CAMPO("Fondo de los recuadros", "La dirección y las casillas de las opciones", Tema::fondoCampo, { tema, color -> tema.copy(fondoCampo = color) }),
    TEXTO("Texto", "", Tema::texto, { tema, color -> tema.copy(texto = color) }),
    SECUNDARIO("Texto secundario", "Fechas, tamaños y explicaciones", Tema::textoSecundario, { tema, color -> tema.copy(textoSecundario = color) }),
    SELECCION("Selección", "Los archivos elegidos y los botones activados", Tema::seleccion, { tema, color -> tema.copy(seleccion = color) }),
    SOBRE("Al pasar por encima", "", Tema::sobre, { tema, color -> tema.copy(sobre = color) }),
    DESTINO("Al arrastrar encima", "La carpeta en la que se va a soltar", Tema::destino, { tema, color -> tema.copy(destino = color) }),
    BORDE("Líneas", "", Tema::borde, { tema, color -> tema.copy(borde = color) }),
}

/** Un tema con nombre: de los que trae la aplicación o hecho por quien la usa. */
data class TemaConNombre(val nombre: String, val tema: Tema) {
    fun escribir() = (listOf(nombre, if (tema.oscuro) "oscuro" else "claro") + ColorTema.entries.map { "${it.name}=${Temas.hexadecimal(it.de(tema))}" })
        .joinToString("\t", transform = Respaldo::escapar)

    companion object {
        /** Lo que falte es como en el tema de siempre. */
        fun leer(linea: String): TemaConNombre? {
            val campos = linea.split("\t").map(Respaldo::desescapar)
            if (campos.size < 2 || campos[0].isEmpty()) return null
            val base = if (campos[1] == "oscuro") Tema.OSCURO else Tema.CLARO
            return TemaConNombre(campos[0], campos.drop(2).fold(base) { tema, campo ->
                val cual = ColorTema.entries.firstOrNull { it.name == campo.substringBefore('=') }
                val color = Temas.leerColor(campo.substringAfter('=', ""))
                if (cual == null || color == null) tema else cual.con(tema, color)
            })
        }
    }
}

object Temas {
    const val NORMAL = "PiExplorer"

    /** Los que trae la aplicación, sin contar el de siempre. */
    val incluidos = listOf(
        TemaConNombre("Arena", tenido(Tema.CLARO, 0xFFE8C27A, 0.16f, 0xFF8A4B08)),
        TemaConNombre("Menta", tenido(Tema.CLARO, 0xFF6CCB9B, 0.14f, 0xFF0B6B45)),
        TemaConNombre("Lavanda", tenido(Tema.CLARO, 0xFFA58BE8, 0.14f, 0xFF5B3FA8)),
        TemaConNombre("Rosa", tenido(Tema.CLARO, 0xFFF08FB4, 0.14f, 0xFFA32758)),
        TemaConNombre("Negro", tenido(Tema.OSCURO, 0xFF000000, 0.55f, 0xFF8CC3F7).copy(fondoLista = NEGRO, fondoVentana = NEGRO)),
        TemaConNombre("Grafito", tenido(Tema.OSCURO, 0xFF6E6E6E, 0.18f, 0xFFFFC94D)),
        TemaConNombre("Bosque", tenido(Tema.OSCURO, 0xFF2F8F5B, 0.16f, 0xFF8FE0B0)),
        TemaConNombre("Vino", tenido(Tema.OSCURO, 0xFFA03050, 0.18f, 0xFFFFA9BF)),
    )

    fun leer(texto: String?) = texto.orEmpty().lines().mapNotNull(TemaConNombre::leer).distinctBy { it.nombre }

    fun escribir(temas: List<TemaConNombre>) = temas.joinToString("\n", transform = TemaConNombre::escribir)

    /** El que se llama así, si sirve para el modo pedido; si no, el de siempre. */
    fun buscar(nombre: String?, oscuro: Boolean, propios: List<TemaConNombre>): Tema =
        (propios + incluidos).firstOrNull { it.nombre == nombre && it.tema.oscuro == oscuro }?.tema ?: if (oscuro) Tema.OSCURO else Tema.CLARO

    fun hexadecimal(color: Int) = "#%06X".format(Locale.ROOT, color and 0xFFFFFF)

    /** «#1A2B3C», con o sin la almohadilla. */
    fun leerColor(texto: String): Int? =
        texto.trim().removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)?.takeIf { it >= 0 }?.let { it or (0xFF shl 24) }

    /** De 1 a 21; por debajo de 4,5 un texto cuesta leerlo. */
    fun contraste(uno: Int, otro: Int): Double {
        val (a, b) = luz(uno) to luz(otro)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    private fun luz(color: Int): Double {
        fun canal(desplazado: Int): Double {
            val valor = (color shr desplazado and 0xFF) / 255.0
            return if (valor <= 0.03928) valor / 12.92 else ((valor + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * canal(16) + 0.7152 * canal(8) + 0.0722 * canal(0)
    }

    fun mezclar(color: Int, otro: Int, parte: Float): Int {
        fun canal(desplazado: Int) = ((color shr desplazado and 0xFF) * (1 - parte) + (otro shr desplazado and 0xFF) * parte).toInt() shl desplazado
        return (0xFF shl 24) or canal(16) or canal(8) or canal(0)
    }

    private const val NEGRO = 0xFF000000.toInt()

    /** [base] con los fondos hacia [tinte] y otro color destacado, del que salen también la selección y el destino. */
    private fun tenido(base: Tema, tinte: Long, parte: Float, acento: Long): Tema {
        fun Int.tenido() = mezclar(this, tinte.toInt(), parte)
        return base.copy(
            fondoVentana = base.fondoVentana.tenido(), fondoPanel = mezclar(base.fondoPanel, tinte.toInt(), parte * 0.6f),
            fondoLista = mezclar(base.fondoLista, tinte.toInt(), parte * 0.2f), fondoCampo = mezclar(base.fondoCampo, tinte.toInt(), parte * 0.3f),
            borde = base.borde.tenido(), sobre = base.sobre.tenido(), acento = acento.toInt(),
            seleccion = mezclar(base.fondoLista, acento.toInt(), if (base.oscuro) 0.24f else 0.2f),
            destino = mezclar(base.fondoLista, acento.toInt(), if (base.oscuro) 0.45f else 0.38f),
        )
    }
}
