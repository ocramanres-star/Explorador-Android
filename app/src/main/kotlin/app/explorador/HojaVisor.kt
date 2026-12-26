package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

/** Una foto o un vídeo del visor, con su ampliación. */
@SuppressLint("ViewConstructor")
class HojaVisor(contexto: Context, piezas: Piezas) : FrameLayout(contexto) {
    var elemento: Elemento? = null
        private set
    val esVideo get() = elemento?.let { Tipos.familia(it.nombre) == Familia.VIDEO } == true

    /** Cambia con cada archivo: lo que llegue tarde de otro no se enseña. */
    @Volatile var turno = 0
        private set
    val encuadre = Encuadre()

    private val imagen = ImageView(contexto)
    private val contenido = FrameLayout(contexto).apply { addView(imagen, MATCH_PARENT, MATCH_PARENT) }
    private var pantalla: TextureView? = null
    private val texto = piezas.texto().apply {
        maxLines = 6
        gravity = Gravity.CENTER
    }
    private val boton = piezas.boton("") { pulsado?.invoke() }
    private var pulsado: (() -> Unit)? = null
    private val aviso = piezas.columna().apply {
        gravity = Gravity.CENTER
        background = piezas.fondo(0xB0000000.toInt(), radio = 8)
        setPadding(piezas.dp(20), piezas.dp(12), piezas.dp(20), piezas.dp(8))
        addView(texto)
        addView(boton, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        visibility = View.GONE
    }

    private var ancho = 0
    private var alto = 0

    /** Lo que mide de ancho lo que se ha leído, que puede ser menos de lo que tiene la foto. */
    private var leido = 0

    /** Ya se ha pedido con todo el detalle posible. */
    var detallada = false

    /** Al ampliar una foto grande hay que volver a leerla con más detalle. */
    val faltaDetalle get() = !esVideo && !detallada && leido in 1 until ancho && encuadre.escala > 1.2f

    init {
        addView(contenido, MATCH_PARENT, MATCH_PARENT)
        addView(aviso, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
    }

    fun poner(nuevo: Elemento?) {
        turno++
        elemento = nuevo
        contentDescription = nuevo?.nombre
        quitarPantalla()
        (imagen.drawable as? AnimatedImageDrawable)?.stop()
        imagen.setImageDrawable(null)
        ancho = 0
        alto = 0
        leido = 0
        detallada = false
        encuadre.entero()
        avisar(null)
        recolocar()
    }

    /** La foto o, mientras un vídeo no empieza, uno de sus fotogramas. */
    fun mostrar(dibujo: Drawable, ancho: Int, alto: Int) {
        // De un vídeo ya se saben las medidas exactas si ha empezado.
        if (!esVideo || this.ancho == 0) {
            this.ancho = ancho
            this.alto = alto
        }
        leido = dibujo.intrinsicWidth
        imagen.setImageDrawable(dibujo)
        (dibujo as? AnimatedImageDrawable)?.start()
        avisar(null)
        recolocar()
    }

    val conImagen get() = imagen.drawable != null

    fun medir(ancho: Int, alto: Int) {
        this.ancho = ancho
        this.alto = alto
        recolocar()
    }

    /** Donde el reproductor pinta el vídeo, encima de la imagen fija. Hasta el primer fotograma es transparente. */
    fun ponerPantalla(): TextureView = pantalla ?: TextureView(context).also {
        it.isOpaque = false
        pantalla = it
        contenido.addView(it, LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
        recolocar()
    }

    fun quitarPantalla() {
        pantalla?.let(contenido::removeView)
        pantalla = null
    }

    /** Un mensaje en el centro, con algo que se puede hacer; null para quitarlo. */
    fun avisar(mensaje: String?, titulo: String? = null, accion: (() -> Unit)? = null) {
        aviso.visibility = if (mensaje == null) View.GONE else View.VISIBLE
        texto.text = mensaje
        boton.text = titulo
        boton.visibility = if (titulo == null) View.GONE else View.VISIBLE
        pulsado = accion
    }

    fun recolocar() {
        // Una foto pequeña se queda como es; un vídeo siempre llena lo que puede.
        val (w, h) = Encuadre.ajustar(ancho, alto, width, height, ampliar = esVideo)
        encuadre.medir(width, height, w, h)
        imagen.scaleType = if (esVideo || w < ancho || h < alto) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_INSIDE
        pantalla?.run {
            if (layoutParams.width != w || layoutParams.height != h) layoutParams = LayoutParams(w, h, Gravity.CENTER)
        }
        contenido.scaleX = encuadre.escala
        contenido.scaleY = encuadre.escala
        contenido.translationX = encuadre.x
        contenido.translationY = encuadre.y
    }

    override fun onSizeChanged(w: Int, h: Int, antesW: Int, antesH: Int) {
        super.onSizeChanged(w, h, antesW, antesH)
        // Durante la colocación no se puede pedir otra.
        post(::recolocar)
    }
}
