package app.explorador

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.MediaMetadataRetriever
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/** Lo que se sabe de una canción por lo que lleva dentro. */
class Ficha(val titulo: String, val artista: String?, val album: String?, val portada: Bitmap?)

/**
 * La música que suena, una sola para toda la aplicación: sigue aunque se cierren las ventanas. Solo se usa desde el
 * hilo principal. La cola está en la memoria y desaparece al cerrarla.
 */
object Audio {
    private val principal = Handler(Looper.getMainLooper())
    private val lector = Executors.newSingleThreadExecutor()
    private val numeros = AtomicLong()
    private lateinit var contexto: Context
    private var motor: MotorAudio? = null
    /** Nulo si no suena nada o el dispositivo no tiene. */
    var ecualizador: Ecualizador? = null
        private set
    var sesion: MediaSession? = null
        private set

    var cola = Cola.VACIA
        private set
    var ficha: Ficha? = null
        private set

    /** Mientras se trae de la nube o de un ZIP. */
    var trayendo: Int? = null
        private set
    private var turno = 0

    /** Al fallar varias seguidas se para, en vez de recorrer toda la cola. */
    private var fallosSeguidos = 0
    val oyentes = LinkedHashSet<() -> Unit>()
    var velocidad = 1f
        set(valor) {
            field = valor
            motor?.velocidad = valor
            avisar()
        }

    var enMarcha: Boolean
        get() = motor?.enMarcha == true || trayendo != null && arrancar
        set(valor) {
            if (cola.vacia) return
            arrancar = valor
            motor?.enMarcha = valor
            if (valor) ServicioAudio.iniciar(contexto)
            avisar()
        }

    /** Si la que se está trayendo empezará al llegar. */
    private var arrancar = false
    val posicion get() = motor?.posicion ?: 0L
    val duracion get() = motor?.duracion ?: 0L
    val activo get() = !cola.vacia

    fun puede(elemento: Elemento) = !elemento.esCarpeta && Tipos.familia(elemento.nombre) == Familia.AUDIO

    fun canciones(elementos: List<Elemento>, unidad: Unidad) = elementos.filter(::puede).map { Cancion(numeros.incrementAndGet(), it, unidad) }

    fun iniciar(contexto: Context) {
        this.contexto = contexto.applicationContext
    }

    /** Empieza una cola nueva. */
    fun poner(canciones: List<Cancion>, indice: Int) {
        cola = Cola.de(canciones, indice)
        if (Opciones.audioAleatorio) cola = cola.mezclar()
        fallosSeguidos = 0
        sonar()
    }

    fun anadir(canciones: List<Cancion>, aContinuacion: Boolean) {
        val empieza = cola.vacia
        cola = cola.anadir(canciones, aContinuacion)
        if (empieza && activo) sonar() else avisar()
    }

    fun siguiente() = pasar(cola.siguiente(sinUna))

    /** Como en todos los reproductores: si ya ha empezado, primero vuelve al principio. */
    fun anterior() {
        val otra = cola.anterior(sinUna)
        if (posicion > VOLVER || otra == null) ir(0) else pasar(otra)
    }

    /** Al pasar a mano, repetir una canción no impide ir a otra. */
    private val sinUna get() = Opciones.audioRepetir.let { if (it == Repetir.UNA) Repetir.NO else it }

    private fun pasar(otra: Cola?) {
        cola = otra ?: return
        fallosSeguidos = 0
        sonar(enMarcha)
    }

    fun irA(cancion: Cancion) {
        cola = cola.ir(cancion.numero)
        fallosSeguidos = 0
        sonar()
    }

    fun ir(posicion: Long) {
        motor?.ir(posicion.coerceIn(0, maxOf(duracion, 0)))
        avisar()
    }

    fun quitar(cancion: Cancion) {
        val sonaba = cola.actual
        cola = cola.quitar(cancion.numero)
        when {
            cola.vacia -> cerrar()
            cola.actual !== sonaba -> sonar(enMarcha)
            else -> avisar()
        }
    }

    /** Sin contar la que suena. */
    fun quitarVarias(canciones: List<Cancion>) {
        cola = canciones.filter { it !== cola.actual }.fold(cola) { quedan, cancion -> quedan.quitar(cancion.numero) }
        avisar()
    }

    fun mover(cancion: Cancion, sitio: Int) {
        cola = cola.mover(cancion.numero, sitio)
        avisar()
    }

    fun aleatorio(valor: Boolean) {
        Opciones.audioAleatorio = valor
        cola = if (valor) cola.mezclar() else cola.ordenar()
        avisar()
    }

    fun repetir(valor: Repetir) {
        Opciones.audioRepetir = valor
        avisar()
    }

    /** Se para y se olvida la cola. */
    fun cerrar() {
        turno++
        cola = Cola.VACIA
        ficha = null
        trayendo = null
        arrancar = false
        ecualizador?.soltar()
        ecualizador = null
        motor?.soltar()
        motor = null
        sesion?.release()
        sesion = null
        ServicioAudio.parar(contexto)
        avisar()
    }

