package app.explorador.nube

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.ScrollView
import app.explorador.Aviso
import app.explorador.MainActivity
import app.explorador.Piezas
import app.explorador.R
import app.explorador.Tema

/** Añadir una nube de las de rclone. */
object DialogoNube {
    /** Lo último que se escribió, para corregirlo si no se ha podido entrar. No se guarda en ningún sitio. */
    private val escrito = HashMap<TipoNube, Map<String, String>>()

    fun elegir(ventana: MainActivity, alEntrar: (Nube) -> Unit) {
        AlertDialog.Builder(ventana)
            .setTitle("Añadir una nube")
            .setItems(TipoNube.entries.map { it.titulo }.toTypedArray()) { _, cual -> abrir(ventana, TipoNube.entries[cual], alEntrar) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    fun abrir(ventana: MainActivity, tipo: TipoNube, alEntrar: (Nube) -> Unit) {
        val piezas = Piezas(ventana, Tema.actual(ventana))
        val tema = piezas.tema
        val dp = piezas::dp
        val antes = escrito[tipo].orEmpty()
        fun campo(titulo: String, valor: String, secreto: Boolean) = EditText(ventana).apply {
            hint = titulo
            contentDescription = titulo
            setText(valor)
            inputType = InputType.TYPE_CLASS_TEXT or if (secreto) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
        }
        fun parrafo(texto: String) = piezas.texto(texto, tema.tamanoSecundario, tema.textoSecundario).apply {
            maxLines = 20
            setPadding(0, dp(4), 0, dp(4))
        }
        val campos = tipo.campos.associateWith { campo(it.titulo, antes[it.clave].orEmpty(), it.secreto) }
        val nombre = campo("Nombre con el que la verás", antes[NOMBRE] ?: if (tipo == TipoNube.WEBDAV) "" else Nubes.nombrePara(tipo.titulo), secreto = false)
        val mensaje = parrafo(if (tipo.vuelta == null) "Los datos se guardan cifrados en este dispositivo." else "Al pulsar «Conectar» se abre el navegador para que entres en tu cuenta. PiExplorer no ve tu contraseña.")
        val contenido = piezas.columna().apply {
            setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(parrafo(tipo.ayuda))
            tipo.vuelta?.let { vuelta ->
                addView(piezas.boton(vuelta, R.drawable.ic_copiar) {
                    ventana.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Dirección de vuelta", vuelta))
                    Aviso.mostrar(ventana, "Dirección copiada")
                }, MATCH_PARENT, WRAP_CONTENT)
            }
            (campos.values + nombre).forEach { addView(it, MATCH_PARENT, WRAP_CONTENT) }
            addView(mensaje, MATCH_PARENT, WRAP_CONTENT)
        }
        val dialogo = AlertDialog.Builder(ventana)
            .setTitle(tipo.titulo)
            .setView(ScrollView(ventana).apply { addView(contenido) })
            .setPositiveButton("Conectar", null)
            .setNegativeButton("Cancelar", null)
            .create()
        dialogo.setCanceledOnTouchOutside(false)
        dialogo.show()
        // Así no se cierra al pulsar si falta algo.
        dialogo.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val puesto = campos.entries.associate { (campo, vista) -> campo.clave to vista.text.toString() }
            val suyo = nombre.text.toString().trim().replace(Regex("[\\t\\n/\\\\]"), " ")
            tipo.preparar(puesto).onFailure {
                mensaje.text = it.message
                mensaje.setTextColor(tema.texto)
            }.onSuccess { parametros ->
                escrito[tipo] = puesto + (NOMBRE to suyo)
                dialogo.dismiss()
                Nubes.anadir(tipo, suyo.ifEmpty { if (tipo == TipoNube.WEBDAV) "WebDAV" else tipo.titulo }, parametros, { navegar(ventana, it) }) { nube, fallo ->
                    if (nube != null) escrito -= tipo
                    if (ventana.isDestroyed) return@anadir
                    if (nube != null) alEntrar(nube) else if (fallo != null) contar(ventana, tipo.titulo, fallo) { abrir(ventana, tipo, alEntrar) }
                }
            }
        }
    }

    fun volverAEntrar(ventana: MainActivity, nube: Nube): Unit = Nubes.volverAEntrar(nube, { navegar(ventana, it) }) { bien, fallo ->
        if (ventana.isDestroyed) return@volverAEntrar
        if (bien != null) Aviso.mostrar(ventana, "Has vuelto a entrar en ${nube.nombre}")
        else if (fallo != null) contar(ventana, nube.nombre, fallo) { volverAEntrar(ventana, nube) }
    }

    private fun contar(ventana: MainActivity, donde: String, fallo: String, otraVez: () -> Unit) {
        AlertDialog.Builder(ventana)
            .setTitle("No se ha podido entrar en $donde")
            .setMessage("Motivo: ${fallo.trimEnd('.')}.")
            .setPositiveButton("Volver a probar") { _, _ -> otraVez() }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun navegar(ventana: MainActivity, direccion: String) {
        try {
            ventana.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(direccion)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            Aviso.mostrar(ventana, "No hay ningún navegador instalado")
        }
    }

    private const val NOMBRE = "nombre"
}
