package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout

/** Al pie de la ventana, lo que falta para terminar lo que ha pedido otra aplicación. */
@SuppressLint("ViewConstructor")
class BarraEncargo(
    contexto: Context, private val piezas: Piezas, private val encargo: Encargo, private val para: String?,
    verTodos: () -> Unit, cancelar: () -> Unit, terminar: () -> Unit,
) : LinearLayout(contexto) {
    private val titulo = piezas.texto().apply { maxLines = 2 }
    private val todos = piezas.boton("") { verTodos() }
    private val hecho = piezas.boton("") { terminar() }

    /** Mientras se guarda no se puede volver a pedir. */
    var ocupada = false

    init {
        orientation = VERTICAL
        setBackgroundColor(piezas.tema.fondoPanel)
        contentDescription = "Lo que pide la otra aplicación"
        setPadding(piezas.dp(12), piezas.dp(6), piezas.dp(8), piezas.dp(4))
        addView(titulo)
        val fila = piezas.fila().apply {
            addView(todos)
            addView(View(contexto), LayoutParams(0, 1, 1f))
            addView(piezas.boton("Cancelar") { cancelar() })
            addView(hecho)
        }
        addView(fila, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        todos.gravity = Gravity.CENTER
    }

    /** [carpeta] es null si donde se está no se puede guardar nada. */
    fun actualizar(elegidos: List<Elemento>, carpeta: Elemento?) {
        when (encargo) {
            is Encargo.Elegir -> {
                val archivos = elegidos.count { !it.esCarpeta }
                val quien = if (para == null) "" else " para $para"
                titulo.text = when {
                    !encargo.varios && archivos > 1 -> "Solo se puede elegir un archivo$quien"
                    archivos > Encargo.MAXIMO -> "Se pueden elegir hasta ${Encargo.MAXIMO} archivos"
                    encargo.varios -> "Elige uno o varios archivos$quien"
                    else -> "Elige un archivo$quien"
                }
                hecho.text = if (archivos > 1) "Elegir $archivos" else "Elegir"
                hecho.isEnabled = !ocupada && archivos in 1..(if (encargo.varios) Encargo.MAXIMO else 1) && archivos == elegidos.size
                todos.visibility = if (encargo.filtra) VISIBLE else GONE
                todos.text = if (encargo.todos) "Ver solo los que pide" else "Ver todos los archivos"
            }
            is Encargo.Guardar -> {
                val unico = encargo.recibidos.singleOrNull()
                val que = if (unico != null) "«${unico.nombre}»" else "${encargo.recibidos.size} archivos"
                titulo.text = if (carpeta == null) "Entra en la carpeta en la que quieras guardar $que" else "Guardar $que en «${carpeta.nombre}»"
                hecho.text = "Guardar aquí"
                hecho.isEnabled = !ocupada && carpeta != null
                todos.visibility = GONE
            }
        }
        hecho.alpha = if (hecho.isEnabled) 1f else 0.4f
    }
}
