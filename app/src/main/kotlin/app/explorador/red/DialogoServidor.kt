package app.explorador.red

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.ScrollView
import app.explorador.Piezas
import app.explorador.R
import app.explorador.Tema

/** Añadir un servidor de la red local, o cambiar los datos de uno. */
object DialogoServidor {
    fun abrir(actividad: Activity, actual: UnidadRed? = null, alGuardar: (UnidadRed) -> Unit = {}) {
        val piezas = Piezas(actividad, Tema.actual(actividad))
        val tema = piezas.tema
        val dp = piezas::dp
        val antes = actual?.servidor
        fun campo(titulo: String, valor: String, variacion: Int = InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) = EditText(actividad).apply {
            hint = titulo
            contentDescription = titulo
            setText(valor)
            inputType = InputType.TYPE_CLASS_TEXT or variacion
            setSingleLine()
        }
        val direccion = campo("Dirección, por ejemplo 192.168.1.20 o nas", antes?.let { listOf(it.direccion, it.compartida).filter(String::isNotEmpty).joinToString("/") }.orEmpty())
        val nombre = campo("Nombre con el que lo verás (opcional)", antes?.nombre.orEmpty())
        val usuario = campo("Usuario (vacío para entrar como invitado)", antes?.usuario.orEmpty())
        val contrasena = campo(if (antes == null) "Contraseña" else "Contraseña (vacía para no cambiarla)", "", InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val mensaje = piezas.texto("La contraseña se guarda cifrada en este dispositivo y solo se envía a ese servidor.", tema.tamanoSecundario, tema.textoSecundario)
            .apply { maxLines = 5 }
        val hallados = piezas.columna()
        val buscando = piezas.texto("Buscando en la red…", tema.tamanoSecundario, tema.textoSecundario).apply { maxLines = 3 }
        val contenido = piezas.columna().apply {
            setPadding(dp(20), dp(8), dp(20), dp(8))
            if (actual == null) {
                addView(buscando)
                addView(hallados, MATCH_PARENT, WRAP_CONTENT)
            }
            listOf(direccion, nombre, usuario, contrasena).forEach { addView(it, MATCH_PARENT, WRAP_CONTENT) }
            addView(mensaje, MATCH_PARENT, WRAP_CONTENT)
        }
        val dialogo = AlertDialog.Builder(actividad)
            .setTitle(if (actual == null) "Servidor de la red local" else antes!!.nombre)
            .setView(ScrollView(actividad).apply { addView(contenido) })
            .setPositiveButton(if (actual == null) "Conectar" else "Guardar", null)
            .setNegativeButton("Cancelar", null)
            .create()
        dialogo.setCanceledOnTouchOutside(false)

        val buscador = if (actual != null) null else Buscador(
            actividad,
            { todos ->
                hallados.removeAllViews()
                todos.forEach { (sitio, suyo) ->
                    hallados.addView(piezas.boton(if (sitio == suyo) sitio else "$suyo ($sitio)", R.drawable.ic_servidor) {
                        direccion.setText(sitio)
                        if (sitio != suyo) nombre.setText(suyo)
                        usuario.requestFocus()
                    }, MATCH_PARENT, WRAP_CONTENT)
                }
            },
            { buscando.text = if (hallados.childCount > 0) "En tu red:" else "No se ha encontrado ninguno. Escribe su dirección." },
        )
        dialogo.setOnDismissListener { buscador?.parar() }
        dialogo.show()
        buscador?.empezar()

        val boton = dialogo.getButton(AlertDialog.BUTTON_POSITIVE)
        // Así el diálogo no se cierra al pulsar, y se puede corregir un dato.
        boton.setOnClickListener {
            val (sitio, compartida) = Servidor.direccion(direccion.text.toString()) ?: run {
                mensaje.text = "Escribe la dirección del servidor."
                return@setOnClickListener
            }
            fun limpio(campo: EditText) = campo.text.toString().trim().replace('\t', ' ')
            val servidor = Servidor(antes?.clave ?: Redes.claveNueva(), limpio(nombre).ifEmpty { sitio }, sitio, compartida, limpio(usuario))
            val nueva = contrasena.text.toString().takeIf { actual == null || it.isNotEmpty() }
            boton.isEnabled = false
            mensaje.text = "Conectando…"
            Redes.probar(servidor, nueva) { fallo ->
                if (actividad.isDestroyed || !dialogo.isShowing) return@probar
                boton.isEnabled = true
                if (fallo != null) {
                    mensaje.text = "No se ha podido entrar: $fallo." +
                        if (compartida.isEmpty()) " Si el servidor no deja ver qué comparte, escribe también la carpeta, como «$sitio/fotos»." else ""
                    mensaje.setTextColor(tema.texto)
                    return@probar
                }
                Redes.guardar(servidor, nueva)
                dialogo.dismiss()
                Redes.unidades.firstOrNull { it.servidor.clave == servidor.clave }?.let(alGuardar)
            }
        }
    }
}
