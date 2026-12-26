package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import app.explorador.nube.SinConexion
import kotlin.math.hypot

/** Qué columnas caben en la vista de detalles. */
enum class Columnas { SOLO_NOMBRE, SIN_TIPO, TODAS }

/** Los elementos de la carpeta: su aspecto en cada vista y los gestos sobre cada uno. */
class ListaArchivos(
    private val contexto: Context,
    private val piezas: Piezas,
    private val alAbrir: (Elemento) -> Unit,
    private val alSeleccionar: () -> Unit,
    /** Cualquier otra acción, pedida en un punto de la casilla. */
    private val alPedir: (AccionGesto, View, Float, Float) -> Unit,
    private val alArrastrar: (View, List<Elemento>, Puntero) -> Unit,
) : BaseAdapter() {
    private val tema = piezas.tema
    var archivos: List<Elemento> = emptyList()
        private set
    val seleccion = Seleccion<Elemento>()
    var destino: Elemento? = null
        set(valor) = cambiar(field != valor) { field = valor }
    var vista = Vista.DETALLES
        set(valor) = cambiar(field != valor) { field = valor }
    var columnas = Columnas.TODAS
        set(valor) = cambiar(field != valor) { field = valor }
    var extensiones = true
        set(valor) = cambiar(field != valor) { field = valor }

    /** Solo hace falta un archivo: tocar otro lo cambia, en lugar de sumarlo. */
    var soloUno = false

    /** Si no es nulo, cada elemento lleva una X que lo quita de la lista. */
    var alQuitar: ((Elemento) -> Unit)? = null
        set(valor) = cambiar((field == null) != (valor == null)) { field = valor }

    /** Dónde está cada elemento, si no están todos en la misma carpeta. */
    var sitios: Map<String, String>? = null
        set(valor) = cambiar(field !== valor) { field = valor }

    private val toques = DosToques()

    /** Un toque que abrirá su archivo si no llega el segundo. */
    private val espera = Handler(Looper.getMainLooper())
    private var porAbrir: Elemento? = null
    private var horaDeAbrir = 0L

    /** Cuándo bajó y se levantó el dedo: si la app va lenta, el aviso del toque llega más tarde. */
    private var horasDelToque: Pair<Long, Long>? = null

    private inline fun cambiar(distinto: Boolean, accion: () -> Unit) {
        if (!distinto) return
        accion()
        notifyDataSetChanged()
    }

    fun mostrar(nuevos: List<Elemento>) {
        archivos = nuevos
        seleccion.conservar(nuevos)
        avisarSeleccion()
    }

    fun avisarSeleccion() {
        notifyDataSetChanged()
        alSeleccionar()
    }

    /** Una columna, en píxeles: crece con la letra. */
    fun ancho(columna: Int) = piezas.dp((columna * tema.escala).toInt())

    /** El icono de la vista de iconos, en dp. */
    fun ladoGrande() = Opciones.ajuste(Barra.LISTA).iconos * 18 / 7

    override fun getCount() = archivos.size
    override fun getItem(posicion: Int) = archivos[posicion]
    override fun getItemId(posicion: Int) = posicion.toLong()

    /** Las casillas con otra forma no se pueden reaprovechar. */
    private data class Formato(val vista: Vista, val columnas: Columnas, val conAspa: Boolean, val conSitio: Boolean)

    private val formato get() = Formato(vista, columnas, alQuitar != null, sitios != null)

    override fun getView(posicion: Int, reciclada: View?, padre: ViewGroup): View {
        val casilla = (reciclada as? Casilla)?.takeIf { it.formato == formato } ?: Casilla(formato)
        casilla.enlazar(archivos[posicion])
        return casilla
    }

    /** Un clic o un toque, o el segundo si llega enseguida al mismo elemento. */
    private fun pulsar(casilla: Casilla, gestos: Gestos, bajada: Long, subida: Long) {
        val archivo = casilla.archivo
        // Si los dos seleccionan, cada toque va por su cuenta.
        val hayDoble = gestos.doble != AccionGesto.NADA && !(gestos.doble == AccionGesto.SELECCIONAR && gestos.toque == AccionGesto.SELECCIONAR)
        val doble = hayDoble && toques.esElSegundo(archivo, bajada, subida, gestos.tiempoDoble)
        // Con Ctrl o Mayús se está seleccionando, aunque un clic abra.
        val abre = gestos.toque == AccionGesto.ABRIR && !Teclas.ctrl && !Teclas.mayus
        when {
            // El primer toque ya lo ha abierto.
            doble && abre && gestos.doble == AccionGesto.ABRIR -> Unit
            doble -> casilla.hacer(gestos.doble)
            // Mientras tanto no se toca la selección: el segundo puede querer añadirlo a ella.
            abre && gestos.esperaAlSegundo -> {
                porAbrir = archivo
                horaDeAbrir = subida + gestos.tiempoDoble
                espera.postAtTime(::abrirPendiente, horaDeAbrir)
            }
            abre -> casilla.hacer(AccionGesto.ABRIR)
            else -> {
                if (soloUno) seleccion.solo(archivo)
                else if (gestos.comoRaton) seleccion.clic(archivo, archivos, Teclas.ctrl, Teclas.mayus) else seleccion.toque(archivo)
                avisarSeleccion()
            }
        }
    }

    private fun abrirPendiente() {
        val archivo = porAbrir ?: return
        porAbrir = null
        toques.olvidar()
        if (archivo in archivos) abrir(archivo)
    }

    /** Ha bajado otro toque. Si llega tarde, el anterior ya era uno solo aunque la app no lo haya abierto todavía. */
    private fun vieneOtroToque(hora: Long) {
        espera.removeCallbacksAndMessages(null)
        if (hora >= horaDeAbrir) abrirPendiente()
        porAbrir = null
    }

    private fun abrir(archivo: Elemento) {
        seleccion.solo(archivo)
        avisarSeleccion()
        alAbrir(archivo)
    }

    // ---- Recuadro ----

    private var antesDelRecuadro = emptyList<Elemento>()

    /** Con Ctrl se suma a lo que ya estaba elegido. */
    fun empezarRecuadro() {
        antesDelRecuadro = if (Teclas.ctrl) seleccion.elementos else emptyList()
    }

    fun recuadro(posiciones: Set<Int>) {
        seleccion.vaciar()
        seleccion.todo(antesDelRecuadro + posiciones.sorted().mapNotNull(archivos::getOrNull))
        avisarSeleccion()
    }

    /** Empieza a arrastrar el elemento de [vista] y, si está elegido, los demás elegidos. */
    fun arrastrar(vista: View, puntero: Puntero) {
        val archivo = (vista as? Casilla)?.archivo ?: return
        if (archivo !in seleccion) seleccion.solo(archivo)
        avisarSeleccion()
        alArrastrar(vista, seleccion.elementos, puntero)
    }

    @SuppressLint("ViewConstructor")
    private inner class Casilla(val formato: Formato) : Horizontal(contexto) {
        lateinit var archivo: Elemento
        private val icono = ImageView(contexto)
        private val nombre = piezas.texto()
        private val segunda = piezas.texto(tamano = tema.tamanoSecundario, color = tema.textoSecundario)
        private val fecha = piezas.texto(tamano = tema.tamanoSecundario, color = tema.textoSecundario)
        private val tipo = piezas.texto(tamano = tema.tamanoSecundario, color = tema.textoSecundario)
        private val tamano = piezas.texto(tamano = tema.tamanoSecundario, color = tema.textoSecundario)
        private val ladoIcono = piezas.dp(if (formato.vista == Vista.ICONOS) ladoGrande() else Opciones.ajuste(Barra.LISTA).iconos)
        private var x0 = 0f
        private var y0 = 0f
        private var pulsado = false
        private var puntero = Puntero.DEDO
        private var gestos = Opciones.gestos(Puntero.DEDO)
        private val alMantener = Runnable {
            // Ya no es un toque: que Android no lo cuente al levantar el dedo.
            pulsado = false
            val ahora = SystemClock.uptimeMillis()
            val anular = MotionEvent.obtain(ahora, ahora, MotionEvent.ACTION_CANCEL, x0, y0, 0)
            super.onTouchEvent(anular)
            anular.recycle()
            mantener()
        }

        init {
            nombre.ellipsize = TextUtils.TruncateAt.MIDDLE
            if (formato.vista == Vista.ICONOS) ponerIcono() else ponerFila()
            Descripcion.poner(this, piezas) { archivo.let { Descripcion.de(contexto, it, sitios?.get(it.id)) } }
            setOnClickListener {
                // Sin toque previo, el clic viene de una herramienta de accesibilidad.
                val (bajada, subida) = horasDelToque ?: SystemClock.uptimeMillis().let { it to it }
                horasDelToque = null
                pulsar(this, gestos, bajada, subida)
            }
            setOnLongClickListener {
                mantener()
                true
            }
        }

        private fun mantener() {
            when (gestos.mantener) {
                AccionGesto.ARRASTRAR -> {
                    val arrastrar = seleccion.pulsacionLarga(archivo, archivos)
                    avisarSeleccion()
                    if (arrastrar) alArrastrar(this, seleccion.elementos, puntero)
                }
                AccionGesto.SELECCIONAR -> {
                    seleccion.toque(archivo)
                    avisarSeleccion()
                }
                AccionGesto.NADA -> return
                else -> hacer(gestos.mantener)
            }
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }

        fun hacer(accion: AccionGesto) {
            if (accion == AccionGesto.ABRIR) abrir(archivo) else alPedir(accion, this, x0, y0)
        }

        private fun ponerIcono() {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(piezas.dp(4), piezas.dp(8), piezas.dp(4), piezas.dp(4))
            if (formato.conAspa) addView(aspa(), LayoutParams(piezas.dp(36), piezas.dp(36)).apply { gravity = Gravity.END })
            addView(icono, ladoIcono, ladoIcono)
            nombre.maxLines = 2
            nombre.setLines(2)
            // Con varias líneas, Android solo permite recortar por el final.
            nombre.ellipsize = TextUtils.TruncateAt.END
            nombre.textSize = tema.tamanoSecundario
            nombre.gravity = Gravity.CENTER_HORIZONTAL
            addView(nombre, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = piezas.dp(6) })
        }

        private fun ponerFila() {
            val compacta = formato.vista == Vista.DETALLES && formato.columnas == Columnas.SOLO_NOMBRE
            val conSegunda = compacta || formato.conSitio
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = maxOf(piezas.dp(if (conSegunda) 60 else 44), ladoIcono + piezas.dp(16))
            setPadding(piezas.dp(12), 0, piezas.dp(12), 0)
            addView(icono, ladoIcono, ladoIcono)
            val textos = piezas.columna().apply {
                addView(nombre)
                if (conSegunda) addView(segunda)
            }
            addView(textos, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = piezas.dp(12) })
            if (formato.vista == Vista.LISTA || compacta) {
                if (formato.conAspa) addView(aspa(), piezas.dp(ANCHO_ASPA), piezas.dp(ANCHO_ASPA))
                return
            }
            addView(fecha, ancho(ANCHO_FECHA), LayoutParams.WRAP_CONTENT)
            if (formato.columnas == Columnas.TODAS) addView(tipo, ancho(ANCHO_TIPO), LayoutParams.WRAP_CONTENT)
            tamano.gravity = Gravity.END
            addView(tamano, ancho(ANCHO_TAMANO), LayoutParams.WRAP_CONTENT)
            if (formato.conAspa) addView(aspa(), piezas.dp(ANCHO_ASPA), piezas.dp(ANCHO_ASPA))
        }

        private fun aspa() = piezas.botonIcono(R.drawable.ic_cerrar, "Quitar del historial") { alQuitar?.invoke(archivo) }

        fun enlazar(nuevo: Elemento) {
            if (!::archivo.isInitialized || archivo != nuevo) Descripcion.haCambiado(this)
            archivo = nuevo
            contentDescription = nuevo.nombre
            nombre.text = Tipos.nombreVisible(nuevo, extensiones)
            val cuando = if (nuevo.modificado == 0L) "" else DateUtils.formatDateTime(
                contexto, nuevo.modificado,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_NUMERIC_DATE or DateUtils.FORMAT_SHOW_TIME,
            )
            val cuanto = if (nuevo.esCarpeta) "" else Formatter.formatShortFileSize(contexto, nuevo.tamano)
            fecha.text = cuando
            tamano.text = cuanto
            tipo.text = Tipos.descripcion(nuevo)
            segunda.ellipsize = if (formato.conSitio) TextUtils.TruncateAt.MIDDLE else TextUtils.TruncateAt.END
            segunda.text = sitios?.let { it[nuevo.id].orEmpty() } ?: listOf(cuando, cuanto).filter { it.isNotEmpty() }.joinToString("  ·  ")
            ponerDibujo(nuevo)
            val enNube = SinConexion.estado(nuevo.id)
            icono.foreground = enNube?.let { MarcaNube(contexto, it) }
            stateDescription = enNube?.titulo
            // Como en Windows, lo oculto se distingue cuando se ve.
            icono.alpha = if (estaOculto(nuevo.nombre)) 0.5f else 1f
            pintarFondo()
        }

        private fun ponerDibujo(nuevo: Elemento) {
            icono.scaleType = ImageView.ScaleType.FIT_CENTER
            if (nuevo.esCarpeta) {
                IconoCarpeta.poner(icono, nuevo.id)
                return
            }
            if (Acceso.es(nuevo)) {
                val destino = Acceso.pedir(nuevo, { archivo == nuevo }) { icono.setImageDrawable(IconoAcceso(contexto, tema, it)) }
                icono.setImageDrawable(IconoAcceso(contexto, tema, destino))
                return
            }
            val miniatura = Miniaturas.pedir(nuevo, ladoIcono, { archivo == nuevo }) { icono.setImageBitmap(it) }
            if (miniatura != null) icono.setImageBitmap(miniatura) else icono.setImageDrawable(IconoArchivo(nuevo.nombre, tema))
        }

        private fun pintarFondo() {
            isActivated = archivo in seleccion
            background = when {
                archivo == destino -> piezas.fondo(tema.destino)
                isActivated -> piezas.fondo(tema.seleccion)
                isHovered -> piezas.fondo(tema.sobre)
                else -> null
            }
        }

        override fun onHoverChanged(encima: Boolean) {
            super.onHoverChanged(encima)
            pintarFondo()
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(evento: MotionEvent): Boolean {
            val empieza = evento.actionMasked == MotionEvent.ACTION_DOWN
            if (empieza) {
                vieneOtroToque(evento.eventTime)
                puntero = Puntero.de(evento)
                gestos = Opciones.gestos(puntero)
                x0 = evento.x
                y0 = evento.y
                removeCallbacks(alMantener)
                if (puntero != Puntero.RATON && gestos.mantener != AccionGesto.NADA) postDelayed(alMantener, gestos.tiempoMantener.toLong())
            }
            val lejos = hypot(evento.x - x0, evento.y - y0)
            val termina = evento.actionMasked == MotionEvent.ACTION_UP || evento.actionMasked == MotionEvent.ACTION_CANCEL
            if (termina || lejos > ViewConfiguration.get(contexto).scaledTouchSlop) removeCallbacks(alMantener)
            if (gestos.comoRaton) return conRaton(evento, lejos)
            // Mantener pulsado se mide aquí, con el tiempo elegido, y no lo mide Android.
            if (empieza) isLongClickable = false
            if (termina) isLongClickable = true
            if (evento.actionMasked == MotionEvent.ACTION_UP) horasDelToque = evento.downTime to evento.eventTime
            return super.onTouchEvent(evento)
        }

        private fun conRaton(evento: MotionEvent, lejos: Float): Boolean {
            when (evento.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // El ratón arrastra archivos; la lista se desplaza con la rueda.
                    parent.requestDisallowInterceptTouchEvent(true)
                    pulsado = puntero != Puntero.RATON || evento.buttonState and MotionEvent.BUTTON_PRIMARY != 0
                }
                MotionEvent.ACTION_MOVE ->
                    if (pulsado && lejos > piezas.dp(gestos.distancia)) {
                        pulsado = false
                        arrastrar(this, puntero)
                    }
                MotionEvent.ACTION_UP -> if (pulsado) {
                    pulsado = false
                    pulsar(this, gestos, evento.downTime, evento.eventTime)
                }
                MotionEvent.ACTION_CANCEL -> pulsado = false
            }
            return true
        }
    }

    companion object {
        const val ANCHO_FECHA = 136
        const val ANCHO_TIPO = 150
        const val ANCHO_TAMANO = 84
        const val ANCHO_ASPA = 40
    }
}
