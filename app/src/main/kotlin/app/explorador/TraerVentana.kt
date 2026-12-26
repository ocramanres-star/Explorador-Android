package app.explorador

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** Al tocar la notificación trae al frente la última ventana, en lugar de abrir otra. */
class TraerVentana : Activity() {
    override fun onCreate(guardado: Bundle?) {
        super.onCreate(guardado)
        val ventana = MainActivity.abiertas.lastOrNull { it.encargo == null }
        val tarea = getSystemService(android.app.ActivityManager::class.java).appTasks
            .firstOrNull { it.taskInfo.taskId == ventana?.taskId }
        if (tarea != null) tarea.moveToFront() else startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
