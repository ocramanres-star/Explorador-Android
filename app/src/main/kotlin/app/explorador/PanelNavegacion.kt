package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.os.Environment
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import app.explorador.mega.Mega
import java.io.File

/** El panel izquierdo: acceso rápido, unidades del dispositivo y nube. */
@SuppressLint("ViewConstructor")
class PanelNavegacion(
    contexto: Context,
    private val piezas: Piezas,
    private val alElegir: (Elemento) -> Unit,
    private val alVerCuenta: () -> Unit,
    private val recibirArrastre: (View, android.view.DragEvent, Elemento, (Boolean) -> Unit) -> Boolean,
) : ScrollView(contexto) {
    private val tema = piezas.tema
    private val columna = piezas.columna().apply { setPadding(piezas.dp(6), piezas.dp(4), piezas.dp(6), piezas.dp(12)) }

    init {
        setBackgroundColor(tema.fondoPanel)
        contentDescription = "Panel de navegación"
        addView(columna, MATCH_PARENT, WRAP_CONTENT)
    }

    fun rellenar(unidades: List<Unidad>, actual: Elemento) {
        columna.removeAllViews()
        titulo("Acceso rápido")
        rapidas.forEach { (nombre, carpeta, icono) ->
            entrada(nombre, icono, Elemento(File(interno, carpeta).path, carpeta, esCarpeta = true), actual)
        }
        titulo(if (resources.configuration.smallestScreenWidthDp >= 600) "Esta tablet" else "Este dispositivo")
        unidades.filterIsInstance<UnidadLocal>().forEach {
            entrada(it.nombre, if (it.extraible) R.drawable.ic_tarjeta else R.drawable.ic_disco, it.raiz, actual)
        }
        entrada("Papelera", R.drawable.ic_papelera, UnidadPapelera.RAIZ, actual)
        titulo("Nube")
        entrada("MEGA", R.drawable.ic_nube, Mega.unidad.raiz, actual, Mega.estado is Mega.Estado.Conectada)
        if (Mega.estado !is Mega.Estado.Desconectada) {
            columna.addView(piezas.boton("Cuenta de MEGA…") { alVerCuenta() }, WRAP_CONTENT, WRAP_CONTENT)
        }
    }

    private fun titulo(contenido: String) = columna.addView(
        piezas.texto(contenido, tema.tamanoSecundario, tema.textoSecundario).apply {
            setPadding(piezas.dp(10), piezas.dp(12), piezas.dp(4), piezas.dp(4))
        },
    )

    private fun entrada(nombre: String, icono: Int, destino: Elemento, actual: Elemento, admiteArrastre: Boolean = true) {
        val fila = piezas.fila().apply {
            minimumHeight = piezas.dp(44)
            setPadding(piezas.dp(10), 0, piezas.dp(6), 0)
            contentDescription = nombre
            addView(piezas.icono(icono, tema.acento).apply { scaleType = ImageView.ScaleType.FIT_CENTER }, piezas.dp(20), piezas.dp(20))
            addView(
                piezas.texto(nombre).apply { maxLines = 2 },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = piezas.dp(12) },
            )
        }
        val normal = { if (destino == actual) piezas.fondo(tema.seleccion) else piezas.pulsable() }
        fila.background = normal()
        fila.setOnClickListener { alElegir(destino) }
        if (admiteArrastre) {
            fila.setOnDragListener { vista, evento ->
                recibirArrastre(vista, evento, destino) { resaltada ->
                    vista.background = if (resaltada) piezas.fondo(tema.destino) else normal()
                }
            }
        }
        columna.addView(fila, MATCH_PARENT, WRAP_CONTENT)
    }

    private companion object {
        val interno: File = Environment.getExternalStorageDirectory()
        val rapidas = listOf(
            Triple("Descargas", Environment.DIRECTORY_DOWNLOADS, R.drawable.ic_descargas),
            Triple("Documentos", Environment.DIRECTORY_DOCUMENTS, R.drawable.ic_documentos),
            Triple("Imágenes", Environment.DIRECTORY_PICTURES, R.drawable.ic_imagenes),
            Triple("Cámara", "${Environment.DIRECTORY_DCIM}/Camera", R.drawable.ic_camara),
            Triple("Vídeos", Environment.DIRECTORY_MOVIES, R.drawable.ic_videos),
            Triple("Música", Environment.DIRECTORY_MUSIC, R.drawable.ic_musica),
        )
    }
}
