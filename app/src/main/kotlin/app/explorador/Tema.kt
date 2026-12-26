package app.explorador

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface

/** Todos los colores y fuentes salen de aquí. Los que se pueden elegir están en [Temas]. */
data class Tema(
    val oscuro: Boolean,
    /** Franja superior, detrás de la pestaña. */
    val fondoVentana: Int,
    /** Barras y panel de navegación. */
    val fondoPanel: Int,
    val fondoLista: Int,
    /** Interior de la barra de direcciones. */
    val fondoCampo: Int,
    val borde: Int,
    val sobre: Int,
    val seleccion: Int,
    val destino: Int,
    val texto: Int,
    val textoSecundario: Int,
    val acento: Int,
    val fuente: Fuente = Fuente.NORMAL,
    val tamanoTexto: Float = 15f,
    val tamanoSecundario: Float = 13f,
) {
    val tipografia: Typeface get() = Fuentes.tipografia(fuente)

    /** Cuánto más grande es la letra que la normal: lo que mide según el texto crece igual. */
    val escala get() = tamanoTexto / Ajuste.LETRA

    fun con(ajuste: Ajuste) = copy(
        fuente = ajuste.fuente,
        tamanoTexto = ajuste.letra.toFloat(),
        tamanoSecundario = ajuste.letra * CLARO.tamanoSecundario / Ajuste.LETRA,
    )

    enum class Modo(val titulo: String, val noche: Int) {
        SISTEMA("Como el sistema", UiModeManager.MODE_NIGHT_AUTO),
        CLARO("Claro", UiModeManager.MODE_NIGHT_NO),
        OSCURO("Oscuro", UiModeManager.MODE_NIGHT_YES),
    }

    companion object {
        val CLARO = Tema(
            oscuro = false,
            fondoVentana = 0xFFDCE5F0.toInt(),
            fondoPanel = 0xFFF5F7FA.toInt(),
            fondoLista = 0xFFFFFFFF.toInt(),
            fondoCampo = 0xFFFFFFFF.toInt(),
            borde = 0xFFD5DBE3.toInt(),
            sobre = 0xFFEBF1F8.toInt(),
            seleccion = 0xFFCCE2F9.toInt(),
            destino = 0xFFA5CDF5.toInt(),
            texto = 0xFF1B1F24.toInt(),
            textoSecundario = 0xFF505A65.toInt(),
            acento = 0xFF0F5EA8.toInt(),
        )
        val OSCURO = Tema(
            oscuro = true,
            fondoVentana = 0xFF14181D.toInt(),
            fondoPanel = 0xFF23282F.toInt(),
            fondoLista = 0xFF191C20.toInt(),
            fondoCampo = 0xFF2E343C.toInt(),
            borde = 0xFF3A424C.toInt(),
            sobre = 0xFF2A3038.toInt(),
            seleccion = 0xFF264A6E.toInt(),
            destino = 0xFF2F5F8F.toInt(),
            texto = 0xFFF1F3F5.toInt(),
            textoSecundario = 0xFFB4BDC7.toInt(),
            acento = 0xFF8CC3F7.toInt(),
        )

        fun actual(contexto: Context): Tema {
            val noche = contexto.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return (noche == Configuration.UI_MODE_NIGHT_YES).let { Temas.buscar(Opciones.temaElegido(it), it, Opciones.temasPropios) }
        }

        /** Cambia todas las ventanas a la vez, con sus menús y diálogos. */
        fun elegir(contexto: Context, modo: Modo) {
            Opciones.tema = modo
            contexto.getSystemService(UiModeManager::class.java).setApplicationNightMode(modo.noche)
        }
    }
}
