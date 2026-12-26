package app.explorador

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import kotlin.math.ln
import kotlin.math.roundToInt

/** Cuánto sube o baja cada frecuencia, en centésimas de decibelio. Entre dos puntos, lo que toque. */
data class Curva(val puntos: Map<Int, Int>) {
    fun en(hercios: Int): Int {
        val orden = puntos.toSortedMap().entries.toList()
        val despues = orden.firstOrNull { it.key >= hercios } ?: return orden.lastOrNull()?.value ?: 0
        val antes = orden.lastOrNull { it.key <= hercios } ?: return despues.value
        if (antes.key == despues.key) return antes.value
        // El oído separa las frecuencias por proporción, no por diferencia.
        val parte = (ln(hercios.toDouble()) - ln(antes.key.toDouble())) / (ln(despues.key.toDouble()) - ln(antes.key.toDouble()))
        return (antes.value + (despues.value - antes.value) * parte).roundToInt()
    }

    fun escribir() = puntos.toSortedMap().entries.joinToString(",") { "${it.key}:${it.value}" }

    companion object {
        fun leer(texto: String?) = Curva(
            texto.orEmpty().split(',').mapNotNull { punto ->
                val (hercios, valor) = punto.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
                (hercios.toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null) to (valor.toIntOrNull() ?: return@mapNotNull null)
            }.toMap(),
        )

        internal fun de(vararg decibelios: Int) = Curva(listOf(60, 230, 910, 3600, 14000).zip(decibelios.map { it * 100 }).toMap())
    }
}

enum class Ecualizacion(val titulo: String, val curva: Curva?) {
    PLANA("Sin cambios", Curva.de(0, 0, 0, 0, 0)),
    GRAVES("Más graves", Curva.de(7, 4, 0, 0, 0)),
    AGUDOS("Más agudos", Curva.de(0, 0, 0, 4, 7)),
    VOZ("Voz y pódcast", Curva.de(-4, -1, 4, 4, 0)),
    ROCK("Rock", Curva.de(5, 3, -1, 2, 5)),
    POP("Pop", Curva.de(-1, 2, 4, 2, -1)),
    CLASICA("Clásica", Curva.de(4, 2, 0, 2, 3)),
    JAZZ("Jazz", Curva.de(3, 1, -1, 2, 4)),
    ELECTRONICA("Electrónica", Curva.de(6, 3, 0, 1, 5)),
    PROPIA("A tu gusto", null),
}

/** El ecualizador de Android sobre la música de PiExplorer. No cambia el sonido de otras aplicaciones. */
class Ecualizador private constructor(private val bandas: Equalizer, private val graves: BassBoost?) {
    class Banda(val numero: Short, val hercios: Int)

    val todas = (0 until bandas.numberOfBands).map { Banda(it.toShort(), bandas.getCenterFreq(it.toShort()) / 1000) }
    val limites = bandas.bandLevelRange.let { it[0].toInt()..it[1].toInt() }
    val conGraves get() = graves?.strengthSupported == true

    /** Pone lo elegido en las opciones. */
    fun aplicar() {
        val curva = curva()
        runCatching {
            todas.forEach { bandas.setBandLevel(it.numero, curva.en(it.hercios).coerceIn(limites).toShort()) }
            bandas.enabled = Opciones.ecualizador
            graves?.setStrength(Opciones.refuerzoGraves.toShort())
            graves?.enabled = Opciones.ecualizador && Opciones.refuerzoGraves > 0
        }
    }

    fun soltar() {
        bandas.release()
        graves?.release()
    }

    companion object {
        fun curva() = Opciones.ecualizacion.curva ?: Opciones.curvaPropia

        /** Null si el dispositivo no tiene. */
        fun para(sesion: Int): Ecualizador? = runCatching { Ecualizador(Equalizer(0, sesion), runCatching { BassBoost(0, sesion) }.getOrNull()) }.getOrNull()

        fun nombre(hercios: Int) = if (hercios < 1000) "$hercios Hz" else "${(hercios / 100f).roundToInt() / 10f}".removeSuffix(".0").replace('.', ',') + " kHz"

        fun decibelios(valor: Int) = (valor / 100f).roundToInt().let { if (it > 0) "+$it dB" else "$it dB" }
    }
}