    private fun sonar(enMarcha: Boolean = true) {
        val cancion = cola.actual ?: return
        val mio = ++turno
        arrancar = enMarcha
        ficha = Ficha(Tipos.nombreVisible(cancion.elemento, conExtension = false), null, null, null)
        val motor = motor ?: MotorAudio(contexto, ::avisar, ::alAcabar, ::alFallar).also {
            it.velocidad = velocidad
            motor = it
            ecualizador = Ecualizador.para(it.sesion)?.apply { aplicar() }
        }
        motor.parar()
        if (sesion == null) sesion = hacerSesion()
        val nube = cancion.unidad as? UnidadDescargable
        trayendo = if (nube == null) null else 0
        ServicioAudio.iniciar(contexto)
        avisar()
        lector.execute {
            if (mio != turno) return@execute
            val archivo = runCatching { if (nube == null) File(cancion.elemento.id) else traer(cancion.elemento, nube, mio) }
            principal.post {
                if (mio != turno) return@post
                trayendo = null
                archivo.onSuccess { motor.abrir(it, arrancar) }.onFailure { alFallar() }
                avisar()
            }
            archivo.onSuccess { leida ->
                val nueva = runCatching { leer(leida, cancion.elemento) }.getOrNull() ?: return@onSuccess
                principal.post {
                    if (mio != turno) return@post
                    ficha = nueva
                    avisar()
                }
            }
        }
    }

    private fun traer(elemento: Elemento, nube: UnidadDescargable, mio: Int): File {
        // Con la pantalla apagada, Android pararía la descarga.
        val despierto = contexto.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "explorador:audio")
        despierto.acquire(5 * 60 * 1000L)
        try {
            return CopiaTemporal.traer(
                contexto, elemento, nube,
                object : Control {
                    private var ultimo = -1
                    override val cancelado get() = mio != turno
                    override fun avance(bytes: Long) {
                        val parte = if (elemento.tamano > 0) (bytes * 100 / elemento.tamano).toInt() else return
                        if (parte == ultimo) return
                        ultimo = parte
                        principal.post {
                            if (mio != turno || trayendo == null) return@post
                            trayendo = parte
                            avisar()
                        }
                    }
                },
            )
        } finally {
            if (despierto.isHeld) despierto.release()
        }
    }

    private fun leer(archivo: File, elemento: Elemento): Ficha = MediaMetadataRetriever().use { datos ->
        datos.setDataSource(archivo.path)
        fun campo(cual: Int) = datos.extractMetadata(cual)?.trim()?.takeIf { it.isNotEmpty() }
        val portada = datos.embeddedPicture?.let { bytes ->
            val medidas = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, medidas)
            val reduccion = (maxOf(medidas.outWidth, medidas.outHeight) / LADO_PORTADA).coerceAtLeast(1)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = reduccion })
        }
        Ficha(
            campo(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: Tipos.nombreVisible(elemento, conExtension = false),
            campo(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: campo(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
            campo(MediaMetadataRetriever.METADATA_KEY_ALBUM), portada,
        )
    }

    private fun alAcabar() {
        fallosSeguidos = 0
        val otra = if (Opciones.audioRepetir == Repetir.UNA) cola else cola.siguiente(Opciones.audioRepetir)
        if (otra == null) {
            arrancar = false
            return avisar()
        }
        cola = otra
        sonar()
    }

    /** Se salta la que no se puede oír. */
    private fun alFallar() {
        val nombre = cola.actual?.elemento?.nombre
        VentanaAudio.abierta?.let { Aviso.mostrar(it, "No se puede reproducir «$nombre»") }
        fallosSeguidos++
        val otra = cola.siguiente(Repetir.NO)
        if (otra == null || fallosSeguidos >= MAXIMO_FALLOS) {
            arrancar = false
            motor?.enMarcha = false
            return avisar()
        }
        cola = otra
        sonar(arrancar)
    }

    // ---- Los controles de Android: notificación, pantalla de bloqueo, auriculares y teclas ----

    private fun hacerSesion() = MediaSession(contexto, "PiExplorer").apply {
        setCallback(
            object : MediaSession.Callback() {
                override fun onPlay() { enMarcha = true }
                override fun onPause() { enMarcha = false }
                override fun onStop() = cerrar()
                override fun onSkipToNext() = siguiente()
                override fun onSkipToPrevious() = anterior()
                override fun onSeekTo(posicion: Long) = ir(posicion)
                override fun onFastForward() = ir(posicion + SALTO)
                override fun onRewind() = ir(posicion - SALTO)
            },
            principal,
        )
        isActive = true
    }

    private fun avisar() {
        sesion?.let { sesion ->
            val ficha = ficha
            sesion.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, ficha?.titulo)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, ficha?.artista)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, ficha?.album)
                    .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, ficha?.portada)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, duracion)
                    .build(),
            )
            val estado = when {
                trayendo != null -> PlaybackState.STATE_BUFFERING
                enMarcha -> PlaybackState.STATE_PLAYING
                else -> PlaybackState.STATE_PAUSED
            }
            sesion.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO or
                            PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND,
                    )
                    .setState(estado, posicion, velocidad)
                    .build(),
            )
        }
        ServicioAudio.actualizar()
        oyentes.toList().forEach { it() }
    }

    const val SALTO = 10_000L
    private const val VOLVER = 3000L
    private const val LADO_PORTADA = 800
    private const val MAXIMO_FALLOS = 5

    /** Abre la ventana del reproductor. */
    fun ver(desde: Context) {
        val ver = Intent(desde, VentanaAudio::class.java)
        if (Opciones.visorAparte || desde !is android.app.Activity) ver.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Solo hay una: si estaba abierta en otro sitio, se cierra allí.
        VentanaAudio.abierta?.finish()
        desde.startActivity(ver)
    }
}
