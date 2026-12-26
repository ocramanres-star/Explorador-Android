package app.explorador

import android.content.Context
import android.view.DragEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import app.explorador.mega.Mega
import app.explorador.nube.Cuentas
import app.explorador.red.Redes

/** Un sitio al que ir desde el panel de navegación o desde la página de inicio. */
class Entrada(
    val nombre: String,
    val icono: Int,
    val destino: Elemento,
    val favorito: Favorito? = null,
    val admiteArrastre: Boolean = true,
) {
    interface Oyente {
        fun abrir(entrada: Entrada)
        fun abrirEnPestana(entrada: Entrada)
        fun menu(entrada: Entrada, ancla: View)

        /** Cambiar de sitio un favorito. */
        fun arrastrar(entrada: Entrada, vista: View, puntero: Puntero)

        /** Archivos, u otro favorito, sobre una entrada. */
        fun recibir(entrada: Entrada, vista: View, evento: DragEvent, resaltar: (Boolean) -> Unit): Boolean

        /** Carpetas sobre el título de los favoritos, para añadirlas. */
        fun recibirFavoritos(vista: View, evento: DragEvent, resaltar: (Boolean) -> Unit): Boolean

        fun anadirAlmacenamiento()
    }

    companion object {
        val inicio = Entrada(Partes.INICIO, R.drawable.ic_casa, UnidadInicio.raiz, admiteArrastre = false)

        val recientes = Entrada(Partes.RECIENTES, R.drawable.ic_recientes, UnidadRecientes.raiz, admiteArrastre = false)

        fun favoritos() = Opciones.favoritos.map { Entrada(it.nombre, Favoritos.icono(it), it.destino, it) }

        fun dispositivo(unidades: List<Unidad>) = unidades.filterIsInstance<UnidadLocal>().map {
            Entrada(it.nombre, if (it.extraible) R.drawable.ic_tarjeta else R.drawable.ic_disco, it.raiz)
        } + Entrada("Papelera", R.drawable.ic_papelera, UnidadPapelera.RAIZ)

        /** Solo lo que se ha añadido. MEGA lo está mientras haya una cuenta. */
        fun externo() = listOfNotNull(
            if (Mega.estado is Mega.Estado.Desconectada) null else
                Entrada("MEGA", R.drawable.ic_nube, Mega.unidad.raiz, admiteArrastre = Mega.estado is Mega.Estado.Conectada),
        ) + Cuentas.unidades.map { Entrada(it.nombre, R.drawable.ic_nube, it.raiz, admiteArrastre = false) } +
            Redes.unidades.map { Entrada(it.nombre, R.drawable.ic_servidor, it.raiz, admiteArrastre = false) }

        fun tituloDispositivo(contexto: Context) =
            if (contexto.resources.configuration.smallestScreenWidthDp >= 600) "Esta tablet" else "Este dispositivo"

        /** La vista de una entrada. [segunda] va debajo del nombre; [fondo] es el que tiene cuando no se arrastra nada encima. */
        fun vista(
            contexto: Context, piezas: Piezas, entrada: Entrada, icono: Int, oyente: Oyente, segunda: View? = null, fondo: () -> android.graphics.drawable.Drawable,
        ) = Movible(contexto).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            minimumHeight = piezas.dp(maxOf(44, icono + 16))
            setPadding(piezas.dp(10), 0, piezas.dp(6), 0)
            contentDescription = entrada.nombre
            val dibujo = piezas.icono(entrada.icono, piezas.tema.acento).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                // Las carpetas normales ya tienen sus colores.
                if (entrada.icono == R.drawable.ic_carpeta || entrada.destino.id in Opciones.aspectos) IconoCarpeta.poner(this, entrada.destino.id)
            }
            addView(dibujo, piezas.dp(icono), piezas.dp(icono))
            val textos = piezas.columna().apply {
                addView(piezas.texto(entrada.nombre).apply { maxLines = 2 })
                segunda?.let(::addView)
            }
            addView(textos, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = piezas.dp(12) })
            background = fondo()
            Descripcion.poner(this, piezas) { Descripcion.ruta(MainActivity.unidadesALaVista(), entrada.destino) }
            setOnClickListener { oyente.abrir(entrada) }
            alPedirMenu = { oyente.menu(entrada, this) }
            alCentral = { oyente.abrirEnPestana(entrada) }
            if (entrada.favorito != null) alArrastrar = { oyente.arrastrar(entrada, this, it) }
            if (entrada.admiteArrastre) {
                setOnDragListener { vista, evento ->
                    oyente.recibir(entrada, vista, evento) { vista.background = if (it) piezas.fondo(piezas.tema.destino) else fondo() }
                }
            }
        }
    }
}
