package app.explorador

import android.app.Activity
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/** El reproductor de audio: lo que suena y su cola. Al cerrarla la música sigue, si no se ha elegido otra cosa. */
class VentanaAudio : Activity() {
    private lateinit var piezas: Piezas
    private lateinit var portada: ImageView
    private lateinit var titulo: TextView
    private lateinit var artista: TextView
    private lateinit var tiempo: TextView
    private lateinit var duracion: TextView
    private lateinit var barra: SeekBar
    private lateinit var marcha: ImageButton
    private lateinit var aleatorio: ImageButton
    private lateinit var repetir: ImageButton
    private lateinit var ritmo: Button
    private lateinit var cuantas: TextView
    private lateinit var lista: ListaCola
    private val principal = Handler(Looper.getMainLooper())
    private var moviendo = false
    private val refrescar = ::mostrar
    private val reloj = object : Runnable {
        override fun run() {
            ponerTiempo()
            principal.postDelayed(this, 500)
        }
    }

    override fun onCreate(guardado: Bundle?) {
        super.onCreate(guardado)
        Opciones.iniciar(this)
        // Desde la notificación de algo que ya no suena.
        if (!Audio.activo) return finish()
        abierta?.takeIf { it !== this }?.finish()
        abierta = this
        volumeControlStream = AudioManager.STREAM_MUSIC
        piezas = Piezas(this, Tema.actual(this))
        montar()
        Audio.oyentes += refrescar
    }

    override fun onStart() {
        super.onStart()
        if (Audio.activo) principal.post(reloj)
    }

    override fun onStop() {
        super.onStop()
        principal.removeCallbacks(reloj)
    }

    override fun onDestroy() {
        super.onDestroy()
        Audio.oyentes -= refrescar
        if (abierta !== this) return
        abierta = null
        if (isFinishing && !Opciones.audioSigue) Audio.cerrar()
    }

    override fun onConfigurationChanged(nueva: Configuration) {
        super.onConfigurationChanged(nueva)
        if (::piezas.isInitialized) montar()
    }

