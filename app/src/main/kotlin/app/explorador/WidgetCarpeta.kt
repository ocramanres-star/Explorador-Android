package app.explorador

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.media.ThumbnailUtils
import android.os.Environment
import android.util.Size
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import java.io.File
import java.util.concurrent.Executors

/** Los archivos de una carpeta en la pantalla de inicio. */
class WidgetCarpeta : AppWidgetProvider() {
    override fun onReceive(contexto: Context, aviso: Intent) {
        when (aviso.action) {
            ACTUALIZAR -> enSegundoPlano(contexto) { pintarTodos(contexto.applicationContext) }
            // Android lo avisa cuando se acepta poner un widget pedido desde la app.
            PUESTO -> {
                val cual = aviso.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                val carpeta = aviso.getStringExtra(CARPETA)
                if (cual != AppWidgetManager.INVALID_APPWIDGET_ID && carpeta != null) enSegundoPlano(contexto) { elegir(contexto.applicationContext, cual, carpeta) }
            }
            else -> super.onReceive(contexto, aviso)
        }
    }

    override fun onUpdate(contexto: Context, gestor: AppWidgetManager, cuales: IntArray) =
        enSegundoPlano(contexto) { cuales.forEach { pintar(contexto.applicationContext, it) } }

    override fun onDeleted(contexto: Context, cuales: IntArray) {
        val cambio = datos(contexto).edit()
        cuales.forEach { cambio.remove("$it").remove("$it$SIN_NOMBRE") }
        cambio.apply()
    }

    private fun enSegundoPlano(contexto: Context, hacer: () -> Unit) {
        Opciones.iniciar(contexto)
        val pendiente = goAsync()
        hilo.execute {
            runCatching(hacer)
            pendiente.finish()
        }
    }

