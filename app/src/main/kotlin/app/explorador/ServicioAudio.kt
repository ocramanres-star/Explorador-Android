package app.explorador

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/** Mantiene la música sin ninguna ventana a la vista, con sus controles en una notificación. */
class ServicioAudio : Service() {
    /** Lo último que se ha visto: el tiempo lo lleva Android por su cuenta. */
    private var visto: Any? = null
    private var delante = false

    override fun onBind(intencion: Intent?): IBinder? = null

    override fun onStartCommand(intencion: Intent?, marcas: Int, id: Int): Int {
        activo = this
        when (intencion?.action) {
            MARCHA -> Audio.enMarcha = !Audio.enMarcha
            ANTERIOR -> Audio.anterior()
            SIGUIENTE -> Audio.siguiente()
            CERRAR -> Audio.cerrar()
        }
        // Lo haya pedido quien lo haya pedido, Android exige la notificación.
        ponerDelante()
        if (!Audio.activo) acabar()
        return START_NOT_STICKY
    }

    private fun ponerDelante() {
        delante = runCatching { startForeground(AVISO, notificacion(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) }.isSuccess
    }

    private fun acabar() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Al quitar la ventana de las aplicaciones recientes, lo que está en pausa se cierra. */
    override fun onTaskRemoved(intencion: Intent?) {
        if (!Audio.enMarcha && MainActivity.abiertas.isEmpty()) Audio.cerrar()
    }

    override fun onDestroy() {
        if (activo === this) activo = null
        super.onDestroy()
    }

    private fun refrescar() {
        if (!Audio.activo) return
        val ahora = listOf(Audio.cola.actual?.numero, Audio.ficha, Audio.enMarcha)
        if (ahora == visto) return
        if (Audio.enMarcha && !delante) ponerDelante() else getSystemService(NotificationManager::class.java).notify(AVISO, notificacion())
        // En pausa se puede quitar deslizándola.
        if (!Audio.enMarcha && delante) {
            stopForeground(STOP_FOREGROUND_DETACH)
            delante = false
        }
        visto = ahora
    }

    private fun notificacion(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CANAL, "Reproductor de audio", NotificationManager.IMPORTANCE_LOW),
        )
        val ficha = Audio.ficha
        val ver = PendingIntent.getActivity(
            this, 0, Intent(this, VentanaAudio::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_musica)
            .setContentTitle(ficha?.titulo ?: "Reproductor de audio")
            .setContentText(ficha?.artista)
            .setLargeIcon(ficha?.portada)
            .setContentIntent(ver)
            .setDeleteIntent(pedir(CERRAR))
            .setOngoing(Audio.enMarcha)
            .setShowWhen(false)
            .addAction(boton(R.drawable.ic_anterior, "Anterior", ANTERIOR))
            .addAction(if (Audio.enMarcha) boton(R.drawable.ic_pausa, "Pausa", MARCHA) else boton(R.drawable.ic_reproducir, "Reproducir", MARCHA))
            .addAction(boton(R.drawable.ic_siguiente, "Siguiente", SIGUIENTE))
            .addAction(boton(R.drawable.ic_cerrar, "Cerrar", CERRAR))
            .setStyle(Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2).apply { Audio.sesion?.let { setMediaSession(it.sessionToken) } })
            .build()
    }

    private fun boton(icono: Int, titulo: String, accion: String) =
        Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icono), titulo, pedir(accion)).build()

    private fun pedir(accion: String): PendingIntent =
        PendingIntent.getForegroundService(this, 0, Intent(this, ServicioAudio::class.java).setAction(accion), PendingIntent.FLAG_IMMUTABLE)

    companion object {
        private const val AVISO = 3
        private const val CANAL = "audio"
        private const val MARCHA = "app.explorador.audio.MARCHA"
        private const val ANTERIOR = "app.explorador.audio.ANTERIOR"
        private const val SIGUIENTE = "app.explorador.audio.SIGUIENTE"
        private const val CERRAR = "app.explorador.audio.CERRAR"
        private var activo: ServicioAudio? = null

        fun iniciar(contexto: Context) {
            if (activo?.delante == true) return
            // Si Android no lo permite en este momento, suena mientras la aplicación esté abierta.
            runCatching { contexto.startForegroundService(Intent(contexto, ServicioAudio::class.java)) }
        }

        fun actualizar() {
            activo?.refrescar()
        }

        fun parar(contexto: Context) {
            activo?.acabar()
            val avisos = contexto.getSystemService(NotificationManager::class.java)
            avisos.cancel(AVISO)
            // Recién puesta la pausa, Android aún cree que la notificación es obligatoria y no la quita: se repite.
            Handler(Looper.getMainLooper()).postDelayed({ if (!Audio.activo) avisos.cancel(AVISO) }, 1000)
        }
    }
}
