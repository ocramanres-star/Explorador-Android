package app.explorador

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Point
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.Settings
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.DragEvent
import android.view.Gravity
import android.view.KeyEvent
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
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
    private lateinit var piezas: Piezas
    private lateinit var lista: ListaArchivos
    private lateinit var vistaLista: Cuadricula
    private lateinit var marcoLista: FrameLayout
    private lateinit var anclaMenu: View
    private lateinit var tituloPestana: TextView
    private lateinit var botonAtras: ImageButton
    private lateinit var botonAdelante: ImageButton
    private lateinit var botonActualizar: ImageButton
    private lateinit var direccion: BarraDirecciones
    private lateinit var cabecera: LinearLayout
    private lateinit var panel: PanelNavegacion
    private lateinit var velo: View
    private lateinit var contenido: View
    private lateinit var vacia: TextView
    private lateinit var estado: TextView
    private lateinit var textoLibres: TextView
    private lateinit var quitarSeleccion: Button
    private lateinit var progreso: TextView
    private lateinit var filaProgreso: View
    private lateinit var aviso: View
    private lateinit var textoAviso: TextView
    private lateinit var botonAviso: Button

    private var numero = 0
    private var unidades: List<Unidad> = emptyList()
    private var carpeta = interna
    private var historial = Historial<Elemento>()
    private var libres: Long? = null
    private var lectura = 0
    private var orden = Orden()

    /** En ventanas estrechas el panel se superpone y solo se ve al pedirlo. */
    private var estrecha = false
    private var panelAbierto = true

    private val apertura by lazy { Apertura(this, lector) }
    private val vigilante = Vigilante { if (this in visibles) refrescar() }
    private val alCambiarUnidades = object : StorageManager.StorageVolumeCallback() {
        override fun onStateChanged(volumen: StorageVolume) = refrescar()
    }

    override fun onCreate(guardado: Bundle?) {
        super.onCreate(guardado)
        Opciones.iniciar(this)
        orden = Opciones.orden
        numero = guardado?.getInt(NUMERO) ?: (ultimoNumero + 1)
        ultimoNumero = maxOf(ultimoNumero, numero)
        (guardado?.getString(CARPETA) ?: intent.getStringExtra(CARPETA))?.let { carpeta = porLeer(it) }
        if (guardado == null) {
            val desdeIcono = intent.hasCategory(Intent.CATEGORY_LAUNCHER)
            Pruebas.anotar("ventana $numero creada ${if (desdeIcono) "desde el icono" else "desde la app"}; ya había ${abiertas.size}")
            if (desdeIcono && abiertas.isNotEmpty()) Pruebas.superada(this, Pruebas.Prueba.ICONO)
            if (abiertas.isEmpty()) apertura.limpiar()
        } else {
            historial = Historial(
                guardado.getStringArrayList(ATRAS).orEmpty().map(::porLeer),
                guardado.getStringArrayList(ADELANTE).orEmpty().map(::porLeer),
            )
        }
        abiertas += this
        Mega.iniciar(this)
        Mega.alCambiar = { archivos -> abiertas.forEach { it.megaHaCambiado(archivos) } }

        tema = Tema.actual(this)
        piezas = Piezas(this, tema)
        setContentView(construir())
        lista.extensiones = Opciones.extensiones
        ponerVista(guardado?.getString(VISTA)?.let(Vista::valueOf) ?: Opciones.vista)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::gestoAtras)
        mostrarProgreso()
    }

    override fun onStart() {
        super.onStart()
        visibles += this
        if (visibles.size > 1) Pruebas.superada(this, Pruebas.Prueba.VISIBLES)
        getSystemService(StorageManager::class.java).registerStorageVolumeCallback(mainExecutor, alCambiarUnidades)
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
        vigilante.vigilar(null)
        getSystemService(StorageManager::class.java).unregisterStorageVolumeCallback(alCambiarUnidades)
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
        salida.putString(VISTA, lista.vista.name)
        salida.putStringArrayList(ATRAS, ArrayList(historial.atras.map { it.id }))
        salida.putStringArrayList(ADELANTE, ArrayList(historial.adelante.map { it.id }))
    }

    // ---- Interfaz ----

    private fun construir(): View {
        val raiz = piezas.columna().apply { setBackgroundColor(tema.fondoVentana) }
        raiz.setOnApplyWindowInsetsListener { vista, insets ->
            // El teclado en pantalla no debe tapar el final de la lista.
            val margen = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or
                    WindowInsets.Type.captionBar() or WindowInsets.Type.ime(),
            )
            vista.setPadding(margen.left, margen.top, margen.right, margen.bottom)
            WindowInsets.CONSUMED
        }
        val claras = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.decorView.post {
            window.insetsController?.setSystemBarsAppearance(if (tema.oscuro) 0 else claras, claras)
        }
        raiz.addView(construirPestana(), MATCH_PARENT, WRAP_CONTENT)
        raiz.addView(construirNavegacion(), MATCH_PARENT, WRAP_CONTENT)
        raiz.addView(construirComandos(), MATCH_PARENT, WRAP_CONTENT)
        raiz.addView(piezas.linea(), MATCH_PARENT, dp(1))
        raiz.addView(construirCuerpo(), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        raiz.addView(piezas.linea(), MATCH_PARENT, dp(1))
        raiz.addView(construirProgreso(), MATCH_PARENT, WRAP_CONTENT)
        raiz.addView(construirEstado(), MATCH_PARENT, WRAP_CONTENT)
        return raiz
    }

    private fun construirPestana(): View {
        tituloPestana = piezas.texto()
        val pestana = piezas.fila().apply {
            background = piezas.fondo(tema.fondoPanel, radio = 8)
            setPadding(dp(12), 0, 0, 0)
            addView(android.widget.ImageView(context).apply { setImageResource(R.drawable.ic_carpeta) }, dp(20), dp(20))
            addView(tituloPestana, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
            addView(piezas.botonIcono(R.drawable.ic_cerrar, "Cerrar la ventana") { finishAndRemoveTask() }, dp(40), dp(40))
        }
        return piezas.fila().apply {
            setPadding(dp(6), dp(4), dp(12), 0)
            addView(pestana, dp(230), dp(40))
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(piezas.texto("Ventana $numero", tema.tamanoSecundario, tema.textoSecundario))
        }
    }

    private fun construirNavegacion(): View {
        val botonPanel = piezas.botonIcono(R.drawable.ic_menu, "Panel de navegación") { mostrarPanel(!panelAbierto) }
        // Con el panel oculto, llevar aquí lo arrastrado lo abre para soltarlo en otra carpeta.
        botonPanel.setOnDragListener { _, evento ->
            if (evento.action == DragEvent.ACTION_DRAG_ENTERED && !panelAbierto) mostrarPanel(true)
            Arrastre.actual != null && evento.action != DragEvent.ACTION_DROP
        }
        botonAtras = piezas.botonIcono(R.drawable.ic_atras, "Atrás") { atras() }
        botonAdelante = piezas.botonIcono(R.drawable.ic_adelante, "Adelante") { adelante() }
        botonActualizar = piezas.botonIcono(R.drawable.ic_actualizar, "Actualizar") { refrescar() }
        direccion = BarraDirecciones(this, piezas, ::ir, ::irA) { tramo, destino ->
            tramo.setOnDragListener { vista, evento ->
                recibir(evento, vista, { destino }) {
                    vista.background = if (it != null) piezas.fondo(tema.destino) else piezas.pulsable()
                }
            }
        }
        return piezas.fila().apply {
            setBackgroundColor(tema.fondoPanel)
            setPadding(dp(4), dp(4), dp(8), dp(4))
            addView(botonPanel, dp(40), dp(44))
            addView(botonAtras, dp(40), dp(44))
            addView(botonAdelante, dp(40), dp(44))
            addView(piezas.botonIcono(R.drawable.ic_subir, "Subir") { subir() }, dp(40), dp(44))
            addView(botonActualizar, dp(40), dp(44))
            addView(direccion, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) })
        }
    }

    private fun construirComandos(): View {
        val barra = piezas.fila().apply {
            setPadding(dp(4), 0, dp(4), dp(2))
            addView(piezas.boton("Ver", R.drawable.ic_ver, ::menuVer))
            addView(piezas.boton("Ordenar", R.drawable.ic_ordenar, ::menuOrdenar))
            addView(piezas.separadorVertical())
            addView(piezas.boton("Ventana nueva", R.drawable.ic_ventana) { ventanaNueva(carpeta, alLado = false) })
            addView(piezas.boton("Ventana al lado", R.drawable.ic_al_lado) { ventanaNueva(carpeta, alLado = true) })
        }
        return piezas.fila().apply {
            setBackgroundColor(tema.fondoPanel)
            addView(
                HorizontalScrollView(context).apply {
                    isHorizontalScrollBarEnabled = false
                    isHorizontalFadingEdgeEnabled = true
                    addView(barra)
                },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
            )
            addView(piezas.botonIcono(R.drawable.ic_opciones, "Opciones", ::menuOpciones), dp(44), dp(44))
        }
    }

    private fun construirCuerpo(): View {
        textoAviso = piezas.texto().apply { maxLines = 4 }
        botonAviso = piezas.boton("") {}
        aviso = piezas.columna().apply {
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(textoAviso)
            addView(botonAviso, WRAP_CONTENT, WRAP_CONTENT)
        }
        lista = ListaArchivos(this, piezas, ::abrir, ::mostrarEstado, ::empezarArrastre)
        vistaLista = Cuadricula(this, ::menuContextual) { quitarSeleccion() }.apply {
            adapter = lista
            selector = piezas.transparente
            setPadding(dp(4), dp(4), dp(4), dp(4))
            clipToPadding = false
            contentDescription = "Lista de archivos"
            setOnDragListener { vista, evento ->
                recibir(evento, vista, { destinoEn(evento) }) { destino -> lista.destino = destino.takeIf { it != carpeta } }
            }
        }
        vacia = piezas.texto("Esta carpeta está vacía", color = tema.textoSecundario).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(48), dp(16), 0)
            visibility = View.GONE
        }
        anclaMenu = View(this)
        marcoLista = FrameLayout(this).apply {
            addView(vacia, MATCH_PARENT, WRAP_CONTENT)
            addView(vistaLista, MATCH_PARENT, MATCH_PARENT)
            addView(anclaMenu, 1, 1)
        }
        cabecera = piezas.fila().apply { setPadding(dp(4), 0, dp(4), 0) }
        contenido = piezas.columna().apply {
            setBackgroundColor(tema.fondoLista)
            addView(aviso, MATCH_PARENT, WRAP_CONTENT)
            addView(cabecera, MATCH_PARENT, dp(36))
            addView(marcoLista, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        marcoLista.addOnLayoutChangeListener { _, izquierda, _, derecha, _, antesI, _, antesD, _ ->
            if (derecha - izquierda != antesD - antesI) marcoLista.post(::ajustarColumnas)
        }

        velo = View(this).apply {
            setBackgroundColor(0x66000000)
            setOnClickListener { mostrarPanel(false) }
        }
        panel = PanelNavegacion(this, piezas, ::ir, { DialogoMega.cuenta(this) }) { vista, evento, destino, resaltar ->
            recibir(evento, vista, { destino }) { resaltar(it != null) }
        }
        return FrameLayout(this).apply {
            addView(contenido, MATCH_PARENT, MATCH_PARENT)
            addView(velo, MATCH_PARENT, MATCH_PARENT)
            addView(panel, dp(ANCHO_PANEL), MATCH_PARENT)
            addOnLayoutChangeListener { cuerpo, izquierda, _, derecha, _, antesI, _, antesD, _ ->
                if (derecha - izquierda != antesD - antesI) cuerpo.post { ajustarAncho(derecha - izquierda) }
            }
        }
    }

    private fun construirProgreso(): View {
        progreso = piezas.texto(tamano = tema.tamanoSecundario).apply { setPadding(dp(12), 0, 0, 0) }
        filaProgreso = piezas.fila().apply {
            setBackgroundColor(tema.seleccion)
            addView(progreso, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(piezas.boton("Cancelar") { Operaciones.cancelar() })
        }
        return filaProgreso
    }

    private fun construirEstado(): View {
        estado = piezas.texto(tamano = tema.tamanoSecundario)
        textoLibres = piezas.texto(tamano = tema.tamanoSecundario, color = tema.textoSecundario)
        quitarSeleccion = piezas.boton("Quitar selección") { quitarSeleccion() }.apply { textSize = tema.tamanoSecundario }
        return piezas.fila().apply {
            setBackgroundColor(tema.fondoPanel)
            minimumHeight = dp(44)
            setPadding(dp(12), 0, dp(12), 0)
            addView(estado, WRAP_CONTENT, WRAP_CONTENT)
            addView(quitarSeleccion, WRAP_CONTENT, WRAP_CONTENT)
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(textoLibres, WRAP_CONTENT, WRAP_CONTENT)
        }
    }

    private fun ajustarAncho(ancho: Int) {
        val ahora = ancho < dp(ANCHO_CON_PANEL)
        if (ahora != estrecha) panelAbierto = !ahora
        estrecha = ahora
        botonActualizar.visibility = if (estrecha) View.GONE else View.VISIBLE
        mostrarPanel(panelAbierto)
    }

    private fun mostrarPanel(abierto: Boolean) {
        panelAbierto = abierto
        panel.visibility = if (abierto) View.VISIBLE else View.GONE
        velo.visibility = if (abierto && estrecha) View.VISIBLE else View.GONE
        panel.elevation = if (estrecha) dp(8).toFloat() else 0f
        (contenido.layoutParams as FrameLayout.LayoutParams).marginStart = if (abierto && !estrecha) dp(ANCHO_PANEL) else 0
        contenido.requestLayout()
    }

    private fun ajustarColumnas() {
        val ancho = marcoLista.width / resources.displayMetrics.density
        lista.columnas = when {
            ancho < 460 -> Columnas.SOLO_NOMBRE
            ancho < 700 -> Columnas.SIN_TIPO
            else -> Columnas.TODAS
        }
        rellenarCabecera()
    }

    private fun ponerVista(nueva: Vista) {
        lista.vista = nueva
        vistaLista.stretchMode = GridView.STRETCH_COLUMN_WIDTH
        when (nueva) {
            Vista.DETALLES -> vistaLista.numColumns = 1
            Vista.LISTA, Vista.ICONOS -> {
                vistaLista.numColumns = GridView.AUTO_FIT
                vistaLista.columnWidth = dp(if (nueva == Vista.LISTA) 230 else 112)
            }
        }
        // Las casillas de la vista anterior tienen otra forma y no se pueden reaprovechar.
        vistaLista.adapter = lista
        cabecera.visibility = if (nueva == Vista.DETALLES) View.VISIBLE else View.GONE
        rellenarCabecera()
    }

    private fun rellenarCabecera() {
        cabecera.removeAllViews()
        fun columna(criterio: Criterio, titulo: String, parametros: LinearLayout.LayoutParams, alFinal: Boolean = false) {
            val celda = piezas.fila().apply {
                if (alFinal) gravity = Gravity.CENTER_VERTICAL or Gravity.END
                background = piezas.pulsable()
                contentDescription = "Ordenar por ${criterio.titulo.lowercase()}"
                addView(piezas.texto(titulo, tema.tamanoSecundario, tema.textoSecundario))
                if (orden.criterio == criterio) {
                    val flecha = if (orden.descendente) R.drawable.ic_orden_baja else R.drawable.ic_orden_sube
                    addView(piezas.icono(flecha, tema.acento), dp(16), dp(16))
                }
                setOnClickListener { ordenarPor(orden.pulsar(criterio)) }
            }
            cabecera.addView(celda, parametros)
        }
        cabecera.addView(View(this), dp(12), 1)
        columna(Criterio.NOMBRE, "Nombre", LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        if (lista.columnas != Columnas.SOLO_NOMBRE) {
            columna(Criterio.FECHA, "Modificado", LinearLayout.LayoutParams(dp(ListaArchivos.ANCHO_FECHA), MATCH_PARENT))
            if (lista.columnas == Columnas.TODAS) {
                columna(Criterio.TIPO, "Tipo", LinearLayout.LayoutParams(dp(ListaArchivos.ANCHO_TIPO), MATCH_PARENT))
            }
            columna(Criterio.TAMANO, "Tamaño", LinearLayout.LayoutParams(dp(ListaArchivos.ANCHO_TAMANO), MATCH_PARENT), alFinal = true)
        }
        cabecera.addView(View(this), dp(12), 1)
    }

    // ---- Menús ----

    private fun menuVer(boton: View) = menu(boton) {
        opciones(this, 1, Vista.entries, lista.vista, { it.titulo }) {
            Opciones.vista = it
            ponerVista(it)
        }
        marca(this, "Extensiones de los archivos", Opciones.extensiones) {
            Opciones.extensiones = it
            abiertas.forEach { ventana -> ventana.lista.extensiones = it }
        }
        marca(this, "Elementos ocultos", Opciones.ocultos) {
            Opciones.ocultos = it
            abiertas.forEach { ventana -> ventana.refrescar() }
        }
    }

    private fun menuOrdenar(boton: View) = menu(boton) {
        opciones(this, 1, Criterio.entries, orden.criterio, { it.titulo }) { ordenarPor(orden.copy(criterio = it)) }
        opciones(this, 2, listOf(false, true), orden.descendente, { if (it) "Descendente" else "Ascendente" }) {
            ordenarPor(orden.copy(descendente = it))
        }
    }

    private fun menuOpciones(boton: View) = menu(boton) {
        opciones(addSubMenu("Tema"), 1, Tema.Modo.entries, Opciones.tema, { it.titulo }) { Tema.elegir(this@MainActivity, it) }
        addSubMenu("Pruebas").apply {
            orden(this, "Crear archivos de prueba") { crearPruebas() }
            orden(this, "Informe") { DialogosPrueba.informe(this@MainActivity) }
        }
        orden(this, "Licencias") { DialogoMega.licencias(this@MainActivity) }
    }

    /** Menú de la selección o, en un hueco, de la carpeta: con el botón derecho o con dos dedos. */
    private fun menuContextual(puntos: List<Pair<Float, Float>>) {
        val tocados = puntos.mapNotNull { (x, y) ->
            lista.archivos.getOrNull(vistaLista.pointToPosition(x.toInt(), y.toInt()))
        }
        if (tocados.isNotEmpty() && tocados.none { it in lista.seleccion }) {
            lista.seleccion.solo(tocados.first())
            lista.avisarSeleccion()
        }
        colocarAncla(puntos.first().first, puntos.first().second)
        val elegidos = if (tocados.isEmpty()) emptyList() else lista.seleccion.elementos
        menu(anclaMenu) {
            val unico = elegidos.singleOrNull()
            if (unico != null) {
                orden(this, "Abrir") { abrir(unico, aparte = false) }
                if (unico.esCarpeta) {
                    orden(this, "Abrir en ventana nueva") { ventanaNueva(unico, alLado = false) }
                    orden(this, "Abrir en ventana al lado") { ventanaNueva(unico, alLado = true) }
                }
            }
            if (elegidos.isNotEmpty()) {
                orden(this, "Cortar") { alPortapapeles(cortar = true) }
                orden(this, "Copiar") { alPortapapeles(cortar = false) }
            }
            val destino = if (elegidos.isEmpty()) carpeta else unico?.takeIf { it.esCarpeta }
            if (destino != null && Portapapeles.archivos.isNotEmpty()) orden(this, "Pegar") { pegar(destino) }
            orden(this, "Seleccionar todo") { seleccionarTodo() }
            if (elegidos.isEmpty()) orden(this, "Actualizar") { refrescar() } else orden(this, "Propiedades") { propiedades(elegidos) }
        }
    }

    private fun menu(ancla: View, rellenar: Menu.() -> Unit) = PopupMenu(this, ancla).run {
        menu.setGroupDividerEnabled(true)
        menu.rellenar()
        show()
    }

    private fun orden(menu: Menu, titulo: String, accion: () -> Unit) {
        menu.add(titulo).setOnMenuItemClickListener {
            accion()
            true
        }
    }

    private fun marca(menu: Menu, titulo: String, puesta: Boolean, accion: (Boolean) -> Unit) {
        menu.add(9, Menu.NONE, Menu.NONE, titulo).setCheckable(true).setChecked(puesta).setOnMenuItemClickListener {
            accion(!puesta)
            true
        }
    }

    private fun <T> opciones(menu: Menu, grupo: Int, valores: List<T>, actual: T, titulo: (T) -> String, accion: (T) -> Unit) {
        valores.forEach { valor ->
            menu.add(grupo, Menu.NONE, Menu.NONE, titulo(valor)).setCheckable(true).setChecked(valor == actual)
                .setOnMenuItemClickListener {
                    accion(valor)
                    true
                }
        }
        menu.setGroupCheckable(grupo, true, true)
    }

    private fun colocarAncla(x: Float, y: Float) {
        anclaMenu.x = x.coerceIn(0f, marcoLista.width.toFloat())
        anclaMenu.y = y.coerceIn(0f, marcoLista.height.toFloat())
    }

    private fun propiedades(elegidos: List<Elemento>) {
        val texto = if (elegidos.size == 1) {
            val elemento = elegidos.first()
            listOfNotNull(
                "Tipo: ${Tipos.descripcion(elemento)}",
                "Tamaño: ${Formatter.formatFileSize(this, elemento.tamano)}".takeIf { !elemento.esCarpeta },
                "Modificado: ${fechaLarga(elemento.modificado)}".takeIf { elemento.modificado > 0 },
                "Ubicación: ${tituloPestana.text}",
            ).joinToString("\n")
        } else {
            val archivos = elegidos.filter { !it.esCarpeta }
            "${archivos.size} archivos (${Formatter.formatFileSize(this, archivos.sumOf { it.tamano })})\n" +
                "${elegidos.size - archivos.size} carpetas"
        }
        AlertDialog.Builder(this)
            .setTitle(elegidos.singleOrNull()?.nombre ?: Operaciones.contar(elegidos.size))
            .setMessage(texto)
            .setPositiveButton("Cerrar", null)
            .show()
    }

    private fun fechaLarga(cuando: Long) =
        DateUtils.formatDateTime(this, cuando, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME)

    // ---- Contenido ----

    /** Lo que se ve de una carpeta, leído fuera del hilo principal. */
    private class Lectura(val carpeta: Elemento, val ruta: List<Elemento>, val hijos: List<Elemento>, val libres: Long?)

    private fun refrescar() {
        unidades = Unidades.locales(this) + Mega.unidad
        if (Unidades.de(unidades, carpeta.id) == null) carpeta = interna
        panel.rellenar(unidades, carpeta)
        botonAtras.isEnabled = historial.atras.isNotEmpty()
        botonAdelante.isEnabled = historial.adelante.isNotEmpty()
        val pedida = carpeta
        val unidad = Unidades.de(unidades, pedida.id) ?: return
        vigilante.vigilar(pedida.id.takeIf { unidad !is UnidadNube && this in visibles })
        if (!mostrarAviso(unidad)) {
            mostrarRuta(listOf(unidad.raiz))
            libres = null
            vacia.visibility = View.GONE
            lista.mostrar(emptyList())
            return
        }
        val turno = ++lectura
        val comoOrdenar = orden
        val conOcultos = Opciones.ocultos
        lector.execute {
            val resultado = runCatching { leer(unidad, pedida, comoOrdenar, conOcultos) }
            runOnUiThread {
                if (isDestroyed || turno != lectura || pedida != carpeta) return@runOnUiThread
                resultado.onSuccess {
                    carpeta = it.carpeta
                    mostrarRuta(it.ruta)
                    libres = it.libres
                    vacia.visibility = if (it.hijos.isEmpty() && aviso.visibility != View.VISIBLE) View.VISIBLE else View.GONE
                    lista.mostrar(it.hijos)
                    if (it.carpeta != pedida) panel.rellenar(unidades, carpeta)
                }.onFailure { avisar("No se puede abrir la carpeta: ${it.message}") }
            }
        }
    }

    private fun mostrarRuta(ruta: List<Elemento>) {
        tituloPestana.text = ruta.last().nombre
        // Es el nombre de la ventana en la lista de aplicaciones recientes.
        title = ruta.last().nombre
        setTaskDescription(android.app.ActivityManager.TaskDescription.Builder().setLabel(ruta.last().nombre).build())
        direccion.mostrar(ruta)
    }

    private fun leer(unidad: Unidad, pedida: Elemento, orden: Orden, conOcultos: Boolean): Lectura {
        // Si la han borrado mientras tanto, se vuelve a la raíz de su unidad.
        val actual = unidad.elemento(pedida.id)?.takeIf { it.esCarpeta } ?: unidad.raiz
        val hijos = try {
            unidad.listar(actual)
        } catch (e: IOException) {
            // Las carpetas protegidas de Android se muestran vacías.
            if (unidad is UnidadNube) throw e else emptyList()
        }
        val visibles = orden.aplicar(hijos.filter { conOcultos || !it.nombre.startsWith(".") })
        return Lectura(actual, Unidades.cadena(unidad, actual), visibles, unidad.libre(actual))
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
            else -> panel.rellenar(unidades, carpeta)
        }
    }

    private fun conectarMega() = DialogoMega.entrar(this) { ir(Mega.unidad.raiz) }

    private fun mostrarEstado() {
        val elegidos = lista.seleccion.elementos
        val tamano = elegidos.sumOf { it.tamano }
        estado.text = if (elegidos.isEmpty()) {
            Operaciones.contar(lista.count)
        } else {
            "${elegidos.size} de ${lista.count}" +
                if (elegidos.none { it.esCarpeta }) " (${Formatter.formatShortFileSize(this, tamano)})" else ""
        }
        quitarSeleccion.visibility = if (elegidos.isEmpty()) View.GONE else View.VISIBLE
        textoLibres.text = libres?.let { "${Formatter.formatShortFileSize(this, it)} libres" }.orEmpty()
    }

    private fun mostrarProgreso() {
        val actual = Operaciones.estado
        filaProgreso.visibility = if (actual == null) View.GONE else View.VISIBLE
        if (actual != null) {
            val porcentaje = if (actual.total > 0) " · ${actual.hecho * 100 / actual.total} %" else ""
            progreso.text = "${actual.titulo}$porcentaje"
        }
    }

    private fun ordenarPor(nuevo: Orden) {
        orden = nuevo
        Opciones.orden = nuevo
        rellenarCabecera()
        refrescar()
    }

    private fun quitarSeleccion() {
        lista.seleccion.vaciar()
        lista.avisarSeleccion()
    }

    private fun seleccionarTodo() {
        lista.seleccion.todo(lista.archivos)
        lista.avisarSeleccion()
    }

    private fun alPortapapeles(cortar: Boolean) {
        val elegidos = lista.seleccion.elementos
        if (elegidos.isEmpty()) return
        Portapapeles.poner(elegidos, cortar)
        avisar("${if (cortar) "Cortado" else "Copiado"}: ${Operaciones.contar(elegidos.size)}. Ahora pega donde quieras")
    }

    private fun pegar(destino: Elemento) {
        val archivos = Portapapeles.archivos
        if (archivos.isEmpty()) return
        val mover = Portapapeles.cortado
        // Lo cortado solo se puede pegar una vez.
        if (mover) Portapapeles.vaciar()
        transferir(archivos, destino, mover)
    }

    // ---- Navegación y ventanas ----

    private fun ir(destino: Elemento) {
        if (estrecha) mostrarPanel(false)
        if (destino == carpeta) return
        historial.salirDe(carpeta)
        cambiarA(destino)
    }

    /** Va a la dirección escrita; si es un archivo, lo abre. */
    private fun irA(escrito: String) {
        val donde = unidades
        lector.execute {
            val busqueda = runCatching { Unidades.buscar(donde, escrito) }
            val hallado = busqueda.getOrNull()
            runOnUiThread {
                // Sin el texto: el informe no lleva nombres.
                Pruebas.anotar("dirección: ${busqueda.exceptionOrNull() ?: if (hallado != null) "encontrada" else "no encontrada"}")
                when {
                    isDestroyed -> Unit
                    hallado == null -> avisar("No se encuentra «$escrito»")
                    else -> abrir(hallado, aparte = false)
                }
            }
        }
    }

    private fun cambiarA(destino: Elemento) {
        carpeta = destino
        lista.seleccion.vaciar()
        refrescar()
        vistaLista.setSelection(0)
    }

    private fun subir(siNoHay: () -> Unit = {}) {
        val actual = carpeta
        val unidad = Unidades.de(unidades, actual.id) ?: return siNoHay()
        lector.execute {
            val padre = runCatching { unidad.padre(actual) }.getOrNull()
            runOnUiThread {
                if (!isDestroyed && carpeta == actual) {
                    if (padre == null) siNoHay() else ir(padre)
                }
            }
        }
    }

    private fun atras(): Boolean = historial.retroceder(carpeta)?.also(::cambiarA) != null

    private fun adelante(): Boolean = historial.avanzar(carpeta)?.also(::cambiarA) != null

    /** El Atrás de Android cierra lo que esté encima o sube un nivel; en la raíz de la unidad, sale sin cerrar la ventana. */
    private fun gestoAtras() {
        when {
            direccion.editando -> direccion.cerrar()
            estrecha && panelAbierto -> mostrarPanel(false)
            lista.seleccion.cantidad > 0 -> quitarSeleccion()
            else -> subir(siNoHay = { moveTaskToBack(true) })
        }
    }

    private fun abrir(archivo: Elemento) = abrir(archivo, aparte = Teclas.ctrl)

    private fun abrir(archivo: Elemento, aparte: Boolean) {
        when {
            !archivo.esCarpeta -> Unidades.de(unidades, archivo.id)?.let { apertura.abrir(archivo, it) }
            aparte -> ventanaNueva(archivo, alLado = false)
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
        val ctrl = evento.isCtrlPressed
        val alt = evento.isAltPressed
        when {
            ctrl && evento.isShiftPressed && codigo == KeyEvent.KEYCODE_2 -> ponerVista(Vista.ICONOS)
            ctrl && evento.isShiftPressed && codigo == KeyEvent.KEYCODE_5 -> ponerVista(Vista.LISTA)
            ctrl && evento.isShiftPressed && codigo == KeyEvent.KEYCODE_6 -> ponerVista(Vista.DETALLES)
            ctrl && codigo == KeyEvent.KEYCODE_N -> ventanaNueva(carpeta, alLado = false)
            ctrl && codigo == KeyEvent.KEYCODE_W -> finishAndRemoveTask()
            ctrl && codigo == KeyEvent.KEYCODE_A -> seleccionarTodo()
            ctrl && codigo == KeyEvent.KEYCODE_C -> alPortapapeles(cortar = false)
            ctrl && codigo == KeyEvent.KEYCODE_X -> alPortapapeles(cortar = true)
            ctrl && codigo == KeyEvent.KEYCODE_V -> pegar(carpeta)
            ctrl && codigo == KeyEvent.KEYCODE_L || alt && codigo == KeyEvent.KEYCODE_D -> direccion.editar()
            alt && codigo == KeyEvent.KEYCODE_DPAD_UP -> subir()
            alt && codigo == KeyEvent.KEYCODE_DPAD_LEFT -> atras()
            alt && codigo == KeyEvent.KEYCODE_DPAD_RIGHT || codigo == KeyEvent.KEYCODE_FORWARD -> adelante()
            codigo == KeyEvent.KEYCODE_ESCAPE && lista.seleccion.cantidad > 0 -> quitarSeleccion()
            codigo == KeyEvent.KEYCODE_F5 -> refrescar()
            else -> return super.onKeyDown(codigo, evento)
        }
        return true
    }

    // ---- Arrastre ----

    private fun empezarArrastre(vista: View, archivos: List<Elemento>, puntero: Puntero) {
        val arrastre = Arrastre(archivos, puntero, numero, carpeta, vista)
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
        val cartel = piezas.texto(etiqueta).apply {
            background = piezas.fondo(tema.seleccion, radio = 6, conBorde = true)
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

    private fun recibir(evento: DragEvent, vista: View, destinoDe: () -> Elemento, resaltar: (Elemento?) -> Unit): Boolean {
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
                soltar(arrastre, destino, vista, evento)
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                resaltar(null)
                // Todas las vistas reciben el final; se libera cuando ya lo han hecho todas.
                vistaLista.post {
                    if (Arrastre.actual === arrastre) Arrastre.actual = null
                    if (estrecha && panelAbierto) mostrarPanel(false)
                }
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

    private fun soltar(arrastre: Arrastre, destino: Elemento, vista: View, evento: DragEvent) {
        val accion = accionPara(arrastre, destino)
        // Con el dedo, soltar donde se empezó es solo haber mantenido pulsado para seleccionar.
        if (accion == Accion.PREGUNTAR && destino == arrastre.carpetaOrigen) return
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
        if (vista === vistaLista) colocarAncla(evento.x, evento.y) else colocarAncla(marcoLista.width / 3f, marcoLista.height / 3f)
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
        avisar("Creando archivos de prueba…")
        lector.execute {
            val resultado = runCatching(DialogosPrueba::crearArchivos)
            runOnUiThread {
                resultado.onFailure { avisar("No se han podido crear: ${it.message}") }
                resultado.onSuccess { base ->
                    if (isDestroyed) return@runOnUiThread
                    if (base.path == carpeta.id) refrescar() else ir(Elemento.de(base))
                }
            }
        }
    }

    private fun pedirPermiso() {
        startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
    }

    private fun avisar(mensaje: String) = Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show()

    companion object {
        private const val NUMERO = "numero"
        const val CARPETA = "carpeta"
        private const val VISTA = "vista"
        private const val ATRAS = "atras"
        private const val ADELANTE = "adelante"
        private const val ANCHO_PANEL = 220

        /** Ancho mínimo de la ventana, en dp, para dejar el panel siempre a la vista. */
        private const val ANCHO_CON_PANEL = 600
        private var ultimoNumero = 0

        // Varios hilos: una lectura lenta de la nube no debe parar las demás ventanas.
        private val lector = Executors.newCachedThreadPool()
        private val interna get() = Elemento.de(Environment.getExternalStorageDirectory())

        /** El nombre definitivo y los demás datos se completan al leer la carpeta. */
        private fun porLeer(id: String) = Elemento(id, File(id).name, esCarpeta = true)

        /** Ventanas vivas y ventanas en pantalla; solo se usan desde el hilo principal. */
        val abiertas = mutableListOf<MainActivity>()
        val visibles = mutableListOf<MainActivity>()
    }
}
