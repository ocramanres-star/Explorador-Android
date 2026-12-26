package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.widget.ImageView
import android.widget.TextView

/** Lo que suena, en la parte de abajo de cada ventana. Al tocarla se abre el reproductor. */
@SuppressLint("ViewConstructor")
class BarraAudio(contexto: Context, private val piezas: Piezas) : Horizontal(contexto) {
    private val portada = ImageView(contexto).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val titulo: TextView = piezas.texto()
    private val artista: TextView = piezas.texto(tamano = piezas.tema.tamanoSecundario, color = piezas.tema.textoSecundario)
    private val marcha = piezas.botonIcono(R.drawable.ic_reproducir, "Reproducir la música") { Audio.enMarcha = !Audio.enMarcha }
    private var vista: Ficha? = null

    init {
        gravity = android.view.Gravity.CENTER_VERTICAL
        setBackgroundColor(piezas.tema.fondoPanel)
        contentDescription = VentanaAudio.TITULO
        setPadding(piezas.dp(12), piezas.dp(2), piezas.dp(4), piezas.dp(2))
        addView(portada, piezas.dp(36), piezas.dp(36))
        val textos = piezas.columna().apply {
            setPadding(piezas.dp(12), 0, piezas.dp(8), 0)
            addView(titulo)
            addView(artista)
        }
        addView(textos, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(marcha)
        addView(piezas.botonIcono(R.drawable.ic_siguiente, "Canción siguiente") { Audio.siguiente() })
        addView(piezas.botonIcono(R.drawable.ic_cerrar, "Parar la música") { Audio.cerrar() })
        setOnClickListener { Audio.ver(context) }
        visibility = View.GONE
        mostrar()
    }

    fun mostrar() {
        visibility = if (Audio.activo) View.VISIBLE else View.GONE
        if (!Audio.activo) return
        val ficha = Audio.ficha
        titulo.text = ficha?.titulo
        artista.text = Audio.trayendo?.let { "Descargando: $it %" } ?: ficha?.artista
        artista.visibility = if (artista.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        if (ficha !== vista) {
            vista = ficha
            if (ficha?.portada != null) {
                portada.imageTintList = null
                portada.setImageBitmap(ficha.portada)
            } else with(piezas) { portada.tenir(R.drawable.ic_musica, tema.textoSecundario) }
        }
        val suena = Audio.enMarcha
        marcha.setImageResource(if (suena) R.drawable.ic_pausa else R.drawable.ic_reproducir)
        marcha.contentDescription = if (suena) "Parar un momento la música" else "Reproducir la música"
    }
}
