package app.explorador

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Point
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.format.Formatter
import android.view.DragEvent
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import app.explorador.mega.DialogoMega
import app.explorador.mega.Mega
import app.explorador.mega.UnidadMega
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/** Una ventana del explorador. Cada una es una tarea de Android independiente. */
class MainActivity : Activity() {
    private lateinit var tema: Tema
    private lateinit var lista: ListaArchivos
    private lateinit var vistaLista: ListView
    private lateinit var marcoLista: FrameLayout
    private lateinit var anclaMenu: View
    private lateinit var ruta: TextView
    private lateinit var estado: TextView
    private lateinit var progreso: TextView
    private lateinit var filaProgreso: View
    private lateinit var navegacion: LinearLayout
    private lateinit var aviso: View
    private lateinit var textoAviso: TextView
    private lateinit var botonAviso: Button

    private var numero = 0
    private var unidades: List<Unidad> = emptyList()
    private var carpeta = interna
    private val historial = ArrayDeque<Elemento>()
    private var libres: Long? = null
    private var lectura = 0

    override fun onCreate(guardado: Bundle?) {
        super.onCreate(guardado)
        numero = guardado?.getInt(NUMERO) ?: (ultimoNumero + 1)
        ultimoNumero = maxOf(ultimoNumero, numero)
        (guardado?.getString(CARPETA) ?: intent.getStringExtra(CARPETA))?.let {
            // El nombre definitivo y los demás datos se completan al leerla.
            carpeta = Elemento(it, File(it).name, esCarpeta = true)
        }
        if (guardado == null) {
            val desdeIcono = intent.hasCategory(Intent.CATEGORY_LAUNCHER)
            Pruebas.anotar("ventana $numero creada ${if (desdeIcono) "desde el icono" else "desde la app"}; ya había ${abiertas.size}")
            if (desdeIcono && abiertas.isNotEmpty()) Pruebas.superada(this, Pruebas.Prueba.ICONO)
        }
        abiertas += this
        Mega.iniciar(this)
        Mega.alCambiar = { archivos -> abiertas.forEach { it.megaHaCambiado(archivos) } }

        tema = Tema.actual(this)
        title = "Ventana $numero"
        setContentView(construir())
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::atras)
        mostrarProgreso()
    }

    override fun onStart() {
        super.onStart()
        visibles += this
        if (visibles.size > 1) Pruebas.superada(this, Pruebas.Prueba.VISIBLES)
    }

    override fun onRestart() {
        super.onRestart()
        Pruebas.anotar("ventana $numero vuelve a mostrarse")
    }

    override fun onResume() {
        super.onResume()
        refrescar()
    }

    override fun onStop() {
        visibles -= this
        super.onStop()
    }

    override fun onDestroy() {
        abiertas -= this
        super.onDestroy()
    }

    override fun onSaveInstanceState(salida: Bundle) {
        super.onSaveInstanceState(salida)
        salida.putInt(NUMERO, numero)
        salida.putString(CARPETA, carpeta.id)
    }

    // ---- Interfaz ----

    private fun construir(): View {
        val raiz = columna().apply { setBackgroundColor(tema.fondoVentana) }
        raiz.setOnApplyWindowInsetsListener { vista, insets ->
            val margen = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.captionBar(),
            )
            vista.setPadding(margen.left, margen.top, margen.right, margen.bottom)
            WindowInsets.CONSUMED
        }
        val claras = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.decorView.post {
            window.insetsController?.setSystemBarsAppearance(if (tema.oscuro) 0 else claras, claras)
        }

        val barra = fila()
        barra.addView(texto("Ventana $numero", tema.tamanoTexto + 1).apply { setPadding(dp(12), 0, dp(12), 0) })
        barra.addView(boton("Ventana nueva") { ventanaNueva(carpeta, alLado = false) })
        barra.addView(boton("Ventana al lado") { ventanaNueva(carpeta, alLado = true) })
        barra.addView(boton("Crear archivos de prueba") { crearPruebas() })
        barra.addView(boton("Informe") { mostrarInforme() })
        barra.addView(boton("Cerrar") { finishAndRemoveTask() })
        raiz.addView(HorizontalScrollView(this).apply { addView(barra) }, MATCH_PARENT, WRAP_CONTENT)

        ruta = texto("", tema.tamanoTexto)
        val direccion = fila().apply { setBackgroundColor(tema.fondoPanel) }
        direccion.addView(boton("↑") { subir() }.apply { contentDescription = "Subir" })
        direccion.addView(ruta, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        raiz.addView(direccion, MATCH_PARENT, WRAP_CONTENT)

        textoAviso = texto("", tema.tamanoTexto).apply { maxLines = 4 }
        botonAviso = boton("") {}
        aviso = columna().apply {
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(textoAviso)
            addView(botonAviso, WRAP_CONTENT, WRAP_CONTENT)
        }
        raiz.addView(aviso, MATCH_PARENT, WRAP_CONTENT)

        lista = ListaArchivos(this, tema, ::abrir, ::mostrarEstado, ::empezarArrastre)
        vistaLista = ListView(this).apply {
            divider = null
            adapter = lista
            setBackgroundColor(tema.fondoLista)
            contentDescription = "Lista de archivos"
            setOnDragListener { _, evento ->
                recibir(evento, { destinoEn(evento) }) { destino -> lista.destino = destino.takeIf { it != carpeta } }
            }
        }
        anclaMenu = View(this)
        marcoLista = FrameLayout(this).apply {
            addView(vistaLista, MATCH_PARENT, MATCH_PARENT)
            addView(anclaMenu, 1, 1)
        }
        navegacion = columna().apply { setPadding(0, dp(8), 0, dp(8)) }
        val cuerpo = LinearLayout(this)
        cuerpo.addView(ScrollView(this).apply {
            setBackgroundColor(tema.fondoPanel)
            addView(navegacion)
        }, dp(if (resources.configuration.screenWidthDp < 500) 104 else 168), MATCH_PARENT)
        cuerpo.addView(marcoLista, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        raiz.addView(cuerpo, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        progreso = texto("", tema.tamanoSecundario).apply { setPadding(dp(12), 0, 0, 0) }
        filaProgreso = fila().apply {
            setBackgroundColor(tema.seleccion)
            addView(progreso, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(boton("Cancelar") { Operaciones.cancelar() })
        }
        raiz.addView(filaProgreso, MATCH_PARENT, WRAP_CONTENT)

        estado = texto("", tema.tamanoSecundario).apply { setPadding(dp(12), dp(6), dp(12), dp(6)) }
        raiz.addView(estado, MATCH_PARENT, WRAP_CONTENT)
        return raiz
    }

    private fun columna() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun fila() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

    private fun texto(contenido: String, tamano: Float) = TextView(this).apply {
        text = contenido
        textSize = tamano
        typeface = tema.fuente
        setTextColor(tema.texto)
        maxLines = 1
    }

    private fun boton(titulo: String, accion: () -> Unit) =
        Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = titulo
            isAllCaps = false
            textSize = tema.tamanoTexto
            typeface = tema.fuente
            setTextColor(tema.acento)
            minWidth = 0
            minimumWidth = 0
            // Que Intro no pulse un botón tras hacer clic con el ratón en la lista.
            isFocusable = false
            setOnClickListener { accion() }
        }

    /** Lo que se ve de una carpeta, leído fuera del hilo principal. */
    private class Lectura(val carpeta: Elemento, val ruta: List<String>, val hijos: List<Elemento>, val libres: Long?)

    private fun refrescar() {
        unidades = Unidades.locales(this) + Mega.unidad
        if (Unidades.de(unidades, carpeta.id) == null) carpeta = interna
        rellenarNavegacion()
        val pedida = carpeta
        val unidad = Unidades.de(unidades, pedida.id) ?: return
        if (!mostrarAviso(unidad)) {
            ruta.text = unidad.nombre
            libres = null
            lista.mostrar(emptyList())
            return
        }
        val turno = ++lectura
        lector.execute {
            val resultado = runCatching { leer(unidad, pedida) }
            runOnUiThread {
                if (isDestroyed || turno != lectura || pedida != carpeta) return@runOnUiThread
                resultado.onSuccess {
                    carpeta = it.carpeta
                    ruta.text = it.ruta.joinToString("  ›  ")
                    libres = it.libres
                    lista.mostrar(it.hijos)
                    if (it.carpeta != pedida) rellenarNavegacion()
                }.onFailure { avisar("No se puede abrir la carpeta: ${it.message}") }
            }
        }
    }

    private fun leer(unidad: Unidad, pedida: Elemento): Lectura {
        // Si la han borrado mientras tanto, se vuelve a la raíz de su unidad.
        val actual = unidad.elemento(pedida.id)?.takeIf { it.esCarpeta } ?: unidad.raiz
        val hijos = try {
            unidad.listar(actual)
        } catch (e: IOException) {
            // Las carpetas protegidas de Android se muestran vacías.
            if (unidad is UnidadNube) throw e else emptyList()
        }
        val visibles = hijos.filter { !it.nombre.startsWith(".") }
            .sortedWith(compareBy<Elemento> { !it.esCarpeta }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.nombre })
        return Lectura(actual, Unidades.ruta(unidad, actual), visibles, unidad.libre(actual))
    }

    /** Explica qué falta para ver la unidad. Devuelve si ya se puede leer. */
    private fun mostrarAviso(unidad: Unidad): Boolean {
        fun poner(mensaje: String, titulo: String?, accion: () -> Unit = {}): Boolean {
            aviso.visibility = View.VISIBLE
            textoAviso.text = mensaje
            botonAviso.visibility = if (titulo == null) View.GONE else View.VISIBLE
            botonAviso.text = titulo
            botonAviso.setOnClickListener { accion() }
            return false
        }
        if (unidad is UnidadMega) {
            when (val estado = Mega.estado) {
                is Mega.Estado.Conectada -> Unit
                is Mega.Estado.Conectando -> return poner(estado.detalle, null)
                is Mega.Estado.Desconectada ->
                    return poner("Conecta tu cuenta de MEGA para ver aquí tus archivos.", "Conectar") { conectarMega() }
                is Mega.Estado.Fallo ->
                    return poner("No se ha podido conectar con MEGA: ${estado.motivo}.", "Reintentar") { Mega.reanudar() }
            }
        } else if (!Environment.isExternalStorageManager()) {
            poner("Para ver tus archivos, la app necesita el permiso «Acceso a todos los archivos».", "Dar permiso") { pedirPermiso() }
            // Sin él, Android deja ver algunas carpetas.
            return true
        }
        aviso.visibility = View.GONE
        return true
    }

    private fun megaHaCambiado(archivos: Boolean) {
        val enMega = Mega.unidad.contiene(carpeta.id)
        when {
            enMega && (archivos || Mega.estado !is Mega.Estado.Conectada) -> refrescar()
            enMega -> {
                libres = Mega.unidad.libre(carpeta)
                mostrarEstado()
            }
            else -> rellenarNavegacion()
        }
    }

    private fun conectarMega() = DialogoMega.entrar(this) { ir(Mega.unidad.raiz) }

    private fun rellenarNavegacion() {
        navegacion.removeAllViews()
        fun titulo(contenido: String) = navegacion.addView(
            texto(contenido, tema.tamanoSecundario).apply {
                setTextColor(tema.textoSecundario)
                setPadding(dp(12), dp(8), dp(4), dp(4))
            },
        )
        fun entrada(nombre: String, destino: Elemento, admiteArrastre: Boolean = true) = navegacion.addView(
            texto(nombre, tema.tamanoTexto).apply {
                maxLines = 2
                setPadding(dp(12), dp(12), dp(4), dp(12))
                setBackgroundColor(if (destino == carpeta) tema.seleccion else 0)
                setOnClickListener { ir(destino) }
                if (admiteArrastre) setOnDragListener { vista, evento ->
                    recibir(evento, { destino }) { resaltado ->
                        vista.setBackgroundColor(
                            if (resaltado != null) tema.destino else if (destino == carpeta) tema.seleccion else 0,
                        )
                    }
                }
            },
        )
        val interno = Environment.getExternalStorageDirectory()
        titulo("Acceso rápido")
        fun rapida(nombre: String, carpeta: String) =
            entrada(nombre, Elemento(File(interno, carpeta).path, carpeta, esCarpeta = true))
        rapida("Descargas", Environment.DIRECTORY_DOWNLOADS)
        rapida("Documentos", Environment.DIRECTORY_DOCUMENTS)
        titulo("Esta tablet")
        unidades.filter { it !is UnidadNube }.forEach { entrada(it.nombre, it.raiz) }
        titulo("Nube")
        entrada("MEGA", Mega.unidad.raiz, admiteArrastre = Mega.estado is Mega.Estado.Conectada)
        if (Mega.estado !is Mega.Estado.Desconectada) {
            navegacion.addView(
                texto("Cuenta de MEGA…", tema.tamanoSecundario).apply {
                    setTextColor(tema.acento)
                    setPadding(dp(12), dp(12), dp(4), dp(12))
                    setOnClickListener { DialogoMega.cuenta(this@MainActivity) }
                },
            )
        }
    }

    private fun mostrarEstado() {
        val elegidos = lista.seleccion.size
        estado.text = Operaciones.contar(lista.count) +
            (if (elegidos > 0) "  ·  $elegidos seleccionados" else "") +
            libres?.let { "  ·  ${Formatter.formatShortFileSize(this, it)} libres" }.orEmpty()
    }

    private fun mostrarProgreso() {
        val actual = Operaciones.estado
        filaProgreso.visibility = if (actual == null) View.GONE else View.VISIBLE
        if (actual != null) {
            val porcentaje = if (actual.total > 0) " · ${actual.hecho * 100 / actual.total} %" else ""
            progreso.text = "${actual.titulo}$porcentaje"
        }
    }

    // ---- Navegación y ventanas ----

    private fun ir(destino: Elemento) {
        if (destino == carpeta) return
        historial.addLast(carpeta)
        cambiarA(destino)
    }

    private fun cambiarA(destino: Elemento) {
        carpeta = destino
        lista.seleccion.clear()
        refrescar()
        vistaLista.setSelection(0)
    }

    private fun subir() {
        val actual = carpeta
        val unidad = Unidades.de(unidades, actual.id) ?: return
        lector.execute {
            val padre = runCatching { unidad.padre(actual) }.getOrNull() ?: return@execute
            runOnUiThread { if (!isDestroyed && carpeta == actual) ir(padre) }
        }
    }

    private fun atras() {
        val anterior = historial.removeLastOrNull()
        if (anterior != null) cambiarA(anterior) else finishAndRemoveTask()
    }

    private fun abrir(archivo: Elemento) {
        when {
            !archivo.esCarpeta -> avisar("El prototipo todavía no abre archivos")
            Teclas.ctrl -> ventanaNueva(archivo, alLado = false)
            else -> ir(archivo)
        }
    }

    private fun ventanaNueva(destino: Elemento, alLado: Boolean) {
        val nueva = Intent(this, MainActivity::class.java)
            .putExtra(CARPETA, destino.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        if (alLado) nueva.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        startActivity(nueva)
    }

    override fun dispatchKeyEvent(evento: KeyEvent): Boolean {
        val antes = Teclas.toString()
        Teclas.registrar(evento)
        if (Arrastre.actual != null && antes != Teclas.toString()) {
            Pruebas.anotar("tecla durante el arrastre: $Teclas (ventana $numero)")
        }
        return super.dispatchKeyEvent(evento)
    }

    override fun dispatchGenericMotionEvent(evento: MotionEvent): Boolean {
        Teclas.registrar(evento)
        return super.dispatchGenericMotionEvent(evento)
    }

    override fun onKeyDown(codigo: Int, evento: KeyEvent): Boolean {
        when {
            evento.isCtrlPressed && codigo == KeyEvent.KEYCODE_N -> ventanaNueva(carpeta, alLado = false)
            evento.isCtrlPressed && codigo == KeyEvent.KEYCODE_W -> finishAndRemoveTask()
            evento.isAltPressed && codigo == KeyEvent.KEYCODE_DPAD_UP -> subir()
            codigo == KeyEvent.KEYCODE_F5 -> refrescar()
            else -> return super.onKeyDown(codigo, evento)
        }
        return true
    }

    // ---- Arrastre ----

    private fun empezarArrastre(vista: View, archivos: List<Elemento>, puntero: Puntero) {
        val arrastre = Arrastre(archivos, puntero, numero, vista)
        arrastre.etiqueta = Operaciones.contar(archivos.size)
        val datos = ClipData("Explorador", arrayOf(Arrastre.MIME), ClipData.Item(arrastre.etiqueta))
        // En Android 15+ el arrastre solo es visible para las ventanas de esta misma app.
        val alcance = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            View.DRAG_FLAG_GLOBAL_SAME_APPLICATION
        } else {
            View.DRAG_FLAG_GLOBAL
        }
        Arrastre.actual = arrastre
        val iniciado = vista.startDragAndDrop(datos, sombra(arrastre.etiqueta), null, alcance or View.DRAG_FLAG_OPAQUE)
        if (!iniciado) Arrastre.actual = null
        Pruebas.anotar("arrastre con $puntero desde ventana $numero: ${if (iniciado) "iniciado" else "RECHAZADO"}")
    }

    private fun sombra(etiqueta: String): View.DragShadowBuilder {
        val cartel = texto(etiqueta, tema.tamanoTexto).apply {
            setBackgroundColor(tema.seleccion)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            layout(0, 0, measuredWidth, measuredHeight)
        }
        return object : View.DragShadowBuilder(cartel) {
            override fun onProvideShadowMetrics(tamano: Point, contacto: Point) {
                tamano.set(cartel.width, cartel.height)
                // Queda por encima del puntero para no taparlo ni ocultar la carpeta de destino.
                contacto.set(cartel.width / 2, cartel.height + dp(12))
            }

            override fun onDrawShadow(lienzo: Canvas) = cartel.draw(lienzo)
        }
    }

    private fun destinoEn(evento: DragEvent): Elemento {
        val posicion = vistaLista.pointToPosition(evento.x.toInt(), evento.y.toInt())
        val bajoPuntero = lista.archivos.getOrNull(posicion)
        val arrastrados = Arrastre.actual?.archivos.orEmpty()
        return bajoPuntero?.takeIf { it.esCarpeta && it !in arrastrados } ?: carpeta
    }

    private fun mismaUnidad(archivos: List<Elemento>, destino: Elemento): Boolean {
        val unidad = Unidades.de(unidades, destino.id)
        return unidad != null && archivos.all { Unidades.de(unidades, it.id) == unidad }
    }

    private fun recibir(evento: DragEvent, destinoDe: () -> Elemento, resaltar: (Elemento?) -> Unit): Boolean {
        val arrastre = Arrastre.actual ?: return false
        when (evento.action) {
            DragEvent.ACTION_DRAG_STARTED -> return evento.clipDescription?.hasMimeType(Arrastre.MIME) == true
            DragEvent.ACTION_DRAG_LOCATION -> {
                val destino = destinoDe()
                resaltar(destino)
                anunciar(arrastre, destino)
            }
            DragEvent.ACTION_DRAG_EXITED -> resaltar(null)
            DragEvent.ACTION_DROP -> {
                val destino = destinoDe()
                resaltar(null)
                soltar(arrastre, destino, evento)
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                resaltar(null)
                // Todas las vistas reciben el final; se libera cuando ya lo han hecho todas.
                vistaLista.post { if (Arrastre.actual === arrastre) Arrastre.actual = null }
            }
        }
        return true
    }

    private fun accionPara(arrastre: Arrastre, destino: Elemento) = decidirAccion(
        Teclas.ctrl, Teclas.mayus, mismaUnidad(arrastre.archivos, destino), arrastre.puntero != Puntero.RATON,
    )

    /** Muestra junto al puntero lo que pasará al soltar, como en Windows. */
    private fun anunciar(arrastre: Arrastre, destino: Elemento) {
        val nombre = unidades.firstOrNull { it.raiz == destino }?.nombre ?: destino.nombre
        val etiqueta = when (accionPara(arrastre, destino)) {
            Accion.COPIAR -> "Copiar en $nombre"
            Accion.MOVER -> "Mover a $nombre"
            Accion.PREGUNTAR -> "Soltar en $nombre"
        }
        if (etiqueta != arrastre.etiqueta) {
            arrastre.etiqueta = etiqueta
            arrastre.vistaOrigen.get()?.updateDragShadow(sombra(etiqueta))
        }
    }

    private fun soltar(arrastre: Arrastre, destino: Elemento, evento: DragEvent) {
        val accion = accionPara(arrastre, destino)
        val entreVentanas = arrastre.ventanaOrigen != numero
        Pruebas.anotar(
            "soltado con ${arrastre.puntero} en ventana $numero (origen ${arrastre.ventanaOrigen}); " +
                "teclas: $Teclas; acción: $accion",
        )
        if (entreVentanas) {
            when (arrastre.puntero) {
                Puntero.RATON -> Pruebas.superada(this, Pruebas.Prueba.RATON)
                Puntero.DEDO -> Pruebas.superada(this, Pruebas.Prueba.DEDO)
                Puntero.S_PEN -> Pruebas.superada(this, Pruebas.Prueba.S_PEN)
            }
        }
        if (Teclas.ctrl) Pruebas.superada(this, Pruebas.Prueba.CTRL)
        if (Teclas.mayus) Pruebas.superada(this, Pruebas.Prueba.MAYUS)

        if (accion != Accion.PREGUNTAR) {
            transferir(arrastre.archivos, destino, mover = accion == Accion.MOVER)
            return
        }
        anclaMenu.x = evento.x.coerceIn(0f, marcoLista.width.toFloat())
        anclaMenu.y = evento.y.coerceIn(0f, marcoLista.height.toFloat())
        PopupMenu(this, anclaMenu).apply {
            menu.add("Copiar aquí").setOnMenuItemClickListener {
                transferir(arrastre.archivos, destino, mover = false)
                true
            }
            menu.add("Mover aquí").setOnMenuItemClickListener {
                transferir(arrastre.archivos, destino, mover = true)
                true
            }
            menu.add("Cancelar")
            show()
        }
    }

    private fun transferir(archivos: List<Elemento>, destino: Elemento, mover: Boolean) {
        val desde = Unidades.de(unidades, archivos.first().id) ?: return
        val hacia = Unidades.de(unidades, destino.id) ?: return
        val conNube = desde is UnidadNube || hacia is UnidadNube
        // Para ver el avance con la app en segundo plano. Si se niega, la copia sigue igual.
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
        val contexto = applicationContext
        Operaciones.lanzar(
            contexto, archivos, desde, destino, hacia, mover,
            alCambiar = { abiertas.forEach { it.mostrarProgreso() } },
        ) { resultado ->
            val velocidad = if (resultado.msCopiando > 0) {
                "${resultado.bytesCopiados / 1000 / resultado.msCopiando} MB/s"
            } else {
                "sin copiar datos"
            }
            Pruebas.anotar(
                "${if (mover) "mover" else "copiar"}: ${resultado.hechos} bien, ${resultado.errores.size} con error" +
                    "${if (resultado.cancelado) ", cancelado" else ""}, $velocidad",
            )
            if (hacia.extraible && resultado.hechos > 0 && resultado.bytesCopiados > 0) {
                Pruebas.superada(contexto, Pruebas.Prueba.EXTERNA, velocidad)
            }
            if (conNube) Mega.actualizarEspacio()
            abiertas.forEach { it.refrescar() }
            // La ventana que inició la copia puede estar ya cerrada: avisa en otra visible.
            val ventana = if (!isDestroyed) this else visibles.firstOrNull()
            val hecho = "${if (mover) "Movido" else "Copiado"}: ${Operaciones.contar(resultado.hechos)}"
            when {
                resultado.errores.isNotEmpty() && ventana != null -> AlertDialog.Builder(ventana)
                    .setTitle("Algunos elementos no se han podido ${if (mover) "mover" else "copiar"}")
                    .setMessage(resultado.errores.joinToString("\n"))
                    .setPositiveButton("Aceptar", null)
                    .show()
                resultado.cancelado -> Toast.makeText(contexto, "Cancelado. $hecho", Toast.LENGTH_SHORT).show()
                else -> Toast.makeText(contexto, hecho, Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ---- Pruebas ----

    private fun crearPruebas() {
        if (!Environment.isExternalStorageManager()) return pedirPermiso()
        val base = File(Environment.getExternalStorageDirectory(), "${Environment.DIRECTORY_DOWNLOADS}/Prueba Explorador")
        avisar("Creando archivos de prueba…")
        lector.execute {
            val error = runCatching {
                File(base, "Destino").mkdirs()
                (1..5).forEach { File(base, "Nota $it.txt").writeText("Archivo de prueba $it\n") }
                val grande = File(base, "Archivo grande (200 MB).bin")
                if (grande.length() != TAMANO_GRANDE) {
                    val bloque = java.util.Random(1).let { azar -> ByteArray(1 shl 20).also(azar::nextBytes) }
                    grande.outputStream().use { salida -> repeat((TAMANO_GRANDE shr 20).toInt()) { salida.write(bloque) } }
                }
            }.exceptionOrNull()
            runOnUiThread {
                if (error != null) avisar("No se han podido crear: ${error.message}")
                if (isDestroyed) return@runOnUiThread
                if (base.path == carpeta.id) refrescar() else ir(Elemento.de(base))
            }
        }
    }

    private fun pedirPermiso() {
        startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
    }

    private fun mostrarInforme() {
        val informe = Pruebas.informe(this)
        AlertDialog.Builder(this)
            .setTitle("Informe de pruebas")
            .setMessage(informe)
            .setPositiveButton("Copiar") { _, _ ->
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Informe", informe))
            }
            .setNeutralButton("Empezar de cero") { _, _ -> Pruebas.reiniciar(this) }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun avisar(mensaje: String) = Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show()

    companion object {
        private const val NUMERO = "numero"
        const val CARPETA = "carpeta"
        private const val TAMANO_GRANDE = 200L shl 20
        private var ultimoNumero = 0

        // Varios hilos: una lectura lenta de la nube no debe parar las demás ventanas.
        private val lector = Executors.newCachedThreadPool()
        private val interna get() = Elemento.de(Environment.getExternalStorageDirectory())

        /** Ventanas vivas y ventanas en pantalla; solo se usan desde el hilo principal. */
        val abiertas = mutableListOf<MainActivity>()
        val visibles = mutableListOf<MainActivity>()
    }
}
