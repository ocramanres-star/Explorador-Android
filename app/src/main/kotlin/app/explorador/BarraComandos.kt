package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * Algo que se puede hacer desde la barra de comandos. [disponible] se consulta cada vez que cambia la
 * selección; si [visible] es falso, el botón no sirve donde se está y no ocupa sitio. [marcado] es para los que activan y desactivan algo.
 */
class Comando(
    val titulo: String,
    val icono: Int,
    /** Entre comandos seguidos de grupos distintos va una línea. */
    val grupo: Int,
    val conTexto: Boolean = false,
    val visible: () -> Boolean = { true },
    val disponible: () -> Boolean = { true },
    val marcado: () -> Boolean = { false },
    /** Lo mismo con el teclado. */
    val tecla: AccionTecla? = null,
    val accion: (View) -> Unit,
)

/** La barra de comandos, en horizontal o en vertical. No sabe qué hace cada botón ni dónde está puesta. */
@SuppressLint("ViewConstructor")
class BarraComandos(contexto: Context, private val piezas: Piezas, comandos: List<Comando>) : Horizontal(contexto) {
    private class Puesto(val comando: Comando, val boton: View, val linea: View, val medidasLinea: LayoutParams) {
        var marcado = false
    }

    private val porTitulo = comandos.associateBy { it.titulo }
    private var puestos = emptyList<Puesto>()
    private var desplazable: ViewGroup? = null

    init {
        require(porTitulo.keys == Barra.COMANDOS.grupos.flatMap { it.partes.toList() }.toSet()) { "Los comandos no son los de la configuración" }
        setBackgroundColor(piezas.tema.fondoPanel)
        contentDescription = "Barra de herramientas"
    }

    fun colocar(ajuste: Ajuste, grosor: Int) {
        removeAllViews()
        val lateral = ajuste.lateral
        orientation = if (lateral) VERTICAL else HORIZONTAL
        gravity = if (lateral) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
        val fila = Horizontal(context).apply {
            orientation = this@BarraComandos.orientation
            gravity = this@BarraComandos.gravity
            if (lateral) setPadding(0, piezas.dp(4), 0, piezas.dp(4)) else setPadding(piezas.dp(4), 0, piezas.dp(4), 0)
        }
        val icono = ajuste.icono(grosor)
        val lado = if (lateral) maxOf(44, icono + 16) else grosor - 2
        val conNombre = lateral && grosor >= Ajuste.CON_NOMBRE && ajuste.rotulos != Rotulos.ICONO
        fun llevaTexto(comando: Comando) = when (ajuste.rotulos) {
            Rotulos.PRINCIPALES -> conNombre || !lateral && comando.conTexto
            Rotulos.ICONO -> false
            Rotulos.TEXTO -> conNombre || !lateral
        }
        fun boton(comando: Comando): View = if (llevaTexto(comando)) {
            piezas.boton(comando.titulo, comando.icono, comando.accion).also { piezas.medir(it, icono, lado) }
        } else {
            val ancho = if (lateral) minOf(lado, grosor) else maxOf(44, icono + 16)
            piezas.botonIcono(comando.icono, comando.titulo, comando.accion).also { piezas.medir(it, icono, ancho, lado) }
        }
        fun medidas(boton: View) = LayoutParams(
            when {
                conNombre -> MATCH_PARENT
                boton is Button -> WRAP_CONTENT
                else -> boton.minimumWidth
            },
            piezas.dp(lado),
        )

        puestos = ajuste.visibles.map(porTitulo::getValue).map { comando ->
            val boton = boton(comando).also { Descripcion.ponerAtajo(it, comando.titulo, comando.tecla) }
            val linea = piezas.linea()
            val medidasLinea = if (lateral) LayoutParams(MATCH_PARENT, piezas.dp(1)) else LayoutParams(piezas.dp(1), piezas.dp(24))
            val (x, y) = if (lateral) 8 to 4 else 6 to 0
            medidasLinea.setMargins(piezas.dp(x), piezas.dp(y), piezas.dp(x), piezas.dp(y))
            Puesto(comando, boton, linea, medidasLinea)
        }
        fun LinearLayout.anadir(puesto: Puesto) {
            addView(puesto.linea, puesto.medidasLinea)
            addView(puesto.boton, medidas(puesto.boton))
        }
        val alExtremo = puestos.lastOrNull()?.takeIf { it.comando.titulo == Partes.CERRAR_VENTANA }
        puestos.filter { it !== alExtremo }.forEach { fila.anadir(it) }
        val desplazable = if (lateral) ScrollView(context).apply { isVerticalScrollBarEnabled = false } else {
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                isHorizontalFadingEdgeEnabled = true
            }
        }
        if (lateral) desplazable.addView(fila, MATCH_PARENT, WRAP_CONTENT) else desplazable.addView(fila, WRAP_CONTENT, MATCH_PARENT)
        this.desplazable = desplazable
        addView(desplazable, if (lateral) LayoutParams(MATCH_PARENT, 0, 1f) else LayoutParams(0, MATCH_PARENT, 1f))
        alExtremo?.let { anadir(it) }
    }

    fun actualizar() {
        var anterior: Int? = null
        var hayNuevas = false
        puestos.forEach {
            val visible = it.comando.visible()
            if (visible && it.comando.titulo in Partes.DE_SU_SITIO && it.boton.visibility != View.VISIBLE) hayNuevas = true
            it.boton.visibility = if (visible) View.VISIBLE else View.GONE
            it.boton.isEnabled = it.comando.disponible()
            val marcado = it.comando.marcado()
            if (marcado != it.marcado) {
                it.marcado = marcado
                it.boton.background = piezas.pulsable(marcado)
                it.boton.stateDescription = if (marcado) "Activado" else null
            }
            it.linea.visibility = if (visible && anterior != null && anterior != it.comando.grupo) View.VISIBLE else View.GONE
            if (visible) anterior = it.comando.grupo
        }
        // Al entrar en la papelera o en Recientes, que las suyas no queden fuera de la vista.
        if (hayNuevas) desplazable?.scrollTo(0, 0)
    }
}
