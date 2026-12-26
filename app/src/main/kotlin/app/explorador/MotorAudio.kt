package app.explorador

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import java.io.File

/** El reproductor de Google, solo con sonido. No deja constancia de lo que reproduce. */
@OptIn(UnstableApi::class)
class MotorAudio(contexto: Context, private val alCambiar: () -> Unit, private val alAcabar: () -> Unit, private val alFallar: () -> Unit) {
    private val motor: ExoPlayer

    /** El número con el que Android reconoce este sonido, para el ecualizador. */
    val sesion = contexto.getSystemService(AudioManager::class.java).generateAudioSessionId()

    init {
        Log.setLogLevel(Log.LOG_LEVEL_OFF)
        motor = ExoPlayer.Builder(contexto.applicationContext)
            .setUsePlatformDiagnostics(false)
            // Se para si suena una llamada o un vídeo, y al quitar los auriculares.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            // Sigue con la pantalla apagada.
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        motor.audioSessionId = sesion
        motor.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(enMarcha: Boolean) = alCambiar()
            override fun onPlayWhenReadyChanged(enMarcha: Boolean, motivo: Int) = alCambiar()
            override fun onPlaybackStateChanged(estado: Int) {
                alCambiar()
                if (estado == Player.STATE_ENDED) alAcabar()
            }

            override fun onPlayerError(error: PlaybackException) = alFallar()
        })
    }

    var enMarcha: Boolean
        get() = motor.playWhenReady && motor.playbackState != Player.STATE_ENDED
        set(valor) {
            if (valor && motor.playbackState == Player.STATE_ENDED) motor.seekTo(0)
            motor.playWhenReady = valor
        }
    var velocidad: Float
        get() = motor.playbackParameters.speed
        set(valor) = motor.setPlaybackSpeed(valor)
    val posicion get() = motor.currentPosition
    val duracion get() = motor.duration.takeIf { it != C.TIME_UNSET } ?: 0L

    fun abrir(archivo: File, enMarcha: Boolean) {
        motor.setMediaItem(MediaItem.fromUri(Uri.fromFile(archivo)), 0)
        motor.playWhenReady = enMarcha
        motor.prepare()
    }

    fun ir(posicion: Long) = motor.seekTo(posicion)

    fun parar() {
        motor.stop()
        motor.clearMediaItems()
    }

    fun soltar() = motor.release()
}
