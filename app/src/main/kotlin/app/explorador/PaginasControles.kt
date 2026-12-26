package app.explorador

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.hypot

/** Qué hace cada gesto de un puntero. */
class PaginaGestos(panel: PanelOpciones, private val puntero: Puntero) : Pagina(panel, puntero.titulo) {
    private val gestos get() = Opciones.gestos(puntero)
    private val raton = puntero == Puntero.RATON
    private val lapiz = puntero == Puntero.S_PEN

    private fun cambiar(nuevos: Gestos) = Opciones.ponerGestos(puntero, nuevos)

    override val restablecer = {
        cambiar(Gestos.normal(puntero))
        if (raton) {
            Opciones.aparte = Aparte.PESTANA
            Opciones.encerrar = false
        }
        if (!lapiz) {
            Opciones.preguntar = Preguntar.DEDO
            Opciones.esperaPestana = Opciones.ESPERA_PESTANA
        }
    }

    override fun rellenar() {
        val (uno, dos) = if (raton) "Un clic" to "Doble clic" else "Un toque" to "Doble toque"
        if (lapiz) {
            titulo("La punta se comporta como")
            elegir(listOf(true, false), gestos.comoRaton, 2, { if (it) "El ratón" else "El dedo" }) {
                val mantener = if (it) AccionGesto.NADA else AccionGesto.ARRASTRAR
                cambiar(gestos.copy(comoRaton = it, mantener = mantener))
            }
        }
        accion(uno, Gestos.AL_TOCAR, gestos.toque) { gestos.copy(toque = it) }
        accion(dos, Gestos.AL_DOBLE, gestos.doble) { gestos.copy(doble = it) }
        if (gestos.esperaAlSegundo) {
            explicacion("Al pulsar una vez se espera un momento antes de abrir, por si llega el segundo. Con «Nada» o «Abrir» se abre al instante.")
        }
        if (!raton) {
            // Como el ratón, ya arrastra sin mantener pulsado.
            val posibles = if (gestos.comoRaton) Gestos.AL_MANTENER - AccionGesto.ARRASTRAR else Gestos.AL_MANTENER
            accion("Mantener pulsado", posibles, gestos.mantener) { gestos.copy(mantener = it) }
        }
        val otro = when (puntero) {
            Puntero.RATON -> "Botón derecho"
            Puntero.DEDO -> "Tocar con dos dedos"
            Puntero.S_PEN -> "Tocar con el botón del lápiz pulsado"
        }
        accion(otro, Gestos.AL_SECUNDARIO, gestos.secundario) { gestos.copy(secundario = it) }
        if (raton) {
            accion("Botón central", Gestos.AL_SECUNDARIO, gestos.central) { gestos.copy(central = it) }
            titulo("Ctrl + doble clic en una carpeta abre")
            elegir(Aparte.entries, Opciones.aparte, 1, { it.titulo }) { Opciones.aparte = it }
            titulo("El recuadro selecciona")
            elegir(listOf(false, true), Opciones.encerrar, 2, { if (it) "Lo que encierra entero" else "Lo que toca" }) { Opciones.encerrar = it }
        }
        if (lapiz) {
            accion("Arrastrar con el botón pulsado", Gestos.AL_ARRASTRAR, gestos.conBoton) { gestos.copy(conBoton = it) }
            titulo("Al acercar el lápiz sin tocar")
            elegir(listOf(true, false), gestos.alAcercar, 2, { if (it) "Hace de cursor" else "Nada" }) { cambiar(gestos.copy(alAcercar = it)) }
        }
        if (!lapiz) {
            titulo("Al soltar archivos, preguntar si copiar o mover")
            elegir(Preguntar.entries, Opciones.preguntar, 1, { it.titulo }) { Opciones.preguntar = it }
        }
        medida("Tiempo máximo entre los dos ${if (raton) "clics" else "toques"}", Gestos.TIEMPOS_DOBLE, gestos.tiempoDoble, " ms") {
            cambiar(gestos.copy(tiempoDoble = it))
        }
        explicacion("Cuenta desde que ${if (raton) "sueltas el primer clic" else "levantas el primer toque"} hasta que vuelves a pulsar.")
        if (!raton) {
            medida("Tiempo para mantener pulsado", Gestos.TIEMPOS_MANTENER, gestos.tiempoMantener, " ms") {
                cambiar(gestos.copy(tiempoMantener = it))
            }
        }
        if (gestos.comoRaton) {
            medida("Distancia para empezar a arrastrar", Gestos.DISTANCIAS, gestos.distancia) { cambiar(gestos.copy(distancia = it)) }
        }
        if (!lapiz) {
            medida("Espera sobre una pestaña para abrirla", 200..2000, Opciones.esperaPestana, " ms") { Opciones.esperaPestana = it }
        }
        titulo("Zona de prueba")
        columna.addView(ZonaPrueba(ventana, piezas), MATCH_PARENT, dp(96))
    }

    private fun accion(nombre: String, posibles: List<AccionGesto>, actual: AccionGesto, nuevo: (AccionGesto) -> Gestos) {
        titulo(nombre)
        elegir(posibles, actual, 2, { it.titulo }) { cambiar(nuevo(it)) }
    }
}

/** Dice qué gesto se ha reconocido, con los tiempos y las distancias elegidos. */
@SuppressLint("ViewConstructor")
private class ZonaPrueba(contexto: Context, private val piezas: Piezas) : TextView(contexto) {
    private var gestos = Opciones.gestos(Puntero.DEDO)
    private var x0 = 0f
    private var y0 = 0f
    private var ultimo = 0L
    private var hecho = false
    private val mantener = Runnable { reconocer("Mantener pulsado") }

