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
    private var ultimaSituacion: Any? = null

    override fun onBind(intencion: Intent?): IBinder? = null

    override fun onStartCommand(intencion: Intent?, marcas: Int, id: Int): Int {
        activo = this
        when (intencion?.action) {
            PAUSAR -> actual()?.let { it.pausar(!it.enPausa) }
            CANCELAR -> actual()?.cancelar()
        }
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
        if (actual() == null) stopSelf()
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
        val tarea = actual() ?: return stopSelf()
        val ahora = System.currentTimeMillis()
        // Pausar o preguntar algo se tiene que ver enseguida; el avance puede esperar.
        val situacion = Triple(tarea, tarea.enPausa, tarea.pregunta)
        if (ahora - ultimoAviso < 1000 && situacion == ultimaSituacion) return
        ultimoAviso = ahora
        ultimaSituacion = situacion
        getSystemService(NotificationManager::class.java).notify(AVISO, notificacion())
    }

    private fun notificacion(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CANAL, "Copias y transferencias", NotificationManager.IMPORTANCE_LOW),
        )
        val tarea = actual()
        val abrir = PendingIntent.getActivity(
            this, 0, Intent(this, TraerVentana::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val texto = when {
            tarea == null -> null
            tarea.pregunta != null -> "Necesita que elijas qué hacer con «${tarea.pregunta?.conflicto?.origen?.nombre}»"
            tarea.enPausa -> "En pausa"
            else -> tarea.porcentaje?.let { "$it %" }
        }
        val aviso = Notification.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_documentos)
            .setContentTitle(tarea?.titulo ?: "Preparando…")
            .setContentText(texto)
            .setProgress(100, tarea?.porcentaje ?: 0, tarea?.porcentaje == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(abrir)
        if (tarea != null) {
            aviso.addAction(boton(if (tarea.enPausa) "Reanudar" else "Pausar", PAUSAR))
            aviso.addAction(boton("Cancelar", CANCELAR))
        }
        return aviso.build()
    }

    private fun boton(titulo: String, accion: String): Notification.Action {
        val pedir = Intent(this, ServicioTransferencias::class.java).setAction(accion)
        return Notification.Action.Builder(null, titulo, PendingIntent.getService(this, 0, pedir, PendingIntent.FLAG_IMMUTABLE)).build()
    }

    private fun actual() = Operaciones.tareas.firstOrNull { it.conDatos }

    companion object {
        private const val AVISO = 1
        private const val CANAL = "transferencias"
        private const val AVISO_PENDIENTES = 2
        private const val CANAL_PENDIENTES = "pendientes"
        private const val PAUSAR = "app.explorador.PAUSAR"
        private const val CANCELAR = "app.explorador.CANCELAR"
        private const val LIMITE = 6 * 60 * 60 * 1000L
        private var activo: ServicioTransferencias? = null

        fun iniciar(contexto: Context) {
            // Si Android no lo permite en este momento, la operación sigue igualmente con la app abierta.
            runCatching { contexto.startForegroundService(Intent(contexto, ServicioTransferencias::class.java)) }
        }

        fun actualizar() {
            activo?.refrescar()
        }

        /** Sin ninguna ventana a la vista, lo que ha fallado se dice en una notificación. */
        fun avisarPendientes(contexto: Context) {
            val avisos = contexto.getSystemService(NotificationManager::class.java)
            val ultima = Pendientes.lista.lastOrNull() ?: return avisos.cancel(AVISO_PENDIENTES)
            if (MainActivity.visibles.isNotEmpty()) return
            avisos.createNotificationChannel(NotificationChannel(CANAL_PENDIENTES, "Copias que han fallado", NotificationManager.IMPORTANCE_DEFAULT))
            val abrir = PendingIntent.getActivity(contexto, 0, Intent(contexto, TraerVentana::class.java), PendingIntent.FLAG_IMMUTABLE)
            avisos.notify(
                AVISO_PENDIENTES,
                Notification.Builder(contexto, CANAL_PENDIENTES)
                    .setSmallIcon(R.drawable.ic_documentos)
                    .setContentTitle(ultima.titulo)
                    .setContentText("${ultima.motivo ?: "Se interrumpió"}. Toca para reintentarlo.")
                    .setAutoCancel(true)
                    .setContentIntent(abrir)
                    .build(),
            )
        }
    }
}
