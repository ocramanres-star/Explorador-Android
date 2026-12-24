package app.explorador

import android.app.Activity
import android.app.AlertDialog
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar

/** Un diálogo de opciones en el que cada cambio se aplica al momento. */
abstract class Formulario(protected val actividad: Activity, protected val piezas: Piezas, private val nombre: String) {
    protected val tema = piezas.tema
    protected val dp = piezas::dp
    protected val columna = piezas.columna().apply { setPadding(dp(20), dp(8), dp(20), dp(8)) }

    fun mostrar() {
        volverARellenar()
        val dialogo = AlertDialog.Builder(actividad)
            .setTitle(nombre)
            .setView(ScrollView(actividad).apply { addView(columna) })
            .setPositiveButton("Listo", null)
            .setNeutralButton("Restablecer", null)
            .create()
        // Sin oscurecer lo de detrás, se ve cómo va quedando.
        dialogo.window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        dialogo.show()
        dialogo.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            restablecer()
            volverARellenar()
        }
    }

    protected fun volverARellenar() {
        columna.removeAllViews()
        rellenar()
    }

    protected abstract fun rellenar()
    protected abstract fun restablecer()

    protected fun titulo(contenido: String) = columna.addView(
        piezas.texto(contenido, color = tema.acento).apply {
            maxLines = 2
            setPadding(0, dp(14), 0, dp(4))
        },
    )

    protected fun explicacion(contenido: String) = columna.addView(
        piezas.texto(contenido, tema.tamanoSecundario, tema.textoSecundario).apply {
            maxLines = 8
            setPadding(0, dp(4), 0, 0)
        },
    )

    protected fun <T> elegir(valores: List<T>, actual: T, porFila: Int, titulo: (T) -> String, accion: (T) -> Unit) =
        valores.chunked(porFila).forEach { linea ->
            val fila = piezas.fila()
            linea.forEach { valor ->
                val opcion = piezas.texto(titulo(valor)).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minHeight = dp(44)
                    maxLines = 2
                    setPadding(dp(12), dp(4), dp(12), dp(4))
                    background = piezas.fondo(if (valor == actual) tema.seleccion else tema.fondoCampo, radio = 6, conBorde = true)
                    isSelected = valor == actual
                    setOnClickListener {
                        accion(valor)
                        volverARellenar()
                    }
                }
                fila.addView(opcion, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            }
            columna.addView(fila, MATCH_PARENT, WRAP_CONTENT)
        }

    protected fun medida(titulo: String, valores: IntRange, actual: Int, unidad: String = "", accion: (Int) -> Unit) {
        val rotulo = piezas.texto("$titulo: $actual$unidad", color = tema.acento).apply { setPadding(0, dp(14), 0, 0) }
        columna.addView(rotulo)
        val deslizador = SeekBar(actividad).apply {
            contentDescription = titulo
            min = valores.first
            max = valores.last
            progress = actual
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(barra: SeekBar, valor: Int, porUsuario: Boolean) {
                    if (!porUsuario) return
                    rotulo.text = "$titulo: $valor$unidad"
                    accion(valor)
                }
                override fun onStartTrackingTouch(barra: SeekBar) = Unit
                // Una medida puede haber cambiado otra.
                override fun onStopTrackingTouch(barra: SeekBar) = volverARellenar()
            })
        }
        columna.addView(deslizador, MATCH_PARENT, dp(44))
    }
}