    init {
        text = "Prueba aquí tus gestos"
        gravity = Gravity.CENTER
        textSize = piezas.tema.tamanoTexto
        setTextColor(piezas.tema.texto)
        background = piezas.fondo(piezas.tema.fondoCampo, radio = 6, conBorde = true)
    }

    private fun reconocer(gesto: String) {
        hecho = true
        ultimo = 0
        text = gesto
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(evento: MotionEvent): Boolean {
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                gestos = Opciones.gestos(Puntero.de(evento))
                hecho = false
                x0 = evento.x
                y0 = evento.y
                if (Puntero.conSecundario(evento)) reconocer("Botón secundario")
                else if (Puntero.de(evento) != Puntero.RATON) postDelayed(mantener, gestos.tiempoMantener.toLong())
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                removeCallbacks(mantener)
                reconocer("Dos dedos")
            }
            MotionEvent.ACTION_MOVE -> if (!hecho && hypot(evento.x - x0, evento.y - y0) > piezas.dp(gestos.distancia)) {
                removeCallbacks(mantener)
                reconocer("Arrastrar")
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(mantener)
                if (hecho || evento.actionMasked == MotionEvent.ACTION_CANCEL) return true
                val pasado = evento.downTime - ultimo
                if (pasado < gestos.tiempoDoble) {
                    reconocer("Doble, en $pasado ms")
                } else {
                    reconocer("Uno")
                    ultimo = evento.eventTime
                }
            }
        }
        return true
    }
}

/** La lista de acciones con su combinación. Al pulsar una, se espera a la combinación nueva. */
abstract class PaginaCombinaciones<A : ConAtajo>(panel: PanelOpciones, nombre: String, private val acciones: List<A>) : Pagina(panel, nombre) {
    private val filas = piezas.columna()
    protected abstract var atajos: Combinaciones<A>

    override fun rellenar() {
        val filtro = EditText(ventana).apply {
            hint = "Buscar una acción"
            setSingleLine()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(texto: CharSequence?, inicio: Int, antes: Int, despues: Int) = Unit
                override fun onTextChanged(texto: CharSequence?, inicio: Int, antes: Int, despues: Int) = Unit
                override fun afterTextChanged(texto: Editable) = listar(texto.toString().trim())
            })
        }
        columna.addView(filtro, MATCH_PARENT, WRAP_CONTENT)
        columna.addView(filas, MATCH_PARENT, WRAP_CONTENT)
        listar("")
    }

    private fun listar(buscado: String) {
        filas.removeAllViews()
        acciones.filter { it.titulo.contains(buscado, ignoreCase = true) }.forEach { accion ->
            val suyos = atajos.de(accion).joinToString("\n") { it.nombre }.ifEmpty { "Sin atajo" }
            val fila = piezas.fila().apply {
                minimumHeight = dp(48)
                setPadding(dp(4), dp(4), dp(4), dp(4))
                background = piezas.pulsable()
                addView(piezas.texto(accion.titulo).apply { maxLines = 2 }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                val combinacion = piezas.texto(suyos, tema.tamanoSecundario, tema.textoSecundario).apply {
                    maxLines = Int.MAX_VALUE
                    gravity = Gravity.END
                }
                addView(combinacion, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
                setOnClickListener { pedir(accion) { listar(buscado) } }
            }
            filas.addView(fila, MATCH_PARENT, WRAP_CONTENT)
        }
    }

    private fun pedir(accion: A, alTerminar: () -> Unit) {
        var elegido: Atajo? = null
        val aviso = piezas.texto("Pulsa la combinación nueva en el teclado.").apply {
            maxLines = 4
            setPadding(dp(24), dp(12), dp(24), dp(12))
        }
        fun guardar(atajo: Atajo?) {
            atajos = atajos.poner(accion, atajo)
            alTerminar()
        }
        val dialogo = AlertDialog.Builder(ventana)
            .setTitle(accion.titulo)
            .setView(aviso)
            .setPositiveButton("Guardar") { _, _ -> elegido?.let(::guardar) }
            .setNeutralButton("Sin atajo") { _, _ -> guardar(null) }
            .setNegativeButton("Cancelar", null)
            .setOnKeyListener { cuadro, codigo, evento ->
                if (codigo == KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
                if (evento.action == KeyEvent.ACTION_DOWN && !KeyEvent.isModifierKey(codigo)) {
                    val atajo = Atajo(codigo, evento.isCtrlPressed, evento.isAltPressed, evento.isShiftPressed)
                    elegido = atajo
                    val otra = atajos.accion(atajo)?.takeIf { it != accion }
                    aviso.text = atajo.nombre + if (otra == null) "" else "\n\nAhora lo usa «${otra.titulo}», que se quedará sin él."
                    (cuadro as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                }
                true
            }
            .create()
        dialogo.show()
        dialogo.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
    }
}

class PaginaTeclado(panel: PanelOpciones) : PaginaCombinaciones<AccionTecla>(panel, "Atajos de teclado", AccionTecla.entries) {
    override var atajos by Opciones::atajos
    override val restablecer = { Opciones.atajos = Atajos() }
}

class PaginaTecladoVisor(panel: PanelOpciones) : PaginaCombinaciones<AccionVisor>(panel, TITULO, AccionVisor.entries) {
    override var atajos by Opciones::atajosVisor
    override val restablecer = { Opciones.atajosVisor = AtajosVisor() }

    companion object {
        const val TITULO = "Teclas del visor"
    }
}
