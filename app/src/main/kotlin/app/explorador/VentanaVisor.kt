package app.explorador

import android.app.Activity
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.sqrt

/** Una foto o un vídeo a pantalla completa, y los demás de su carpeta a los lados. Véase [Visor]. */
class VentanaVisor : Activity(), LienzoVisor.Oyente, Reproductor.Oyente {
    private var cual = 0L
    private lateinit var peticion: Visor.Peticion
    private val nube get() = peticion.unidad as? UnidadDescargable
    private val trayendo get() = if (nube is UnidadZip) "Extrayendo" else "Descargando de ${nube?.nombre}"

    private val principal = Handler(Looper.getMainLooper())
    private val lector = Executors.newFixedThreadPool(2)

    /** Uno por hoja: así lo que se está viendo no espera a que bajen los de los lados. */
    private val descargas = Executors.newFixedThreadPool(3)
    private val bajados = HashMap<String, File>()
    private val bajando = HashMap<HojaVisor, Int>()
    private val apertura by lazy { Apertura(this, lector) {} }

    private lateinit var piezas: Piezas
    private lateinit var lienzo: LienzoVisor
    private lateinit var arriba: LinearLayout
    private lateinit var abajo: LinearLayout
    private val nombre by lazy { piezas.texto() }
    private val cuenta by lazy { piezas.texto(tamano = piezas.tema.tamanoSecundario, color = piezas.tema.textoSecundario) }
    private val tiempo by lazy { piezas.texto("0:00") }
    private val duracion by lazy { piezas.texto("0:00") }
    private val barraTiempo by lazy { SeekBar(this) }
    private val barraVolumen by lazy { SeekBar(this) }
    private val filaTiempo by lazy { piezas.fila() }
    private lateinit var imprimir: ImageButton
    private lateinit var brillo: BrilloVisor
    private lateinit var anterior: ImageButton
    private lateinit var marcha: ImageButton
    private lateinit var siguiente: ImageButton
    private lateinit var silencio: ImageButton
    private lateinit var bucle: ImageButton
    private lateinit var seguir: ImageButton
    private lateinit var retroceder: ImageButton
    private lateinit var avanzar: ImageButton
    private lateinit var ritmo: Button
    private lateinit var botones: LinearLayout

    /** Los botones que hay puestos y sus medidas, para cambiarlos si se cambian en Opciones con el visor abierto. */
    private var puestos: Any? = null

    /** Vale para todos los vídeos hasta que se cierra el visor. */
    private var velocidad = 1f
    private val indicador by lazy { piezas.texto(tamano = 22f) }

    private var motor: Reproductor? = null

    /** El turno de la hoja con el vídeo que hay en el reproductor. */
    private var turnoAbierto = -1
    private var hojaAbierta: HojaVisor? = null
    private var avisadoSinSonido = false
    private var enSilencio = false

    /** Solo para el vídeo que se está viendo. */
    private var enBucle = false

    /** Por dónde se sigue al volver a la ventana. */
    private var pendiente: Long? = null
    private var visible = false
    private var moviendoTiempo = false

    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val ocultar: Runnable = Runnable {
        // Mientras se elige en un menú, no se quita el botón del que cuelga.
        if (hayMenu) mostrarControles() else if (puedeOcultarse()) mostrarControles(false)
    }
    private var apuntado: Elemento? = null
    private val apuntar = Runnable {
        val elemento = lienzo.actual.elemento
        if (!Opciones.visorEnRecientes || elemento == null || elemento == apuntado) return@Runnable
        apuntado = elemento
        MainActivity.anotarReciente(elemento, peticion.unidad, lector)
    }
    private val quitarIndicador = Runnable {
        indicador.visibility = View.GONE
        saltado = 0
    }
    private val reloj = object : Runnable {
        override fun run() {
            ponerTiempo()
            principal.postDelayed(this, CADA_RELOJ)
        }
    }

    override fun onCreate(guardado: Bundle?) {
        super.onCreate(guardado)
        // Que la imagen de la lista de aplicaciones recientes no enseñe lo que se estaba viendo.
        setRecentsScreenshotEnabled(false)
        cual = intent.getLongExtra(Visor.CUAL, 0)
        // Si Android cerró la aplicación, no queda constancia de lo que se veía.
        peticion = Visor.peticion(cual) ?: return finish()
        Opciones.iniciar(this)
        piezas = Piezas(this, Tema.OSCURO)
        volumeControlStream = AudioManager.STREAM_MUSIC
        window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
        @Suppress("DEPRECATION") // Desde Android 15 ya es así siempre.
        window.setDecorFitsSystemWindows(false)
        setContentView(construir())
        ponerVelocidad(velocidad)
        ponerBotones()
        window.insetsController?.run {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        }
        mostrarControles()
        // Con las medidas ya sabidas, para leer las fotos al tamaño que hace falta.
        lienzo.post {
            if (isDestroyed) return@post
            lienzo.poner(peticion.elementos, peticion.indice)
            if (peticion.faltaCarpeta) buscarCarpeta()
        }
    }

