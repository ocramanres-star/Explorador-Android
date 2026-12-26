package app.explorador

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Letras(val titulo: String) {
    IGUAL("Como están"), MINUSCULAS("Todo en minúsculas"), MAYUSCULAS("Todo en mayúsculas"), PALABRAS("Mayúscula en cada palabra"), FRASE("Mayúscula solo al principio");

    fun aplicar(texto: String) = when (this) {
        IGUAL -> texto
        MINUSCULAS -> texto.lowercase()
        MAYUSCULAS -> texto.uppercase()
        PALABRAS -> texto.lowercase().replace(PALABRA) { it.value.replaceFirstChar(Char::titlecase) }
        FRASE -> texto.lowercase().replaceFirst(PALABRA) { it.value.replaceFirstChar(Char::titlecase) }
    }

    private companion object {
        val PALABRA = Regex("[\\p{L}\\p{N}]+")

        fun String.replaceFirst(cual: Regex, por: (MatchResult) -> String) = cual.find(this)?.let { replaceRange(it.range, por(it)) } ?: this
    }
}

enum class FormatoFecha(private val patron: String) {
    ANO_PRIMERO("yyyy-MM-dd"), JUNTA("yyyyMMdd"), DIA_PRIMERO("dd-MM-yyyy");

    fun escribir(cuando: Long): String = SimpleDateFormat(patron, Locale.ROOT).format(Date(cuando))
}

/** Cómo cambiar el nombre a muchos elementos a la vez. Sin dependencias de Android. */
data class Lote(
    /** El nombre que tendrán, con [NOMBRE], [NUMERO], [FECHA] y [HORA] donde tenga que ir lo de cada uno. */
    val plantilla: String = NOMBRE,
    /** Lo que se busca en el nombre que tienen, sin la extensión. */
    val buscar: String = "",
    val reemplazo: String = "",
    val distinguir: Boolean = false,
    val letras: Letras = Letras.IGUAL,
    val desde: Int = 1,
    val cifras: Int = 1,
    val fecha: FormatoFecha = FormatoFecha.ANO_PRIMERO,
    /** Sin el punto. Nula para dejar la que tienen. */
    val extension: String? = null,
) {
    /** Los nombres nuevos, en el mismo orden. Si dos fueran a llamarse igual, el segundo lleva un «(2)». [cuando] da la fecha de cada uno. */
    fun nombres(elementos: List<Elemento>, cuando: (Elemento) -> Long = Elemento::modificado): List<String> {
        val puestos = HashSet<String>()
        return elementos.mapIndexed { i, elemento ->
            val (base, suya) = partir(elemento.nombre, elemento.esCarpeta)
            val cambiada = letras.aplicar(if (buscar.isEmpty()) base else base.replace(buscar, reemplazo, ignoreCase = !distinguir))
            val dia = cuando(elemento)
            // De una vez: lo que venga del nombre no se vuelve a mirar, aunque dentro ponga «[fecha]».
            val nuevo = MARCAS.replace(plantilla) { marca ->
                when (marca.value) {
                    NOMBRE -> cambiada
                    NUMERO -> (desde + i).toString().padStart(cifras, '0')
                    FECHA -> fecha.escribir(dia)
                    else -> SimpleDateFormat("HH.mm.ss", Locale.ROOT).format(Date(dia))
                }
            }.trim()
            val final = if (extension == null || elemento.esCarpeta) suya else ".$extension"
            nombreLibre(nuevo + final, elemento.esCarpeta) { it.lowercase() in puestos }.also { puestos += it.lowercase() }
        }
    }

    /** Qué impide hacerlo, o nulo si nada. */
    fun problema(elementos: List<Elemento>, nuevos: List<String>, ocupado: (String) -> Boolean): String? {
        extension?.let(::problemaDeLaExtension)?.let { return it }
        for ((elemento, nuevo) in elementos.zip(nuevos)) {
            // Sin nada delante, un archivo pasaría a llamarse «.jpg» y quedaría oculto.
            val vacio = partir(nuevo, elemento.esCarpeta).first.isEmpty() || !elemento.esCarpeta && !estaOculto(elemento.nombre) && nuevo.lastIndexOf('.') == 0
            if (vacio) return "«${elemento.nombre}» se quedaría sin nombre"
            problemaDelNombre(nuevo)?.let { return "«$nuevo»: ${it.replaceFirstChar(Char::lowercase)}" }
            if (ocupado(nuevo)) return "Ya hay otro elemento que se llama «$nuevo»"
        }
        return null
    }

    companion object {
        const val NOMBRE = "[nombre]"
        const val NUMERO = "[número]"
        const val FECHA = "[fecha]"
        const val HORA = "[hora]"
        private val MARCAS = Regex(listOf(NOMBRE, NUMERO, FECHA, HORA).joinToString("|") { Regex.escape(it) })
    }
}
