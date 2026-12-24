package app.explorador

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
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
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import app.explorador.mega.DialogoMega
import app.explorador.mega.Mega
import java.io.File
import java.util.concurrent.Executors

/**
 * Una ventana del explorador. Cada una es una tarea de Android independiente, con una o dos vistas
 * ([Zona]) y sus pestañas. Los comandos actúan sobre la vista en la que se está trabajando.
 */
class MainActivity : Activity() {
    private lateinit var tema: Tema
    private lateinit var piezas: Piezas
    private lateinit var barraComandos: BarraComandos
    private lateinit var barraProgreso: BarraProgreso
    private lateinit var mensaje: Mensaje
    private lateinit var dialogos: Dialogos
    private lateinit var panel: PanelNavegacion
    private lateinit var velo: View

    // Huecos en los que se colocan las piezas de cada vista.
    private lateinit var cabezas: LinearLayout
    private lateinit var cuerpos: LinearLayout
    private lateinit var pies: LinearLayout
    private lateinit var divisor: Divisor

    private var numero = 0
    var unidades: List<Unidad> = emptyList()
        private set
    private lateinit var distribucion: Distribucion
    private val zonas = LinkedHashMap<Grupo, Zona>()
    private val zona get() = zonas.getValue(distribucion.actual)

    /** Parte del ancho, o del alto, que ocupa la primera vista. */
    private var reparto = 0.5f

    // La vista activa, para las órdenes que actúan sobre ella.
    private val lista get() = zona.lista
    private val carpeta get() = zona.carpeta
    private val enPapelera get() = zona.enPapelera

    /** En ventanas estrechas el panel se superpone y solo se ve al pedirlo. */
    private var estrecha = false
    private var panelAbierto = true

    /** Sin ancho para dos vistas, van una encima de la otra. */
    private var apiladas = false

    private var preguntaAbierta: Pair<Pregunta, AlertDialog>? = null

    private val apertura by lazy { Apertura(this, lector) }
    private val alCambiarUnidades = object : StorageManager.StorageVolumeCallback() {
        override fun onStateChanged(volumen: StorageVolume) = refrescar()
    }