/** Los mandos del ecualizador. Se oye cada cambio al momento. */
object DialogoEcualizador {
    fun abrir(ventana: VentanaAudio, piezas: Piezas) {
        val ecualizador = Audio.ecualizador
            ?: return Aviso.mostrar(ventana, "Este dispositivo no tiene ecualizador")
        val tema = piezas.tema
        val dp = piezas::dp
        val contenido = piezas.columna().apply { setPadding(dp(20), dp(8), dp(20), 0) }

        fun rellenar() {
            contenido.removeAllViews()
            fun mando(nombre: String, rango: IntRange, valor: Int, escrito: (Int) -> String, alMover: (Int) -> Unit) {
                val cuanto = piezas.texto(escrito(valor), tema.tamanoSecundario, tema.textoSecundario).apply { minWidth = dp(56) }
                val barra = SeekBar(ventana).apply {
                    contentDescription = nombre
                    max = rango.last - rango.first
                    progress = valor - rango.first
                    progressTintList = ColorStateList.valueOf(tema.acento)
                    thumbTintList = ColorStateList.valueOf(tema.acento)
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(barra: SeekBar, puesto: Int, porUsuario: Boolean) {
                            if (!porUsuario) return
                            cuanto.text = escrito(puesto + rango.first)
                            alMover(puesto + rango.first)
                            ecualizador.aplicar()
                        }

                        override fun onStartTrackingTouch(barra: SeekBar) = Unit
                        override fun onStopTrackingTouch(barra: SeekBar) = Unit
                    })
                }
                contenido.addView(piezas.fila().apply {
                    addView(piezas.texto(nombre, tema.tamanoSecundario).apply { minWidth = dp(64) })
                    addView(barra, LinearLayout.LayoutParams(0, dp(44), 1f))
                    addView(cuanto)
                }, MATCH_PARENT, WRAP_CONTENT)
            }

            val elegida = piezas.boton(Opciones.ecualizacion.titulo, R.drawable.ic_desplegar) { ancla ->
                ventana.menu(ancla) {
                    opciones(this, 1, Ecualizacion.entries, Opciones.ecualizacion, { it.titulo }) { nueva ->
                        // «A tu gusto» empieza por lo que se estaba oyendo.
                        if (nueva == Ecualizacion.PROPIA && Opciones.curvaPropia.puntos.isEmpty()) Opciones.curvaPropia = Ecualizador.curva()
                        Opciones.ecualizacion = nueva
                        Opciones.ecualizador = true
                        ecualizador.aplicar()
                        rellenar()
                    }
                }
            }
            contenido.addView(piezas.fila().apply {
                addView(Switch(ventana).apply {
                    text = "Activado"
                    textSize = tema.tamanoTexto
                    setTextColor(tema.texto)
                    isChecked = Opciones.ecualizador
                    setOnCheckedChangeListener { _, puesto ->
                        Opciones.ecualizador = puesto
                        ecualizador.aplicar()
                    }
                }, LinearLayout.LayoutParams(0, dp(48), 1f))
                addView(elegida)
            }, MATCH_PARENT, WRAP_CONTENT)
            val curva = Ecualizador.curva()
            ecualizador.todas.forEach { banda ->
                mando(Ecualizador.nombre(banda.hercios), ecualizador.limites, curva.en(banda.hercios).coerceIn(ecualizador.limites), Ecualizador::decibelios) { valor ->
                    // Al mover un mando deja de ser una de las preparadas.
                    val deAntes = Ecualizador.curva()
                    val nueva = Curva(ecualizador.todas.associate { it.hercios to deAntes.en(it.hercios) } + (banda.hercios to valor))
                    Opciones.curvaPropia = nueva
                    Opciones.ecualizacion = Ecualizacion.PROPIA
                    elegida.text = Ecualizacion.PROPIA.titulo
                }
            }
            if (ecualizador.conGraves) mando("Graves extra", 0..1000, Opciones.refuerzoGraves, { "${it / 10} %" }) { Opciones.refuerzoGraves = it }
        }
        rellenar()
        AlertDialog.Builder(ventana)
            .setTitle("Ecualizador")
            .setView(ScrollView(ventana).apply { addView(contenido) })
            .setPositiveButton("Cerrar", null)
            .setNeutralButton("Restablecer") { _, _ ->
                Opciones.ecualizacion = Ecualizacion.PLANA
                Opciones.curvaPropia = Curva(emptyMap())
                Opciones.refuerzoGraves = 0
                Opciones.ecualizador = false
                ecualizador.aplicar()
            }
            .show()
    }
}
