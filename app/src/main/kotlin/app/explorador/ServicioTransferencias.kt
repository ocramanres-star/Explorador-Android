package app.explorador

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager

/** Mantiene viva la app mientras copia, sube o descarga, aunque no haya ninguna ventana a la vista. */
class ServicioTransferencias : Service() {
    private var bloqueo: PowerManager.WakeLock? = null
    private var ultimoAviso = 0L

    override fun onBind(intencion: Intent?): IBinder? = null

    override fun onStartCommand(intencion: Intent?, marcas: Int, id: Int): Int {
        activo = this
        try {
            startForeground(AVISO, notificacion(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (_: ForegroundServiceStartNotAllowedException) {
            // Agotado el tiempo diario que permite Android.
            stopSelf()
            return START_NOT_STICKY
        }
        if (bloqueo == null) {
            bloqueo = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "explorador:transferencias")
                .apply { acquire(LIMITE) }
        }
        // La operación pudo terminar antes de que arrancase el servicio.
        if (Operaciones.pendientes == 0) stopSelf()
        return START_NOT_STICKY
    }

    /** Android limita estos servicios a unas horas al día: la copia sigue mientras la app esté abierta. */
    override fun onTimeout(id: Int, tipo: Int) = stopSelf()

    override fun onDestroy() {
        if (activo === this) activo = null
        bloqueo?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    private fun refrescar() {
        if (Operaciones.pendientes == 0) return stopSelf()
        val ahora = System.currentTimeMillis()
        if (ahora - ultimoAviso < 1000) return
        ultimoAviso = ahora
        getSystemService(NotificationManager::class.java).notify(AVISO, notificacion())
    }

    private fun notificacion(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CANAL, "Copias y transferencias", NotificationManager.IMPORTANCE_LOW),
        )
        val estado = Operaciones.estado
        val abrir = PendingIntent.getActivity(
            this, 0, Intent(this, TraerVentana::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val porcentaje = if (estado != null && estado.total > 0) (estado.hecho * 100 / estado.total).toInt() else 0
        return Notification.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_documentos)
            .setContentTitle(estado?.titulo ?: "Preparando…")
            .setProgress(100, porcentaje, estado == null || estado.total == 0L)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(abrir)
            .build()
    }

    companion object {
        private const val AVISO = 1
        private const val CANAL = "transferencias"
        private const val LIMITE = 6 * 60 * 60 * 1000L
        private var activo: ServicioTransferencias? = null

        fun iniciar(contexto: Context) {
            // Si Android no lo permite en este momento, la operación sigue igualmente con la app abierta.
            runCatching { contexto.startForegroundService(Intent(contexto, ServicioTransferencias::class.java)) }
        }

        fun actualizar() {
            activo?.refrescar()
        }
    }
}
