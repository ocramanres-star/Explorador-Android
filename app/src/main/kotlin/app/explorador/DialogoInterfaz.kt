package app.explorador

import android.app.Activity
import android.content.ClipData
import android.view.DragEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout

/** Configura una barra. Cada cambio se ve en todas las ventanas. */
class DialogoInterfaz(
    actividad: Activity, piezas: Piezas, private val barra: Barra, private val alCambiar: (Ajuste) -> Unit,
) : Formulario(actividad, piezas, barra.titulo) {
    private val ajuste get() = Opciones.ajuste(barra)

    override fun restablecer() = alCambiar(Ajuste(barra))

    override fun rellenar() {
        titulo("Posición")
        elegir(barra.lados, ajuste.lado, 2, { it.titulo }) { alCambiar(ajuste.copy(lado = it)) }
        titulo("Cuándo se ve")
        elegir(Visibilidad.entries, ajuste.visibilidad, 1, { it.titulo }) { alCambiar(ajuste.copy(visibilidad = it)) }
        if (ajuste.visibilidad == Visibilidad.OCULTA) explicacion(comoVolver())
        medida(if (ajuste.lateral) "Ancho" else "Grosor", ajuste.grosores, ajuste.grosor()) { alCambiar(ajuste.conGrosor(it)) }
        if (barra.iconos != null) {
            medida("Tamaño de los iconos", Ajuste.MENOR_ICONO..Ajuste.MAYOR_ICONO, ajuste.iconos) { alCambiar(ajuste.conIconos(it)) }
        }
        barra.grupos.forEach(::ordenar)
    }

    private fun comoVolver() = when (barra) {
        Barra.PANEL -> "Se abre con el botón ☰ de la barra de direcciones. Las opciones están también en el menú de un hueco de la carpeta: botón derecho o dos dedos."
        else -> "Para volver a verla, cambia aquí esta opción."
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
                addView(flecha(R.drawable.ic_orden_sube, "Adelantar $parte", i > 0) { mover(parte, i - 1) }, dp(44), dp(44))
                addView(flecha(R.drawable.ic_orden_baja, "Retrasar $parte", i < partes.lastIndex) { mover(parte, i + 1) }, dp(44), dp(44))
                setOnLongClickListener {
                    it.startDragAndDrop(ClipData.newPlainText(barra.titulo, parte), View.DragShadowBuilder(it), parte, 0)
                }
                setOnDragListener { vista, evento -> recibir(vista, evento, grupo, i) }
            }
            columna.addView(fila, MATCH_PARENT, WRAP_CONTENT)
        }
    }

    private fun mover(parte: String, indice: Int) {
        alCambiar(ajuste.mover(parte, indice))
        volverARellenar()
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
            DragEvent.ACTION_DROP -> columna.post { mover(parte, indice) }
        }
        return true
    }
}