    private fun montar() {
        val tema = piezas.tema
        val dp = piezas::dp
        // En una ventana ancha, la cola al lado.
        val ancha = resources.configuration.screenWidthDp >= ANCHA
        val baja = resources.configuration.screenHeightDp < BAJA
        portada = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Portada"
        }
        titulo = piezas.texto(tamano = tema.tamanoTexto * 1.4f).apply { gravity = Gravity.CENTER; maxLines = 2 }
        artista = piezas.texto(color = tema.textoSecundario).apply { gravity = Gravity.CENTER }
        tiempo = piezas.texto(tamano = tema.tamanoSecundario, color = tema.textoSecundario)
        duracion = piezas.texto(tamano = tema.tamanoSecundario, color = tema.textoSecundario)
        barra = SeekBar(this).apply {
            contentDescription = "Tiempo"
            isFocusable = false
            progressTintList = ColorStateList.valueOf(tema.acento)
            thumbTintList = ColorStateList.valueOf(tema.acento)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(barra: SeekBar, valor: Int, porUsuario: Boolean) {
                    if (porUsuario) tiempo.text = Previa.tiempo(valor.toLong())
                }

                override fun onStartTrackingTouch(barra: SeekBar) { moviendo = true }
                override fun onStopTrackingTouch(barra: SeekBar) {
                    moviendo = false
                    Audio.ir(barra.progress.toLong())
                }
            })
        }
        marcha = piezas.botonIcono(R.drawable.ic_reproducir, "Reproducir") { Audio.enMarcha = !Audio.enMarcha }
        piezas.medir(marcha, 36, 64, 64)
        aleatorio = piezas.botonIcono(R.drawable.ic_aleatorio, "Orden aleatorio") { Audio.aleatorio(!Opciones.audioAleatorio) }
        repetir = piezas.botonIcono(R.drawable.ic_bucle, "Repetir") {
            val nuevo = Opciones.audioRepetir.siguiente
            Audio.repetir(nuevo)
            Aviso.mostrar(this, nuevo.titulo)
        }
        ritmo = piezas.boton("1×") { ancla ->
            menu(ancla) { opciones(this, 1, Velocidades.todas, Audio.velocidad, Velocidades::nombre) { Audio.velocidad = it } }
        }.apply { setTextColor(tema.texto) }
        val anterior = piezas.botonIcono(R.drawable.ic_anterior, "Anterior") { Audio.anterior() }.also { piezas.medir(it, 28, 56, 56) }
        val siguiente = piezas.botonIcono(R.drawable.ic_siguiente, "Siguiente") { Audio.siguiente() }.also { piezas.medir(it, 28, 56, 56) }

        val cabecera = piezas.fila().apply {
            addView(piezas.botonIcono(R.drawable.ic_atras, "Volver") { finish() }, dp(48), dp(48))
            addView(piezas.texto(TITULO), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
            addView(piezas.boton("Parar y cerrar") {
                Audio.cerrar()
                finish()
            })
        }
        val filaTiempo = piezas.fila().apply {
            addView(tiempo)
            addView(barra, LinearLayout.LayoutParams(0, dp(44), 1f))
            addView(duracion)
        }
        val botones = piezas.fila().apply {
            gravity = Gravity.CENTER
            listOf(aleatorio, anterior, marcha, siguiente, repetir).forEach { addView(it) }
        }
        val suena = piezas.columna().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            // Sin sitio para la portada, se queda lo que hace falta.
            if (ancha || !baja) addView(portada, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { bottomMargin = dp(12) })
            addView(titulo, MATCH_PARENT, WRAP_CONTENT)
            addView(artista, MATCH_PARENT, WRAP_CONTENT)
            addView(filaTiempo, MATCH_PARENT, WRAP_CONTENT)
            addView(botones, MATCH_PARENT, WRAP_CONTENT)
            addView(piezas.fila().apply {
                gravity = Gravity.CENTER
                addView(ritmo)
                addView(piezas.boton("Ecualizador") { DialogoEcualizador.abrir(this@VentanaAudio, piezas) }.apply { setTextColor(tema.texto) })
            })
        }
        cuantas = piezas.texto(color = tema.textoSecundario)
        lista = ListaCola(this, piezas)
        val cola = piezas.columna().apply {
            setBackgroundColor(tema.fondoLista)
            addView(piezas.fila().apply {
                setPadding(dp(12), 0, dp(4), 0)
                addView(cuantas, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(piezas.boton("Vaciar la cola") {
                    Audio.cola.canciones.filter { it !== Audio.cola.actual }.let(Audio::quitarVarias)
                })
            }, MATCH_PARENT, WRAP_CONTENT)
            addView(piezas.linea(), MATCH_PARENT, dp(1))
            addView(lista, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        val centro = Horizontal(this).apply {
            orientation = if (ancha) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            fun parte(peso: Float) = if (ancha) LinearLayout.LayoutParams(0, MATCH_PARENT, peso) else LinearLayout.LayoutParams(MATCH_PARENT, 0, peso)
            addView(suena, if (!ancha && baja) LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT) else parte(1.2f))
            addView(cola, parte(1f))
        }
        val raiz = piezas.columna().apply {
            setBackgroundColor(tema.fondoPanel)
            addView(cabecera, MATCH_PARENT, WRAP_CONTENT)
            addView(piezas.linea(), MATCH_PARENT, dp(1))
            addView(centro, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            setOnApplyWindowInsetsListener { vista, margenes ->
                val m = margenes.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.captionBar())
                vista.setPadding(m.left, m.top, m.right, m.bottom)
                WindowInsets.CONSUMED
            }
        }
        setContentView(raiz)
        val claras = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.decorView.post { window.insetsController?.setSystemBarsAppearance(if (tema.oscuro) 0 else claras, claras) }
        mostrar()
    }

    private fun mostrar() {
        if (!Audio.activo) return finish()
        val ficha = Audio.ficha
        titulo.text = ficha?.titulo
        artista.text = Audio.trayendo?.let { "Descargando: $it %" } ?: listOfNotNull(ficha?.artista, ficha?.album).joinToString(" · ")
        if (ficha?.portada != null) {
            portada.imageTintList = null
            portada.setPadding(0, 0, 0, 0)
            portada.setImageBitmap(ficha.portada)
        } else {
            portada.setImageResource(R.drawable.ic_musica)
            portada.imageTintList = ColorStateList.valueOf(piezas.tema.textoSecundario)
            piezas.dp(32).let { portada.setPadding(it, it, it, it) }
        }
        val suena = Audio.enMarcha
        marcha.setImageResource(if (suena) R.drawable.ic_pausa else R.drawable.ic_reproducir)
        marcha.contentDescription = if (suena) "Pausa" else "Reproducir"
        marcha.tooltipText = marcha.contentDescription
        marcar(aleatorio, Opciones.audioAleatorio)
        marcar(repetir, Opciones.audioRepetir != Repetir.NO)
        repetir.setImageResource(if (Opciones.audioRepetir == Repetir.UNA) R.drawable.ic_repetir_una else R.drawable.ic_bucle)
        repetir.contentDescription = Opciones.audioRepetir.titulo
        repetir.tooltipText = Opciones.audioRepetir.titulo
        ritmo.text = Velocidades.nombre(Audio.velocidad)
        ritmo.contentDescription = "Velocidad: ${ritmo.text}"
        val cola = Audio.cola
        cuantas.text = "Cola: ${cola.indice + 1} de ${cola.canciones.size}"
        lista.mostrar(cola)
        ponerTiempo()
    }

    private fun marcar(boton: ImageButton, activado: Boolean) {
        boton.background = piezas.pulsable(activado)
        boton.stateDescription = if (activado) "Activado" else null
    }

    private fun ponerTiempo() {
        val total = Audio.duracion
        duracion.text = Previa.tiempo(total)
        if (moviendo) return
        barra.max = total.toInt().coerceAtLeast(1)
        barra.progress = Audio.posicion.toInt()
        tiempo.text = Previa.tiempo(Audio.posicion)
    }

    override fun dispatchKeyEvent(evento: KeyEvent): Boolean {
        val accion: () -> Unit = when (evento.keyCode) {
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_K -> ({ Audio.enMarcha = !Audio.enMarcha })
            KeyEvent.KEYCODE_DPAD_LEFT -> if (evento.isShiftPressed) ({ Audio.ir(Audio.posicion - Audio.SALTO) }) else ({ Audio.anterior() })
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (evento.isShiftPressed) ({ Audio.ir(Audio.posicion + Audio.SALTO) }) else ({ Audio.siguiente() })
            KeyEvent.KEYCODE_ESCAPE -> ::finish
            else -> return super.dispatchKeyEvent(evento)
        }
        if (evento.action == KeyEvent.ACTION_DOWN && (evento.repeatCount == 0 || evento.isShiftPressed)) accion()
        return true
    }

    companion object {
        const val TITULO = "Reproductor de audio"
        private const val ANCHA = 640
        private const val BAJA = 480

        /** La única que hay, si está abierta. */
        var abierta: VentanaAudio? = null
            private set
    }
}
