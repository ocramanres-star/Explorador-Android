package app.explorador

import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface

/** Todos los colores y fuentes salen de aquí, para poder ofrecer temas propios más adelante. */
data class Tema(
    val fondoVentana: Int,
    val fondoPanel: Int,
    val fondoLista: Int,
    val seleccion: Int,
    val destino: Int,
    val texto: Int,
    val textoSecundario: Int,
    val acento: Int,
    val oscuro: Boolean,
    val fuente: Typeface = Typeface.DEFAULT,
    val tamanoTexto: Float = 15f,
    val tamanoSecundario: Float = 13f,
) {
    companion object {
        val CLARO = Tema(
            fondoVentana = 0xFFDCE5F0.toInt(),
            fondoPanel = 0xFFF5F7FA.toInt(),
            fondoLista = 0xFFFFFFFF.toInt(),
            seleccion = 0xFFCCE2F9.toInt(),
            destino = 0xFF8FC1F2.toInt(),
            texto = 0xFF1B1F24.toInt(),
            textoSecundario = 0xFF59636E.toInt(),
            acento = 0xFF0F5EA8.toInt(),
            oscuro = false,
        )
        val OSCURO = Tema(
            fondoVentana = 0xFF1B2027.toInt(),
            fondoPanel = 0xFF23282F.toInt(),
            fondoLista = 0xFF191C20.toInt(),
            seleccion = 0xFF264A6E.toInt(),
            destino = 0xFF35699C.toInt(),
            texto = 0xFFF1F3F5.toInt(),
            textoSecundario = 0xFFA9B3BE.toInt(),
            acento = 0xFF7CB8F2.toInt(),
            oscuro = true,
        )

        fun actual(contexto: Context): Tema {
            val noche = contexto.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return if (noche == Configuration.UI_MODE_NIGHT_YES) OSCURO else CLARO
        }
    }
}
