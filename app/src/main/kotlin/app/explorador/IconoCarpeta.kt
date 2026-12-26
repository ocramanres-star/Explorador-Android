package app.explorador

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.text.BreakIterator

/** La carpeta de siempre, con el color y el símbolo que se le hayan puesto. */
class IconoCarpeta(contexto: Context, private val aspecto: Aspecto) : Drawable() {
    private val pintura = Paint(Paint.ANTI_ALIAS_FLAG)
    private val delante = aspecto.color ?: NORMAL
    private val detras = mezclar(delante, Color.BLACK, 0.2f)
    private val dibujo = Aspecto.dibujo(aspecto.simbolo)?.let { contexto.getDrawable(it)!!.mutate() }?.apply {
        // Que se distinga sobre cualquier color.
        setTint(if (Color.luminance(delante) > 0.35f) mezclar(delante, Color.BLACK, 0.7f) else Color.WHITE)
    }

    override fun draw(lienzo: Canvas) {
        val lado = minOf(bounds.width(), bounds.height()).toFloat()
        lienzo.save()
        lienzo.translate(bounds.exactCenterX() - lado / 2, bounds.exactCenterY() - lado / 2)
        lienzo.scale(lado / 24, lado / 24)
        pintura.color = detras
        lienzo.drawPath(FONDO, pintura)
        pintura.color = delante
        lienzo.drawPath(FRENTE, pintura)
        if (dibujo != null) {
            // Los dibujos solo admiten medidas enteras: se pinta diez veces mayor.
            lienzo.scale(0.1f, 0.1f)
            dibujo.setBounds(77, 101, 163, 187)
            dibujo.draw(lienzo)
        } else if (aspecto.simbolo != null) {
            pintura.color = if (Color.luminance(delante) > 0.35f) mezclar(delante, Color.BLACK, 0.7f) else Color.WHITE
            pintura.textAlign = Paint.Align.CENTER
            pintura.typeface = Typeface.DEFAULT_BOLD
            pintura.textSize = 8.5f
            val ancho = pintura.measureText(aspecto.simbolo)
            if (ancho > 16) pintura.textSize *= 16 / ancho
            lienzo.drawText(aspecto.simbolo, 12f, 14.5f - (pintura.ascent() + pintura.descent()) / 2, pintura)
        }
        lienzo.restore()
    }

    override fun setAlpha(alfa: Int) = Unit
    override fun setColorFilter(filtro: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        const val NORMAL = 0xFFFFCF57.toInt()

        // Las mismas líneas que ic_carpeta.
        private val FONDO = Path().apply {
            moveTo(4f, 4f); lineTo(10f, 4f); lineTo(12f, 6f); lineTo(20f, 6f)
            arcTo(18f, 6f, 22f, 10f, -90f, 90f, false)
            lineTo(22f, 16f); lineTo(2f, 16f); lineTo(2f, 6f)
            arcTo(2f, 4f, 6f, 8f, 180f, 90f, false)
            close()
        }
        private val FRENTE = Path().apply {
            moveTo(2f, 9f); lineTo(22f, 9f); lineTo(22f, 18f)
            arcTo(18f, 16f, 22f, 20f, 0f, 90f, false)
            lineTo(4f, 20f)
            arcTo(2f, 16f, 6f, 20f, 90f, 90f, false)
            close()
        }

        private fun mezclar(color: Int, otro: Int, parte: Float): Int {
            fun canal(de: (Int) -> Int) = (de(color) * (1 - parte) + de(otro) * parte).toInt()
            return Color.rgb(canal(Color::red), canal(Color::green), canal(Color::blue))
        }

        /** Pone en [vista] la carpeta con su aspecto. */
        fun poner(vista: ImageView, id: String) {
            vista.imageTintList = null
            val suyo = Opciones.aspectos[id]
            if (suyo == null) vista.setImageResource(R.drawable.ic_carpeta) else vista.setImageDrawable(IconoCarpeta(vista.context, suyo))
        }
    }
}