    override fun onStart() {
        super.onStart()
        visible = true
        if (::botones.isInitialized) ponerBotones()
        if (::lienzo.isInitialized && hojaAbierta == null) abrirVideo()
        principal.post(reloj)
    }

    override fun onStop() {
        super.onStop()
        visible = false
        principal.removeCallbacks(reloj)
        principal.removeCallbacks(deslizando)
        // Los códecs son pocos: que no los retenga una ventana que no se ve.
        motor?.let {
            if (hojaAbierta != null) pendiente = it.posicion
            cerrarVideo()
            it.soltar()
        }
        motor = null
    }

    override fun onDestroy() {
        super.onDestroy()
        principal.removeCallbacksAndMessages(null)
        lector.shutdown()
        descargas.shutdown()
        if (!isFinishing) return
        Visor.olvidar(cual)
        val copias = Visor.copias(applicationContext, cual)
        // Una descarga a medias tarda un momento en pararse, y seguiría escribiendo.
        Thread {
            descargas.awaitTermination(1, TimeUnit.MINUTES)
            copias.deleteRecursively()
        }.start()
    }

    // ---- La ventana ----

    private fun construir(): View {
        val dp = piezas::dp
        lienzo = LienzoVisor(this, piezas, this).apply { contentDescription = "Visor" }
        arriba = piezas.fila().apply {
            setBackgroundColor(FONDO)
            isClickable = true
            // Si no, tras usar el dedo, la primera flecha del teclado solo le daría el foco.
            isFocusable = false
            addView(piezas.botonIcono(R.drawable.ic_atras, "Volver") { finish() }, dp(48), dp(48))
            val textos = piezas.columna().apply {
                addView(nombre)
                addView(cuenta)
            }
            addView(textos, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(8), 0, dp(8), 0) })
            addView(piezas.botonIcono(R.drawable.ic_brillo, "Brillo") { brillo.alternar() }, dp(48), dp(48))
            imprimir = piezas.botonIcono(R.drawable.ic_imprimir, AccionMenu.IMPRIMIR.titulo) { imprimir() }
            addView(imprimir, dp(48), dp(48))
            addView(piezas.boton(AccionMenu.ABRIR_CON.titulo) { abrirCon() }, WRAP_CONTENT, dp(48))
        }
        filaTiempo.apply {
            setPadding(dp(12), 0, dp(12), 0)
            addView(tiempo)
            addView(barraTiempo, LinearLayout.LayoutParams(0, dp(44), 1f))
            addView(duracion)
        }
        barraTiempo.apply {
            contentDescription = "Tiempo"
            isFocusable = false
            setOnSeekBarChangeListener(alMover({ valor -> motor?.ir(valor.toLong(), exacto = false) }) { sigue ->
                moviendoTiempo = sigue
                if (!sigue) motor?.ir(progress.toLong())
                mostrarControles()
            })
        }
        anterior = piezas.botonIcono(R.drawable.ic_anterior, "Anterior") { pasar(-1) }
        marcha = piezas.botonIcono(R.drawable.ic_reproducir, "Reproducir") { alternarMarcha() }
        siguiente = piezas.botonIcono(R.drawable.ic_siguiente, "Siguiente") { pasar(1) }
        silencio = piezas.botonIcono(R.drawable.ic_sonido, "Quitar el sonido") { alternarSonido() }
        barraVolumen.apply {
            contentDescription = "Volumen"
            isFocusable = false
            max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            // Con «No molestar», Android puede no dejar cambiarlo.
            setOnSeekBarChangeListener(alMover({ runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) } }) { mostrarControles() })
        }
        retroceder = piezas.botonIcono(R.drawable.ic_atrasar, "Retroceder unos segundos") { saltar(-1) }
        avanzar = piezas.botonIcono(R.drawable.ic_adelantar, "Avanzar unos segundos") { saltar(1) }
        ritmo = piezas.boton(Velocidades.nombre(velocidad)) { ancla ->
            menu(ancla) { opciones(this, 1, Velocidades.todas, velocidad, Velocidades::nombre) { ponerVelocidad(it) } }
            mostrarControles()
        }.apply { setTextColor(piezas.tema.texto) }
        bucle = piezas.botonIcono(R.drawable.ic_bucle, "Repetir en bucle") {
            enBucle = !enBucle
            // O se repite o se sigue: las dos cosas no pueden ser.
            if (enBucle) Opciones.videoSiguiente = false
            motor?.enBucle = enBucle
            Aviso.mostrar(this, if (enBucle) "Este vídeo se repite" else "Este vídeo no se repite")
            mostrarControles()
            refrescar()
        }
        seguir = piezas.botonIcono(R.drawable.ic_seguir, "Seguir con el siguiente vídeo") {
            Opciones.videoSiguiente = !Opciones.videoSiguiente
            if (Opciones.videoSiguiente) {
                enBucle = false
                motor?.enBucle = false
            }
            Aviso.mostrar(this, if (Opciones.videoSiguiente) "Al acabar empieza el siguiente vídeo" else "Al acabar se queda en este vídeo")
            mostrarControles()
            refrescar()
        }
        botones = piezas.fila().apply { gravity = Gravity.CENTER }
        // Si se ponen más de los que caben, se desplazan.
        val desplazable = HorizontalScrollView(this).apply {
            isFillViewport = true
            isHorizontalScrollBarEnabled = false
            isFocusable = false
            addView(botones, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        abajo = piezas.columna().apply {
            setBackgroundColor(FONDO)
            isClickable = true
            // Si no, tras usar el dedo, la primera flecha del teclado solo le daría el foco.
            isFocusable = false
            addView(filaTiempo, MATCH_PARENT, WRAP_CONTENT)
            addView(desplazable, MATCH_PARENT, WRAP_CONTENT)
        }
        indicador.apply {
            background = piezas.fondo(FONDO, radio = 8)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            visibility = View.GONE
        }
        return FrameLayout(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            addView(lienzo, MATCH_PARENT, MATCH_PARENT)
            addView(indicador, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply { topMargin = dp(96) })
            addView(arriba, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
            brillo = BrilloVisor(this@VentanaVisor, piezas, lienzo) { mostrarControles() }
            addView(brillo, FrameLayout.LayoutParams(dp(300), WRAP_CONTENT, Gravity.TOP or Gravity.END))
            // Debajo de la barra, mida lo que mida.
            arriba.addOnLayoutChangeListener { barra, _, _, _, final, _, _, _, _ ->
                val medidas = brillo.layoutParams as FrameLayout.LayoutParams
                if (medidas.topMargin != final + dp(8)) barra.post {
                    medidas.setMargins(dp(8), final + dp(8), dp(8) + barra.paddingRight, 0)
                    brillo.layoutParams = medidas
                }
            }
            addView(abajo, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
            setOnApplyWindowInsetsListener { _, margenes ->
                val m = margenes.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                arriba.setPadding(m.left, m.top, m.right, 0)
                abajo.setPadding(m.left, 0, m.right, m.bottom)
                margenes
            }
            addOnLayoutChangeListener { _, izquierda, _, derecha, _, _, _, _, _ ->
                // En un móvil no cabe; ahí están los botones de volumen.
                val cabe = derecha - izquierda >= dp(560)
                if (cabe != cabeVolumen) post {
                    cabeVolumen = cabe
                    refrescar()
                }
            }
        }
    }

    private var cabeVolumen = false

    private fun vista(boton: BotonVisor): View = when (boton) {
        BotonVisor.BUCLE -> bucle
        BotonVisor.SEGUIR -> seguir
        BotonVisor.VELOCIDAD -> ritmo
        BotonVisor.ANTERIOR -> anterior
        BotonVisor.RETROCEDER -> retroceder
        BotonVisor.MARCHA -> marcha
        BotonVisor.AVANZAR -> avanzar
        BotonVisor.SIGUIENTE -> siguiente
        BotonVisor.SONIDO -> silencio
        BotonVisor.VOLUMEN -> barraVolumen
    }

    /** Los elegidos en Opciones, en su orden y con sus medidas. */
    private fun ponerBotones() {
        val elegidos = Opciones.botonesVisor
        val alto = maxOf(Opciones.barraVisor, Opciones.iconosVisor + 8)
        val icono = Opciones.iconosVisor
        val nuevos = Triple(elegidos, alto, icono)
        if (puestos == nuevos) return
        puestos = nuevos
        botones.removeAllViews()
        for (boton in elegidos) {
            val vista = vista(boton)
            if (vista is ImageButton) piezas.medir(vista, icono, alto, alto)
            if (vista is Button) vista.textSize = icono * 0.62f
            val ancho = when (vista) {
                barraVolumen -> piezas.dp(130)
                ritmo -> WRAP_CONTENT
                else -> piezas.dp(alto)
            }
            botones.addView(vista, ancho, piezas.dp(alto))
        }
        refrescar()
    }

    private fun ponerVelocidad(nueva: Float) {
        velocidad = nueva
        motor?.velocidad = nueva
        ritmo.text = Velocidades.nombre(nueva)
        ritmo.contentDescription = "Velocidad: ${Velocidades.nombre(nueva)}"
        mostrarControles()
    }

    private fun saltar(sentido: Int) {
        alSaltar(sentido)
        mostrarControles()
    }

    private fun alMover(accion: (Int) -> Unit, agarrada: (Boolean) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(barra: SeekBar, valor: Int, porUsuario: Boolean) {
            if (porUsuario) accion(valor)
        }

        override fun onStartTrackingTouch(barra: SeekBar) = agarrada(true)
        override fun onStopTrackingTouch(barra: SeekBar) = agarrada(false)
    }

    private fun mostrarControles(ver: Boolean = true) {
        principal.removeCallbacks(ocultar)
        if (ver) principal.postDelayed(ocultar, HASTA_OCULTAR)
        if (ver == (arriba.visibility == View.VISIBLE) && ver == (abajo.visibility == View.VISIBLE)) return
        listOf(arriba, abajo).forEach { it.visibility = if (ver) View.VISIBLE else View.GONE }
        window.insetsController?.run { if (ver) show(WindowInsets.Type.systemBars()) else hide(WindowInsets.Type.systemBars()) }
        if (ver) refrescar()
    }

    /** Con un vídeo parado se quedan a la vista. */
    private fun puedeOcultarse() = !moviendoTiempo && !brillo.abierto && !(lienzo.actual.esVideo && motor?.enMarcha != true)

    private fun refrescar() {
        val video = lienzo.actual.esVideo
        filaTiempo.visibility = if (video) View.VISIBLE else View.GONE
        for (boton in BotonVisor.entries) {
            val seVe = (video || !boton.soloVideo) && (boton != BotonVisor.VOLUMEN || cabeVolumen)
            vista(boton).visibility = if (seVe) View.VISIBLE else View.GONE
        }
        marcar(bucle, enBucle)
        marcar(seguir, Opciones.videoSiguiente)
        anterior.isEnabled = lienzo.puede(-1)
        siguiente.isEnabled = lienzo.puede(1)
        val enMarcha = motor?.enMarcha == true
        cambiar(marcha, if (enMarcha) R.drawable.ic_pausa else R.drawable.ic_reproducir, if (enMarcha) "Pausa" else "Reproducir")
        cambiar(silencio, if (enSilencio) R.drawable.ic_sin_sonido else R.drawable.ic_sonido, if (enSilencio) "Poner el sonido" else "Quitar el sonido")
        barraVolumen.progress = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        // Que no se apague la pantalla a mitad de un vídeo.
        if (enMarcha && video) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ponerTiempo()
    }

    private fun cambiar(boton: ImageButton, icono: Int, descripcion: String) {
        if (boton.contentDescription == descripcion) return
        boton.setImageResource(icono)
        boton.contentDescription = descripcion
        boton.tooltipText = descripcion
    }

    private fun marcar(boton: ImageButton, activado: Boolean) {
        if (boton.isSelected == activado) return
        boton.isSelected = activado
        boton.background = piezas.pulsable(activado)
        boton.stateDescription = if (activado) "Activado" else null
    }

    private fun ponerTiempo() {
        val total = motor?.duracion ?: 0
        val va = (destino ?: motor?.posicion ?: 0L).coerceAtLeast(0)
        tiempo.text = Previa.tiempo(va)
        duracion.text = Previa.tiempo(total)
        barraTiempo.max = total.toInt().coerceAtLeast(1)
        if (!moviendoTiempo) barraTiempo.progress = va.toInt()
    }

    private fun indicar(texto: String) {
        indicador.text = texto
        indicador.visibility = View.VISIBLE
        principal.removeCallbacks(quitarIndicador)
        principal.postDelayed(quitarIndicador, INDICADOR)
    }

    // ---- De un archivo a otro ----

    private fun pasar(sentido: Int) {
        lienzo.pasar(sentido)
        if (arriba.visibility == View.VISIBLE) mostrarControles()
    }

    /** Se abrió desde Recientes o desde otra lista: los de al lado son los de su carpeta. */
    private fun buscarCarpeta() {
        val archivo = peticion.elementos.single()
        val unidad = peticion.unidad
        val (orden, conOcultos) = Opciones.orden to Opciones.ocultos
        lector.execute {
            val carpeta = runCatching { unidad.padre(archivo)?.let(unidad::listar) }.getOrNull() ?: return@execute
            val todos = orden.aplicar(carpeta.filter { Visor.puede(it) && (conOcultos || it == archivo || !estaOculto(it.nombre)) })
            runOnUiThread {
                val indice = todos.indexOf(archivo)
                if (isDestroyed || indice < 0) return@runOnUiThread
                peticion.elementos = todos
                peticion.faltaCarpeta = false
                lienzo.completar(todos, indice)
            }
        }
    }

    override fun alCambiar() {
        val actual = lienzo.actual
        peticion.indice = lienzo.indice
        nombre.text = actual.elemento?.nombre
        imprimir.visibility = if (sePuedeImprimir) View.VISIBLE else View.GONE
        cuenta.text = if (lienzo.total > 1) "${lienzo.indice + 1} de ${lienzo.total}" else ""
        cuenta.visibility = if (lienzo.total > 1) View.VISIBLE else View.GONE
        soltarSobrantes()
        principal.removeCallbacks(apuntar)
        // Lo que se abre, enseguida; de lo demás, solo aquello en lo que uno se detiene.
        if (apuntado == null) apuntar.run() else principal.postDelayed(apuntar, HASTA_APUNTAR)
        if (actual.turno != turnoAbierto || actual !== hojaAbierta) {
            cerrarVideo()
            pendiente = null
            enBucle = false
            if (actual.esVideo) abrirVideo()
        }
        refrescar()
    }

    /** Lo bajado de la nube que ya queda lejos. */
    private fun soltarSobrantes() {
        if (bajados.isEmpty()) return
        val cerca = peticion.elementos.subList((lienzo.indice - CERCA).coerceAtLeast(0), (lienzo.indice + CERCA + 1).coerceAtMost(peticion.elementos.size))
        val ids = cerca.map { it.id }.toSet()
        val lejos = bajados.filterKeys { it !in ids }
        lejos.forEach { (id, archivo) ->
            bajados.remove(id)
            lector.execute { archivo.parentFile?.deleteRecursively() }
        }
    }

    override fun cargar(hoja: HojaVisor) {
        val elemento = hoja.elemento ?: return
        when {
            !hoja.esVideo -> conArchivo(hoja) { leer(hoja, it, detalle = false) }
            nube == null -> fotograma(hoja, File(elemento.id))
        }
    }

    /** El archivo de lo que lleva la hoja. De la nube se baja a un sitio que se borra al cerrar. */
    private fun conArchivo(hoja: HojaVisor, hacer: (File) -> Unit) {
        val elemento = hoja.elemento ?: return
        val nube = nube ?: return hacer(File(elemento.id))
        bajados[elemento.id]?.let { return hacer(it) }
        val turno = hoja.turno
        // Ya está de camino, y al llegar se hará lo mismo.
        if (bajando.put(hoja, turno) == turno) return
        hoja.avisar("$trayendo…")
        // Una carpeta por descarga: si se vuelve a él mientras se cancela la descarga anterior, no se mezclan.
        val carpeta = File(Visor.copias(applicationContext, cual), "${SystemClock.elapsedRealtimeNanos()}")
        val control = object : Control {
            private var ultimo = -1L
            override val cancelado get() = isDestroyed || hoja.turno != turno
            override fun avance(bytes: Long) {
                val parte = if (elemento.tamano > 0) bytes * 100 / elemento.tamano else return
                if (parte == ultimo) return
                ultimo = parte
                runOnUiThread { if (!cancelado && elemento.id !in bajados) hoja.avisar("$trayendo: $parte %") }
            }
        }
        descargas.execute {
            if (control.cancelado) return@execute
            val archivo = File(carpeta, elemento.nombre.replace('/', '_'))
            val resultado = runCatching {
                carpeta.mkdirs()
                nube.descargar(elemento, carpeta, archivo.name, control)
            }
            if (control.cancelado) {
                carpeta.deleteRecursively()
                return@execute
            }
            runOnUiThread {
                if (bajando[hoja] == turno) bajando -= hoja
                resultado.onSuccess {
                    bajados[elemento.id] = archivo
                    if (control.cancelado) return@onSuccess
                    hoja.avisar(null)
                    hacer(archivo)
                }.onFailure {
                    if (!control.cancelado) hoja.avisar("No se ha podido descargar: ${it.message}", "Reintentar") { conArchivo(hoja, hacer) }
                }
            }
        }
    }

    // ---- Fotos ----

    override fun alAmpliar(hoja: HojaVisor) {
        if (!hoja.faltaDetalle) return
        hoja.detallada = true
        conArchivo(hoja) { leer(hoja, it, detalle = true) }
    }

    /** Primero, al tamaño de la pantalla; con [detalle], todo lo grande que Android puede pintar. */
    private fun leer(hoja: HojaVisor, archivo: File, detalle: Boolean) {
        val turno = hoja.turno
        val lado = if (detalle) LADO_MAYOR else maxOf(lienzo.width, lienzo.height).coerceIn(480, LADO_MAYOR)
        lector.execute {
            if (hoja.turno != turno) return@execute
            var (ancho, alto) = 0 to 0
            val dibujo: Drawable? = try {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(archivo)) { decodificador, datos, _ ->
                    ancho = datos.size.width
                    alto = datos.size.height
                    val reduccion = minOf(1.0, sqrt(PIXELES_MAYOR / (ancho.toDouble() * alto)))
                    val (w, h) = Previa.encajar(ancho, alto, minOf(lado, (maxOf(ancho, alto) * reduccion).toInt()))
                    if (w < ancho) decodificador.setTargetSize(w, h)
                }
            } catch (_: Exception) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
            runOnUiThread {
                if (isDestroyed || hoja.turno != turno) return@runOnUiThread
                when {
                    dibujo != null -> hoja.mostrar(dibujo, ancho, alto)
                    // Ya se ve, aunque con menos detalle.
                    detalle -> Unit
                    else -> hoja.avisar("No se puede ver esta imagen.", CON_OTRA) { abrirCon() }
                }
            }
        }
    }

    // ---- Vídeos ----

    /** Una imagen del vídeo, para que no se vea negro al pasar. */
    private fun fotograma(hoja: HojaVisor, archivo: File) {
        val turno = hoja.turno
        lector.execute {
            if (hoja.turno != turno) return@execute
            val imagen = runCatching {
                MediaMetadataRetriever().use {
                    it.setDataSource(archivo.path)
                    it.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, FOTOGRAMA, FOTOGRAMA)
                }
            }.getOrNull() ?: return@execute
            runOnUiThread {
                // Si ya ha empezado, llegaría tarde.
                if (hoja.turno == turno && !(turnoAbierto == turno && hoja === hojaAbierta && (motor?.posicion ?: 0) > 0)) {
                    hoja.mostrar(BitmapDrawable(resources, imagen), imagen.width, imagen.height)
                }
            }
        }
    }

    private fun abrirVideo() {
        val hoja = lienzo.actual
        if (!visible || !hoja.esVideo) return
        val turno = hoja.turno
        conArchivo(hoja) { archivo ->
            if (!visible || hoja.turno != turno || hoja !== lienzo.actual) return@conArchivo
            val desde = pendiente
            pendiente = null
            avisadoSinSonido = false
            turnoAbierto = turno
            hojaAbierta = hoja
            val motor = motor ?: ReproductorMedia3(this, this).also { motor = it }
            motor.enSilencio = enSilencio
            motor.enBucle = enBucle
            motor.velocidad = velocidad
            // Al volver a la ventana se queda donde estaba, en pausa.
            motor.abrir(archivo, hoja.ponerPantalla(), desde ?: 0, enMarcha = desde == null)
            refrescar()
        }
    }

    private fun cerrarVideo() {
        dejarDeDeslizar()
        hojaAbierta?.let {
            motor?.cerrar()
            it.quitarPantalla()
        }
        hojaAbierta = null
        turnoAbierto = -1
    }

    override fun alMedir(ancho: Int, alto: Int) {
        hojaAbierta?.medir(ancho, alto)
    }

    override fun alCambiarMarcha() {
        refrescar()
        // Al pararse se quedan a la vista; al seguir, se van solos.
        if (hojaAbierta != null && destino == null && (motor?.enMarcha != true || arriba.visibility == View.VISIBLE)) mostrarControles()
    }

    override fun alAcabar() {
        if (!Opciones.videoSiguiente || moviendoTiempo || destino != null) return
        val otro = (lienzo.indice + 1 until lienzo.total).firstOrNull { Tipos.familia(peticion.elementos[it].nombre) == Familia.VIDEO } ?: return
        if (otro == lienzo.indice + 1) lienzo.pasar(1) else lienzo.irA(otro)
    }

    override fun alFallar(elSonido: Boolean) {
        val hoja = hojaAbierta ?: return
        if (elSonido) {
            if (!avisadoSinSonido) Aviso.mostrar(this, "El dispositivo no puede reproducir el sonido de este vídeo", 5000)
            avisadoSinSonido = true
            return
        }
        cerrarVideo()
        hoja.avisar("El dispositivo no puede reproducir este vídeo.", CON_OTRA) { abrirCon() }
        refrescar()
        mostrarControles()
    }

    private fun alternarMarcha() {
        if (hojaAbierta == null) return
        motor?.run { enMarcha = !enMarcha }
        mostrarControles()
    }

    private fun alternarSonido() {
        enSilencio = !enSilencio
        motor?.enSilencio = enSilencio
        refrescar()
        mostrarControles()
    }

    override fun alAlternar() = alternarMarcha()

    /** Al levantar el dedo vuelve a la velocidad que tenía. */
    override fun alMantener(puesto: Boolean) {
        val motor = motor?.takeIf { hojaAbierta != null } ?: return
        motor.velocidad = if (puesto) maxOf(2f, velocidad * 2).coerceAtMost(4f) else velocidad
        if (puesto) indicar(Velocidades.nombre(motor.velocidad))
    }

    private var saltado = 0

    override fun alSaltar(sentido: Int) {
        val motor = motor?.takeIf { hojaAbierta != null && it.duracion > 0 } ?: return
        val segundos = Opciones.saltoVideo.takeIf { it > 0 } ?: SALTO
        if (saltado * sentido < 0) saltado = 0
        saltado += sentido * segundos
        motor.ir((motor.posicion + sentido * segundos * 1000L).coerceIn(0, motor.duracion))
        indicar("${conSigno(saltado)} s")
        ponerTiempo()
    }

    // Deslizar: mientras el dedo está puesto, el vídeo avanza o retrocede a la velocidad que marca la distancia.

    private var distancia = 0f
    private var destino: Long? = null
    private var alEmpezar = 0L
    private var seguira = false
    private var hora = 0L
    private var ultimoSalto = 0L
    private val deslizando = object : Runnable {
        override fun run() {
            val motor = motor ?: return
            val va = destino ?: return
            val ahora = SystemClock.uptimeMillis()
            val nuevo = (va + velocidadAlDeslizar(distancia, lienzo.width, motor.duracion) * (ahora - hora)).toLong().coerceIn(0, motor.duracion)
            destino = nuevo
            hora = ahora
            if (ahora - ultimoSalto > CADA_SALTO) {
                ultimoSalto = ahora
                motor.ir(nuevo, exacto = false)
            }
            indicar("${Previa.tiempo(nuevo)}  (${conSigno(((nuevo - alEmpezar) / 1000).toInt())} s)")
            ponerTiempo()
            principal.postDelayed(this, 16)
        }
    }

    override fun alDeslizar(distancia: Float?) {
        if (distancia == null) {
            val va = destino ?: return
            val sigue = seguira
            dejarDeDeslizar()
            motor?.ir(va)
            motor?.enMarcha = sigue
            return
        }
        val motor = motor?.takeIf { hojaAbierta != null && it.duracion > 0 } ?: return
        this.distancia = distancia
        if (destino != null) return
        alEmpezar = motor.posicion
        destino = alEmpezar
        seguira = motor.enMarcha
        hora = SystemClock.uptimeMillis()
        motor.enMarcha = false
        principal.post(deslizando)
    }

    private fun dejarDeDeslizar() {
        principal.removeCallbacks(deslizando)
        destino = null
    }

    private fun conSigno(segundos: Int) = "${if (segundos < 0) "−" else "+"}${abs(segundos)}"

    // ---- Dedo, ratón y teclado ----

    override fun alTocar(puntero: Puntero) {
        if (puntero == Puntero.RATON && lienzo.actual.esVideo) alternarMarcha() else mostrarControles(arriba.visibility != View.VISIBLE)
    }

    override fun dispatchGenericMotionEvent(evento: MotionEvent): Boolean {
        if (evento.actionMasked == MotionEvent.ACTION_HOVER_MOVE && ::arriba.isInitialized) mostrarControles()
        return super.dispatchGenericMotionEvent(evento)
    }

    override fun dispatchKeyEvent(evento: KeyEvent): Boolean {
        if (!::lienzo.isInitialized) return super.dispatchKeyEvent(evento)
        if (evento.keyCode == KeyEvent.KEYCODE_P && evento.isCtrlPressed) {
            if (evento.action == KeyEvent.ACTION_DOWN && evento.repeatCount == 0) imprimir()
            return true
        }
        if (!esNuestra(evento.keyCode)) return super.dispatchKeyEvent(evento)
        if (evento.action == KeyEvent.ACTION_DOWN) pulsar(evento)
        return true
    }

    private fun esNuestra(tecla: Int) = tecla in TECLAS || tecla in TECLAS_VIDEO && lienzo.actual.esVideo

    private fun pulsar(evento: KeyEvent) {
        val repetida = evento.repeatCount > 0
        when (evento.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (evento.isShiftPressed) alSaltar(-1) else pasar(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (evento.isShiftPressed) alSaltar(1) else pasar(1)
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> pasar(-1)
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT -> pasar(1)
            KeyEvent.KEYCODE_MOVE_HOME -> lienzo.irA(0)
            KeyEvent.KEYCODE_MOVE_END -> lienzo.irA(lienzo.total - 1)
            KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_NUMPAD_ADD -> lienzo.ampliar(LienzoVisor.PASO)
            KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> lienzo.ampliar(1 / LienzoVisor.PASO)
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> lienzo.verEntero()
            KeyEvent.KEYCODE_ESCAPE -> if (repetida) Unit else if (brillo.abierto) brillo.alternar() else finish()
            KeyEvent.KEYCODE_B -> {
                if (!brillo.abierto) brillo.alternar()
                brillo.cambiar(if (evento.isShiftPressed) -10 else 10)
            }
            KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_MEDIA_REWIND -> alSaltar(-1)
            KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> alSaltar(1)
            KeyEvent.KEYCODE_DPAD_UP -> volumen(AudioManager.ADJUST_RAISE)
            KeyEvent.KEYCODE_DPAD_DOWN -> volumen(AudioManager.ADJUST_LOWER)
            KeyEvent.KEYCODE_M -> if (!repetida) alternarSonido()
            KeyEvent.KEYCODE_MEDIA_PLAY -> motor?.enMarcha = true
            KeyEvent.KEYCODE_MEDIA_PAUSE -> motor?.enMarcha = false
            else -> if (!repetida) alternarMarcha()
        }
    }

    private fun volumen(cambio: Int) {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, cambio, AudioManager.FLAG_SHOW_UI)
        barraVolumen.progress = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
    }

    private val sePuedeImprimir get() = Impresion.de(listOfNotNull(lienzo.actual.elemento)) == Impresion.FOTOS && Impresion.disponible(this)

    private fun imprimir() {
        if (!sePuedeImprimir) return
        conArchivo(lienzo.actual) { archivo -> Impresion.empezar(this, listOf(archivo), Impresion.FOTOS) { Aviso.mostrar(this, "No se puede imprimir: $it") } }
    }

    private fun abrirCon() {
        val elemento = lienzo.actual.elemento ?: return
        motor?.enMarcha = false
        apertura.abrir(elemento, peticion.unidad, elegir = true)
    }

    private companion object {
        const val FONDO = 0xB0000000.toInt()
        const val CON_OTRA = "Abrir con otra aplicación"
        const val HASTA_OCULTAR = 3500L
        const val INDICADOR = 800L
        const val HASTA_APUNTAR = 1000L
        const val CADA_RELOJ = 250L
        const val CADA_SALTO = 150L

        /** Segundos que se saltan con el teclado si el doble toque no hace nada. */
        const val SALTO = 10

        /** Cuántos de los descargados se guardan a cada lado mientras el visor está abierto. */
        const val CERCA = 4
        const val FOTOGRAMA = 1280

        /** Android no pinta imágenes de más de 100 MB, a 4 bytes por píxel. */
        const val PIXELES_MAYOR = 24_000_000.0
        const val LADO_MAYOR = 8192

        val TECLAS = setOf(
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END,
            KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_NUMPAD_ADD, KeyEvent.KEYCODE_MINUS,
            KeyEvent.KEYCODE_NUMPAD_SUBTRACT, KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_B,
        )
        val TECLAS_VIDEO = setOf(
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_M,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
        )
    }
}
