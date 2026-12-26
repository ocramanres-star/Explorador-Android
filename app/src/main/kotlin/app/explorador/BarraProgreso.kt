package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.text.format.Formatter
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView

/** Una fila por cada operación en marcha o en cola. Todas las ventanas muestran las mismas. */
@SuppressLint("ViewConstructor")
class BarraProgreso(
    contexto: Context, private val piezas: Piezas, private val alReintentar: (Pendiente) -> Unit, private val alDescartar: (Pendiente) -> Unit,
) : Horizontal(contexto) {
    private val filas = LinkedHashMap<Tarea, Fila>()
    private val filasPendientes = LinkedHashMap<Pendiente, View>()

    init {
        orientation = VERTICAL
        setBackgroundColor(piezas.tema.seleccion)
        contentDescription = "Operaciones en marcha"
    }

    fun mostrar(tareas: List<Tarea>, pendientes: List<Pendiente>) {
        // Lo que se hace al momento no llega a verse: solo aparecería y desaparecería.
        val visibles = tareas.filter { it.conDatos }
        (filas.keys - visibles.toSet()).forEach { removeView(filas.remove(it)?.vista) }
        visibles.forEach { tarea ->
            filas.getOrPut(tarea) { Fila(tarea).also { addView(it.vista) } }.actualizar()
        }
        // Las más recientes; al resolverlas aparecen las demás.
        val aLaVista = pendientes.takeLast(MAXIMO_PENDIENTES)
        (filasPendientes.keys - aLaVista.toSet()).forEach { removeView(filasPendientes.remove(it)) }
        aLaVista.forEach { pendiente -> filasPendientes.getOrPut(pendiente) { filaPendiente(pendiente).also(::addView) } }
        visibility = if (visibles.isEmpty() && aLaVista.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun filaPendiente(pendiente: Pendiente) = piezas.fila().apply {
        setPadding(piezas.dp(12), piezas.dp(4), piezas.dp(4), piezas.dp(4))
        val textos = piezas.columna().apply {
            addView(piezas.texto(pendiente.titulo))
            addView(piezas.texto(pendiente.motivo ?: "Se interrumpió antes de acabar", piezas.tema.tamanoSecundario, piezas.tema.textoSecundario))
        }
        addView(textos, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(piezas.boton("Reintentar") { alReintentar(pendiente) })
        addView(piezas.boton("Descartar") { alDescartar(pendiente) })
    }

    private inner class Fila(private val tarea: Tarea) {
        private val tema = piezas.tema
        private val titulo: TextView = piezas.texto(tarea.titulo)
        private val detalle: TextView = piezas.texto(tamano = tema.tamanoSecundario)
        private val barra = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(tema.acento)
            indeterminateTintList = ColorStateList.valueOf(tema.acento)
        }
        private val pausa: Button = piezas.boton("Pausar") { tarea.pausar(!tarea.enPausa) }
        private val cancelar: Button = piezas.boton("Cancelar") { tarea.cancelar() }
        val vista = piezas.fila().apply {
            setPadding(piezas.dp(12), piezas.dp(4), piezas.dp(4), piezas.dp(4))
            val textos = piezas.columna().apply {
                addView(titulo)
                addView(barra, LayoutParams.MATCH_PARENT, piezas.dp(8))
                addView(detalle)
            }
            addView(textos, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(pausa)
            addView(cancelar)
        }

        fun actualizar() {
            detalle.text = when {
                tarea.parada -> "Cancelando…"
                !tarea.empezada -> "En espera"
                tarea.pregunta != null -> "Esperando a que elijas"
                tarea.enPausa -> listOfNotNull("En pausa", tarea.porcentaje?.let { "$it %" }).joinToString(" · ")
                else -> listOfNotNull(
                    tarea.porcentaje?.let { "$it %" } ?: "Preparando…",
                    tarea.velocidad.takeIf { it >= 1 }?.let { "${Formatter.formatShortFileSize(context, it.toLong())}/s" },
                    tarea.faltan?.let(::tiempo),
                ).joinToString(" · ")
            }
            barra.isIndeterminate = tarea.empezada && tarea.porcentaje == null && !tarea.enPausa
            barra.progress = tarea.porcentaje ?: 0
            pausa.text = if (tarea.enPausa) "Reanudar" else "Pausar"
            pausa.isEnabled = !tarea.parada
            cancelar.isEnabled = !tarea.parada
        }
    }

    companion object {
        private const val MAXIMO_PENDIENTES = 3

        fun tiempo(segundos: Long): String = when {
            segundos < 5 -> "casi terminado"
            segundos < 60 -> "faltan $segundos s"
            segundos < 3600 -> "faltan ${(segundos + 30) / 60} min"
            else -> "faltan ${segundos / 3600} h ${segundos % 3600 / 60} min"
        }
    }
}