    companion object {
        const val ACTUALIZAR = "app.explorador.ACTUALIZAR_WIDGETS"
        const val PUESTO = "app.explorador.WIDGET_PUESTO"
        const val CARPETA = "carpeta"
        const val ARCHIVO = "archivo"

        /** Todo lo que se manda va a la memoria del escritorio de Android: no puede ser mucho. */
        private const val MAXIMO = 60
        private const val LADO = 88
        private const val SIN_NOMBRE = "sinNombre"

        /** Desde este tamaño, en dp, se ven los archivos; más pequeño es solo un icono. */
        private val GRANDE = SizeF(150f, 110f)
        private val PEQUENO = SizeF(40f, 40f)
        private val hilo = Executors.newSingleThreadExecutor()

        private fun datos(contexto: Context) = contexto.getSharedPreferences("widgets", Context.MODE_PRIVATE)
        private fun gestor(contexto: Context) = AppWidgetManager.getInstance(contexto)
        private fun puestos(contexto: Context) = gestor(contexto).getAppWidgetIds(ComponentName(contexto, WidgetCarpeta::class.java))

        fun conNombre(contexto: Context, cual: Int) = !datos(contexto).getBoolean("$cual$SIN_NOMBRE", false)

        /** [conNombre] solo cuenta cuando es tan pequeño que parece un icono. */
        fun elegir(contexto: Context, cual: Int, carpeta: String, conNombre: Boolean = true) {
            datos(contexto).edit().putString("$cual", carpeta).putBoolean("$cual$SIN_NOMBRE", !conNombre).apply()
            pintar(contexto, cual)
        }

        /** Algo ha cambiado en la app. Se llama desde el hilo principal. */
        fun haCambiado(contexto: Context) {
            val app = contexto.applicationContext
            hilo.execute { runCatching { pintarTodos(app) } }
        }

        /** Si la carpeta cambia de sitio desde la app, el widget va detrás. */
        fun seguir(contexto: Context, cambios: List<Cambio.Movido>) {
            if (cambios.isEmpty()) return
            val datos = datos(contexto)
            for ((cual, carpeta) in datos.all) {
                val nueva = cambios.fold(carpeta as? String ?: continue) { id, cambio -> cambio.seguir(id) ?: id }
                if (nueva != carpeta) datos.edit().putString(cual, nueva).apply()
            }
        }

        private fun pintarTodos(contexto: Context) = puestos(contexto).forEach { pintar(contexto, it) }

        private fun pintar(contexto: Context, cual: Int) {
            val carpeta = datos(contexto).getString("$cual", null)?.let(::File)
            val (claro, oscuro) = temas()
            val vistas = RemoteViews(contexto.packageName, R.layout.widget_carpeta)
            fun color(vista: Int, metodo: String, de: (Tema) -> Int) = vistas.setColorInt(vista, metodo, de(claro), de(oscuro))
            fun tinte(vista: Int, metodo: String, de: (Tema) -> Int) =
                vistas.setColorStateList(vista, metodo, ColorStateList.valueOf(de(claro)), ColorStateList.valueOf(de(oscuro)))
            tinte(android.R.id.background, "setBackgroundTintList", Tema::fondoLista)
            tinte(R.id.widget_actualizar, "setImageTintList", Tema::textoSecundario)
            color(R.id.widget_nombre, "setTextColor", Tema::texto)
            color(R.id.widget_vacio, "setTextColor", Tema::textoSecundario)
            vistas.setOnClickPendingIntent(R.id.widget_actualizar, PendingIntent.getBroadcast(contexto, 0, Intent(contexto, WidgetCarpeta::class.java).setAction(ACTUALIZAR), PendingIntent.FLAG_IMMUTABLE))
            val archivos = when {
                carpeta == null || !Environment.isExternalStorageManager() -> null
                else -> carpeta.listFiles()?.filter { it.name != Papelera.CARPETA && (Opciones.ocultos || !estaOculto(it.name)) }?.map(Elemento::de)
            }
            vistas.setTextViewText(R.id.widget_nombre, carpeta?.let(::nombreDe) ?: "PiExplorer")
            vistas.setImageViewBitmap(R.id.widget_icono, dibujar(contexto, carpeta?.path.orEmpty()))
            vistas.setTextViewText(
                R.id.widget_vacio,
                when {
                    carpeta == null -> "Mantén pulsado el widget para elegir su carpeta"
                    !Environment.isExternalStorageManager() -> "Abre PiExplorer y dale permiso para ver los archivos"
                    archivos == null -> "La carpeta no está disponible"
                    else -> "Esta carpeta está vacía"
                },
            )
            vistas.setViewVisibility(R.id.widget_vacio, if (archivos.isNullOrEmpty()) View.VISIBLE else View.GONE)
            if (carpeta != null) {
                vistas.setOnClickPendingIntent(R.id.widget_cabecera, alPulsar(contexto, cual, carpeta))
            }
            // Cada fila rellena lo que abre: por eso este se puede modificar. Va a una pantalla de la propia app.
            vistas.setPendingIntentTemplate(
                R.id.widget_lista,
                PendingIntent.getActivity(contexto, cual, Intent(contexto, AbrirDeFuera::class.java).setAction("$cual"), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
            vistas.setRemoteAdapter(R.id.widget_lista, filas(contexto, carpeta, Opciones.forma(carpeta?.path.orEmpty()).orden.aplicar(archivos.orEmpty()), claro, oscuro))
            gestor(contexto).updateAppWidget(cual, RemoteViews(mapOf(PEQUENO to pequeno(contexto, cual, carpeta), GRANDE to vistas)))
        }

        private fun pequeno(contexto: Context, cual: Int, carpeta: File?): RemoteViews {
            val vistas = RemoteViews(contexto.packageName, R.layout.widget_pequeno)
            val nombre = carpeta?.let(::nombreDe) ?: "PiExplorer"
            vistas.setImageViewBitmap(R.id.widget_dibujo, dibujar(contexto, carpeta?.path.orEmpty(), 168))
            vistas.setContentDescription(R.id.widget_dibujo, nombre)
            vistas.setTextViewText(R.id.widget_titulo, nombre)
            vistas.setViewVisibility(R.id.widget_titulo, if (conNombre(contexto, cual)) View.VISIBLE else View.GONE)
            if (carpeta != null) vistas.setOnClickPendingIntent(R.id.widget_carpeta, alPulsar(contexto, cual, carpeta))
            return vistas
        }

        private fun alPulsar(contexto: Context, cual: Int, carpeta: File) =
            PendingIntent.getActivity(contexto, cual, abrir(contexto, carpeta.path), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        private fun filas(contexto: Context, carpeta: File?, archivos: List<Elemento>, claro: Tema, oscuro: Tema): RemoteViews.RemoteCollectionItems {
            // Los que se ven igual comparten el dibujo.
            val iconos = HashMap<String, Bitmap>()
            val filas = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(false).setViewTypeCount(1)
            archivos.take(MAXIMO).forEachIndexed { i, archivo ->
                val fila = RemoteViews(contexto.packageName, R.layout.widget_fila)
                fila.setTextViewText(R.id.widget_titulo, Tipos.nombreVisible(archivo, Opciones.extensiones))
                fila.setColorInt(R.id.widget_titulo, "setTextColor", claro.texto, oscuro.texto)
                val dibujo = when {
                    archivo.esCarpeta -> iconos.getOrPut(if (archivo.id in Opciones.aspectos) archivo.id else "/") { dibujar(contexto, archivo.id) }
                    Acceso.es(archivo) -> aBitmap(IconoAcceso(contexto, claro, Acceso.mirar(archivo)))
                    else -> miniatura(archivo) ?: iconos.getOrPut(".${Tipos.extension(archivo.nombre)}") { aBitmap(IconoArchivo(archivo.nombre, claro)) }
                }
                fila.setImageViewBitmap(R.id.widget_dibujo, dibujo)
                val destino = Intent().putExtra(CARPETA, if (archivo.esCarpeta) archivo.id else carpeta?.path)
                if (!archivo.esCarpeta) destino.putExtra(ARCHIVO, archivo.id)
                fila.setOnClickFillInIntent(R.id.widget_fila, destino)
                filas.addItem(i.toLong(), fila)
            }
            return filas.build()
        }

        private fun miniatura(archivo: Elemento): Bitmap? = runCatching {
            when (Tipos.familia(archivo.nombre)) {
                Familia.IMAGEN -> ThumbnailUtils.createImageThumbnail(File(archivo.id), Size(LADO, LADO), null)
                Familia.VIDEO -> ThumbnailUtils.createVideoThumbnail(File(archivo.id), Size(LADO, LADO), null)
                else -> null
            }
        }.getOrNull()

        /** El tema para cuando el escritorio esté en claro y para cuando esté en oscuro. */
        private fun temas(): Pair<Tema, Tema> {
            fun elegido(oscuro: Boolean) = Temas.buscar(Opciones.temaElegido(oscuro), oscuro, Opciones.temasPropios)
            return when (Opciones.tema) {
                Tema.Modo.SISTEMA -> elegido(false) to elegido(true)
                Tema.Modo.CLARO -> elegido(false).let { it to it }
                Tema.Modo.OSCURO -> elegido(true).let { it to it }
            }
        }

        private fun nombreDe(carpeta: File) = if (carpeta == Environment.getExternalStorageDirectory()) "Interno" else carpeta.name

        private fun dibujar(contexto: Context, carpeta: String, lado: Int = LADO) = aBitmap(IconoCarpeta(contexto, Opciones.aspectos[carpeta] ?: Aspecto()), lado)

        private fun aBitmap(dibujo: Drawable, lado: Int = LADO, margen: Int = 0): Bitmap = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888).also {
            dibujo.setBounds(margen, margen, lado - margen, lado - margen)
            dibujo.draw(Canvas(it))
        }

        private fun abrir(contexto: Context, carpeta: String) =
            Intent(contexto, AbrirDeFuera::class.java).setAction(Intent.ACTION_VIEW).putExtra(CARPETA, carpeta).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        // ---- Desde la app ----

        /** Pide a Android que ponga el widget de [carpeta]. Devuelve falso si el escritorio no lo permite. */
        fun pedir(contexto: Context, carpeta: Elemento): Boolean {
            val gestor = gestor(contexto)
            if (!gestor.isRequestPinAppWidgetSupported) return false
            val alPonerlo = PendingIntent.getBroadcast(
                contexto, carpeta.id.hashCode(), Intent(contexto, WidgetCarpeta::class.java).setAction(PUESTO).putExtra(CARPETA, carpeta.id),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return gestor.requestPinAppWidget(ComponentName(contexto, WidgetCarpeta::class.java), null, alPonerlo)
        }

        /** Un icono que abre [carpeta], con su color y su símbolo. */
        fun pedirAcceso(contexto: Context, carpeta: Elemento): Boolean {
            val gestor = contexto.getSystemService(ShortcutManager::class.java)
            if (!gestor.isRequestPinShortcutSupported) return false
            val dibujo = aBitmap(IconoCarpeta(contexto, Opciones.aspectos[carpeta.id] ?: Aspecto()), lado = 324, margen = 72)
            val acceso = ShortcutInfo.Builder(contexto, "carpeta:${carpeta.id}")
                .setShortLabel(carpeta.nombre.ifBlank { "Carpeta" })
                .setIcon(Icon.createWithAdaptiveBitmap(dibujo))
                .setIntent(abrir(contexto, carpeta.id))
                .build()
            return gestor.requestPinShortcut(acceso, null)
        }
    }
}