    override fun onCreate(guardado: Bundle?) {
        super.onCreate(guardado)
        Opciones.iniciar(this)
        numero = guardado?.getInt(NUMERO) ?: (ultimoNumero + 1)
        ultimoNumero = maxOf(ultimoNumero, numero)
        reparto = guardado?.getFloat(REPARTO, 0.5f) ?: 0.5f
        distribucion = inicial(guardado)
        if (guardado == null) {
            val desdeIcono = intent.hasCategory(Intent.CATEGORY_LAUNCHER)
            Pruebas.anotar("ventana $numero creada ${if (desdeIcono) "desde el icono" else "desde la app"}; ya había ${abiertas.size}")
            if (desdeIcono && abiertas.isNotEmpty()) Pruebas.superada(this, Pruebas.Prueba.ICONO)
            if (abiertas.isEmpty()) {
                apertura.limpiar()
                val locales = Unidades.locales(this)
                Operaciones.entreCopias { locales.forEach { it.papelera.limpiarParciales() } }
            }
        }
        abiertas += this
        Mega.iniciar(this)
        Operaciones.alCambiar = {
            abiertas.forEach { it.mostrarTareas() }
            repartirPreguntas()
        }
        Mega.alCambiar = { archivos -> abiertas.forEach { it.megaHaCambiado(archivos) } }

        tema = Tema.actual(this)
        piezas = Piezas(this, tema)
        dialogos = Dialogos(this, piezas)
        leerUnidades()
        setContentView(construir())
        sincronizar()
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::gestoAtras)
        mostrarTareas()
    }

    /** Lo que tenía esta ventana, lo que se le ha pedido abrir o las pestañas de la última que hubo. */
    private fun inicial(guardado: Bundle?): Distribucion {
        Sesion.leer(guardado?.getString(DISTRIBUCION) ?: intent.getStringExtra(DISTRIBUCION))?.let { return it }
        val pedida = intent.getStringExtra(CARPETA)
        if (pedida != null) return Distribucion(listOf(Grupo(listOf(pestanaEn(Elemento(pedida, File(pedida).name, esCarpeta = true))))))
        // Otra ventana puede no estar viva y seguir en la lista de recientes: volverá con sus propias pestañas.
        val sola = abiertas.isEmpty() && getSystemService(ActivityManager::class.java).appTasks.size <= 1
        val anterior = if (guardado == null && sola && Opciones.recuperar) Sesion.leer(Opciones.sesion) else null
        return anterior ?: Distribucion(listOf(Grupo(listOf(pestanaEn(interna)))))
    }

    private fun pestanaEn(destino: Elemento) = Pestana(destino, vista = Opciones.vista, orden = Opciones.orden)

    override fun onStart() {
        super.onStart()
        visibles += this
        if (visibles.size > 1) Pruebas.superada(this, Pruebas.Prueba.VISIBLES)
        getSystemService(StorageManager::class.java).registerStorageVolumeCallback(mainExecutor, alCambiarUnidades)
        repartirPreguntas()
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
        zonas.values.forEach(Zona::dejarDeVigilar)
        if (!distribucion.vacia) Opciones.sesion = Sesion.escribir(distribucion)
        getSystemService(StorageManager::class.java).unregisterStorageVolumeCallback(alCambiarUnidades)
        soltarPregunta()
        repartirPreguntas()
        super.onStop()
    }

    override fun onDestroy() {
        abiertas -= this
        super.onDestroy()
    }

    override fun onSaveInstanceState(salida: Bundle) {
        super.onSaveInstanceState(salida)
        salida.putInt(NUMERO, numero)
        salida.putFloat(REPARTO, reparto)
        if (!distribucion.vacia) salida.putString(DISTRIBUCION, Sesion.escribir(distribucion))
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
        cabezas = LinearLayout(this)
        pies = LinearLayout(this)
        barraProgreso = BarraProgreso(this, piezas)
        raiz.addView(cabezas, MATCH_PARENT, WRAP_CONTENT)
        raiz.addView(construirComandos(), MATCH_PARENT, WRAP_CONTENT)
        raiz.addView(piezas.linea(), MATCH_PARENT, dp(1))
        raiz.addView(construirCentro(), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        raiz.addView(piezas.linea(), MATCH_PARENT, dp(1))
        raiz.addView(barraProgreso, MATCH_PARENT, WRAP_CONTENT)
        raiz.addView(pies, MATCH_PARENT, WRAP_CONTENT)
        return raiz
    }

    private fun construirComandos(): View {
        val fuera = { !enPapelera }
        val conSeleccion = { lista.seleccion.cantidad > 0 }
        val comandos = listOf(
            Comando("Nueva carpeta", R.drawable.ic_carpeta_nueva, conTexto = true, visible = fuera) { nuevaCarpeta() },
            Comando("Cortar", R.drawable.ic_cortar, separado = true, visible = fuera, disponible = conSeleccion) { alPortapapeles(cortar = true) },
            Comando("Copiar", R.drawable.ic_copiar, visible = fuera, disponible = conSeleccion) { alPortapapeles(cortar = false) },
            Comando("Pegar", R.drawable.ic_pegar, visible = fuera, disponible = { Portapapeles.archivos.isNotEmpty() }) { pegar(carpeta) },
            Comando("Cambiar nombre", R.drawable.ic_renombrar, visible = fuera, disponible = conSeleccion) { renombrar() },
            Comando("Eliminar", R.drawable.ic_papelera, visible = fuera, disponible = conSeleccion) { eliminar(lista.seleccion.elementos) },
            Comando("Restaurar", R.drawable.ic_restaurar, conTexto = true, visible = { enPapelera }, disponible = conSeleccion) { restaurar() },
            Comando(
                "Vaciar papelera", R.drawable.ic_papelera, conTexto = true, visible = { enPapelera }, disponible = { lista.count > 0 },
            ) { vaciarPapelera() },
            Comando("Deshacer", R.drawable.ic_deshacer, separado = true, disponible = { Registro.ultimo != null }) { deshacer() },
            Comando("Rehacer", R.drawable.ic_rehacer, disponible = { Registro.ultimoDeshecho != null }) { deshacer(rehacer = true) },
            Comando("Ver", R.drawable.ic_ver, conTexto = true, separado = true, accion = ::menuVer),
            Comando("Ordenar", R.drawable.ic_ordenar, conTexto = true, accion = ::menuOrdenar),
            Comando("Vista doble", R.drawable.ic_vista_doble, conTexto = true, separado = true) { alternarVistaDoble() },
            Comando("Ventana nueva", R.drawable.ic_ventana, conTexto = true) { ventanaNueva(carpeta, alLado = false) },
            Comando("Ventana al lado", R.drawable.ic_al_lado, conTexto = true) { ventanaNueva(carpeta, alLado = true) },
        )
        barraComandos = BarraComandos(this, piezas, comandos, piezas.botonIcono(R.drawable.ic_opciones, "Opciones", ::menuOpciones))
        return barraComandos
    }

    private fun construirCentro(): View {
        cuerpos = LinearLayout(this)
        divisor = Divisor(this, piezas) { parte ->
            reparto = parte
            repartir()
        }
        velo = View(this).apply {
            setBackgroundColor(0x66000000)
            setOnClickListener { mostrarPanel(false) }
        }
        panel = PanelNavegacion(this, piezas, ::ir, { DialogoMega.cuenta(this) }) { vista, evento, destino, resaltar ->
            recibir(evento, zona, vista, { destino }) { resaltar(it != null) }
        }
        mensaje = Mensaje(this, piezas)
        return FrameLayout(this).apply {
            addView(cuerpos, MATCH_PARENT, MATCH_PARENT)
            addView(velo, MATCH_PARENT, MATCH_PARENT)
            addView(panel, dp(ANCHO_PANEL), MATCH_PARENT)
            val abajo = FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM)
            addView(mensaje, abajo.apply { setMargins(dp(12), 0, dp(12), dp(12)) })
            addOnLayoutChangeListener { centro, izquierda, _, derecha, _, antesI, _, antesD, _ ->
                if (derecha - izquierda != antesD - antesI) centro.post { ajustarAncho(derecha - izquierda) }
            }
        }
    }

    // ---- Vistas y pestañas ----

    val enDoble get() = distribucion.doble

    fun enFoco(zona: Zona) = distribucion.actual === zona.grupo

    /** La vista que se toca pasa a ser la activa. No se vuelve a montar nada: el toque sigue en marcha. */
    fun enfocar(zona: Zona) {
        if (enFoco(zona) || zonas[zona.grupo] !== zona) return
        distribucion.enfocar(zona.grupo)
        alCambiarFoco()
    }

    private fun alCambiarFoco() {
        zonas.values.forEach(Zona::mostrarPestanas)
        panel.rellenar(unidades, carpeta)
        actualizarComandos()
        mostrarTitulo()
    }

    private fun cambiar(accion: Distribucion.() -> Unit) {
        zonas.values.forEach(Zona::guardar)
        distribucion.accion()
        if (distribucion.vacia) finishAndRemoveTask() else sincronizar()
    }

    /** Lleva a la pantalla lo que diga [distribucion]. */
    private fun sincronizar() {
        val sobran = zonas.keys.filter { it !in distribucion.grupos }
        sobran.forEach { zonas.remove(it)?.dejarDeVigilar() }
        val nuevas = distribucion.grupos.filter { it !in zonas }
        nuevas.forEach { zonas[it] = Zona(this, it, piezas) }
        if (sobran.isNotEmpty() || nuevas.isNotEmpty()) colocar()
        zonas.values.forEach(Zona::mostrarActiva)
        alCambiarFoco()
    }

    /** Las piezas de cada vista: en columnas, o cada vista entera una encima de la otra. */
    private fun colocar() {
        val vistas = distribucion.grupos.map(zonas::getValue)
        vistas.flatMap { listOf(it.cabeza, it.cuerpo, it.pie) }.forEach { (it.parent as? ViewGroup)?.removeView(it) }
        listOf(cabezas, cuerpos, pies).forEach { it.removeAllViews() }
        val enPila = apiladas && vistas.size > 1
        cabezas.visibility = if (enPila) View.GONE else View.VISIBLE
        pies.visibility = cabezas.visibility
        cuerpos.orientation = if (enPila) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        divisor.vertical = enPila
        vistas.forEachIndexed { i, vista ->
            vista.botonPanel.visibility = if (i == 0) View.VISIBLE else View.GONE
            if (i > 0) cuerpos.addView(divisor, if (enPila) MATCH_PARENT else dp(Divisor.GROSOR), if (enPila) dp(Divisor.GROSOR) else MATCH_PARENT)
            if (enPila) {
                val columna = piezas.columna().apply {
                    addView(vista.cabeza, MATCH_PARENT, WRAP_CONTENT)
                    addView(vista.cuerpo, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                    addView(vista.pie, MATCH_PARENT, WRAP_CONTENT)
                }
                cuerpos.addView(columna, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            } else {
                cabezas.addView(vista.cabeza, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                cuerpos.addView(vista.cuerpo, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
                pies.addView(vista.pie, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
        }
        repartir()
    }

    /** Aplica [reparto]. Arriba y abajo, el corte va alineado con el divisor aunque el panel ocupe sitio. */
    private fun repartir() {
        if (!distribucion.doble || cuerpos.childCount < 3) return
        (cuerpos.getChildAt(0).layoutParams as LinearLayout.LayoutParams).weight = reparto
        (cuerpos.getChildAt(2).layoutParams as LinearLayout.LayoutParams).weight = 1 - reparto
        cuerpos.requestLayout()
        if (apiladas) return
        val margen = if (panelAbierto && !estrecha) dp(ANCHO_PANEL) else 0
        val total = (cuerpos.parent as View).width
        if (total == 0) return
        val corte = margen + ((total - margen - dp(Divisor.GROSOR)) * reparto).toInt() + dp(Divisor.GROSOR) / 2
        for (barra in listOf(cabezas, pies)) {
            (barra.getChildAt(0).layoutParams as LinearLayout.LayoutParams).run {
                width = corte
                weight = 0f
            }
            barra.requestLayout()
        }
    }

    private fun ajustarAncho(ancho: Int) {
        val ahora = ancho < dp(ANCHO_CON_PANEL)
        if (ahora != estrecha) panelAbierto = !ahora
        estrecha = ahora
        val pila = ancho < dp(ANCHO_DOBLE)
        if (pila != apiladas) {
            apiladas = pila
            if (distribucion.doble) colocar()
        }
        mostrarPanel(panelAbierto)
    }

    fun alternarPanel() = mostrarPanel(!panelAbierto)

    fun mostrarPanel(abierto: Boolean) {
        panelAbierto = abierto
        panel.visibility = if (abierto) View.VISIBLE else View.GONE
        velo.visibility = if (abierto && estrecha) View.VISIBLE else View.GONE
        panel.elevation = if (estrecha) dp(8).toFloat() else 0f
        (cuerpos.layoutParams as FrameLayout.LayoutParams).marginStart = if (abierto && !estrecha) dp(ANCHO_PANEL) else 0
        cuerpos.requestLayout()
        repartir()
    }

    private fun nuevaPestana(destino: Elemento = interna, enLaOtra: Boolean = false) =
        cambiar { abrir(pestanaEn(destino), enLaOtra) }

    private fun cerrarPestana(pestana: Pestana) {
        // La última se cierra con la ventana, que antes guarda sus pestañas para la próxima vez.
        if (distribucion.grupos.sumOf { it.pestanas.size } == 1) finishAndRemoveTask() else cambiar { quitar(pestana) }
    }

    private fun alternarVistaDoble() = cambiar { if (doble) juntar() else pasarALaOtra(actual.activa) }

    /** Saca la pestaña de esta ventana y la abre en otra nueva. Si es la única, abre otra igual. */
    private fun aVentanaNueva(pestana: Pestana) {
        val unica = distribucion.grupos.sumOf { it.pestanas.size } == 1
        abrirVentana(alLado = false) { putExtra(DISTRIBUCION, Sesion.escribir(pestana)) }
        if (!unica) cambiar { quitar(pestana) }
    }

    /** Trae una pestaña de cualquier ventana a una vista de esta. */
    private fun traer(pestana: Pestana, desde: MainActivity, grupo: Grupo, indice: Int = grupo.pestanas.size) {
        if (desde !== this) desde.cambiar { quitar(pestana) }
        cambiar { mover(pestana, grupo, indice) }
    }

    private fun menuPestana(pestana: Pestana, ancla: View) = menu(ancla) {
        orden(this, "Abrir en ventana nueva") { aVentanaNueva(pestana) }
        orden(this, if (distribucion.doble) "Pasar a la otra vista" else "Añadir a vista doble") { cambiar { pasarALaOtra(pestana) } }
        val otras = abiertas.filter { it !== this@MainActivity }
        if (otras.isNotEmpty()) {
            val destino = addSubMenu("Pasar a otra ventana")
            otras.forEach { otra ->
                orden(destino, otra.title.toString()) { 
                    otra.traer(pestana, this@MainActivity, otra.distribucion.actual)
                    otra.alFrente()
                }
            }
        }
        orden(this, "Duplicar") { cambiar { grupoDe(pestana)?.insertar(pestana.duplicar()) } }
        if (distribucion.doble) orden(this, "Cerrar la vista doble") { cambiar { juntar() } }
        orden(this, "Cerrar") { cerrarPestana(pestana) }
    }

    fun gestosPestanas(zona: Zona) = object : BarraPestanas.Oyente {
        private var esperando: Pestana? = null

        override fun elegir(pestana: Pestana) = cambiar { zona.grupo.activar(pestana) }
        override fun cerrar(pestana: Pestana) = cerrarPestana(pestana)
        override fun nueva() = nuevaPestana()
        override fun menu(pestana: Pestana, ancla: View) = menuPestana(pestana, ancla)

        override fun arrastrar(pestana: Pestana, vista: View, puntero: Puntero) {
            ArrastrePestana.actual = ArrastrePestana(pestana, this@MainActivity, puntero)
            val datos = ClipData("Pestaña", arrayOf(ArrastrePestana.MIME), ClipData.Item(pestana.carpeta.nombre))
            val marcas = soloEstaApp or View.DRAG_FLAG_OPAQUE
            if (!vista.startDragAndDrop(datos, sombra(pestana.carpeta.nombre), null, marcas)) ArrastrePestana.actual = null
        }

        override fun archivosSobre(pestana: Pestana, vista: View, evento: DragEvent, resaltar: (Boolean) -> Unit): Boolean {
            when (evento.action) {
                // Al esperar encima se abre, para poder entrar en sus carpetas.
                DragEvent.ACTION_DRAG_ENTERED -> {
                    esperando = pestana
                    vista.postDelayed({ if (esperando === pestana && Arrastre.actual != null) elegir(pestana) }, ESPERA_PESTANA)
                }
                DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DROP, DragEvent.ACTION_DRAG_ENDED -> esperando = null
            }
            return recibir(evento, zona, vista, { pestana.carpeta }) { resaltar(it != null) }
        }

        override fun soltar(arrastre: ArrastrePestana, indice: Int) {
            if (arrastre.pestana in zona.grupo.pestanas || sigueAbierta(arrastre)) {
                traer(arrastre.pestana, arrastre.ventana, zona.grupo, indice)
            }
        }
    }

    private fun sigueAbierta(arrastre: ArrastrePestana) =
        arrastre.ventana in abiertas && arrastre.ventana.distribucion.grupoDe(arrastre.pestana) != null

    /** Una pestaña soltada sobre los archivos: en su propia vista va a una ventana nueva; en otra, se queda allí. */
    fun recibirPestana(evento: DragEvent, zona: Zona, resaltar: (Boolean) -> Unit): Boolean {
        val arrastre = ArrastrePestana.actual ?: return false
        when (evento.action) {
            DragEvent.ACTION_DRAG_STARTED -> return evento.clipDescription?.hasMimeType(ArrastrePestana.MIME) == true
            DragEvent.ACTION_DRAG_ENTERED -> resaltar(true)
            DragEvent.ACTION_DRAG_EXITED -> resaltar(false)
            DragEvent.ACTION_DROP -> {
                resaltar(false)
                when {
                    !sigueAbierta(arrastre) -> Unit
                    arrastre.pestana !in zona.grupo.pestanas -> traer(arrastre.pestana, arrastre.ventana, zona.grupo)
                    distribucion.grupos.sumOf { it.pestanas.size } > 1 -> aVentanaNueva(arrastre.pestana)
                }
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                resaltar(false)
                panel.post { if (ArrastrePestana.actual === arrastre) ArrastrePestana.actual = null }
            }
        }
        return true
    }

    // ---- Avisos de las vistas ----

    private fun leerUnidades() {
        val locales = Unidades.locales(this)
        unidades = locales + UnidadPapelera(locales) + Mega.unidad
    }

    private fun refrescar() {
        leerUnidades()
        panel.rellenar(unidades, carpeta)
        zonas.values.forEach(Zona::refrescar)
    }

    private fun megaHaCambiado(archivos: Boolean) {
        panel.rellenar(unidades, carpeta)
        zonas.values.forEach { it.megaHaCambiado(archivos) }
    }

    fun alCambiarCarpeta(zona: Zona) {
        if (enFoco(zona)) panel.rellenar(unidades, carpeta)
    }

    fun alNavegar() {
        if (estrecha) mostrarPanel(false)
    }

    /** Es el nombre de la ventana en la lista de aplicaciones recientes. */
    fun mostrarTitulo() {
        val nombre = carpeta.nombre
        if (title == nombre) return
        title = nombre
        setTaskDescription(ActivityManager.TaskDescription.Builder().setLabel(nombre).build())
    }

    fun actualizarComandos() {
        // Mientras se monta la ventana, todavía no hay vista activa.
        if (distribucion.actual in zonas) barraComandos.actualizar()
    }

    private fun ponerVista(nueva: Vista) = zona.ponerVista(nueva)
    private fun quitarSeleccion() = zona.quitarSeleccion()
    private fun seleccionarTodo() = zona.seleccionarTodo()

    // ---- Menús ----

    private fun menuVer(boton: View) = menu(boton) {
        opciones(this, 1, Vista.entries, zona.pestana.vista, { it.titulo }) {
            Opciones.vista = it
            ponerVista(it)
        }
        marca(this, "Extensiones de los archivos", Opciones.extensiones) {
            Opciones.extensiones = it
            abiertas.forEach { ventana -> ventana.zonas.values.forEach { zona -> zona.lista.extensiones = it } }
        }
        marca(this, "Elementos ocultos", Opciones.ocultos) {
            Opciones.ocultos = it
            abiertas.forEach { ventana -> ventana.refrescar() }
        }
    }

    private fun menuOrdenar(boton: View) = menu(boton) {
        val orden = zona.pestana.orden
        opciones(this, 1, Criterio.entries, orden.criterio, { it.titulo }) { zona.ordenarPor(orden.copy(criterio = it)) }
        opciones(this, 2, listOf(false, true), orden.descendente, { if (it) "Descendente" else "Ascendente" }) {
            zona.ordenarPor(orden.copy(descendente = it))
        }
    }

    private fun menuOpciones(boton: View) = menu(boton) {
        opciones(addSubMenu("Tema"), 1, Tema.Modo.entries, Opciones.tema, { it.titulo }) { Tema.elegir(this@MainActivity, it) }
        opciones(addSubMenu("Posición de las pestañas"), 1, Lado.entries, Opciones.ladoPestanas, { it.titulo }) {
            Opciones.ladoPestanas = it
            abiertas.forEach { ventana -> ventana.zonas.values.forEach(Zona::colocarPestanas) }
        }
        opciones(addSubMenu("Ctrl + doble clic en una carpeta abre"), 1, Aparte.entries, Opciones.aparte, { it.titulo }) {
            Opciones.aparte = it
        }
        marca(this, "Recuperar las pestañas al abrir", Opciones.recuperar) { Opciones.recuperar = it }
        addSubMenu("Pruebas").apply {
            orden(this, "Crear archivos de prueba") { crearPruebas() }
            orden(this, "Informe") { DialogosPrueba.informe(this@MainActivity) }
        }
        orden(this, "Licencias") { DialogoMega.licencias(this@MainActivity) }
    }

    /** Menú de la selección o, en un hueco, de la carpeta: con el botón derecho o con dos dedos. */
    fun menuContextual(zona: Zona, puntos: List<Pair<Float, Float>>) {
        enfocar(zona)
        val tocados = puntos.mapNotNull { (x, y) ->
            lista.archivos.getOrNull(zona.vistaLista.pointToPosition(x.toInt(), y.toInt()))
        }
        if (tocados.isNotEmpty() && tocados.none { it in lista.seleccion }) {
            lista.seleccion.solo(tocados.first())
            lista.avisarSeleccion()
        }
        val ancla = zona.ancla(puntos.first().first, puntos.first().second)
        val elegidos = if (tocados.isEmpty()) emptyList() else lista.seleccion.elementos
        menu(ancla) {
            val unico = elegidos.singleOrNull()
            if (enPapelera) {
                if (elegidos.isNotEmpty()) {
                    orden(this, "Restaurar") { restaurar() }
                    orden(this, "Borrar para siempre") { borrarParaSiempre(elegidos) }
                } else if (lista.count > 0) {
                    orden(this, "Vaciar papelera") { vaciarPapelera() }
                }
                orden(this, "Seleccionar todo") { seleccionarTodo() }
                return@menu
            }
            if (unico != null) {
                orden(this, "Abrir") { abrirAqui(unico) }
                if (unico.esCarpeta) {
                    orden(this, "Abrir en pestaña nueva") { nuevaPestana(unico) }
                    orden(this, "Abrir en la otra vista") { nuevaPestana(unico, enLaOtra = true) }
                    orden(this, "Abrir en ventana nueva") { ventanaNueva(unico, alLado = false) }
                    orden(this, "Abrir en ventana al lado") { ventanaNueva(unico, alLado = true) }
                }
            }
            if (elegidos.isNotEmpty()) {
                orden(this, "Cortar") { alPortapapeles(cortar = true) }
                orden(this, "Copiar") { alPortapapeles(cortar = false) }
                if (Compartir.sePuede(elegidos)) orden(this, "Compartir") { Compartir.enviar(this@MainActivity, elegidos) }
            }
            val destino = if (elegidos.isEmpty()) carpeta else unico?.takeIf { it.esCarpeta }
            if (destino != null && Portapapeles.archivos.isNotEmpty()) orden(this, "Pegar") { pegar(destino) }
            if (elegidos.isEmpty()) {
                orden(this, "Nueva carpeta") { nuevaCarpeta() }
            } else {
                orden(this, "Cambiar nombre") { renombrar() }
                orden(this, "Eliminar") { eliminar(elegidos) }
            }
            Registro.ultimo?.let { paso -> orden(this, "Deshacer: ${paso.titulo}") { deshacer() } }
            orden(this, "Seleccionar todo") { seleccionarTodo() }
            if (elegidos.isEmpty()) orden(this, "Actualizar") { refrescar() } else orden(this, "Propiedades") { propiedades(elegidos) }
        }
    }

    private fun propiedades(elegidos: List<Elemento>) {
        val texto = if (elegidos.size == 1) {
            val elemento = elegidos.first()
            listOfNotNull(
                "Tipo: ${Tipos.descripcion(elemento)}",
                "Tamaño: ${Formatter.formatFileSize(this, elemento.tamano)}".takeIf { !elemento.esCarpeta },
                "Modificado: ${fechaLarga(elemento.modificado)}".takeIf { elemento.modificado > 0 },
                "Ubicación: ${carpeta.nombre}",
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

    private fun alPortapapeles(cortar: Boolean) {
        val elegidos = lista.seleccion.elementos
        if (elegidos.isEmpty() || enPapelera) return
        Portapapeles.poner(elegidos, cortar)
        abiertas.forEach { it.barraComandos.actualizar() }
        avisar("${if (cortar) "Cortado" else "Copiado"}: ${Operaciones.contar(elegidos.size)}. Ahora pega donde quieras")
    }

    private fun pegar(destino: Elemento) {
        val archivos = Portapapeles.archivos
        if (archivos.isEmpty() || enPapelera) return
        val mover = Portapapeles.cortado
        // Lo cortado solo se puede pegar una vez.
        if (mover) Portapapeles.vaciar()
        transferir(archivos, destino, mover)
    }

    // ---- Navegación y ventanas ----

    private fun ir(destino: Elemento) = zona.ir(destino)

    /** El Atrás de Android cierra lo que esté encima o sube un nivel; en la raíz de la unidad, sale sin cerrar la ventana. */
    private fun gestoAtras() {
        val escribiendo = zonas.values.firstOrNull { it.direccion.editando }
        when {
            escribiendo != null -> escribiendo.direccion.cerrar()
            estrecha && panelAbierto -> mostrarPanel(false)
            lista.seleccion.cantidad > 0 -> quitarSeleccion()
            else -> zona.subir(siNoHay = { moveTaskToBack(true) })
        }
    }

    /** Doble clic, doble toque o Intro. Con Ctrl, una carpeta se abre aparte, donde digan las opciones. */
    fun abrir(archivo: Elemento) {
        if (!Teclas.ctrl || !archivo.esCarpeta || esPapelera(archivo)) return abrirAqui(archivo)
        when (Opciones.aparte) {
            Aparte.PESTANA -> nuevaPestana(archivo)
            Aparte.OTRA_VISTA -> nuevaPestana(archivo, enLaOtra = true)
            Aparte.VENTANA -> ventanaNueva(archivo, alLado = false)
        }
    }

    private fun abrirAqui(archivo: Elemento) {
        when {
            esPapelera(archivo) && archivo != UnidadPapelera.RAIZ -> avisar("Restáuralo para poder abrirlo")
            !archivo.esCarpeta -> Unidades.de(unidades, archivo.id)?.let { apertura.abrir(archivo, it) }
            else -> ir(archivo)
        }
    }

    private fun ventanaNueva(destino: Elemento, alLado: Boolean) = abrirVentana(alLado) { putExtra(CARPETA, destino.id) }

    private fun abrirVentana(alLado: Boolean, contenido: Intent.() -> Unit) {
        val nueva = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        nueva.contenido()
        if (alLado) nueva.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        startActivity(nueva)
    }

    private fun alFrente() = getSystemService(ActivityManager::class.java).appTasks
        .firstOrNull { it.taskInfo.taskId == taskId }?.moveToFront()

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
        // Mientras se escribe la dirección, Supr, Ctrl+Z y demás son del texto.
        if (zonas.values.any { it.direccion.editando }) return super.onKeyDown(codigo, evento)
        val ctrl = evento.isCtrlPressed
        val mayus = evento.isShiftPressed
        val alt = evento.isAltPressed
        when {
            ctrl && evento.isShiftPressed && codigo == KeyEvent.KEYCODE_2 -> ponerVista(Vista.ICONOS)
            ctrl && evento.isShiftPressed && codigo == KeyEvent.KEYCODE_5 -> ponerVista(Vista.LISTA)
            ctrl && evento.isShiftPressed && codigo == KeyEvent.KEYCODE_6 -> ponerVista(Vista.DETALLES)
            ctrl && mayus && codigo == KeyEvent.KEYCODE_N -> nuevaCarpeta()
            ctrl && codigo == KeyEvent.KEYCODE_Z -> deshacer(rehacer = mayus)
            ctrl && codigo == KeyEvent.KEYCODE_Y -> deshacer(rehacer = true)
            codigo == KeyEvent.KEYCODE_F2 -> renombrar()
            codigo == KeyEvent.KEYCODE_FORWARD_DEL ->
                if (mayus) borrarParaSiempre(lista.seleccion.elementos) else eliminar(lista.seleccion.elementos)
            ctrl && codigo == KeyEvent.KEYCODE_N -> ventanaNueva(carpeta, alLado = false)
            ctrl && codigo == KeyEvent.KEYCODE_T -> nuevaPestana()
            ctrl && codigo == KeyEvent.KEYCODE_W -> cerrarPestana(zona.grupo.activa)
            ctrl && codigo == KeyEvent.KEYCODE_TAB -> cambiar { actual.siguiente(if (mayus) -1 else 1) }
            codigo == KeyEvent.KEYCODE_F6 -> distribucion.otra?.let { enfocar(zonas.getValue(it)) }
            codigo == KeyEvent.KEYCODE_ENTER || codigo == KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                val elegido = lista.seleccion.elementos.singleOrNull() ?: return super.onKeyDown(codigo, evento)
                if (alt) propiedades(listOf(elegido)) else abrir(elegido)
            }
            ctrl && codigo == KeyEvent.KEYCODE_A -> seleccionarTodo()
            ctrl && codigo == KeyEvent.KEYCODE_C -> alPortapapeles(cortar = false)
            ctrl && codigo == KeyEvent.KEYCODE_X -> alPortapapeles(cortar = true)
            ctrl && codigo == KeyEvent.KEYCODE_V -> pegar(carpeta)
            ctrl && codigo == KeyEvent.KEYCODE_L || alt && codigo == KeyEvent.KEYCODE_D -> zona.direccion.editar()
            alt && codigo == KeyEvent.KEYCODE_DPAD_UP -> zona.subir()
            alt && codigo == KeyEvent.KEYCODE_DPAD_LEFT -> zona.atras()
            alt && codigo == KeyEvent.KEYCODE_DPAD_RIGHT || codigo == KeyEvent.KEYCODE_FORWARD -> zona.adelante()
            codigo == KeyEvent.KEYCODE_ESCAPE && lista.seleccion.cantidad > 0 -> quitarSeleccion()
            codigo == KeyEvent.KEYCODE_F5 -> refrescar()
            else -> return super.onKeyDown(codigo, evento)
        }
        return true
    }

    // ---- Arrastre ----

    /** Solo ven el arrastre las ventanas de esta app; antes de Android 15 no se puede limitar. */
    private val soloEstaApp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        View.DRAG_FLAG_GLOBAL_SAME_APPLICATION
    } else {
        View.DRAG_FLAG_GLOBAL
    }

    fun empezarArrastre(zona: Zona, vista: View, archivos: List<Elemento>, puntero: Puntero) {
        if (zona.enPapelera) return
        val arrastre = Arrastre(archivos, puntero, numero, zona.carpeta, vista)
        arrastre.etiqueta = Operaciones.contar(archivos.size)
        // Otras aplicaciones reciben los archivos para leerlos: allí siempre es una copia.
        val fuera = Compartir.datosDeArrastre(this, archivos)
        val datos = fuera ?: ClipData("Explorador", arrayOf(Arrastre.MIME), ClipData.Item(arrastre.etiqueta))
        val alcance = if (fuera == null) soloEstaApp else View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ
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

    /** La papelera o algo que ya está dentro. */
    private fun esPapelera(elemento: Elemento) = Unidades.de(unidades, elemento.id) is UnidadPapelera

    private fun mismaUnidad(archivos: List<Elemento>, destino: Elemento): Boolean {
        val unidad = Unidades.de(unidades, destino.id)
        return unidad != null && archivos.all { Unidades.de(unidades, it.id) == unidad }
    }

    fun recibir(evento: DragEvent, zona: Zona, vista: View, destinoDe: () -> Elemento, resaltar: (Elemento?) -> Unit): Boolean {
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
                soltar(arrastre, destino, zona, vista, evento)
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                resaltar(null)
                // Todas las vistas reciben el final; se libera cuando ya lo han hecho todas.
                panel.post {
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
        val etiqueta = if (esPapelera(destino)) "Eliminar" else when (accionPara(arrastre, destino)) {
            Accion.COPIAR -> "Copiar en $nombre"
            Accion.MOVER -> "Mover a $nombre"
            Accion.PREGUNTAR -> "Soltar en $nombre"
        }
        if (etiqueta != arrastre.etiqueta) {
            arrastre.etiqueta = etiqueta
            arrastre.vistaOrigen.get()?.updateDragShadow(sombra(etiqueta))
        }
    }

    private fun soltar(arrastre: Arrastre, destino: Elemento, zona: Zona, vista: View, evento: DragEvent) {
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

        if (accion != Accion.PREGUNTAR || esPapelera(destino)) {
            transferir(arrastre.archivos, destino, mover = accion == Accion.MOVER)
            return
        }
        val ancla = if (vista === zona.vistaLista) zona.ancla(evento.x, evento.y) else zona.ancla()
        PopupMenu(this, ancla).apply {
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
        if (hacia is UnidadPapelera) return eliminar(archivos)
        if (desde is UnidadPapelera) return avisar("Usa «Restaurar» para sacarlo de la papelera")
        // Para ver el avance con la app en segundo plano. Si se niega, la copia sigue igual.
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
        val contexto = applicationContext
        val cuantos = Operaciones.contar(archivos.size)
        val tarea = Tarea(
            "${if (mover) "Moviendo" else "Copiando"} $cuantos a ${destino.nombre}",
            conDatos = true, nube = desde as? UnidadNube ?: hacia as? UnidadNube,
        )
        lanzar(tarea, { Traslado(it).transferir(archivos, desde, destino, hacia, mover) }) { resultado ->
            val velocidad = if (resultado.bytesCopiados > 0 && resultado.msCopiando > 0) {
                "${resultado.bytesCopiados / 1000 / resultado.msCopiando} MB/s"
            } else {
                "sin copiar datos"
            }
            Pruebas.anotar(
                "${if (mover) "mover" else "copiar"}: ${resultado.hechos} bien, ${resultado.fallos.size} con error" +
                    "${if (resultado.cancelado) ", cancelado" else ""}, $velocidad",
            )
            if (hacia.extraible && resultado.hechos > 0 && resultado.bytesCopiados > 0) {
                Pruebas.superada(contexto, Pruebas.Prueba.EXTERNA, velocidad)
            }
            if (desde is UnidadNube || hacia is UnidadNube) Mega.actualizarEspacio()
            val verbo = if (mover) "Movido" else "Copiado"
            anotar(if (mover) "Mover $cuantos" else "Copiar $cuantos", resultado)
            contarResultado(verbo, resultado, "Algunos elementos no se han podido ${if (mover) "mover" else "copiar"}") {
                resultado.fallos.groupBy { it.destino ?: destino }.forEach { (sitio, fallos) ->
                    transferir(fallos.map { it.elemento }, sitio, mover)
                }
            }
        }
    }

    // ---- Operaciones ----

    private fun lanzar(tarea: Tarea, trabajo: (Tarea) -> Resultado, alTerminar: MainActivity.(Resultado) -> Unit) {
        tarea.ventana = numero
        Operaciones.lanzar(applicationContext, tarea, trabajo) { resultado ->
            abiertas.forEach { it.refrescar() }
            // La ventana que la inició puede estar ya cerrada: responde otra que se vea.
            val responde = if (isDestroyed) visibles.lastOrNull() ?: abiertas.lastOrNull() ?: this else this
            responde.alTerminar(resultado)
            abiertas.forEach { it.barraComandos.actualizar() }
        }
    }

    /** Para lo que termina en un momento: nombres, carpetas nuevas, papelera. */
    private fun enseguida(titulo: String, trabajo: (Edicion) -> Resultado, alTerminar: MainActivity.(Resultado) -> Unit) {
        val donde = unidades
        lanzar(Tarea(titulo, conDatos = false), { trabajo(Edicion(donde, it)) }, alTerminar)
    }

    private fun anotar(titulo: String, resultado: Resultado) = Registro.anotar(Registro.Paso(titulo, resultado.cambios))

    /** Dice cómo ha ido y ofrece deshacerlo o, si algo ha fallado, volver a intentarlo. */
    private fun contarResultado(hecho: String, resultado: Resultado, tituloFallos: String, alReintentar: (() -> Unit)? = null) {
        val texto = "$hecho: ${Operaciones.contar(resultado.hechos)}"
        val paso = Registro.ultimo?.takeIf { it.cambios === resultado.cambios }
        when {
            isDestroyed -> Toast.makeText(applicationContext, texto, Toast.LENGTH_SHORT).show()
            resultado.cancelado || resultado.hechos > 0 -> mensaje.mostrar(
                if (resultado.cancelado) "Cancelado. $texto" else texto,
                paso?.let { { if (Registro.ultimo === it) deshacer() else avisar("Ya has hecho otra cosa después. Usa el botón «Deshacer»") } },
            )
        }
        if (resultado.fallos.isNotEmpty() && !isDestroyed) dialogos.fallos(tituloFallos, resultado.fallos, alReintentar)
    }

    private fun nuevaCarpeta() {
        if (enPapelera) return
        val sitio = carpeta
        val propuesto = nombreLibre("Nueva carpeta", esCarpeta = true) { ocupado(it) }
        dialogos.nombre("Nueva carpeta", Dialogos.CREAR, propuesto, esCarpeta = true, { ocupado(it) }) { nombre ->
            enseguida("Nueva carpeta", { it.crearCarpeta(sitio, nombre) }) { resultado ->
                anotar("Nueva carpeta", resultado)
                verDespues(resultado)
                contarResultado("Carpeta creada", resultado, "No se ha podido crear la carpeta")
            }
        }
    }

    private fun renombrar() {
        val elegidos = lista.seleccion.elementos
        val primero = elegidos.firstOrNull() ?: return
        if (enPapelera) return
        fun nombres(escrito: String) = if (elegidos.size == 1) listOf(escrito) else nombresEnSerie(elegidos, escrito)
        val titulo = if (elegidos.size == 1) "Cambiar nombre" else "Cambiar el nombre de ${elegidos.size} elementos"
        dialogos.nombre(
            titulo, Dialogos.RENOMBRAR, primero.nombre, primero.esCarpeta && elegidos.size == 1,
            { escrito -> nombres(escrito).any { ocupado(it, menos = elegidos) } },
        ) { escrito ->
            if (elegidos.size == 1 && escrito == primero.nombre) return@nombre
            enseguida(titulo, { it.renombrar(elegidos, nombres(escrito)) }) { resultado ->
                anotar(titulo, resultado)
                verDespues(resultado)
                contarResultado("Nombre cambiado", resultado, "No se ha podido cambiar el nombre")
            }
        }
    }

    private fun ocupado(nombre: String, menos: List<Elemento> = emptyList()) =
        lista.archivos.any { it.nombre.equals(nombre, ignoreCase = true) && it !in menos }

    /** A la papelera, sin preguntar: se puede deshacer. */
    private fun eliminar(elegidos: List<Elemento>) {
        if (elegidos.isEmpty()) return
        // Depende de dónde están los elementos, no de lo que muestra esta ventana: pueden venir arrastrados de otra.
        val unidad = Unidades.de(unidades, elegidos.first().id)
        if (unidad is UnidadPapelera) return borrarParaSiempre(elegidos)
        val enNube = unidad as? UnidadNube
        enseguida("Eliminar", { it.aPapelera(elegidos) }) { resultado ->
            anotar("Eliminar ${Operaciones.contar(resultado.hechos)}", resultado)
            val sitio = if (enNube == null) "En la papelera" else "En la papelera de ${enNube.nombre}"
            contarResultado(sitio, resultado, "Algunos elementos no se han podido eliminar")
        }
    }

    private fun borrarParaSiempre(elegidos: List<Elemento>) {
        if (elegidos.isEmpty()) return
        val que = elegidos.singleOrNull()?.let { "«${it.nombre}»" } ?: Operaciones.contar(elegidos.size)
        dialogos.confirmarBorrado(que) {
            enseguida("Borrar", { it.borrar(elegidos) }) { resultado ->
                if (resultado.hechos > 0) Mega.actualizarEspacio()
                contarResultado("Borrado", resultado, "Algunos elementos no se han podido borrar")
            }
        }
    }

    private fun restaurar() {
        val elegidos = lista.seleccion.elementos
        if (elegidos.isEmpty()) return
        enseguida("Restaurar", { it.restaurar(elegidos) }) { resultado ->
            anotar("Restaurar ${Operaciones.contar(resultado.hechos)}", resultado)
            contarResultado("Restaurado", resultado, "Algunos elementos no se han podido restaurar")
        }
    }

    private fun vaciarPapelera() = borrarParaSiempre(lista.archivos)

    private fun deshacer(rehacer: Boolean = false) {
        val paso = Registro.tomar(rehacer) ?: return
        mensaje.ocultar()
        val donde = unidades
        // Volver a otra unidad obliga a copiar otra vez los datos: va con las demás copias.
        val lejanos = paso.cambios.filterIsInstance<Cambio.Movido>()
            .map { Unidades.de(donde, it.ahora.id) to Unidades.de(donde, it.carpeta.id) }.filter { (a, b) -> a?.raiz != b?.raiz }
        val nube = lejanos.firstNotNullOfOrNull { (a, b) -> a as? UnidadNube ?: b as? UnidadNube }
        val tarea = Tarea("${if (rehacer) "Rehaciendo" else "Deshaciendo"}: ${paso.titulo}", conDatos = lejanos.isNotEmpty(), nube = nube)
        lanzar(tarea, { Edicion(donde, it).deshacer(paso.cambios) }) { resultado ->
            Registro.devolver(paso, resultado, rehacer)
            Mega.actualizarEspacio()
            val hecho = "${if (rehacer) "Rehecho" else "Deshecho"}: ${paso.titulo}"
            if (isDestroyed) return@lanzar
            mensaje.mostrar(if (resultado.cancelado) "Cancelado" else hecho, null)
            if (resultado.fallos.isNotEmpty()) dialogos.fallos("No se ha podido ${if (rehacer) "rehacer" else "deshacer"} todo", resultado.fallos, null)
        }
    }

    private fun verDespues(resultado: Resultado) = zona.verDespues(
        resultado.cambios.mapNotNull {
            when (it) {
                is Cambio.Creado -> it.elemento.id
                is Cambio.Movido -> it.ahora.id
                is Cambio.Eliminado -> null
            }
        }.toSet(),
    )

    private fun mostrarTareas() {
        barraProgreso.mostrar(Operaciones.tareas)
        // Si la operación se ha cancelado desde otro sitio, la pregunta ya no hace falta.
        val abierta = preguntaAbierta ?: return
        if (Operaciones.tareas.none { it.pregunta === abierta.first }) soltarPregunta()
    }

    private fun preguntar(pregunta: Pregunta) {
        pregunta.ventana = this
        preguntaAbierta = pregunta to dialogos.conflicto(pregunta)
    }

    /** Cierra el diálogo sin responder. Si la operación sigue esperando, preguntará otra ventana. */
    private fun soltarPregunta() {
        val (pregunta, dialogo) = preguntaAbierta ?: return
        preguntaAbierta = null
        dialogo.dismiss()
        pregunta.ventana = null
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

    fun pedirPermiso() {
        startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
    }

    fun avisar(mensaje: String) = Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show()

    companion object {
        private const val NUMERO = "numero"
        const val CARPETA = "carpeta"
        private const val DISTRIBUCION = "distribucion"
        private const val REPARTO = "reparto"
        private const val ESPERA_PESTANA = 700L
        private const val ANCHO_PANEL = 220

        /** Ancho mínimo de la ventana, en dp, para dejar el panel siempre a la vista. */
        private const val ANCHO_CON_PANEL = 600

        /** Ancho mínimo de la ventana, en dp, para poner dos vistas en columnas. */
        private const val ANCHO_DOBLE = 700
        private var ultimoNumero = 0

        // Varios hilos: una lectura lenta de la nube no debe parar las demás ventanas.
        val lector = Executors.newCachedThreadPool()
        val interna get() = Elemento.de(Environment.getExternalStorageDirectory())

        /** Ventanas vivas y ventanas en pantalla; solo se usan desde el hilo principal. */
        val abiertas = mutableListOf<MainActivity>()
        val visibles = mutableListOf<MainActivity>()

        /** Cada pregunta pendiente se hace en una ventana que se vea; mejor, en la que empezó la operación. */
        private fun repartirPreguntas() = Operaciones.tareas.forEach { tarea ->
            val pregunta = tarea.pregunta?.takeIf { it.ventana == null } ?: return@forEach
            val ventana = visibles.firstOrNull { it.numero == tarea.ventana } ?: visibles.lastOrNull()
            ventana?.preguntar(pregunta)
        }
    }
}
