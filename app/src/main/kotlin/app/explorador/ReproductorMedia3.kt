package app.explorador

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import java.io.File
import kotlin.math.roundToInt

/** El reproductor de Google, con los códecs del dispositivo. No deja constancia de lo que reproduce. */
@OptIn(UnstableApi::class)
class ReproductorMedia3(contexto: Context, private val oyente: Reproductor.Oyente) : Reproductor {
    private val motor: ExoPlayer
    private val reloj = Handler(Looper.getMainLooper())
    private var pantalla: TextureView? = null
    private var vigia = VigiaVideo()
    private val vigilar = object : Runnable {
        override fun run() {
            val avanza = motor.playWhenReady && !acabado && motor.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                pantalla?.run { isShown && isAvailable } == true
            val imagenes = motor.videoDecoderCounters
            if (vigia.revisar(SystemClock.uptimeMillis(), avanza, motor.currentPosition, imagenes?.queuedInputBufferCount ?: 0, imagenes?.renderedOutputBufferCount ?: 0)) {
                oyente.alFallar(elSonido = false)
            } else {
                reloj.postDelayed(this, VigiaVideo.CADA)
            }
        }
    }

    init {
        // Ni en el registro del sistema, donde podría salir el nombre del archivo…
        Log.setLogLevel(Log.LOG_LEVEL_OFF)
        motor = ExoPlayer.Builder(contexto.applicationContext)
            // … ni en el servicio de Android que reúne datos de cada reproducción.
            .setUsePlatformDiagnostics(false)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        motor.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(medidas: VideoSize) {
                if (medidas.width > 0 && medidas.height > 0) {
                    oyente.alMedir((medidas.width * medidas.pixelWidthHeightRatio).roundToInt(), medidas.height)
                }
            }

            override fun onIsPlayingChanged(enMarcha: Boolean) = oyente.alCambiarMarcha()

            override fun onPlayWhenReadyChanged(enMarcha: Boolean, motivo: Int) = oyente.alCambiarMarcha()

            override fun onPlaybackStateChanged(estado: Int) {
                oyente.alCambiarMarcha()
                if (estado == Player.STATE_ENDED) oyente.alAcabar()
            }

            override fun onTracksChanged(pistas: Tracks) {
                // Lo que supera lo que el códec promete se intenta: si no puede, ya avisará con un error.
                if (pistas.containsType(C.TRACK_TYPE_VIDEO) && !pistas.isTypeSupported(C.TRACK_TYPE_VIDEO, true)) oyente.alFallar(elSonido = false)
                else if (pistas.containsType(C.TRACK_TYPE_AUDIO) && !pistas.isTypeSupported(C.TRACK_TYPE_AUDIO, true)) oyente.alFallar(elSonido = true)
            }

            override fun onPlayerError(error: PlaybackException) = oyente.alFallar(elSonido = false)
        })
    }

    override var enMarcha: Boolean
        get() = motor.playWhenReady && !acabado
        set(valor) {
            if (valor && acabado) motor.seekTo(0)
            motor.playWhenReady = valor
        }
    override var enSilencio: Boolean
        get() = motor.volume == 0f
        set(valor) {
            motor.volume = if (valor) 0f else 1f
        }
    override var velocidad: Float
        get() = motor.playbackParameters.speed
        set(valor) = motor.setPlaybackSpeed(valor)
    override var enBucle: Boolean
        get() = motor.repeatMode == Player.REPEAT_MODE_ONE
        set(valor) {
            motor.repeatMode = if (valor) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        }
    override val posicion get() = motor.currentPosition
    override val duracion get() = motor.duration.takeIf { it != C.TIME_UNSET } ?: 0L
    override val acabado get() = motor.playbackState == Player.STATE_ENDED

    override fun abrir(archivo: File, pantalla: TextureView, desde: Long, enMarcha: Boolean) {
        motor.setVideoTextureView(pantalla)
        motor.setMediaItem(MediaItem.fromUri(Uri.fromFile(archivo)), desde)
        motor.playWhenReady = enMarcha
        motor.prepare()
        this.pantalla = pantalla
        vigia = VigiaVideo()
        reloj.removeCallbacks(vigilar)
        reloj.postDelayed(vigilar, VigiaVideo.CADA)
    }

    override fun ir(posicion: Long, exacto: Boolean) {
        motor.setSeekParameters(if (exacto) SeekParameters.EXACT else SeekParameters.CLOSEST_SYNC)
        motor.seekTo(posicion)
    }

    override fun cerrar() {
        reloj.removeCallbacks(vigilar)
        pantalla = null
        motor.stop()
        motor.clearMediaItems()
        motor.clearVideoSurface()
    }

    override fun soltar() {
        reloj.removeCallbacks(vigilar)
        motor.release()
    }
}
