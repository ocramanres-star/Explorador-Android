package app.explorador

import android.app.Activity
import android.app.AlertDialog
import android.media.ExifInterface
import android.text.InputType
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.concurrent.thread

/** Cambiar el nombre a muchos: con número o fecha, buscando y reemplazando, y viendo antes cómo van a quedar. */
class DialogoLote(private val actividad: Activity, private val piezas: Piezas, dialogos: Dialogos, private val elementos: List<Elemento>) {
    private val tema = piezas.tema
    private val dp = piezas::dp
    private var lote = Lote()

    /** Cuándo se hizo cada foto. Se lee aparte, y mientras tanto vale la fecha del archivo. */
    private var hechas = emptyMap<Elemento, Long>()
    private val plantilla = campo("Nombre nuevo", Lote.NOMBRE)
    private val buscar = campo("Buscar en el nombre", "")
    private val reemplazo = campo("Reemplazar por", "")
    private val desde = campo("Primer número", "1").apply { inputType = InputType.TYPE_CLASS_NUMBER }
    private val distinguir = CheckBox(actividad).apply {
        text = "Distinguir mayúsculas y minúsculas"
        textSize = tema.tamanoTexto
        setTextColor(tema.texto)
        minHeight = dp(48)
        setOnCheckedChangeListener { _, _ -> revisar() }
    }
    private val extension = elementos.firstOrNull { !it.esCarpeta }?.let { dialogos.CampoExtension(partir(it.nombre, esCarpeta = false).second.removePrefix(".")) }
    private val muestra = piezas.texto(tamano = tema.tamanoSecundario).apply {
        maxLines = 2 * MUESTRAS + 1
        contentDescription = "Cómo van a quedar"
    }
    private val problema = piezas.texto(tamano = tema.tamanoSecundario, color = tema.acento).apply { maxLines = 3 }
    private var dialogo: AlertDialog? = null
    private var ocupado: (String) -> Boolean = { false }

    fun abrir(ocupado: (String) -> Boolean, alAceptar: (List<String>) -> Unit) {
        this.ocupado = ocupado
        val contenido = piezas.columna().apply {
            setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(plantilla, MATCH_PARENT, WRAP_CONTENT)
            val marcas = piezas.fila().apply {
                listOf(Lote.NOMBRE to "Nombre", Lote.NUMERO to "Número", Lote.FECHA to "Fecha", Lote.HORA to "Hora").forEach { (marca, nombre) ->
                    addView(piezas.boton("+ $nombre") { poner(marca) })
                }
            }
            addView(HorizontalScrollView(actividad).apply { addView(marcas) }, MATCH_PARENT, WRAP_CONTENT)
            addView(buscar, MATCH_PARENT, WRAP_CONTENT)
            addView(reemplazo, MATCH_PARENT, WRAP_CONTENT)
            addView(distinguir)
            addView(elegir("Mayúsculas", Letras.entries, { lote.letras }, { it.titulo }) { lote = lote.copy(letras = it) })
            addView(elegir("Fecha", FormatoFecha.entries, { lote.fecha }, { it.escribir(cuando(elementos.first())) }) { lote = lote.copy(fecha = it) })
            addView(elegir("Cifras del número", (1..5).toList(), { lote.cifras }, { "1".padStart(it, '0') }) { lote = lote.copy(cifras = it) })
            addView(piezas.fila().apply {
                addView(piezas.texto("Empezar a contar en"), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(desde, dp(96), WRAP_CONTENT)
            }, MATCH_PARENT, WRAP_CONTENT)
            extension?.let {
                it.alCambiar = ::revisar
                addView(it.vista, MATCH_PARENT, WRAP_CONTENT)
            }
        }
        // Siempre a la vista, aunque lo de arriba se desplace.
        val todo = piezas.columna().apply {
            addView(ScrollView(actividad).apply { addView(contenido) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(piezas.linea(), MATCH_PARENT, dp(1))
            addView(piezas.columna().apply {
                setPadding(dp(20), dp(8), dp(20), 0)
                addView(muestra, MATCH_PARENT, WRAP_CONTENT)
                addView(problema, MATCH_PARENT, WRAP_CONTENT)
            }, MATCH_PARENT, WRAP_CONTENT)
        }
        dialogo = AlertDialog.Builder(actividad)
            .setTitle("Cambiar el nombre de ${elementos.size} elementos")
            .setView(todo)
            .setPositiveButton(Dialogos.RENOMBRAR) { _, _ -> alAceptar(nuevos()) }
            .setNegativeButton("Cancelar", null)
            .show()
        listOf(plantilla, buscar, reemplazo, desde).forEach { it.addTextChangedListener(Dialogos.AlEscribir(::revisar)) }
        revisar()
        leerFechas()
    }

    private fun campo(nombre: String, valor: String) = EditText(actividad).apply {
        setText(valor)
        setSelection(valor.length)
        hint = nombre
        contentDescription = nombre
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
    }

    private fun <T> elegir(nombre: String, valores: List<T>, actual: () -> T, titulo: (T) -> String, alElegir: (T) -> Unit) = piezas.fila().apply {
        addView(piezas.texto(nombre), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(piezas.boton(titulo(actual())) { boton ->
            actividad.menu(boton) {
                opciones(this, 1, valores, actual(), titulo) {
                    alElegir(it)
                    (boton as TextView).text = titulo(it)
                    revisar()
                }
            }
        })
    }

    /** Donde está el cursor. */
    private fun poner(marca: String) {
        val texto = plantilla.text
        val a = plantilla.selectionStart.coerceAtLeast(0)
        val b = plantilla.selectionEnd.coerceAtLeast(a)
        texto.replace(minOf(a, b), maxOf(a, b), marca)
        plantilla.requestFocus()
    }

    private fun cuando(elemento: Elemento) = hechas[elemento] ?: elemento.modificado

    private fun nuevos(): List<String> {
        lote = lote.copy(
            plantilla = plantilla.text.toString(), buscar = buscar.text.toString(), reemplazo = reemplazo.text.toString(),
            distinguir = distinguir.isChecked, desde = desde.text.toString().toIntOrNull() ?: 1, extension = extension?.valor,
        )
        return lote.nombres(elementos, ::cuando)
    }

    private fun revisar() {
        val nuevos = nuevos()
        val fallo = lote.problema(elementos, nuevos, ocupado)
        muestra.text = elementos.zip(nuevos).take(MUESTRAS).joinToString("\n") { (antes, ahora) -> "${antes.nombre}  →  $ahora" } +
            if (elementos.size > MUESTRAS) "\ny ${elementos.size - MUESTRAS} más" else ""
        problema.text = fallo.orEmpty()
        dialogo?.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = fallo == null && elementos.zip(nuevos).any { (antes, ahora) -> antes.nombre != ahora }
    }

    private fun leerFechas() {
        val fotos = elementos.filter { it.id.startsWith("/") && Tipos.familia(it.nombre) == Familia.IMAGEN }
        if (fotos.isEmpty()) return
        thread(name = "fechas de las fotos") {
            val leidas = fotos.mapNotNull { foto ->
                if (dialogo?.isShowing != true) return@thread
                runCatching { ExifInterface(foto.id).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ROOT).parse(it)?.time } }
                    .getOrNull()?.takeIf { it > 0 }?.let { foto to it }
            }.toMap()
            actividad.runOnUiThread {
                hechas = leidas
                if (dialogo?.isShowing == true) revisar()
            }
        }
    }

    private companion object {
        const val MUESTRAS = 4
    }
}