/** Elegir el color y el símbolo de unas carpetas. Cada cambio se ve en la muestra y se aplica al aceptar. */
object DialogoAspecto {
    fun abrir(ventana: MainActivity, piezas: Piezas, carpetas: List<Elemento>) {
        val dp = piezas::dp
        val tema = piezas.tema
        var elegido = Opciones.aspectos[carpetas.first().id] ?: Aspecto()
        val muestra = ImageView(ventana)
        val botones = ArrayList<() -> Unit>()
        lateinit var campo: EditText
        fun pintar() {
            muestra.setImageDrawable(IconoCarpeta(ventana, elegido))
            botones.forEach { it() }
        }
        fun rejilla(cuantos: Int, celdas: List<ImageView>) = piezas.columna().apply {
            celdas.chunked(cuantos).forEach { linea -> addView(piezas.fila().apply { linea.forEach { addView(it, dp(48), dp(48)) } }) }
        }
        fun celda(nombre: String, dibujo: Drawable, puesta: () -> Boolean, alPulsar: () -> Unit) = ImageView(ventana).apply {
            setImageDrawable(dibujo)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = nombre
            tooltipText = nombre
            setOnClickListener { alPulsar(); pintar() }
            botones += {
                isSelected = puesta()
                background = if (puesta()) piezas.fondo(tema.seleccion, radio = 8, conBorde = true) else piezas.pulsable()
            }
        }
        val colores = (listOf<Pair<String, Int?>>("Amarillo, el de siempre" to null) + Aspecto.COLORES).map { (nombre, color) ->
            celda(nombre, IconoCarpeta(ventana, Aspecto(color)), { elegido.color == color }) { elegido = elegido.copy(color = color) }
        }
        fun simbolo(nuevo: String?) {
            elegido = elegido.copy(simbolo = nuevo)
        }
        val simbolos = listOf(celda("Sin símbolo", ventana.getDrawable(R.drawable.ic_cerrar)!!.mutate().apply { setTint(tema.textoSecundario) }, { elegido.simbolo == null }) {
            simbolo(null)
            campo.setText("")
        }) + Aspecto.SIMBOLOS.map { (nombre, clave) ->
            celda(nombre, ventana.getDrawable(Aspecto.dibujo(clave)!!)!!.mutate().apply { setTint(tema.texto) }, { elegido.simbolo == clave }) {
                campo.setText("")
                simbolo(clave)
            }
        }
        campo = EditText(ventana).apply {
            hint = "O escribe un emoji o unas letras"
            contentDescription = hint
            isSingleLine = true
            if (Aspecto.dibujo(elegido.simbolo) == null) setText(elegido.simbolo.orEmpty())
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(texto: CharSequence?, inicio: Int, antes: Int, despues: Int) = Unit
                override fun onTextChanged(texto: CharSequence?, inicio: Int, antes: Int, despues: Int) = Unit
                override fun afterTextChanged(texto: Editable?) {
                    val escrito = texto.toString().trim()
                    if (escrito.isEmpty() && Aspecto.dibujo(elegido.simbolo) != null) return
                    simbolo(corto(escrito).ifEmpty { null })
                    pintar()
                }
            })
        }
        val contenido = piezas.columna().apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(muestra, LinearLayout.LayoutParams(dp(96), dp(96)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            addView(piezas.texto("Color", color = tema.acento))
            addView(rejilla(6, colores))
            addView(piezas.texto("Símbolo", color = tema.acento))
            addView(rejilla(6, simbolos))
            addView(campo, MATCH_PARENT, WRAP_CONTENT)
        }
        pintar()
        AlertDialog.Builder(ventana)
            .setTitle(carpetas.singleOrNull()?.nombre ?: Operaciones.contar(carpetas.size))
            .setView(ScrollView(ventana).apply { addView(contenido) })
            .setPositiveButton("Aceptar") { _, _ -> MainActivity.ponerAspectos(Opciones.aspectos + carpetas.associate { it.id to elegido }) }
            .setNeutralButton("Como siempre") { _, _ -> MainActivity.ponerAspectos(Opciones.aspectos - carpetas.map { it.id }.toSet()) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /** Tres caracteres como mucho. Un emoji puede estar hecho de varios códigos. */
    private fun corto(texto: String): String {
        val partes = BreakIterator.getCharacterInstance().apply { setText(texto) }
        var fin = 0
        repeat(3) { partes.next().takeIf { it != BreakIterator.DONE }?.let { fin = it } }
        return texto.substring(0, fin)
    }
}
