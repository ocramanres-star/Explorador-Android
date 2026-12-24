package app.explorador

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar

/** Configura una barra. Cada cambio se ve al momento en todas las ventanas. */
class DialogoInterfaz(
    private val actividad: Activity, private val piezas: Piezas, private val barra: Barra, private val alCambiar: (Ajuste) -> Unit,
) {
    private val tema = piezas.tema
    private val dp = piezas::dp
    private val columna = piezas.columna().apply { setPadding(dp(20), dp(8), dp(20), dp(8)) }
    private var ajuste = Opciones.ajuste(barra)

    fun mostrar() {
        rellenar()
        val dialogo = AlertDialog.Builder(actividad)
            .setTitle(barra.titulo)
            .setView(ScrollView(actividad).apply { addView(columna) })
            .setPositiveButton("Listo", null)
            .setNeutralButton("Restablecer", null)
            .create()
        // Sin oscurecer lo de detrás, se ve cómo va quedando.
        dialogo.window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        dialogo.show()
        dialogo.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { cambiar(Ajuste(barra)) }
    }

    private fun cambiar(nuevo: Ajuste, deNuevo: Boolean = true) {
        ajuste = nuevo
        alCambiar(nuevo)
        if (deNuevo) rellenar()
    }

    private fun rellenar() {
        columna.removeAllViews()
        titulo("Posición")
        elegir(barra.lados, ajuste.lado, 2, { it.titulo }) { cambiar(ajuste.copy(lado = it)) }
        titulo("Cuándo se ve")
        elegir(Visibilidad.entries, ajuste.visibilidad, 1, { it.titulo }) { cambiar(ajuste.copy(visibilidad = it)) }
        if (ajuste.visibilidad == Visibilidad.OCULTA) {
            columna.addView(piezas.texto(comoVolver(), tema.tamanoSecundario, tema.textoSecundario).apply {
                maxLines = 5
                setPadding(0, dp(4), 0, 0)
            })
        }
        medida(if (ajuste.lateral) "Ancho" else "Grosor", ajuste.grosores, ajuste.grosor()) { ajuste.conGrosor(it) }
        if (barra.iconos != null) {
            medida("Tamaño de los iconos", Ajuste.MENOR_ICONO..Ajuste.MAYOR_ICONO, ajuste.iconos) { ajuste.conIconos(it) }
        }
        barra.grupos.forEach(::ordenar)
    }

    private fun comoVolver() = when (barra) {
        Barra.PANEL -> "Se abre con el botón ☰ de la barra de direcciones. Las opciones están también en el menú de un hueco de la carpeta: botón derecho o dos dedos."
        else -> "Para volver a verla, cambia aquí esta opción."
    }

    private fun titulo(contenido: String) = columna.addView(
        piezas.texto(contenido, color = tema.acento).apply { setPadding(0, dp(14), 0, dp(4)) },
    )

    private fun <T> elegir(valores: List<T>, actual: T, porFila: Int, titulo: (T) -> String, accion: (T) -> Unit) =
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
                    setOnClickListener { accion(valor) }
                }
                fila.addView(opcion, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            }
            columna.addView(fila, MATCH_PARENT, WRAP_CONTENT)
        }

    private fun medida(titulo: String, valores: IntRange, actual: Int, nuevo: (Int) -> Ajuste) {
        val rotulo = piezas.texto("$titulo: $actual", color = tema.acento).apply { setPadding(0, dp(14), 0, 0) }
        columna.addView(rotulo)
        val deslizador = SeekBar(actividad).apply {
            contentDescription = titulo
            min = valores.first
            max = valores.last
            progress = actual
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(barra: SeekBar, valor: Int, porUsuario: Boolean) {
                    if (!porUsuario) return
                    rotulo.text = "$titulo: $valor"
                    cambiar(nuevo(valor), deNuevo = false)
                }
                override fun onStartTrackingTouch(barra: SeekBar) = Unit
                // Una medida puede haber cambiado la otra.
                override fun onStopTrackingTouch(barra: SeekBar) = rellenar()
            })
        }
        columna.addView(deslizador, MATCH_PARENT, dp(44))
    }

    /** Los elementos se cambian de sitio con las flechas, o manteniendo pulsado y arrastrando. */
    private fun ordenar(grupo: Grupito) {
        titulo(if (barra.grupos.size == 1) "Orden" else "Orden: ${grupo.titulo.lowercase()}")
        val partes = ajuste.partes(grupo)
        partes.forEachIndexed { i, parte ->
            val fila = piezas.fila().apply {
                setPadding(dp(12), 0, 0, 0)
                background = piezas.pulsable()
                addView(piezas.texto(parte), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(flecha(R.drawable.ic_orden_sube, "Adelantar $parte", i > 0) { cambiar(ajuste.mover(parte, i - 1)) }, dp(44), dp(44))
                addView(flecha(R.drawable.ic_orden_baja, "Retrasar $parte", i < partes.lastIndex) { cambiar(ajuste.mover(parte, i + 1)) }, dp(44), dp(44))
                setOnLongClickListener {
                    it.startDragAndDrop(ClipData.newPlainText(barra.titulo, parte), View.DragShadowBuilder(it), parte, 0)
                }
                setOnDragListener { vista, evento -> recibir(vista, evento, grupo, i) }
            }
            columna.addView(fila, MATCH_PARENT, WRAP_CONTENT)
        }
    }

    private fun flecha(icono: Int, descripcion: String, activa: Boolean, accion: () -> Unit) =
        piezas.botonIcono(icono, descripcion) { accion() }.apply { isEnabled = activa }

    private fun recibir(vista: View, evento: DragEvent, grupo: Grupito, indice: Int): Boolean {
        val parte = evento.localState as? String ?: return false
        when (evento.action) {
            DragEvent.ACTION_DRAG_STARTED -> return parte in grupo.partes
            DragEvent.ACTION_DRAG_ENTERED -> vista.background = piezas.fondo(tema.destino)
            DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> vista.background = piezas.pulsable()
            // Después del evento: al volver a montar la lista desaparece la vista que lo recibe.
            DragEvent.ACTION_DROP -> columna.post { cambiar(ajuste.mover(parte, indice)) }
        }
        return true
    }
}
