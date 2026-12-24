package app.explorador.mega

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.text.format.Formatter
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import app.explorador.dp

/** Entrar en MEGA y ver la cuenta conectada. */
object DialogoMega {
    fun entrar(actividad: Activity, alEntrar: () -> Unit) {
        val correo = campo(
            actividad, "Correo", InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, View.AUTOFILL_HINT_EMAIL_ADDRESS,
        )
        val clave = campo(actividad, "Contraseña", InputType.TYPE_TEXT_VARIATION_PASSWORD, View.AUTOFILL_HINT_PASSWORD)
        val codigo = campo(actividad, "Código de 6 cifras", 0, "2faAppOTPCode").apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            visibility = View.GONE
        }
        val mensaje = TextView(actividad).apply {
            text = "La contraseña solo se usa para entrar y no se guarda. La sesión queda cifrada en la tablet."
        }
        val contenido = LinearLayout(actividad).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(actividad.dp(24), actividad.dp(8), actividad.dp(24), 0)
            listOf(correo, clave, codigo, mensaje).forEach(::addView)
        }
        val dialogo = AlertDialog.Builder(actividad)
            .setTitle("Conectar con MEGA")
            .setView(contenido)
            .setPositiveButton("Entrar", null)
            .setNegativeButton("Cancelar", null)
            .create()
        dialogo.setCanceledOnTouchOutside(false)
        dialogo.show()

        val boton = dialogo.getButton(AlertDialog.BUTTON_POSITIVE)
        // Así el diálogo no se cierra al pulsar, y se puede corregir un dato.
        boton.setOnClickListener {
            val conCodigo = codigo.visibility == View.VISIBLE
            if (correo.text.isBlank() || clave.text.isEmpty() || (conCodigo && codigo.text.isBlank())) {
                mensaje.text = "Rellena todos los datos."
                return@setOnClickListener
            }
            boton.isEnabled = false
            mensaje.text = "Entrando…"
            Mega.entrar(
                correo.text.toString().trim(), clave.text.toString(), codigo.text.toString().trim().takeIf { conCodigo },
            ) { rechazo ->
                if (rechazo == null) {
                    if (!actividad.isDestroyed) {
                        dialogo.dismiss()
                        alEntrar()
                    }
                    return@entrar
                }
                boton.isEnabled = true
                mensaje.text = rechazo.mensaje
                if (rechazo == Mega.Rechazo.FALTA_CODIGO || rechazo == Mega.Rechazo.CODIGO) {
                    codigo.visibility = View.VISIBLE
                    codigo.text.clear()
                    codigo.requestFocus()
                }
            }
        }
    }

    fun cuenta(actividad: Activity) {
        val detalle = when (val estado = Mega.estado) {
            is Mega.Estado.Conectada -> estado.correo
            is Mega.Estado.Conectando -> estado.detalle
            is Mega.Estado.Fallo -> "Sin conexión: ${estado.motivo}"
            is Mega.Estado.Desconectada -> return
        }
        val espacio = Mega.espacio?.let {
            fun tamano(bytes: Long) = Formatter.formatShortFileSize(actividad, bytes)
            "\n${tamano(it.usado)} usados de ${tamano(it.total)}"
        }.orEmpty()
        AlertDialog.Builder(actividad)
            .setTitle("Cuenta de MEGA")
            .setMessage(detalle + espacio)
            .setPositiveButton("Aceptar", null)
            .setNeutralButton("Licencias") { _, _ -> licencias(actividad) }
            .setNegativeButton("Cerrar sesión") { _, _ -> Mega.salir() }
            .show()
    }

    /** Las licencias del SDK y de sus componentes piden incluir su aviso en la app. */
    private fun licencias(actividad: Activity) {
        val avisos = actividad.assets.list("").orEmpty().filter { it.endsWith(".txt") }.sorted()
        AlertDialog.Builder(actividad)
            .setTitle("Componentes de otros autores")
            .setItems(avisos.map { it.removeSuffix(".txt") }.toTypedArray()) { _, cual ->
                AlertDialog.Builder(actividad)
                    .setTitle(avisos[cual].removeSuffix(".txt"))
                    .setMessage(actividad.assets.open(avisos[cual]).bufferedReader().use { it.readText() })
                    .setPositiveButton("Cerrar", null)
                    .show()
            }
            .setPositiveButton("Cerrar", null)
            .show()
    }

    private fun campo(actividad: Activity, titulo: String, variacion: Int, autorrelleno: String) = EditText(actividad).apply {
        hint = titulo
        inputType = InputType.TYPE_CLASS_TEXT or variacion
        setAutofillHints(autorrelleno)
        setSingleLine()
    }
}
