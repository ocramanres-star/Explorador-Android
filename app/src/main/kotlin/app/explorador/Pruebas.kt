package app.explorador

import android.content.Context
import android.os.Build
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** Resultados de las pruebas en la tablet. No guarda nombres de archivos ni de carpetas. */
object Pruebas {
    enum class Prueba(val titulo: String) {
        ICONO("Abrir otra vez desde el icono crea otra ventana"),
        VISIBLES("Dos ventanas visibles a la vez"),
        RATON("Arrastre con ratón entre ventanas"),
        CTRL("Ctrl detectado al soltar"),
        MAYUS("Mayús detectado al soltar"),
        DEDO("Arrastre con el dedo entre ventanas"),
        S_PEN("Arrastre con el S Pen entre ventanas"),
        EXTERNA("Copia a una tarjeta SD o USB"),
    }

    private const val MAX_LINEAS = 60
    private val registro = ArrayDeque<String>()

    private fun prefs(contexto: Context) = contexto.getSharedPreferences("pruebas", Context.MODE_PRIVATE)

    fun superada(contexto: Context, prueba: Prueba, detalle: String = "") =
        prefs(contexto).edit().putString(prueba.name, detalle).apply()

    fun anotar(texto: String) {
        registro.addLast("${LocalTime.now().truncatedTo(ChronoUnit.SECONDS)} $texto")
        if (registro.size > MAX_LINEAS) registro.removeFirst()
    }

    fun cuantas(contexto: Context) = prefs(contexto).all.size

    fun reiniciar(contexto: Context) {
        prefs(contexto).edit().clear().apply()
        registro.clear()
    }

    fun version(contexto: Context) = contexto.packageManager.getPackageInfo(contexto.packageName, 0).versionName

    fun informe(contexto: Context): String = buildString {
        appendLine("Prototipo ${version(contexto)}")
        appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        val tipos = Unidades.locales(contexto).joinToString { if (it.extraible) "extraíble" else "interna" }
        appendLine("Unidades: $tipos")
        appendLine()
        val guardadas = prefs(contexto)
        Prueba.entries.forEach { prueba ->
            val detalle = guardadas.getString(prueba.name, null)
            append(if (detalle != null) "✓ " else "– ").append(prueba.titulo)
            if (!detalle.isNullOrEmpty()) append(" ($detalle)")
            appendLine()
        }
        appendLine()
        appendLine("Registro:")
        registro.forEach(::appendLine)
    }
}
