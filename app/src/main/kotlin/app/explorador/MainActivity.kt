package app.explorador

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Point
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.DragEvent
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.PopupWindow
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import app.explorador.mega.DialogoMega
import app.explorador.mega.Mega
import app.explorador.nube.Copias
import app.explorador.nube.Cuentas
import app.explorador.nube.DialogoNube
import app.explorador.nube.EstadoNube
import app.explorador.nube.SinConexion
import app.explorador.nube.UnidadConCopias
import app.explorador.red.DialogoServidor
import app.explorador.red.Redes
import app.explorador.red.UnidadRed
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Una ventana del explorador. Cada una es una tarea de Android independiente, con una o dos vistas
 * ([Zona]) y sus pestañas. Los comandos actúan sobre la vista en la que se está trabajando.
 */
open class MainActivity : Activity() {
    /** Lo que ha pedido otra aplicación, si esta ventana es para eso. */
    open val encargo: Encargo? get() = null

    /** Si no, la ventana se cierra sin llegar a verse. */
    protected open fun hayAlgoQueHacer() = true
    private var barraEncargo: BarraEncargo? = null
    private var guardando: Tarea? = null

    private lateinit var tema: Tema
    private lateinit var piezas: Piezas
    private lateinit var barraComandos: BarraComandos
    private lateinit var cajonComandos: Cajon
    private lateinit var lineaComandos: View
    private lateinit var raiz: LinearLayout

    /** El centro de la ventana, con las barras que vayan a sus lados. */
    private lateinit var franja: LinearLayout
    private lateinit var centro: FrameLayout

    /** El centro con los paneles acoplados: los de los lados comparten fila con él. */
    private lateinit var medio: LinearLayout
    private lateinit var filaCentro: LinearLayout
    private lateinit var previa: PanelPrevia
    private lateinit var recientes: PanelRecientes
    private lateinit var acoplados: List<Cajon>
    private lateinit var barraProgreso: BarraProgreso
    private lateinit var barraAudio: BarraAudio
    private val musicaHaCambiado: () -> Unit = { if (::barraAudio.isInitialized) barraAudio.mostrar() }
    private lateinit var mensaje: Mensaje
    private lateinit var dialogos: Dialogos
    private lateinit var panel: PanelNavegacion
    private lateinit var tiradorPanel: Tirador
    private lateinit var asomoPanel: Asomo

    // Huecos en los que se colocan las piezas de cada vista.
    private lateinit var cabezas: LinearLayout
    private lateinit var cuerpos: LinearLayout
    private lateinit var pies: LinearLayout
    private lateinit var divisor: Divisor

    private var numero = 0
    private var recienCreada = true
    var unidades: List<Unidad> = emptyList()
        private set
    private lateinit var distribucion: Distribucion
    private val zonas = LinkedHashMap<Grupo, Zona>()

    /** La vista en la que se está trabajando. */
    private val principal get() = zonas.getValue(distribucion.actual)

    /** Donde actúan las órdenes: la vista o, en la página de inicio, la unidad abierta que se haya tocado. */
    private val zona get() = principal.activa

    /** Parte del ancho, o del alto, que ocupa la primera vista. */
    private var reparto = 0.5f

    // La vista activa, para las órdenes que actúan sobre ella.
    private val lista get() = zona.lista
    private val carpeta get() = zona.carpeta
    private val enPapelera get() = zona.enPapelera

    /** La papelera, la página de inicio, el historial o un ZIP: ahí no se puede crear, pegar ni cambiar nada. */
    private val sinCambios get() = zona.enPapelera || zona.enInicio || zona.enRecientes || zona.enZip

    /** Tampoco se puede crear ni pegar en los resultados de una búsqueda, pero lo encontrado sí se puede cambiar. */
    private val sinCarpeta get() = sinCambios || zona.enBusqueda

    /** La carpeta en la que se está, si es una de verdad. */
    val carpetaVisible get() = carpeta.takeIf { !sinCarpeta }

    /** En ventanas estrechas el panel solo se ve al pedirlo. */
    private var estrecha = false
    private var panelAbierto = true

    /** Le falta ancho para dos vistas en columnas. */
    private var justa = false

    /** Las dos vistas, una encima de la otra. */
    private var apiladas = false

    private var opciones: PanelOpciones? = null

    /** Lo que hay que contar al abrir la ventana. */
    private var avisoInicial: String? = null

    private var preguntaAbierta: Pair<Pregunta, AlertDialog>? = null

    private val apertura by lazy { Apertura(this, lector, ::anotarReciente) }
    private val alCambiarUnidades = object : StorageManager.StorageVolumeCallback() {
        override fun onStateChanged(volumen: StorageVolume) = refrescar()
    }

    override fun onCreate(guardado: Bundle?) {
        Cronometro.marcar("onCreate")
        super.onCreate(guardado)
        Opciones.iniciar(this)
        Miniaturas.iniciar(applicationContext)
        if (guardado == null && bastaConLaAbierta()) return
        if (!hayAlgoQueHacer()) return
        Recientes.iniciar(this)
        Pendientes.iniciar(this)
        Audio.iniciar(this)
        numero = guardado?.getInt(NUMERO) ?: (ultimoNumero + 1)
        ultimoNumero = maxOf(ultimoNumero, numero)
        reparto = guardado?.getFloat(REPARTO, 0.5f) ?: 0.5f
        cerrandoTodas = false
        Cronometro.marcar("ajustes")
        Mega.iniciar(this)
        Redes.iniciar(this)
        Cuentas.iniciar(this)
        leerUnidades()
        Cronometro.marcar("unidades")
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
        Audio.oyentes += musicaHaCambiado
        Operaciones.alCambiar = {
            abiertas.forEach { it.mostrarTareas() }
            repartirPreguntas()
        }
        Pendientes.alCambiar = {
            abiertas.forEach { it.mostrarTareas() }
            abiertas.firstOrNull()?.let { ServicioTransferencias.avisarPendientes(it.applicationContext) }
        }
        Redes.alCambiar = { abiertas.forEach { it.serviciosHanCambiado() } }
        Cuentas.alCambiar = Redes.alCambiar
        Mega.alCambiar = { archivos -> abiertas.forEach { it.megaHaCambiado(archivos) } }
        SinConexion.alCambiar = { archivos ->
            abiertas.forEach { ventana ->
                ventana.zonas.values.forEach { it.copiasHanCambiado(archivos) }
                // Mientras se descarga avisa a cada momento: las opciones se ponen al día al terminar.
                if (!SinConexion.ocupada) ventana.opciones?.alCambiarFuera()
                ventana.actualizarComandos()
            }
        }
        SinConexion.alContar = { que -> (visibles.lastOrNull() ?: abiertas.lastOrNull())?.avisar(que) }

        tema = Tema.actual(this)
        piezas = Piezas(this, tema)
        dialogos = Dialogos(this, piezas)
        panelAbierto = panelInicial()
        Cronometro.marcar("pestañas y tema")
        montar()
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::gestoAtras)
        avisoInicial?.let(mensaje::mostrarAlAbrir)
        intent.getStringExtra(POR_ABRIR)?.let(pedidos::remove)?.let(::abrirPedido)
        if (pestanaPendiente) {
            pestanaPendiente = false
            nuevaPestana()
        }
        // Al elegir un tema la ventana se vuelve a crear, y las opciones siguen donde estaban.
        guardado?.getStringArrayList(OPCIONES)?.let { ruta ->
            raiz.post { if (!isFinishing) abrirOpciones(ruta, guardado.getInt(DESPLAZADO)) }
        }
    }

    /**
     * Android crea una ventana cada vez que se pulsa el icono. Si se ha elegido ir a la que ya está abierta,
     * se trae esa y esta desaparece antes de llegar a verse.
     */
    private fun bastaConLaAbierta(): Boolean {
        val porIcono = intent.hasCategory(Intent.CATEGORY_LAUNCHER)
        // Al volver a una ventana desde las aplicaciones recientes no se ha pulsado el icono.
        val devuelta = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0 || taskId == traida
        // Lo que Android abre a propósito junto a otra ventana sí es una ventana más.
        val alLado = intent.flags and Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT != 0
        traida = null
        if (Opciones.alPulsarIcono == AlPulsarIcono.VENTANA || !porIcono || devuelta || alLado) return false
        val otras = getSystemService(ActivityManager::class.java).appTasks.filter {
            it.taskInfo.taskId != taskId && it.taskInfo.baseIntent.component?.className == MainActivity::class.java.name
        }
        val propias = abiertas.filter { it.encargo == null }
        val viva = propias.firstOrNull { it.numero == ultimaActiva } ?: propias.lastOrNull()
        val tarea = otras.firstOrNull { it.taskInfo.taskId == viva?.taskId } ?: otras.firstOrNull() ?: return false
        if (Opciones.alPulsarIcono == AlPulsarIcono.PESTANA) {
            // Si Android la había cerrado para ahorrar memoria, se añade cuando vuelva.
            if (viva != null) viva.nuevaPestana() else pestanaPendiente = true
        }
        traida = tarea.taskInfo.taskId
        tarea.moveToFront()
        finishAndRemoveTask()
        return true
    }

    private fun montar() {
        setContentView(construir())
        Cronometro.marcar("barras y paneles")
        sincronizar()
        Cronometro.marcar("vistas")
        Cronometro.marcarAlDibujar(raiz)
        mostrarTareas()
    }

    /** Ya se ve lo que hay en la carpeta. */
    fun contenidoListo() {
        Cronometro.terminar(this)
        Mega.conectar()
        Pendientes.leer(lector)
        if (selectorAvisado || !Environment.isExternalStorageManager()) return
        // El selector de Android pudo mirar lo que había antes de tener permiso.
        selectorAvisado = true
        ProveedorDocumentos.haCambiado(this)
    }

    /** Vuelve a hacer toda la interfaz, sin perder las pestañas ni lo elegido: ha cambiado la letra. */
    private fun rehacer() {
        zonas.values.forEach {
            it.guardar()
            it.dejarDeVigilar()
        }
        zonas.clear()
        montar()
    }

    /** Lo que tenía esta ventana, lo que se le ha pedido abrir o las pestañas de la última que hubo. */
    private fun inicial(guardado: Bundle?): Distribucion {
        Sesion.leer(guardado?.getString(DISTRIBUCION) ?: intent.getStringExtra(DISTRIBUCION))?.let { return it }
        encargo?.let { return una(pestanaEn(carpetaPara(it))) }
        val pedida = intent.getStringExtra(CARPETA)
        if (pedida != null) return una(pestanaEn(Elemento(pedida, File(pedida).name, esCarpeta = true)))
        // Otra ventana puede no estar viva y seguir en la lista de recientes: volverá con sus propias pestañas.
        val sola = abiertas.none { it.encargo == null } && getSystemService(ActivityManager::class.java).appTasks.size <= 1
        val anterior = if (guardado == null && sola && Opciones.arranque == Arranque.RECUPERAR) Sesion.leer(Opciones.sesion) else null
        return anterior?.let(::recuperar) ?: una(pestanaEn(primera()))
    }

    /** La de la última vez, si sigue ahí. */
    private fun carpetaPara(encargo: Encargo): Elemento {
        val ultima = if (encargo is Encargo.Elegir) Opciones.ultimaAlElegir else Opciones.ultimaAlGuardar
        val sinMega = Mega.estado is Mega.Estado.Desconectada
        return ultima?.destino?.takeIf { disponible(it) && (it.id.startsWith("/") || !sinMega) } ?: interna
    }

    private fun una(pestana: Pestana) = Distribucion(listOf(Grupo(listOf(pestana))))

    /** Lo que ya no esté, como una tarjeta que se ha sacado, se cambia por la página de inicio. */
    private fun recuperar(anterior: Distribucion): Distribucion {
        val nueva = if (Opciones.todasLasPestanas) anterior else una(anterior.actual.activa)
        val perdidas = nueva.grupos.flatMap { it.pestanas }.filter { !disponible(it.carpeta) }
        avisoInicial = when (perdidas.size) {
            0 -> null
            1 -> "«${perdidas.first().carpeta.nombre}» ya no está disponible"
            else -> "${perdidas.size} de las carpetas que tenías abiertas ya no están disponibles"
        }
        perdidas.forEach { it.carpeta = UnidadInicio.raiz }
        return nueva
    }

    private fun disponible(carpeta: Elemento) = when (Unidades.de(unidades, carpeta.id)) {
        null -> false
        is UnidadLocal -> !Environment.isExternalStorageManager() || File(carpeta.id).isDirectory
        is UnidadZip -> UnidadZip.existe(carpeta.id)
        else -> true
    }

    /** Lo que se abre en una ventana o en una pestaña nueva, según las opciones. */
    private fun primera(): Elemento = when (Opciones.arranque) {
        Arranque.RECUPERAR -> interna
        Arranque.INICIO -> UnidadInicio.raiz
        Arranque.ALMACENAMIENTO -> {
            val elegido = Opciones.almacen
            val unidad = unidades.firstOrNull { it.raiz.id == elegido }
            if (elegido != null && unidad == null) avisoInicial = "El almacenamiento elegido no está disponible"
            if (elegido == null) interna else unidad?.raiz ?: UnidadInicio.raiz
        }
    }

    private fun nueva(como: AlAbrirNueva) = when (como) {
        AlAbrirNueva.ARRANQUE -> primera()
        AlAbrirNueva.INICIO -> UnidadInicio.raiz
        AlAbrirNueva.MISMA -> carpeta
    }

    private fun pestanaEn(destino: Elemento) = Pestana(destino)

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
        // Al crear la ventana ya se ha empezado a leer todo.
        if (recienCreada) zonas.values.forEach(Zona::vigilar) else refrescar()
        recienCreada = false
        SinConexion.repasar()
        Cronometro.marcar("onResume")
    }

    override fun onStop() {
        visibles -= this
        zonas.values.forEach(Zona::dejarDeVigilar)
        // Los cambios hechos fuera de la app, y los de las opciones, se ven al volver al escritorio.
        WidgetCarpeta.haCambiado(this)
        // Con varias ventanas, lo último abierto es lo de la última en la que se ha estado.
        if (encargo == null && !distribucion.vacia && ultimaActiva == numero && !cerrandoTodas) Opciones.sesion = Sesion.escribir(distribucion)
        getSystemService(StorageManager::class.java).unregisterStorageVolumeCallback(alCambiarUnidades)
        soltarPregunta()
        repartirPreguntas()
        super.onStop()
    }

    override fun onTopResumedActivityChanged(encima: Boolean) {
        super.onTopResumedActivityChanged(encima)
        if (encima && encargo == null) ultimaActiva = numero
    }

    override fun onDestroy() {
        opciones?.dismiss()
        abiertas -= this
        Audio.oyentes -= musicaHaCambiado
        super.onDestroy()
    }

    override fun onSaveInstanceState(salida: Bundle) {
        super.onSaveInstanceState(salida)
        salida.putInt(NUMERO, numero)
        salida.putFloat(REPARTO, reparto)
        opciones?.let {
            salida.putStringArrayList(OPCIONES, ArrayList(it.ruta))
            salida.putInt(DESPLAZADO, it.desplazado)
        }
        if (!distribucion.vacia) salida.putString(DISTRIBUCION, Sesion.escribir(distribucion))
    }

    // ---- Interfaz ----

    private fun construir(): View {
        raiz = piezas.columna().apply { setBackgroundColor(tema.fondoVentana) }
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
        cabezas = Horizontal(this)
        pies = Horizontal(this)
        barraProgreso = BarraProgreso(this, piezas, ::reintentar) { Pendientes.quitar(listOf(it)) }
        construirComandos()
        construirCentro()
        construirAcoplados()
        franja = Horizontal(this).apply { addView(medio, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f)) }
        lineaComandos = piezas.linea()
        raiz.addView(cabezas, MATCH_PARENT, WRAP_CONTENT)
        raiz.addView(piezas.linea(), MATCH_PARENT, dp(1))
        raiz.addView(franja, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        raiz.addView(piezas.linea(), MATCH_PARENT, dp(1))
        raiz.addView(barraProgreso, MATCH_PARENT, WRAP_CONTENT)
        barraAudio = BarraAudio(this, piezas)
        raiz.addView(barraAudio, MATCH_PARENT, WRAP_CONTENT)
        raiz.addView(pies, MATCH_PARENT, WRAP_CONTENT)
        barraEncargo = encargo?.let(::hacerBarraEncargo)?.also {
            raiz.addView(piezas.linea(), MATCH_PARENT, dp(1))
            raiz.addView(it, MATCH_PARENT, WRAP_CONTENT)
        }
        colocarComandos()
        raiz.addOnLayoutChangeListener { vista, i, arriba, d, abajo, antesI, antesArriba, antesD, antesAbajo ->
            if (d - i != antesD - antesI || abajo - arriba != antesAbajo - antesArriba) vista.post(::medirAcoplados)
        }
        return raiz
    }

    private fun construirComandos() {
        val fuera = { !enPapelera }
        val enCarpeta = { !sinCarpeta }
        val enHistorial = { zona.enRecientes }
        val deVerdad = { !enPapelera && !zona.enRecientes }
        val conSeleccion = { lista.seleccion.cantidad > 0 }
        val conCambio = { conSeleccion() && !zona.enZip }
        val comandos = listOf(
            Comando("Restaurar", R.drawable.ic_restaurar, 0, conTexto = true, visible = { enPapelera }, disponible = conSeleccion) { restaurar() },
            Comando(
                "Vaciar papelera", R.drawable.ic_papelera, 0, conTexto = true, visible = { enPapelera }, disponible = { lista.count > 0 },
            ) { vaciarPapelera() },
            Comando("Quitar del historial", R.drawable.ic_cerrar, 0, conTexto = true, visible = enHistorial, disponible = conSeleccion) {
                quitarRecientes(lista.seleccion.elementos)
            },
            Comando("Limpiar historial", R.drawable.ic_papelera, 0, conTexto = true, visible = enHistorial, disponible = { Recientes.lista.isNotEmpty() }) {
                limpiarRecientes()
            },
            Comando(
                Partes.NUBE, R.drawable.ic_nube, 0, conTexto = true, visible = { enNube }, disponible = { !elegidosDeNube().any { Unidades.de(unidades, it.id) !is UnidadConCopias } },
                marcado = { enNube && elegidosDeNube().all { SinConexion.de(it.id)?.copias?.mantiene(it.id) == true } },
            ) { preguntarSiMantener(elegidosDeNube()) },
            Comando("Nueva carpeta", R.drawable.ic_carpeta_nueva, 1, tecla = AccionTecla.CARPETA_NUEVA, conTexto = true, visible = deVerdad, disponible = enCarpeta) { nuevaCarpeta() },
            Comando("Cortar", R.drawable.ic_cortar, 2, tecla = AccionTecla.CORTAR, visible = deVerdad, disponible = conCambio) { alPortapapeles(cortar = true) },
            Comando("Copiar", R.drawable.ic_copiar, 2, tecla = AccionTecla.COPIAR, visible = fuera, disponible = conSeleccion) { alPortapapeles(cortar = false) },
            Comando("Pegar", R.drawable.ic_pegar, 2, tecla = AccionTecla.PEGAR, visible = deVerdad, disponible = { Portapapeles.archivos.isNotEmpty() && !sinCarpeta }) { pegar(carpeta) },
            Comando("Cambiar nombre", R.drawable.ic_renombrar, 2, tecla = AccionTecla.RENOMBRAR, visible = deVerdad, disponible = conCambio) { renombrar() },
            Comando("Eliminar", R.drawable.ic_papelera, 2, tecla = AccionTecla.ELIMINAR, visible = deVerdad, disponible = conCambio) { eliminar(lista.seleccion.elementos) },
            Comando(
                Partes.IMPRIMIR, R.drawable.ic_imprimir, 2, tecla = AccionTecla.IMPRIMIR, visible = fuera,
                disponible = { sePuedeImprimir(lista.seleccion.elementos) },
            ) { imprimir(lista.seleccion.elementos) },
            Comando("Deshacer", R.drawable.ic_deshacer, 3, tecla = AccionTecla.DESHACER, disponible = { Registro.ultimo != null }) { deshacer() },
            Comando("Rehacer", R.drawable.ic_rehacer, 3, tecla = AccionTecla.REHACER, disponible = { Registro.ultimoDeshecho != null }) { deshacer(rehacer = true) },
            Comando("Ver", R.drawable.ic_ver, 4, conTexto = true, disponible = { !zona.enInicio }, accion = ::menuVer),
            Comando(Partes.OCULTOS, R.drawable.ic_ocultos, 4, tecla = AccionTecla.VER_OCULTOS, disponible = { !zona.enInicio }, marcado = { Opciones.ocultos }) { alternarOcultos() },
            Comando("Ordenar", R.drawable.ic_ordenar, 4, conTexto = true, disponible = { !zona.enInicio }, accion = ::menuOrdenar),
            Comando("Vista previa", R.drawable.ic_previa, 5, tecla = AccionTecla.VISTA_PREVIA, marcado = { seVe(Barra.PREVIA) }) { alternarPanel(Barra.PREVIA) },
            Comando("Historial de recientes", R.drawable.ic_recientes, 5, tecla = AccionTecla.RECIENTES, marcado = { seVe(Barra.RECIENTES) }) { alternarPanel(Barra.RECIENTES) },
            Comando("Vista doble", R.drawable.ic_vista_doble, 5, tecla = AccionTecla.VISTA_DOBLE, conTexto = true, marcado = { distribucion.doble }) { alternarVistaDoble() },
            Comando("Ventana nueva", R.drawable.ic_ventana, 5, tecla = AccionTecla.VENTANA_NUEVA, conTexto = true) { ventanaNueva() },
            Comando("Cerrar todas las ventanas", R.drawable.ic_cerrar_todas, 5, tecla = AccionTecla.CERRAR_VENTANAS) { cerrarTodas() },
            Comando(Partes.CERRAR_VENTANA, R.drawable.ic_cerrar, 6, tecla = AccionTecla.CERRAR_VENTANA) { cerrarVentana() },
        )
        barraComandos = BarraComandos(this, piezas.para(Barra.COMANDOS), comandos)
        cajonComandos = Cajon(this, piezas, Barra.COMANDOS, barraComandos)
    }

    private val enNube get() = Unidades.de(unidades, carpeta.id) is UnidadConCopias

    /** Lo seleccionado o, si no hay nada, la carpeta abierta. */
    private fun elegidosDeNube() = lista.seleccion.elementos.ifEmpty { listOf(carpeta) }

    /** Dos respuestas: mantenerlos en el dispositivo o no. La que hay ahora sale marcada. */
    fun preguntarSiMantener(elegidos: List<Elemento>) {
        val unidad = SinConexion.de(elegidos.first().id) ?: return
        val copias = unidad.copias
        val mantenidos = elegidos.count { copias.mantiene(it.id) }
        val actual = when (mantenidos) { elegidos.size -> 0; 0 -> 1; else -> -1 }
        val ocupan = elegidos.sumOf { copias.ocupa(it.id) }
        fun tamano(bytes: Long) = Formatter.formatShortFileSize(this, bytes)
        var pide: Long? = null
        fun respuestas(): List<String> {
            val (bajan, suben) = elegidos.map { copias.faltan(it.id) }.let { todos -> todos.sumOf { it.first } to todos.sumOf { it.second } }
            val si = when {
                actual != 0 -> pide?.let { "Se podrá abrir sin conexión. Ocupará ${tamano(it)}." } ?: "Se podrá abrir sin conexión."
                suben > 0 -> "Con cambios sin subir en ${Operaciones.contar(suben)}. Ocupa ${tamano(ocupan)}."
                bajan > 0 || elegidos.any { copias.estado(it.id) == EstadoNube.PENDIENTE } -> "Falta por descargar. De momento ocupa ${tamano(ocupan)}."
                else -> "Disponible sin conexión. Ocupa ${tamano(ocupan)}."
            }.let { texto -> if (actual == 0) listOfNotNull(texto, ultimaSincronizacion(copias)).joinToString("\n") else texto }
            val porque = SinConexion.problema(elegidos.first().id)?.takeIf { actual == 0 && bajan + suben > 0 }?.let { " ${it.trimEnd('.')}." }.orEmpty()
            val no = if (ocupan > 0) "Se borra de aquí, sigue en ${unidad.nombre} y se liberan ${tamano(ocupan)}." else "Está solo en ${unidad.nombre}. Hace falta conexión para abrirlo."
            return listOf("$MANTENER\n$si$porque", "$NO_MANTENER\n$no")
        }
        val filas = ArrayAdapter(this, android.R.layout.simple_list_item_single_choice, respuestas().toMutableList())
        val quien = elegidos.singleOrNull()?.let { "«${it.nombre}»" } ?: Operaciones.contar(elegidos.size)
        val dialogo = AlertDialog.Builder(this)
            .setTitle("¿Qué hacer con $quien?")
            .setSingleChoiceItems(filas, actual) { dialogo, cual ->
                dialogo.dismiss()
                if (cual == 1) return@setSingleChoiceItems SinConexion.noMantener(elegidos)
                val falta = pide?.minus(ocupan)
                if (falta != null && falta > filesDir.usableSpace) return@setSingleChoiceItems avisar("No cabe: ocupa ${tamano(pide!!)} y en el dispositivo quedan ${tamano(filesDir.usableSpace)}")
                pedirAvisos()
                SinConexion.mantener(elegidos)
            }
            .setNegativeButton("Cancelar", null)
            .apply { if (copias.hayAlgo) setNeutralButton(SINCRONIZAR) { _, _ -> avisar(SinConexion.sincronizarAhora(listOf(unidad))) } }
            .show()
        if (actual == 0) return
        lector.execute {
            val suma = runCatching { elegidos.sumOf { unidad.contenido(it).bytes } }.getOrNull() ?: return@execute
            runOnUiThread {
                if (isDestroyed || !dialogo.isShowing) return@runOnUiThread
                pide = suma
                filas.clear()
                filas.addAll(respuestas())
            }
        }
    }

    /** Null si todavía no se ha terminado ninguna. */
    fun ultimaSincronizacion(copias: Copias): String? {
        val cuando = copias.ultimaVez.takeIf { it > 0 } ?: return null
        val hora = DateUtils.formatDateTime(this, cuando, DateUtils.FORMAT_SHOW_TIME)
        val dia = if (DateUtils.isToday(cuando)) "hoy" else DateUtils.formatDateTime(this, cuando, DateUtils.FORMAT_SHOW_DATE)
        return "Última sincronización: $dia, $hora"
    }

    /** Para ver el avance con la app en segundo plano. Si se niega, la copia sigue igual. */
    private fun pedirAvisos() {
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
    }

    /** Pone la barra de herramientas en su borde. */
    private fun colocarComandos() {
        val ajuste = Opciones.ajuste(Barra.COMANDOS)
        for (vista in listOf(cajonComandos, lineaComandos)) (vista.parent as? ViewGroup)?.removeView(vista)
        val grosor = ajuste.grosor()
        barraComandos.colocar(ajuste, grosor)
        cajonComandos.ajustar(ajuste, dp(grosor))
        // Separa la barra de lo que tiene al lado; arriba ya hay otra debajo.
        val conLinea = ajuste.lado != Lado.ARRIBA && ajuste.visibilidad != Visibilidad.OCULTA
        lineaComandos.visibility = if (conLinea) View.VISIBLE else View.GONE
        val (ancho, alto) = Cajon.medidas(ajuste.lateral)
        val donde = if (ajuste.lateral) franja else raiz
        val indice = when (ajuste.lado) {
            Lado.ARRIBA -> raiz.indexOfChild(cabezas) + 1
            Lado.ABAJO -> raiz.indexOfChild(barraProgreso)
            Lado.IZQUIERDA -> 0
            Lado.DERECHA -> franja.childCount
        }
        donde.addView(cajonComandos, indice, LinearLayout.LayoutParams(ancho, alto))
        val linea = if (ajuste.lateral) LinearLayout.LayoutParams(dp(1), MATCH_PARENT) else LinearLayout.LayoutParams(MATCH_PARENT, dp(1))
        donde.addView(lineaComandos, if (ajuste.lado == Lado.DERECHA) indice else indice + 1, linea)
        actualizarComandos()
    }

    /** Lleva a esta ventana lo que se haya cambiado en «Configurar la interfaz». */
    private fun aplicarInterfaz(barra: Barra) {
        when (barra) {
            Barra.COMANDOS -> colocarComandos()
            Barra.PANEL -> {
                panel.rellenar(unidades, principal.carpeta)
                colocarPanel()
            }
            Barra.PREVIA, Barra.RECIENTES -> {
                colocarAcoplados()
                // Los iconos de sus filas y los de la página de inicio.
                if (barra == Barra.RECIENTES) recientesHanCambiado()
                actualizarComandos()
            }
            Barra.LISTA -> rehacer()
            Barra.INICIO -> zonas.values.forEach(Zona::refrescarInicio)
            else -> zonas.values.forEach(Zona::colocarBarras)
        }
        repartir()
    }

    private fun construirCentro() {
        cuerpos = Horizontal(this)
        divisor = Divisor(this, piezas, ::opcionesVistaDoble) { parte ->
            reparto = parte
            repartir()
        }
        panel = PanelNavegacion(this, piezas.para(Barra.PANEL), entradas) { abrirOpciones() }
        mensaje = Mensaje(this, piezas)
        tiradorPanel = Tirador(this, piezas, Barra.PANEL.titulo) { asomoPanel.abrir(it) }
        asomoPanel = Asomo(
            panel, { if (panel.isShown) panel else tiradorPanel },
            { hayMenu || Arrastre.actual != null || ArrastrePestana.actual != null }, { colocarPanel() },
        )
        centro = FrameLayout(this).apply {
            addView(cuerpos, MATCH_PARENT, MATCH_PARENT)
            addView(tiradorPanel, dp(Tirador.GROSOR), MATCH_PARENT)
            addView(panel, dp(Barra.PANEL.ancho), MATCH_PARENT)
            val abajo = FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM)
            addView(mensaje, abajo.apply { setMargins(dp(12), 0, dp(12), dp(12)) })
            addOnLayoutChangeListener { vista, izquierda, arriba, derecha, abajo, antesI, antesArriba, antesD, antesAbajo ->
                if (derecha - izquierda != antesD - antesI || abajo - arriba != antesAbajo - antesArriba) vista.post { ajustarAncho(derecha - izquierda) }
            }
        }
    }

    private fun construirAcoplados() {
        previa = PanelPrevia(this, piezas.para(Barra.PREVIA), ::imprimir) { abrirAqui(it) }
        recientes = PanelRecientes(this, piezas.para(Barra.RECIENTES), gestosRecientes, lector)
        acoplados = listOf(Cajon(this, piezas, Barra.PREVIA, previa), Cajon(this, piezas, Barra.RECIENTES, recientes))
        filaCentro = Horizontal(this)
        medio = piezas.columna()
        colocarAcoplados()
    }

    /** Pone la vista previa y el historial en su lado, por dentro de las barras. */
    private fun colocarAcoplados() {
        for (vista in acoplados + centro) (vista.parent as? ViewGroup)?.removeView(vista)
        filaCentro.removeAllViews()
        medio.removeAllViews()
        fun en(lado: Lado) = acoplados.filter { Opciones.ajuste(it.barra).lado == lado }
        fun poner(cajon: Cajon, donde: LinearLayout) {
            val (ancho, alto) = Cajon.medidas(Opciones.ajuste(cajon.barra).lateral)
            donde.addView(cajon, ancho, alto)
        }
        en(Lado.ARRIBA).forEach { poner(it, medio) }
        en(Lado.IZQUIERDA).forEach { poner(it, filaCentro) }
        filaCentro.addView(centro, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        en(Lado.DERECHA).forEach { poner(it, filaCentro) }
        medio.addView(filaCentro, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        en(Lado.ABAJO).forEach { poner(it, medio) }
        previa.colocar(Opciones.ajuste(Barra.PREVIA))
        medirAcoplados()
    }

    /** Entre todos dejan siempre sitio para los archivos. */
    private fun medirAcoplados() = acoplados.forEach { cajon ->
        val ajuste = Opciones.ajuste(cajon.barra)
        val hueco = if (ajuste.lateral) raiz.width * 35 / 100 else raiz.height * 30 / 100
        cajon.ajustar(ajuste, if (hueco > 0) dp(ajuste.grosor()).coerceAtMost(hueco) else dp(ajuste.grosor()))
    }

    private fun seVe(barra: Barra) = Opciones.ajuste(barra).visibilidad != Visibilidad.OCULTA

    /** Muestra u oculta un panel acoplado en todas las ventanas, y así se queda. */
    private fun alternarPanel(barra: Barra) {
        val ajuste = Opciones.ajuste(barra)
        ajustar(ajuste.copy(visibilidad = if (ajuste.visibilidad == Visibilidad.OCULTA) Visibilidad.FIJA else Visibilidad.OCULTA))
    }

    // ---- Vistas y pestañas ----

    val enDoble get() = distribucion.doble

    /** Las barras que se asoman siguen al puntero por toda la ventana. */
    private fun seguirPuntero(evento: MotionEvent) {
        if (!::cajonComandos.isInitialized) return
        cajonComandos.evento(evento)
        asomoPanel.evento(evento)
        acoplados.forEach { it.evento(evento) }
        zonas.values.forEach { zona -> zona.cajones.values.forEach { it.evento(evento) } }
    }

    override fun dispatchTouchEvent(evento: MotionEvent): Boolean {
        seguirPuntero(evento)
        return super.dispatchTouchEvent(evento)
    }

    fun enFoco(zona: Zona) = distribucion.actual === zona.grupo

    /** La vista que se toca pasa a ser la activa. No se vuelve a montar nada: el toque sigue en marcha. */
    fun enfocar(zona: Zona) {
        val vista = zona.madre ?: zona
        if (zonas[vista.grupo] !== vista) return
        vista.activar(zona)
        if (enFoco(vista)) return
        distribucion.enfocar(vista.grupo)
        alCambiarFoco()
    }

    private fun alCambiarFoco() {
        zonas.values.forEach(Zona::mostrarPestanas)
        panel.rellenar(unidades, principal.carpeta)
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
        if (apiladas || centro.width == 0) return
        val margenes = cuerpos.layoutParams as FrameLayout.LayoutParams
        val sitio = centro.width - margenes.leftMargin - margenes.rightMargin - dp(Divisor.GROSOR)
        val corte = medio.left + centro.left + margenes.leftMargin + (sitio * reparto).toInt() + dp(Divisor.GROSOR) / 2
        for (barra in listOf(cabezas, pies)) {
            (barra.getChildAt(0).layoutParams as LinearLayout.LayoutParams).run {
                width = corte
                weight = 0f
            }
            barra.requestLayout()
        }
    }

    private fun ajustarAncho(ancho: Int) {
        opciones?.medir()
        val ahora = ancho < dp(ANCHO_CON_PANEL)
        if (ahora != estrecha) {
            estrecha = ahora
            panelAbierto = panelInicial()
        }
        justa = ancho < dp(ANCHO_DOBLE)
        val pila = Opciones.enPila(justa)
        if (pila != apiladas) {
            apiladas = pila
            if (distribucion.doble) colocar()
        }
        colocarPanel()
    }

    /** Lo que ofrece el botón del divisor. */
    private fun opcionesVistaDoble() {
        lateinit var ventanita: PopupWindow
        fun opcion(titulo: String, icono: Int, accion: () -> Unit) = piezas.boton(titulo, icono) {
            ventanita.dismiss()
            accion()
        }
        val botones = piezas.columna().apply {
            background = piezas.fondo(tema.fondoCampo, radio = 8, conBorde = true)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            val otra = if (apiladas) "Poner una al lado de la otra" to R.drawable.ic_vista_doble else "Poner una encima de la otra" to R.drawable.ic_vista_pila
            addView(opcion(otra.first, otra.second) { girarVistaDoble() }, MATCH_PARENT, WRAP_CONTENT)
            addView(opcion("Cerrar la vista doble", R.drawable.ic_cerrar) { cambiar { juntar() } }, MATCH_PARENT, WRAP_CONTENT)
            measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        }
        ventanita = PopupWindow(botones, botones.measuredWidth, botones.measuredHeight, true).apply { elevation = dp(8).toFloat() }
        val (x, y) = IntArray(2).also(divisor::getLocationInWindow)
        ventanita.showAtLocation(
            divisor, Gravity.NO_GRAVITY, x + (divisor.width - botones.measuredWidth) / 2, y + (divisor.height - botones.measuredHeight) / 2,
        )
    }

    private fun girarVistaDoble() {
        apiladas = !apiladas
        Opciones.ponerEnPila(justa, apiladas)
        colocar()
    }

    /** Lo que se dejó en una ventana de este ancho o, si no, lo que digan las opciones. */
    private fun panelInicial() =
        Opciones.panelAbierto(estrecha) ?: (!estrecha && Opciones.ajuste(Barra.PANEL).visibilidad == Visibilidad.FIJA)

    /** Se queda como se deje, al lado de los archivos, hasta que se vuelva a pulsar. */
    fun alternarPanel() {
        panelAbierto = !panelAbierto
        Opciones.ponerPanelAbierto(estrecha, panelAbierto)
        if (!panelAbierto) asomoPanel.cerrar()
        colocarPanel()
    }

    /** Mientras se arrastra algo, para poder soltarlo en otra carpeta; luego se esconde solo. */
    fun asomarPanel() {
        if (!panelAbierto) asomoPanel.abrir()
    }

    /** Las opciones, abiertas por el apartado de [ruta]. */
    fun abrirOpciones(vararg ruta: String) = abrirOpciones(ruta.toList(), desplazado = 0)

    private fun abrirOpciones(ruta: List<String>, desplazado: Int) {
        opciones?.dismiss()
        opciones = PanelOpciones(this, piezas).apply {
            setOnDismissListener { if (opciones === this) opciones = null }
            abrir(ruta, desplazado)
        }
    }

    private fun anadirAlmacenamiento() {
        val tipos = listOf<Pair<String, () -> Unit>>(
            "MEGA" to {
                if (Mega.estado is Mega.Estado.Desconectada) DialogoMega.entrar(this) { ir(Mega.unidad.raiz) } else avisar("MEGA ya está añadido")
            },
            "Google Drive" to {
                if (Cuentas.correoDrive != null) avisar("Google Drive ya está añadido") else entrarEnDrive(abrirla = true)
            },
            "OneDrive, Dropbox, Nextcloud y otras nubes" to { DialogoNube.elegir(this) { ir(it.unidad.raiz) } },
            "Servidor de la red local" to { DialogoServidor.abrir(this) { ir(it.raiz) } },
        )
        AlertDialog.Builder(this)
            .setTitle("Añadir almacenamiento externo")
            .setItems(tipos.map { it.first }.toTypedArray()) { _, cual -> tipos[cual].second() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /** Abierto ocupa su propio sitio, junto a los archivos; si solo se asoma, se pone encima. */
    private fun colocarPanel() {
        val ajuste = Opciones.ajuste(Barra.PANEL)
        val alPasar = ajuste.visibilidad == Visibilidad.AL_PASAR
        val conTirador = alPasar && !panelAbierto
        val grosor = dp(ajuste.grosor()).coerceAtMost(maxOf(dp(ajuste.grosores.first), (if (ajuste.lateral) centro.width else centro.height) / 2))
        asomoPanel.alPasar = alPasar
        panel.visibility = if (panelAbierto || asomoPanel.abierto) View.VISIBLE else View.GONE
        panel.elevation = if (panelAbierto) 0f else dp(8).toFloat()
        tiradorPanel.visibility = if (conTirador) View.VISIBLE else View.GONE
        val borde = when (ajuste.lado) {
            Lado.ARRIBA -> Gravity.TOP
            Lado.ABAJO -> Gravity.BOTTOM
            Lado.IZQUIERDA -> Gravity.LEFT
            Lado.DERECHA -> Gravity.RIGHT
        }
        fun medidas(grueso: Int) =
            if (ajuste.lateral) FrameLayout.LayoutParams(grueso, MATCH_PARENT, borde) else FrameLayout.LayoutParams(MATCH_PARENT, grueso, borde)
        panel.layoutParams = medidas(grosor)
        tiradorPanel.layoutParams = medidas(dp(Tirador.GROSOR))
        val margen = if (panelAbierto) grosor else if (conTirador) dp(Tirador.GROSOR) else 0
        fun en(lado: Lado) = if (ajuste.lado == lado) margen else 0
        (cuerpos.layoutParams as FrameLayout.LayoutParams).setMargins(en(Lado.IZQUIERDA), en(Lado.ARRIBA), en(Lado.DERECHA), en(Lado.ABAJO))
        cuerpos.requestLayout()
        repartir()
    }

    private fun nuevaPestana(destino: Elemento = nueva(Opciones.pestanaNueva), enLaOtra: Boolean = false) =
        cambiar { abrir(pestanaEn(destino), enLaOtra) }

    private fun cerrarPestana(pestana: Pestana) {
        // La última se cierra con la ventana, que antes guarda sus pestañas para la próxima vez.
        if (distribucion.grupos.sumOf { it.pestanas.size } == 1) cerrarVentana() else cambiar { quitar(pestana) }
    }

    private fun alternarVistaDoble() = cambiar { if (doble) juntar() else pasarALaOtra(actual.activa) }

    /** Saca la pestaña de esta ventana y la abre en otra nueva. Si es la única, abre otra igual. */
    private fun aVentanaNueva(pestana: Pestana) {
        val unica = distribucion.grupos.sumOf { it.pestanas.size } == 1
        abrirVentana { putExtra(DISTRIBUCION, Sesion.escribir(pestana)) }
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
        val otras = abiertas.filter { it !== this@MainActivity && it.encargo == null }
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
        override fun describir(pestana: Pestana) = Descripcion.ruta(unidades, pestana.carpeta)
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
                    vista.postDelayed({ if (esperando === pestana && Arrastre.actual != null) elegir(pestana) }, Opciones.esperaPestana.toLong())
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

    /** Los que se pueden explorar ahora. MEGA, solo si está añadido. */
    fun almacenamientos() = unidades.filter { it is UnidadLocal || it is UnidadRed || it is UnidadConCopias && (it !== Mega.unidad || Mega.estado !is Mega.Estado.Desconectada) }

    private fun leerUnidades() {
        val locales = Unidades.locales(this)
        val reales = locales + UnidadInicio + UnidadRecientes + UnidadPapelera(locales) + Mega.unidad + Cuentas.unidades + Redes.unidades
        unidades = (reales + UnidadZip(reales)).let { it + UnidadBusqueda(it) }
    }

    private fun refrescar() {
        leerUnidades()
        panel.rellenar(unidades, principal.carpeta)
        zonas.values.forEach(Zona::refrescar)
    }

    fun entrarEnDrive(abrirla: Boolean = false) = Cuentas.anadirDrive(this, abrirla) { unidad, fallo -> contarDrive(unidad, fallo, abrirla) }

    private fun contarDrive(unidad: Unidad?, fallo: String?, abrirla: Boolean) {
        when {
            isDestroyed -> Unit
            unidad != null -> if (abrirla) ir(unidad.raiz) else avisar("Google Drive añadido")
            else -> {
                val registro = "Paquete: $packageName\nSHA-1: ${huella()}"
                AlertDialog.Builder(this)
                    .setTitle("No se ha podido entrar en Google Drive")
                    .setMessage(
                        "Motivo: ${fallo?.trimEnd('.')}.\n\nSi no lo has cancelado tú, lo más probable es que falte registrar esta aplicación en la consola de Google, " +
                            "o que esté registrada con otros datos o con otra cuenta. Tienen que ser exactamente estos:\n\n$registro",
                    )
                    .setPositiveButton("Cerrar", null)
                    .setNeutralButton("Copiar los datos") { _, _ ->
                        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Registro en Google", registro))
                    }
                    .show()
            }
        }
    }

    /** La de la firma con la que está instalada la app, que es por la que la reconoce Google. */
    private fun huella(): String = runCatching {
        val firma = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!.apkContentsSigners.first()
        MessageDigest.getInstance("SHA-1").digest(firma.toByteArray()).joinToString(":") { "%02X".format(it) }
    }.getOrDefault("no se ha podido leer")

    @Deprecated("Android recomienda otra forma que solo existe en las ventanas de AndroidX")
    override fun onActivityResult(pedido: Int, resultado: Int, datos: Intent?) {
        super.onActivityResult(pedido, resultado, datos)
        if (Cuentas.alVolver(pedido, datos) { unidad, fallo -> contarDrive(unidad, fallo, Cuentas.abrirAlEntrar) } && resultado == RESULT_OK) avisar("Entrando en Google Drive…")
    }

    private fun serviciosHanCambiado() {
        refrescar()
        opciones?.alCambiarFuera()
    }

    private fun megaHaCambiado(archivos: Boolean) {
        panel.rellenar(unidades, principal.carpeta)
        zonas.values.forEach { it.megaHaCambiado(archivos) }
        if (archivos) return
        opciones?.alCambiarFuera()
        ProveedorDocumentos.haCambiado(this)
    }

    fun alCambiarCarpeta(zona: Zona) {
        if (enFoco(zona)) panel.rellenar(unidades, principal.carpeta)
    }

    /** Es el nombre de la ventana en la lista de aplicaciones recientes. */
    fun mostrarTitulo() {
        val nombre = principal.carpeta.nombre
        if (title == nombre) return
        title = nombre
        // La tarea es de la otra aplicación.
        if (encargo != null) return
        setTaskDescription(ActivityManager.TaskDescription.Builder().setLabel(nombre).build())
    }

    fun actualizarComandos() {
        // Mientras se monta la ventana, todavía no hay vista activa.
        if (distribucion.actual !in zonas) return
        barraComandos.actualizar()
        barraEncargo?.actualizar(lista.seleccion.elementos, carpetaVisible)
        previa.pedir(realesDe(zona, lista.seleccion.elementos).ifEmpty { listOf(carpeta) })
    }

    private fun ponerVista(nueva: Vista) = zona.ponerVista(nueva)
    private fun quitarSeleccion() = zona.quitarSeleccion()
    private fun seleccionarTodo() = zona.seleccionarTodo()

    // ---- Menús ----

    private fun menuVer(boton: View) = menu(boton) {
        opciones(this, 1, Vista.entries, zona.forma.vista, { it.titulo }, ::ponerVista)
        if (Opciones.formaPorCarpeta && !zona.enRecientes) orden(this, "Usar esta vista y este orden en todas") { usarEnTodas(zona.forma) }
        marca(this, "Extensiones de los archivos", Opciones.extensiones) {
            Opciones.extensiones = it
            abiertas.forEach { ventana -> ventana.zonas.values.flatMap(Zona::todas).forEach { zona -> zona.lista.extensiones = it } }
        }
        marca(this, Partes.OCULTOS, Opciones.ocultos) { alternarOcultos() }
    }

    private fun usarEnTodas(forma: Forma) {
        val (general, suyas) = Forma(Opciones.vista, Opciones.orden) to Opciones.formas
        fun poner(nueva: Forma, propias: Map<String, Forma>) {
            Opciones.vista = nueva.vista
            Opciones.orden = nueva.orden
            Opciones.formas = propias
            formasHanCambiado()
        }
        poner(forma, suyas.filterKeys { it == UnidadRecientes.raiz.id })
        mensaje.mostrar("Todas las carpetas se ven como esta") { poner(general, suyas) }
    }

    private fun menuOrdenar(boton: View) = menu(boton) {
        val orden = zona.orden
        opciones(this, 1, Criterio.entries, orden.criterio, { it.titulo }) { zona.ordenarPor(orden.copy(criterio = it)) }
        opciones(this, 2, listOf(false, true), orden.descendente, { if (it) "Descendente" else "Ascendente" }) {
            zona.ordenarPor(orden.copy(descendente = it))
        }
    }

    /** Menú de la selección o, en un hueco, de la carpeta: con el botón derecho o con dos dedos. */
    fun menuContextual(zona: Zona, puntos: List<Pair<Float, Float>>) {
        enfocar(zona)
        val tocados = puntos.mapNotNull(zona::en)
        if (tocados.isNotEmpty() && tocados.none { it in lista.seleccion }) {
            lista.seleccion.solo(tocados.first())
            lista.avisarSeleccion()
        }
        val ancla = zona.ancla(puntos.first().first, puntos.first().second)
        val elegidos = if (tocados.isEmpty()) emptyList() else lista.seleccion.elementos
        if (enPapelera) return menuPapelera(ancla, elegidos)
        if (zona.enRecientes) return menuRecientes(ancla, elegidos)
        val tipo = if (elegidos.isEmpty()) TipoMenu.HUECO else TipoMenu.ARCHIVOS
        val puestas = Opciones.menu(tipo).mapNotNull { accion -> hacer(accion, elegidos, ancla)?.let { accion to it } }
        if (puestas.isEmpty()) return avisar("El menú está vacío: elige qué lleva en Opciones > Menú contextual")
        val acceso = elegidos.singleOrNull()?.takeIf(Acceso::es)
        zona.subirAncla(puestas.size + (if (zona.enBusqueda) 1 else 0) + if (acceso != null) 1 else 0)
        menu(ancla) {
            if (zona.enBusqueda) elegidos.singleOrNull()?.let { unico -> orden(this, "Abrir la ubicación") { abrirUbicacion(unico) } }
            acceso?.let { orden(this, "Ir a donde está el destino") { seguirAcceso(it, ::abrirUbicacion) } }
            puestas.forEach { (accion, hacer) ->
                val titulo = when (accion) {
                    AccionMenu.DESHACER -> "Deshacer: ${Registro.ultimo?.titulo}"
                    AccionMenu.REHACER -> "Rehacer: ${Registro.ultimoDeshecho?.titulo}"
                    AccionMenu.FAVORITO -> if (enFavoritos(elegidos)) "Quitar de favoritos" else accion.titulo
                    AccionMenu.OCULTAR -> if (estanOcultos(elegidos)) "Dejar de ocultar" else "Ocultar"
                    AccionMenu.VER_OCULTOS -> if (Opciones.ocultos) "No mostrar los archivos ocultos" else "Mostrar los archivos ocultos"
                    else -> accion.titulo
                }
                orden(this, titulo, hacer)
            }
        }
    }

    private fun menuPapelera(ancla: View, elegidos: List<Elemento>) = menu(ancla) {
        if (elegidos.isNotEmpty()) {
            orden(this, "Restaurar") { restaurar() }
            orden(this, "Borrar para siempre") { borrarParaSiempre(elegidos) }
        } else if (lista.count > 0) {
            orden(this, "Vaciar papelera") { vaciarPapelera() }
        }
        orden(this, "Seleccionar todo") { seleccionarTodo() }
        if (elegidos.isEmpty()) orden(this, AccionMenu.OPCIONES.titulo) { abrirOpciones() }
    }

    /** Lo que hace [accion] con lo elegido o, si no hay nada, con la carpeta. Null si ahora no se puede. */
    private fun hacer(accion: AccionMenu, elegidos: List<Elemento>, ancla: View): (() -> Unit)? {
        val unico = elegidos.singleOrNull()
        val carpetaElegida = unico?.takeIf { it.esCarpeta }
        val aqui = if (elegidos.isEmpty()) carpetaVisible else null
        val hecho: () -> Unit = when (accion) {
            AccionMenu.ABRIR -> ({ abrirAqui(unico!!) })
            AccionMenu.ABRIR_CON -> ({ Unidades.de(unidades, unico!!.id)?.let { apertura.abrir(unico, it, elegir = true) } })
            AccionMenu.REPRODUCIR_DESPUES -> ({ aLaCola(elegidos, aContinuacion = true) })
            AccionMenu.A_LA_COLA -> ({ aLaCola(elegidos, aContinuacion = false) })
            AccionMenu.ABRIR_PESTANA -> ({ conDestino(unico!!) { nuevaPestana(it) } })
            AccionMenu.ABRIR_OTRA_VISTA -> ({ conDestino(unico!!) { nuevaPestana(it, enLaOtra = true) } })
            AccionMenu.ABRIR_VENTANA -> ({ conDestino(unico!!) { ventanaNueva(it) } })
            AccionMenu.CORTAR -> ({ alPortapapeles(cortar = true) })
            AccionMenu.COPIAR -> ({ alPortapapeles(cortar = false) })
            AccionMenu.COMPARTIR -> ({ Compartir.enviar(this, elegidos) })
            AccionMenu.IMPRIMIR -> ({ imprimir(elegidos) })
            AccionMenu.EXTRAER -> ({ extraer(unico!!) })
            AccionMenu.COMPRIMIR -> ({ comprimir(elegidos) })
            AccionMenu.PEGAR -> ({ pegar(carpetaElegida ?: aqui!!) })
            AccionMenu.COPIAR_RUTA -> ({ copiarRuta(unico ?: aqui!!) })
            AccionMenu.FAVORITO -> ({ alternarFavoritos(elegidos.ifEmpty { listOf(aqui!!) }) })
            AccionMenu.ACCESO -> ({ crearAccesos(elegidos, carpetaVisible!!) })
            AccionMenu.PEGAR_ACCESO -> ({ crearAccesos(Portapapeles.archivos, carpetaElegida ?: aqui!!) })
            AccionMenu.ASPECTO -> ({ DialogoAspecto.abrir(this, piezas, elegidos.ifEmpty { listOf(aqui!!) }) })
            AccionMenu.PANTALLA_INICIO -> ({ aPantallaInicio(elegidos.ifEmpty { listOf(aqui!!) }.single()) })
            AccionMenu.CARPETA_NUEVA -> ::nuevaCarpeta
            AccionMenu.RENOMBRAR -> ::renombrar
            AccionMenu.OCULTAR -> ({ ocultar(elegidos) })
            AccionMenu.ELIMINAR -> ({ eliminar(elegidos) })
            AccionMenu.BORRAR -> ({ borrarParaSiempre(elegidos) })
            AccionMenu.DESHACER -> ({ deshacer() })
            AccionMenu.REHACER -> ({ deshacer(rehacer = true) })
            AccionMenu.TODO -> ::seleccionarTodo
            // Después de que se cierre este menú.
            AccionMenu.VER -> ({ ancla.post { menuVer(ancla) } })
            AccionMenu.ORDENAR -> ({ ancla.post { menuOrdenar(ancla) } })
            AccionMenu.VER_OCULTOS -> ({ alternarOcultos() })
            AccionMenu.PESTANA_NUEVA -> ({ nuevaPestana() })
            AccionMenu.VENTANA_NUEVA -> ({ ventanaNueva() })
            AccionMenu.VISTA_DOBLE -> ::alternarVistaDoble
            AccionMenu.PANEL -> ({ alternarPanel() })
            AccionMenu.VISTA_PREVIA -> ({ alternarPanel(Barra.PREVIA) })
            AccionMenu.RECIENTES -> ({ alternarPanel(Barra.RECIENTES) })
            AccionMenu.CERRAR_VENTANA -> ::cerrarVentana
            AccionMenu.CERRAR_VENTANAS -> ::cerrarTodas
            AccionMenu.OPCIONES -> ({ abrirOpciones() })
            AccionMenu.ACTUALIZAR -> ::refrescar
            AccionMenu.BUSCAR -> ({ ancla.post { principal.buscar() } })
            AccionMenu.ESPACIO -> ({ analizar(carpetaElegida ?: aqui!!) })
            AccionMenu.PROPIEDADES -> ({ propiedades(elegidos.ifEmpty { listOf(aqui!!) }) })
        }
        val sePuede = when (accion) {
            AccionMenu.ABRIR -> unico != null
            AccionMenu.ABRIR_CON -> unico != null && !unico.esCarpeta && !Acceso.es(unico) && encargo == null
            AccionMenu.REPRODUCIR_DESPUES -> Audio.activo && vaALaCola(elegidos)
            AccionMenu.A_LA_COLA -> vaALaCola(elegidos)
            AccionMenu.ABRIR_PESTANA, AccionMenu.ABRIR_OTRA_VISTA, AccionMenu.ABRIR_VENTANA -> carpetaElegida != null || unico?.let(Acceso::conocido)?.esCarpeta == true
            AccionMenu.COMPARTIR -> Compartir.sePuede(elegidos)
            AccionMenu.IMPRIMIR -> sePuedeImprimir(elegidos)
            AccionMenu.EXTRAER -> unico != null && UnidadZip.es(unico)
            AccionMenu.COMPRIMIR -> elegidos.isNotEmpty() && !sinCambios && elegidos.all { it.id.startsWith("/") }
            AccionMenu.CORTAR, AccionMenu.RENOMBRAR, AccionMenu.ELIMINAR, AccionMenu.BORRAR -> !zona.enZip
            AccionMenu.PEGAR -> (carpetaElegida ?: aqui) != null && Portapapeles.archivos.isNotEmpty()
            AccionMenu.COPIAR_RUTA -> (unico ?: aqui) != null
            AccionMenu.FAVORITO -> elegidos.ifEmpty { listOfNotNull(aqui) }.let { todos -> todos.isNotEmpty() && todos.all { it.esCarpeta } }
            AccionMenu.ACCESO -> carpetaVisible?.let { sePuedenAccesos(elegidos, it) } == true
            AccionMenu.PEGAR_ACCESO -> (carpetaElegida ?: aqui)?.let { sePuedenAccesos(Portapapeles.archivos, it) } == true
            AccionMenu.ASPECTO -> !zona.enZip && elegidos.ifEmpty { listOfNotNull(aqui) }.let { todos -> todos.isNotEmpty() && todos.all { it.esCarpeta } }
            AccionMenu.PANTALLA_INICIO -> elegidos.ifEmpty { listOfNotNull(aqui) }.singleOrNull()?.let { it.esCarpeta && it.id.startsWith("/") } == true
            AccionMenu.CARPETA_NUEVA -> !sinCarpeta
            AccionMenu.OCULTAR -> elegidos.isNotEmpty() && !sinCambios
            AccionMenu.DESHACER -> Registro.ultimo != null
            AccionMenu.REHACER -> Registro.ultimoDeshecho != null
            AccionMenu.TODO, AccionMenu.VER, AccionMenu.ORDENAR, AccionMenu.VER_OCULTOS -> !zona.enInicio
            AccionMenu.ESPACIO -> (carpetaElegida ?: aqui)?.let { !zona.enZip && !esPapelera(it) && Unidades.de(unidades, it.id).let { suya -> suya is UnidadLocal || suya is UnidadNube } } == true
            AccionMenu.PROPIEDADES -> elegidos.isNotEmpty() || aqui != null
            else -> true
        }
        return hecho.takeIf { sePuede }
    }

    // ---- Favoritos ----

    private fun enFavoritos(elegidos: List<Elemento>) =
        elegidos.ifEmpty { listOf(carpeta) }.all { elegido -> Opciones.favoritos.any { it.id == elegido.id } }

    private fun alternarFavoritos(carpetas: List<Elemento>) {
        val estaban = enFavoritos(carpetas)
        ponerFavoritos(
            if (estaban) Opciones.favoritos.filter { favorito -> carpetas.none { it.id == favorito.id } }
            else Favoritos.anadidos(Opciones.favoritos, carpetas),
        )
        avisar(if (estaban) "Quitado de favoritos" else "Añadido a favoritos")
    }

    fun renombrarFavorito(favorito: Favorito) {
        val campo = EditText(this).apply {
            setText(favorito.nombre)
            setSingleLine()
            selectAll()
            contentDescription = "Nombre del favorito"
        }
        val margen = FrameLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(campo)
        }
        AlertDialog.Builder(this)
            .setTitle("Nombre del favorito")
            .setView(margen)
            .setMessage("Solo cambia cómo se ve aquí. La carpeta conserva su nombre.")
            .setPositiveButton("Guardar") { _, _ ->
                val nombre = campo.text.toString().trim()
                if (nombre.isNotEmpty()) ponerFavoritos(Opciones.favoritos.map { if (it.id == favorito.id) it.copy(nombre = nombre) else it })
            }
            .setNegativeButton("Cancelar", null)
            .show()
        campo.requestFocus()
    }

    // ---- Historial de recientes ----

    /** En el historial, los elementos llevan la fecha en que se abrieron; para lo demás hacen falta los de verdad. */
    private fun realesDe(zona: Zona, elegidos: List<Elemento>) = if (zona.enRecientes) elegidos.map(Recientes::real) else elegidos

    private fun recientesHanCambiado() {
        recientes.refrescar()
        zonas.values.forEach(Zona::recientesHanCambiado)
        actualizarComandos()
    }

    private fun anotarReciente(archivo: Elemento) = anotarReciente(archivo, Unidades.de(unidades, archivo.id), lector)

    private fun abrirReciente(archivo: Elemento) = buscarReciente(archivo) { real, unidad ->
        if (encargo is Encargo.Elegir) entregar(listOf(real)) else abrirArchivo(real, unidad)
    }

    /** Las fotos y los vídeos, en el visor; los ZIP, como carpetas. */
    private fun abrirArchivo(archivo: Elemento, unidad: Unidad, carpeta: List<Elemento> = emptyList()) =
        when {
            Acceso.es(archivo) -> seguirAcceso(archivo, ::abrirAqui)
            Respaldo.es(archivo) && encargo == null -> restaurarOpciones(archivo, unidad)
            Visor.esElElegido(archivo) -> Visor.abrir(this, unidad, archivo, carpeta)
            Audio.puede(archivo) && Opciones.abreAudio == AbreCon.VISOR -> oir(archivo, unidad, carpeta)
            UnidadZip.es(archivo) && Opciones.abreZip == AbreZip.CARPETA && encargo == null -> {
                anotarReciente(archivo)
                principal.ir(UnidadZip.carpetaDe(archivo))
            }
            else -> apertura.abrir(archivo, unidad)
        }

    /** Suena enseguida; las demás de la carpeta, si no se saben, se añaden al encontrarlas. */
    private fun oir(archivo: Elemento, unidad: Unidad, carpeta: List<Elemento>) {
        if (Opciones.visorEnRecientes) anotarReciente(archivo)
        val alrededor = if (Opciones.audioCarpeta) Audio.canciones(carpeta, unidad) else emptyList()
        val conocida = alrededor.indexOfFirst { it.elemento == archivo }
        if (conocida >= 0 || !Opciones.audioCarpeta) {
            Audio.poner(if (conocida >= 0) alrededor else Audio.canciones(listOf(archivo), unidad), maxOf(conocida, 0))
            return Audio.ver(this)
        }
        val conOcultos = Opciones.ocultos
        lector.execute {
            val suya = runCatching { unidad.padre(archivo) }.getOrNull()
            val orden = Opciones.forma(suya?.id.orEmpty()).orden
            val otras = runCatching { suya?.let(unidad::listar) }.getOrNull().orEmpty()
            val todas = Audio.canciones(orden.aplicar(otras.filter { it == archivo || conOcultos || !estaOculto(it.nombre) }), unidad)
                .takeIf { suyas -> suyas.any { it.elemento == archivo } } ?: Audio.canciones(listOf(archivo), unidad)
            runOnUiThread {
                Audio.poner(todas, todas.indexOfFirst { it.elemento == archivo })
                if (!isDestroyed) Audio.ver(this)
            }
        }
    }

    /** Las canciones elegidas y las de las carpetas elegidas, con las de dentro. */
    private fun aLaCola(elegidos: List<Elemento>, aContinuacion: Boolean) {
        val unidad = Unidades.de(unidades, elegidos.first().id) ?: return
        val conOcultos = Opciones.ocultos
        lector.execute {
            val encontradas = mutableListOf<Elemento>()
            fun buscar(elementos: List<Elemento>) {
                for (elemento in elementos) when {
                    encontradas.size >= MAXIMO_COLA -> return
                    elemento.esCarpeta -> buscar(
                        Opciones.forma(elemento.id).orden.aplicar(runCatching { unidad.listar(elemento) }.getOrDefault(emptyList()).filter { conOcultos || !estaOculto(it.nombre) }),
                    )
                    Audio.puede(elemento) -> encontradas += elemento
                }
            }
            buscar(elegidos)
            runOnUiThread {
                val canciones = Audio.canciones(encontradas, unidad)
                if (canciones.isEmpty()) return@runOnUiThread avisar("No hay música en lo que has elegido")
                Audio.anadir(canciones, aContinuacion)
                avisar(if (canciones.size == 1) "Añadida a la cola" else "${canciones.size} canciones añadidas a la cola")
            }
        }
    }

    /** Sobre una carpeta, solo si ya suena algo: no se sabe si tiene música hasta que se mira. */
    private fun vaALaCola(elegidos: List<Elemento>) = encargo == null && elegidos.none(::esPapelera) &&
        (elegidos.any(Audio::puede) || Audio.activo && elegidos.any { it.esCarpeta })

    /** Puede haberse movido o borrado desde otra aplicación. */
    private fun buscarReciente(archivo: Elemento, hacer: (Elemento, Unidad) -> Unit) {
        val donde = unidades
        lector.execute {
            val unidad = Unidades.de(donde, archivo.id)
            val real = runCatching { unidad?.elemento(archivo.id) }.getOrNull()
            runOnUiThread {
                when {
                    isDestroyed -> Unit
                    unidad == null || real == null -> avisar("No se encuentra «${archivo.nombre}»")
                    else -> hacer(real, unidad)
                }
            }
        }
    }

    private fun abrirUbicacion(archivo: Elemento) = buscarReciente(archivo) { real, unidad ->
        lector.execute {
            val padre = runCatching { unidad.padre(real) }.getOrNull()
            runOnUiThread {
                if (isDestroyed || padre == null) return@runOnUiThread
                principal.ir(padre)
                principal.verDespues(setOf(real.id))
            }
        }
    }

    fun quitarRecientes(archivos: List<Elemento>) {
        val ids = archivos.map { it.id }.toSet()
        recortarRecientes(Recientes.lista.filter { it.id !in ids })
    }

    private fun recortarRecientes(nuevos: List<Reciente>) {
        val antes = Recientes.lista
        val quitados = antes.size - nuevos.size
        if (quitados == 0) return avisar("No había nada que quitar")
        ponerRecientes(nuevos)
        mensaje.mostrar("Quitado del historial: ${Operaciones.contar(quitados)}") { ponerRecientes(antes) }
    }

    /** Por tramos, como en un navegador. */
    fun limpiarRecientes() {
        fun horas(cuantas: Int) = recortarRecientes(Recientes.sinDesde(Recientes.lista, System.currentTimeMillis() - cuantas * 60 * 60 * 1000L))
        val tramos = listOf<Pair<String, () -> Unit>>(
            "Lo de la última hora" to { horas(1) }, "Lo de las últimas 24 horas" to { horas(24) },
            "Lo de las últimas horas…" to { pedirHoras(::horas) }, "Todo" to { recortarRecientes(emptyList()) },
        )
        AlertDialog.Builder(this)
            .setTitle("Limpiar historial")
            .setItems(tramos.map { it.first }.toTypedArray()) { _, cual -> tramos[cual].second() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun pedirHoras(hacer: (Int) -> Unit) {
        val campo = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(4))
            hint = "Número de horas"
        }
        val margen = FrameLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(campo)
        }
        AlertDialog.Builder(this)
            .setTitle("Quitar lo abierto en las últimas horas")
            .setView(margen)
            .setPositiveButton("Quitar") { _, _ -> campo.text.toString().toIntOrNull()?.let(hacer) }
            .setNegativeButton("Cancelar", null)
            .show()
        campo.requestFocus()
    }

    private fun menuRecientes(ancla: View, elegidos: List<Elemento>) = menu(ancla) {
        if (elegidos.isEmpty()) {
            if (lista.count > 0) orden(this, "Limpiar historial") { limpiarRecientes() }
            orden(this, "Seleccionar todo") { seleccionarTodo() }
            orden(this, "Actualizar") { refrescar() }
            orden(this, AccionMenu.OPCIONES.titulo) { abrirOpciones(PaginaInterfaz.TITULO, Barra.RECIENTES.titulo) }
            return@menu
        }
        elegidos.singleOrNull()?.let { unico ->
            orden(this, "Abrir") { abrirReciente(unico) }
            orden(this, "Abrir la ubicación") { abrirUbicacion(unico) }
        }
        orden(this, "Copiar") { alPortapapeles(cortar = false) }
        if (Compartir.sePuede(elegidos)) orden(this, "Compartir") { Compartir.enviar(this@MainActivity, elegidos) }
        orden(this, "Quitar del historial") { quitarRecientes(elegidos) }
        orden(this, "Propiedades") { propiedades(realesDe(zona, elegidos)) }
    }

    /** Lo que se hace con los archivos del panel de recientes y de la página de inicio. */
    val gestosRecientes = object : PanelRecientes.Oyente {
        override fun abrir(reciente: Elemento) = abrirReciente(reciente)
        override fun quitar(reciente: Elemento) = quitarRecientes(listOf(reciente))
        override fun limpiar() = limpiarRecientes()
        override fun menu(reciente: Elemento, ancla: View) = menu(ancla) {
            orden(this, "Abrir") { abrirReciente(reciente) }
            orden(this, "Abrir la ubicación") { abrirUbicacion(reciente) }
            orden(this, "Quitar del historial") { quitarRecientes(listOf(reciente)) }
        }
    }

    private fun copiarRuta(elemento: Elemento) {
        val donde = unidades
        lector.execute {
            // Las rutas de la nube son identificadores que no dicen nada: se copia la que se ve.
            val ruta = if (elemento.id.startsWith("/")) elemento.id else {
                runCatching { Unidades.de(donde, elemento.id)?.let { Unidades.ruta(it, elemento).joinToString("/") } }.getOrNull()
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (ruta == null) return@runOnUiThread avisar("No se ha podido copiar la ruta")
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Ruta", ruta))
                avisar("Ruta copiada")
            }
        }
    }

    /** Lo que se hace con las entradas del panel de navegación y de la página de inicio. */
    val entradas = object : Entrada.Oyente {
        override fun abrir(entrada: Entrada) {
            if (disponible(entrada.destino)) ir(entrada.destino) else avisar("La carpeta «${entrada.nombre}» ya no está")
        }

        override fun abrirEnPestana(entrada: Entrada) {
            if (disponible(entrada.destino)) nuevaPestana(entrada.destino) else abrir(entrada)
        }

        override fun menu(entrada: Entrada, ancla: View) = menu(ancla) {
            orden(this, "Abrir") { abrir(entrada) }
            orden(this, "Abrir en pestaña nueva") { abrirEnPestana(entrada) }
            orden(this, "Abrir en la otra vista") { nuevaPestana(entrada.destino, enLaOtra = true) }
            orden(this, "Abrir en ventana nueva") { ventanaNueva(entrada.destino) }
            entrada.favorito?.let { favorito ->
                orden(this, "Cambiar nombre") { renombrarFavorito(favorito) }
                orden(this, "Quitar de favoritos") { ponerFavoritos(Opciones.favoritos - favorito) }
            }
        }

        override fun arrastrar(entrada: Entrada, vista: View, puntero: Puntero) {
            val datos = ClipData.newPlainText("Favorito", entrada.nombre)
            // Sin salir de esta ventana.
            vista.startDragAndDrop(datos, sombra(entrada.nombre), entrada.favorito!! to puntero, View.DRAG_FLAG_OPAQUE)
        }

        override fun recibir(entrada: Entrada, vista: View, evento: DragEvent, resaltar: (Boolean) -> Unit): Boolean {
            if (Arrastre.actual != null) return recibir(evento, zona, vista, { entrada.destino }) { resaltar(it != null) }
            val (traido, puntero) = evento.localState as? Pair<*, *> ?: return false
            if (traido !is Favorito || entrada.favorito == null) return false
            when (evento.action) {
                DragEvent.ACTION_DRAG_ENTERED -> resaltar(true)
                DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> resaltar(false)
                DragEvent.ACTION_DROP -> {
                    resaltar(false)
                    // Mantener pulsado y soltar sin moverlo es pedir su menú, como en las pestañas.
                    if (traido != entrada.favorito) {
                        val indice = Opciones.favoritos.indexOf(entrada.favorito)
                        panel.post { ponerFavoritos(Opciones.favoritos.conEn(traido, indice)) }
                    } else if (puntero != Puntero.RATON) {
                        menu(entrada, vista)
                    }
                }
            }
            return true
        }

        override fun recibirFavoritos(vista: View, evento: DragEvent, resaltar: (Boolean) -> Unit): Boolean {
            val arrastre = Arrastre.actual ?: return false
            val carpetas = arrastre.archivos.filter { it.esCarpeta }
            if (carpetas.isEmpty()) return false
            when (evento.action) {
                DragEvent.ACTION_DRAG_ENTERED -> {
                    resaltar(true)
                    anunciar(arrastre, "Añadir a favoritos")
                }
                DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> resaltar(false)
                DragEvent.ACTION_DROP -> {
                    resaltar(false)
                    // Al cambiar los favoritos desaparece la vista que recibe el evento.
                    panel.post { ponerFavoritos(Favoritos.anadidos(Opciones.favoritos, carpetas)) }
                }
            }
            return true
        }

        override fun anadirAlmacenamiento() = this@MainActivity.anadirAlmacenamiento()
    }

    private fun propiedades(elegidos: List<Elemento>) {
        val texto = if (elegidos.size == 1) {
            val elemento = elegidos.first()
            listOfNotNull(
                "Tipo: ${Tipos.descripcion(elemento)}",
                Descripcion.lleva(elemento),
                "Tamaño: ${Formatter.formatFileSize(this, elemento.tamano)}".takeIf { !elemento.esCarpeta },
                "Modificado: ${fechaLarga(elemento.modificado)}".takeIf { elemento.modificado > 0 },
                "Ubicación: ${if (zona.enRecientes) File(elemento.id).parent ?: carpeta.nombre else lista.sitios?.get(elemento.id) ?: carpeta.nombre}",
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
        if (elegidos.isEmpty() || enPapelera || cortar && sinCambios) return
        Portapapeles.poner(realesDe(zona, elegidos), cortar)
        abiertas.forEach { it.barraComandos.actualizar() }
        avisar("${if (cortar) "Cortado" else "Copiado"}: ${Operaciones.contar(elegidos.size)}. Ahora pega donde quieras")
    }

    private fun pegar(destino: Elemento) {
        val archivos = Portapapeles.archivos
        if (archivos.isEmpty() || sinCambios) return
        val mover = Portapapeles.cortado
        // Lo cortado solo se puede pegar una vez.
        if (mover) Portapapeles.vaciar()
        transferir(archivos, destino, mover)
    }

    // ---- Navegación y ventanas ----

    private fun ir(destino: Elemento) = principal.ir(destino)

    /** El Atrás de Android cierra lo que esté encima o sube un nivel. De la raíz va a la página de inicio y, desde allí, sale sin cerrar la ventana. */
    private fun gestoAtras() {
        val escribiendo = zonas.values.flatMap(Zona::todas).firstOrNull { it.direccion.editando }
        when {
            escribiendo != null -> escribiendo.direccion.cerrar()
            asomoPanel.abierto && !panelAbierto -> asomoPanel.cerrar()
            lista.seleccion.cantidad > 0 -> quitarSeleccion()
            principal.enInicio -> moveTaskToBack(true)
            else -> zona.subir(siNoHay = { ir(UnidadInicio.raiz) })
        }
    }

    /** Doble clic, doble toque o Intro. Con Ctrl, una carpeta se abre aparte, donde digan las opciones. */
    fun abrir(archivo: Elemento) {
        when {
            !Teclas.ctrl || !archivo.esCarpeta && !Acceso.es(archivo) || esPapelera(archivo) -> abrirAqui(archivo)
            else -> conDestino(archivo) { if (it.esCarpeta) abrirAparte(it) else abrirAqui(it) }
        }
    }

    private fun abrirAparte(archivo: Elemento) {
        if (esPapelera(archivo)) return abrirAqui(archivo)
        when (Opciones.aparte) {
            Aparte.PESTANA -> nuevaPestana(archivo)
            Aparte.OTRA_VISTA -> nuevaPestana(archivo, enLaOtra = true)
            Aparte.VENTANA -> ventanaNueva(archivo)
        }
    }

    private fun abrirAqui(archivo: Elemento) {
        when {
            zona.enRecientes && !archivo.esCarpeta -> abrirReciente(archivo)
            esPapelera(archivo) && archivo != UnidadPapelera.RAIZ -> avisar("Restáuralo para poder abrirlo")
            Acceso.es(archivo) -> seguirAcceso(archivo, ::abrirAqui)
            !archivo.esCarpeta && encargo is Encargo.Elegir -> entregar(listOf(archivo))
            // Lo que se abre desde un acceso directo no está en esta carpeta.
            !archivo.esCarpeta -> Unidades.de(unidades, archivo.id)?.let { abrirArchivo(archivo, it, lista.archivos.takeIf { suyos -> archivo in suyos }.orEmpty()) }
            else -> zona.ir(archivo)
        }
    }

    // ---- Accesos directos ----

    /** Con [elemento] o, si es un acceso directo, con aquello a lo que lleva. */
    private fun conDestino(elemento: Elemento, hacer: (Elemento) -> Unit) = if (Acceso.es(elemento)) seguirAcceso(elemento, hacer) else hacer(elemento)

    private fun seguirAcceso(acceso: Elemento, hacer: (Elemento) -> Unit) {
        val donde = unidades
        val unidad = Unidades.de(donde, acceso.id) ?: return
        apertura.conArchivo(acceso, unidad) { copia ->
            lector.execute {
                val leido = runCatching { Acceso.leer(copia).also { Acceso.recordar(acceso, it) } }
                val destino = leido.mapCatching { Acceso.buscar(it, acceso, donde) }
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    val nombre = leido.getOrNull()?.nombre
                    destino.onSuccess { encontrado ->
                        when {
                            encontrado == null -> sinDestino(acceso, "«$nombre» se ha movido, ha cambiado de nombre o se ha eliminado.", conEliminar = true)
                            // Uno que llevase a otro podría no acabar nunca.
                            Acceso.es(encontrado) -> sinDestino(acceso, "Lleva a otro acceso directo.", conEliminar = false)
                            else -> hacer(encontrado)
                        }
                    }.onFailure { sinDestino(acceso, "No se puede abrir${nombre?.let { suyo -> " «$suyo»" }.orEmpty()}: ${motivo(it)}.", conEliminar = false) }
                }
            }
        }
    }

    private fun sinDestino(acceso: Elemento, porQue: String, conEliminar: Boolean) {
        AlertDialog.Builder(this)
            .setTitle("El acceso directo no funciona")
            .setMessage(porQue)
            .setPositiveButton("Cerrar", null)
            .apply { if (conEliminar) setNeutralButton("Eliminar el acceso directo") { _, _ -> eliminar(listOf(acceso)) } }
            .show()
    }

    /** Un acceso directo a otro acceso directo no sirve de nada. */
    private fun sePuedenAccesos(destinos: List<Elemento>, carpeta: Elemento) = destinos.isNotEmpty() && destinos.none { Acceso.es(it) || esPapelera(it) } &&
        !esPapelera(carpeta) && Unidades.de(unidades, carpeta.id).let { it is UnidadLocal || it is UnidadNube }

    private fun crearAccesos(destinos: List<Elemento>, carpeta: Elemento) {
        val titulo = if (destinos.size == 1) "Crear acceso directo" else "Crear accesos directos"
        enseguida(titulo, { it.crearAccesos(destinos, carpeta, cacheDir) }) { resultado ->
            anotar(titulo, resultado)
            verDespues(resultado)
            contarResultado(if (resultado.hechos == 1) "Acceso directo creado" else "Accesos directos creados", resultado, "No se han podido crear algunos accesos directos")
        }
    }

    private fun ventanaNueva(destino: Elemento = nueva(Opciones.ventanaNueva)) = abrirVentana { putExtra(CARPETA, destino.id) }

    /** Si hay otra ventana, las copias se siguen viendo en ella. */
    private fun cerrarVentana() = if (encargo != null || abiertas.any { it !== this && it.encargo == null }) finishAndRemoveTask() else conPermisoParaCerrar(1, ::finishAndRemoveTask)

    /** Pregunta una sola vez, haya varias ventanas, copias en marcha o las dos cosas. */
    private fun conPermisoParaCerrar(ventanas: Int, cerrar: () -> Unit) {
        val copias = Operaciones.tareas.filter { it.conDatos }
        val lasVentanas = "¿Cerrar las $ventanas ventanas?"
        if (copias.isEmpty()) {
            if (ventanas == 1) return cerrar()
            AlertDialog.Builder(this)
                .setTitle(lasVentanas)
                .setPositiveButton("Cerrar todas") { _, _ -> cerrar() }
                .setNegativeButton("No cerrar", null)
                .show()
            return
        }
        val lasCopias = if (copias.size == 1) "Hay una copia en marcha" else "Hay ${copias.size} copias en marcha"
        AlertDialog.Builder(this)
            .setTitle(if (ventanas == 1) lasCopias else lasVentanas)
            .setMessage("$lasCopias. Puede continuar en segundo plano aunque cierres PiExplorer.")
            .setPositiveButton("Cerrar y seguir copiando") { _, _ -> cerrar() }
            .setNeutralButton("Cerrar y cancelar la copia") { _, _ ->
                copias.forEach(Tarea::cancelar)
                cerrar()
            }
            .setNegativeButton("No cerrar", null)
            .show()
    }

    private fun cerrarTodas() = conPermisoParaCerrar(getSystemService(ActivityManager::class.java).appTasks.size.coerceAtLeast(1), ::cerrarTodasYa)

    /** También las que solo quedan en la lista de aplicaciones recientes. */
    private fun cerrarTodasYa() {
        if (!distribucion.vacia) Opciones.sesion = Sesion.escribir(distribucion)
        cerrandoTodas = true
        getSystemService(ActivityManager::class.java).appTasks.forEach { it.finishAndRemoveTask() }
    }

    private fun abrirVentana(contenido: Intent.() -> Unit) {
        val nueva = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        nueva.contenido()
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
        // Mientras se escribe la dirección, Supr, Ctrl+Z y demás son del texto.
        if (evento.action == KeyEvent.ACTION_DOWN && zonas.values.flatMap(Zona::todas).none { it.direccion.editando }) {
            val atajo = Atajo(evento.keyCode, evento.isCtrlPressed, evento.isAltPressed, evento.isShiftPressed)
            if (Opciones.atajos.accion(atajo)?.let(::ejecutar) == true) return true
        }
        return super.dispatchKeyEvent(evento)
    }

    override fun dispatchGenericMotionEvent(evento: MotionEvent): Boolean {
        Teclas.registrar(evento)
        // El lápiz puede no hacer de cursor: entonces, al acercarlo, nadie se entera.
        val acercado = Puntero.de(evento) == Puntero.S_PEN && evento.isFromSource(InputDevice.SOURCE_CLASS_POINTER)
        if (acercado && !Opciones.gestos(Puntero.S_PEN).alAcercar) return true
        seguirPuntero(evento)
        return super.dispatchGenericMotionEvent(evento)
    }

    /** Devuelve si había algo que hacer; si no, la tecla sigue su camino. */
    private fun ejecutar(accion: AccionTecla): Boolean {
        val elegidos = lista.seleccion.elementos
        when (accion) {
            AccionTecla.ABRIR -> abrirAqui(elegidos.singleOrNull() ?: return false)
            AccionTecla.ABRIR_APARTE -> elegidos.singleOrNull()?.let { unico ->
                if (esPapelera(unico)) abrirAqui(unico) else conDestino(unico) { if (it.esCarpeta) abrirAparte(it) else abrirAqui(it) }
            } ?: return false
            AccionTecla.PROPIEDADES -> propiedades(realesDe(zona, elegidos).ifEmpty { return false })
            AccionTecla.SUBIR -> zona.subir()
            AccionTecla.ATRAS -> zona.atras()
            AccionTecla.ADELANTE -> zona.adelante()
            AccionTecla.DIRECCION -> zona.editarDireccion()
            AccionTecla.ACTUALIZAR -> refrescar()
            AccionTecla.BUSCAR -> principal.buscar()
            AccionTecla.COPIAR -> alPortapapeles(cortar = false)
            AccionTecla.CORTAR -> alPortapapeles(cortar = true)
            AccionTecla.PEGAR -> pegar(carpeta)
            AccionTecla.RENOMBRAR -> renombrar()
            AccionTecla.ELIMINAR -> eliminarElegidos(paraSiempre = false)
            AccionTecla.BORRAR -> eliminarElegidos(paraSiempre = true)
            AccionTecla.DESHACER -> deshacer()
            AccionTecla.REHACER -> deshacer(rehacer = true)
            AccionTecla.CARPETA_NUEVA -> nuevaCarpeta()
            AccionTecla.TODO -> seleccionarTodo()
            AccionTecla.QUITAR_SELECCION -> if (elegidos.isEmpty()) return false else quitarSeleccion()
            AccionTecla.PESTANA_NUEVA -> nuevaPestana()
            AccionTecla.CERRAR_PESTANA -> cerrarPestana(principal.grupo.activa)
            AccionTecla.PESTANA_SIGUIENTE -> cambiar { actual.siguiente(1) }
            AccionTecla.PESTANA_ANTERIOR -> cambiar { actual.siguiente(-1) }
            AccionTecla.VISTA_DOBLE -> alternarVistaDoble()
            AccionTecla.OTRA_VISTA -> distribucion.otra?.let { enfocar(zonas.getValue(it)) } ?: return false
            AccionTecla.VENTANA_NUEVA -> ventanaNueva()
            AccionTecla.CERRAR_VENTANA -> cerrarVentana()
            AccionTecla.CERRAR_VENTANAS -> cerrarTodas()
            AccionTecla.PANEL -> alternarPanel()
            AccionTecla.VER_OCULTOS -> alternarOcultos()
            AccionTecla.OCULTAR -> if (elegidos.isEmpty() || sinCambios) return false else ocultar(elegidos)
            AccionTecla.VISTA_PREVIA -> alternarPanel(Barra.PREVIA)
            AccionTecla.RECIENTES -> alternarPanel(Barra.RECIENTES)
            AccionTecla.VER_ICONOS -> ponerVista(Vista.ICONOS)
            AccionTecla.VER_LISTA -> ponerVista(Vista.LISTA)
            AccionTecla.VER_DETALLES -> ponerVista(Vista.DETALLES)
            AccionTecla.IMPRIMIR -> realesDe(zona, elegidos).let { if (sePuedeImprimir(it)) imprimir(it) else return false }
        }
        return true
    }

    // ---- Gestos ----

    /** Lo que se haya elegido para un gesto sobre los archivos que hay en [puntos]; en un hueco siempre es el menú. */
    fun gesto(zona: Zona, accion: AccionGesto, puntos: List<Pair<Float, Float>>) {
        enfocar(zona)
        val tocado = puntos.firstNotNullOfOrNull { zona.en(it) }
        if (tocado == null || accion == AccionGesto.MENU) return menuContextual(zona, puntos)
        if (accion == AccionGesto.NADA) return
        val seleccion = lista.seleccion
        if (accion == AccionGesto.SELECCIONAR) {
            seleccion.toque(tocado)
            return lista.avisarSeleccion()
        }
        if (tocado !in seleccion) {
            seleccion.solo(tocado)
            lista.avisarSeleccion()
        }
        when (accion) {
            AccionGesto.PESTANA -> if (esPapelera(tocado)) abrirAqui(tocado) else conDestino(tocado) { if (it.esCarpeta) nuevaPestana(it) else abrirAqui(it) }
            AccionGesto.PROPIEDADES -> propiedades(realesDe(zona, seleccion.elementos))
            AccionGesto.RENOMBRAR -> renombrar()
            AccionGesto.ELIMINAR -> eliminarElegidos(paraSiempre = zona.enPapelera)
            else -> abrir(tocado)
        }
    }

    // ---- Arrastre ----

    /** Solo ven el arrastre las ventanas de esta app; antes de Android 15 no se puede limitar. */
    private val soloEstaApp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        View.DRAG_FLAG_GLOBAL_SAME_APPLICATION
    } else {
        View.DRAG_FLAG_GLOBAL
    }

    fun empezarArrastre(zona: Zona, vista: View, elegidos: List<Elemento>, puntero: Puntero) {
        if (zona.enPapelera) return
        val archivos = realesDe(zona, elegidos)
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
                val recogido = evento.result
                panel.post {
                    if (Arrastre.actual !== arrastre) return@post
                    Arrastre.actual = null
                    Pruebas.anotar("fin del arrastre: ${if (recogido) "recogido" else "nadie lo ha recogido"}")
                }
            }
        }
        return true
    }

    private fun accionPara(arrastre: Arrastre, destino: Elemento) = decidirAccion(
        // Desde el historial se copia: moverlo sin querer lo sacaría de su carpeta.
        Teclas.ctrl, Teclas.mayus, arrastre.carpetaOrigen != UnidadRecientes.raiz && mismaUnidad(arrastre.archivos, destino),
        when (Opciones.preguntar) {
            Preguntar.SIEMPRE -> true
            Preguntar.NUNCA -> false
            Preguntar.DEDO -> !Opciones.gestos(arrastre.puntero).comoRaton
        },
    )

    /** Muestra junto al puntero lo que pasará al soltar, como en Windows. */
    private fun anunciar(arrastre: Arrastre, destino: Elemento) {
        val nombre = unidades.firstOrNull { it.raiz == destino }?.nombre ?: destino.nombre
        val etiqueta = if (esPapelera(destino)) "Eliminar" else when (accionPara(arrastre, destino)) {
            Accion.COPIAR -> "Copiar en $nombre"
            Accion.MOVER -> "Mover a $nombre"
            Accion.PREGUNTAR -> "Soltar en $nombre"
        }
        anunciar(arrastre, etiqueta)
    }

    private fun anunciar(arrastre: Arrastre, etiqueta: String) {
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
            transferir(arrastre.archivos, destino, llevar = accion == Accion.MOVER)
            return
        }
        val ancla = if (vista === zona.vistaLista) zona.ancla(evento.x, evento.y) else zona.ancla()
        PopupMenu(this, ancla).apply {
            menu.add("Copiar aquí").setOnMenuItemClickListener {
                transferir(arrastre.archivos, destino, llevar = false)
                true
            }
            menu.add("Mover aquí").setOnMenuItemClickListener {
                transferir(arrastre.archivos, destino, llevar = true)
                true
            }
            if (sePuedenAccesos(arrastre.archivos, destino)) menu.add("Crear acceso directo aquí").setOnMenuItemClickListener {
                crearAccesos(arrastre.archivos, destino)
                true
            }
            menu.add("Cancelar")
            show()
        }
    }

    private fun transferir(archivos: List<Elemento>, destino: Elemento, llevar: Boolean) {
        val desde = Unidades.de(unidades, archivos.first().id) ?: return
        // De un ZIP no se puede quitar nada: siempre se copia.
        val mover = llevar && desde !is UnidadZip
        val hacia = Unidades.de(unidades, destino.id) ?: return
        if (hacia is UnidadPapelera) return eliminar(archivos)
        if (hacia is UnidadVirtual) return avisar("En «${hacia.nombre}» no se guardan archivos: elige una carpeta")
        if (desde is UnidadPapelera) return avisar("Usa «Restaurar» para sacarlo de la papelera")
        pedirAvisos()
        val contexto = applicationContext
        val cuantos = Operaciones.contar(archivos.size)
        val tarea = Tarea(
            "${if (mover) "Moviendo" else "Copiando"} $cuantos a ${destino.nombre}",
            conDatos = true, nube = desde as? UnidadNube ?: hacia as? UnidadNube,
        )
        var pendientes = emptyList<Pendiente>()
        val trabajo = { guia: Tarea ->
            val diario = Pendientes.empezar(archivos, destino, mover)
            try {
                Traslado(guia, diario::hecho).transferir(archivos, desde, destino, hacia, mover).also { resultado ->
                    pendientes = Pendientes.de(resultado.fallos, mover).onEach(Pendientes::escribir)
                }
            } finally {
                diario.cerrar()
            }
        }
        lanzar(tarea, trabajo) { resultado ->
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
            Pendientes.anadir(pendientes)
            contarResultado(
                verbo, resultado, "Algunos elementos no se han podido ${if (mover) "mover" else "copiar"}",
                alReintentar = pendientes.takeIf { it.isNotEmpty() }?.let { { it.forEach(::reintentar) } },
                alDescartar = pendientes.takeIf { it.isNotEmpty() }?.let { { Pendientes.quitar(it) } },
            )
        }
    }

    /** Si falta la tarjeta o la unidad, sigue anotado para cuando se conecte. */
    private fun reintentar(pendiente: Pendiente) {
        // Se ha podido pulsar a la vez en otra ventana.
        if (pendiente !in Pendientes.lista) return
        leerUnidades()
        if (Unidades.de(unidades, pendiente.origenes.first().id) == null) return avisar("Conecta antes la unidad de la que se copiaba")
        if (Unidades.de(unidades, pendiente.destino.id) == null) return avisar("Conecta antes la unidad en la que está «${pendiente.destino.nombre}»")
        Pendientes.quitar(listOf(pendiente))
        transferir(pendiente.origenes, pendiente.destino, pendiente.mover)
    }

    // ---- Imprimir ----

    private fun sePuedeImprimir(elegidos: List<Elemento>) =
        encargo == null && elegidos.none(::esPapelera) && Impresion.de(elegidos) != null && Impresion.disponible(this)

    private fun imprimir(elegidos: List<Elemento>) {
        val modo = Impresion.de(elegidos) ?: return
        fun traer(faltan: List<Elemento>, listos: List<File>) {
            val siguiente = faltan.firstOrNull()
                ?: return Impresion.empezar(this, listos, modo) { avisar("No se puede imprimir: $it") }
            val unidad = Unidades.de(unidades, siguiente.id) ?: return
            if (modo == Impresion.OTRA) {
                // Esa aplicación va a tapar esta ventana: el aviso tiene que verse encima.
                Toast.makeText(applicationContext, "Imprímelo con el menú de la aplicación que se abre", Toast.LENGTH_LONG).show()
                return apertura.abrir(siguiente, unidad)
            }
            apertura.conArchivo(siguiente, unidad) { traer(faltan.drop(1), listos + it) }
        }
        traer(elegidos, emptyList())
    }

    // ---- Pantalla de inicio de Android ----

    private fun aPantallaInicio(carpeta: Elemento) {
        AlertDialog.Builder(this)
            .setTitle("Poner «${carpeta.nombre}» en la pantalla de inicio")
            .setItems(arrayOf("Un widget con sus archivos", "Un icono que la abre")) { _, cual ->
                // Android pide que se le pregunte fuera del hilo principal.
                lector.execute {
                    val pedido = runCatching { if (cual == 0) WidgetCarpeta.pedir(this, carpeta) else WidgetCarpeta.pedirAcceso(this, carpeta) }.getOrDefault(false)
                    if (!pedido) runOnUiThread { avisar("Tu pantalla de inicio no deja añadirlo desde aquí") }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /** Desde un widget o un acceso directo, con esta ventana ya abierta. */
    fun abrirDeFuera(carpeta: String, archivo: String?) {
        nuevaPestana(Elemento(carpeta, File(carpeta).name, esCarpeta = true))
        archivo?.let(::abrirPedido)
    }

    private fun abrirPedido(id: String) = abrirReciente(Elemento(id, File(id).name, esCarpeta = false))

    // ---- Guardar y restaurar las opciones ----

    /** En Descargas, con la fecha en el nombre. */
    fun guardarOpciones(alTerminar: () -> Unit) {
        val texto = Opciones.respaldo()
        lector.execute {
            val hecho = runCatching {
                val carpeta = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
                val nombre = nombreLibre("Opciones ${LocalDate.now()}.${Respaldo.EXTENSION}", esCarpeta = false) { File(carpeta, it).exists() }
                File(carpeta, nombre).apply { writeText(texto) }
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                hecho.onSuccess { avisar("Guardadas en Descargas: ${it.name}") }.onFailure { avisar("No se han podido guardar: ${it.message}") }
                alTerminar()
            }
        }
    }

    fun restaurarOpciones(archivo: Elemento, unidad: Unidad) = apertura.conArchivo(archivo, unidad) { copia ->
        lector.execute {
            val leidas = runCatching {
                if (copia.length() > 5_000_000) throw IOException("no es un archivo de opciones de PiExplorer")
                Respaldo.leer(copia.readText())
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                leidas.onFailure { avisar("No se pueden restaurar: ${it.message}") }.onSuccess { preguntarRestaurar(archivo.nombre, it) }
            }
        }
    }

    private fun preguntarRestaurar(nombre: String, nuevas: Map<String, Any>) {
        AlertDialog.Builder(this)
            .setTitle("¿Restaurar las opciones?")
            .setMessage("Las de «$nombre» sustituirán a todas las de ahora. Tus archivos, tus pestañas y tu cuenta de MEGA no cambian.")
            .setPositiveButton("Restaurar") { _, _ ->
                runCatching { Opciones.restaurar(nuevas) }
                    .onSuccess { rehacerTodas(this) }
                    .onFailure { avisar("No se pueden restaurar: ${it.message}") }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---- ZIP ----

    private fun extraer(zip: Elemento) {
        val hacia = Unidades.de(unidades, zip.id) as? UnidadLocal ?: return
        val unidad = unidades.filterIsInstance<UnidadZip>().first()
        lanzar(Tarea("Extrayendo ${zip.nombre}", conDatos = true), { TrabajoZip(it).extraer(zip, unidad, hacia) }) { resultado ->
            anotar("Extraer ${zip.nombre}", resultado)
            verDespues(resultado)
            contarResultado("Extraído", resultado, "No se ha podido extraer") { extraer(zip) }
        }
    }

    /** El ZIP queda en la carpeta en la que se está o, en una búsqueda, al lado del primero. */
    private fun comprimir(elegidos: List<Elemento>) {
        val hacia = Unidades.de(unidades, elegidos.first().id) as? UnidadLocal ?: return
        val aqui = carpetaVisible
        val cuantos = Operaciones.contar(elegidos.size)
        lanzar(
            Tarea("Comprimiendo $cuantos", conDatos = true),
            { TrabajoZip(it).comprimir(elegidos, aqui ?: hacia.padre(elegidos.first()) ?: hacia.raiz, hacia) },
        ) { resultado ->
            anotar("Comprimir $cuantos", resultado)
            verDespues(resultado)
            contarResultado("Comprimido", resultado, "No se ha podido comprimir") { comprimir(elegidos) }
        }
    }

    // ---- Lo que piden otras aplicaciones ----

    private fun hacerBarraEncargo(encargo: Encargo): BarraEncargo {
        val quien = callingPackage?.takeIf { it != packageName }?.let {
            runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(it, 0)).toString() }.getOrNull()
        }
        return BarraEncargo(
            this, piezas, encargo, quien,
            verTodos = {
                (encargo as? Encargo.Elegir)?.run { todos = !todos }
                zonas.values.forEach(Zona::refrescar)
            },
            cancelar = {
                guardando?.cancelar()
                finish()
            },
            terminar = { if (encargo is Encargo.Guardar) guardar(encargo) else entregar(realesDe(zona, lista.seleccion.elementos)) },
        ).also { it.ocupada = guardando != null }
    }

    /** Da los archivos a la otra aplicación, y esta ventana termina. Los de la nube hay que traerlos antes. */
    private fun entregar(elegidos: List<Elemento>) {
        val pedido = encargo as? Encargo.Elegir ?: return
        elegidos.singleOrNull()?.takeIf(Acceso::es)?.let { return seguirAcceso(it, ::abrirAqui) }
        if (elegidos.isEmpty() || elegidos.any { it.esCarpeta || esPapelera(it) }) return avisar("Elige archivos, no carpetas")
        if (!elegidos.all(pedido::admite)) return avisar("La otra aplicación no pide este tipo de archivo. Puedes verlos con «Ver todos los archivos»")
        fun traer(faltan: List<Elemento>, listos: List<File>) {
            val siguiente = faltan.firstOrNull()
            if (siguiente == null) {
                carpetaVisible?.let { Opciones.ultimaAlElegir = Favorito(it.id, it.nombre) }
                return VentanaEncargo.responder(this, listos)
            }
            val unidad = Unidades.de(unidades, siguiente.id) ?: return
            apertura.conArchivo(siguiente, unidad) { traer(faltan.drop(1), listos + it) }
        }
        traer(elegidos, emptyList())
    }

    private fun guardar(encargo: Encargo.Guardar) {
        val destino = carpetaVisible ?: return
        val hacia = Unidades.de(unidades, destino.id) ?: return
        val cerca = hacia as? UnidadLocal ?: Unidades.de(unidades, interna.id) as? UnidadLocal ?: return
        val cuantos = Operaciones.contar(encargo.recibidos.size)
        val tarea = Tarea("Guardando $cuantos en ${destino.nombre}", conDatos = true, nube = hacia as? UnidadNube)
        guardando = tarea
        barraEncargo?.ocupada = true
        actualizarComandos()
        val pedida = this
        lanzar(tarea, { Recepcion(it).guardar(encargo.recibidos, destino, hacia, cerca) }) { resultado ->
            pedida.guardando = null
            pedida.barraEncargo?.ocupada = false
            if (hacia is UnidadNube) Mega.actualizarEspacio()
            anotar("Guardar $cuantos", resultado)
            if (this === pedida && !resultado.cancelado && resultado.fallos.isEmpty()) {
                Opciones.ultimaAlGuardar = Favorito(destino.id, destino.nombre)
                Toast.makeText(applicationContext, "Guardado en «${destino.nombre}»", Toast.LENGTH_SHORT).show()
                finish()
            } else {
                actualizarComandos()
                contarResultado("Guardado", resultado, "Algunos archivos no se han podido guardar")
            }
        }
    }

    // ---- Operaciones ----

    private fun lanzar(tarea: Tarea, trabajo: (Tarea) -> Resultado, alTerminar: MainActivity.(Resultado) -> Unit) {
        tarea.ventana = numero
        Operaciones.lanzar(applicationContext, tarea, trabajo) { resultado ->
            val movidos = resultado.cambios.filterIsInstance<Cambio.Movido>().fold(Opciones.favoritos, Favoritos::seguir)
            if (movidos != Opciones.favoritos) ponerFavoritos(movidos)
            val vestidas = resultado.cambios.filterIsInstance<Cambio.Movido>().fold(Opciones.aspectos, Aspecto::seguir)
            if (vestidas != Opciones.aspectos) ponerAspectos(vestidas)
            val formas = resultado.cambios.filterIsInstance<Cambio.Movido>().fold(Opciones.formas, Formas::seguir)
            if (formas != Opciones.formas) Opciones.formas = formas
            WidgetCarpeta.seguir(this, resultado.cambios.filterIsInstance<Cambio.Movido>())
            WidgetCarpeta.haCambiado(this)
            Miniaturas.limpiarZip()
            val seguidos = resultado.cambios.filterIsInstance<Cambio.Movido>().fold(Recientes.lista, Recientes::seguir)
            if (seguidos != Recientes.lista) ponerRecientes(seguidos)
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
    private fun contarResultado(hecho: String, resultado: Resultado, tituloFallos: String, alDescartar: (() -> Unit)? = null, alReintentar: (() -> Unit)? = null) {
        val texto = "$hecho: ${Operaciones.contar(resultado.hechos)}"
        val paso = Registro.ultimo?.takeIf { it.cambios === resultado.cambios }
        when {
            isDestroyed -> Toast.makeText(applicationContext, texto, Toast.LENGTH_SHORT).show()
            resultado.cancelado || resultado.hechos > 0 -> mensaje.mostrar(
                if (resultado.cancelado) "Cancelado. $texto" else texto,
                paso?.let { { if (Registro.ultimo === it) deshacer() else avisar("Ya has hecho otra cosa después. Usa el botón «Deshacer»") } },
            )
        }
        if (resultado.fallos.isNotEmpty() && !isDestroyed) dialogos.fallos(tituloFallos, resultado.fallos, alReintentar, alDescartar)
    }

    private fun nuevaCarpeta() {
        if (sinCarpeta) return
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
        if (sinCambios) return
        // Con uno solo, la extensión ya se puede escribir en el nombre.
        val extension = elegidos.firstOrNull { !it.esCarpeta }?.takeIf { elegidos.size > 1 }
            ?.let { dialogos.CampoExtension(partir(it.nombre, esCarpeta = false).second.removePrefix(".")) }
        // La extensión de un acceso directo no se ve: tampoco se puede quitar sin querer.
        val acceso = elegidos.size == 1 && Acceso.es(primero)
        fun nombres(escrito: String) = if (elegidos.size == 1) listOf(if (acceso) "$escrito.${Acceso.EXTENSION}" else escrito) else nombresEnSerie(elegidos, escrito, extension?.valor)
        val titulo = if (elegidos.size == 1) "Cambiar nombre" else "Cambiar el nombre de ${elegidos.size} elementos"
        fun cambiar(nuevos: List<String>) = enseguida(titulo, { it.renombrar(elegidos, nuevos) }) { resultado ->
            anotar(titulo, resultado)
            verDespues(resultado)
            contarResultado("Nombre cambiado", resultado, "No se ha podido cambiar el nombre")
        }
        dialogos.nombre(
            titulo, Dialogos.RENOMBRAR, if (acceso) Tipos.nombreVisible(primero, conExtension = false) else primero.nombre, primero.esCarpeta && elegidos.size == 1 || acceso,
            { escrito -> nombres(escrito).any { ocupado(it, menos = elegidos) } }, extension,
            { DialogoLote(this, piezas, dialogos, elegidos).abrir({ ocupado(it, menos = elegidos) }, ::cambiar) }.takeIf { elegidos.size > 1 },
        ) { escrito -> if (elegidos.size > 1 || nombres(escrito).single() != primero.nombre) cambiar(nombres(escrito)) }
    }

    // ---- Archivos ocultos ----

    private fun estanOcultos(elegidos: List<Elemento>) = elegidos.all { estaOculto(it.nombre) }

    private fun alternarOcultos() {
        mostrarOcultos(!Opciones.ocultos)
        avisar(if (Opciones.ocultos) "Se muestran los archivos ocultos" else "Ya no se muestran los archivos ocultos")
    }

    /** Si ya estaba oculto todo, deja de estarlo. */
    private fun ocultar(elegidos: List<Elemento>) {
        val ocultar = !estanOcultos(elegidos)
        val cambian = elegidos.filter { estaOculto(it.nombre) != ocultar }
        val titulo = if (ocultar) "Ocultar" else "Dejar de ocultar"
        enseguida(titulo, { edicion -> edicion.renombrar(cambian, cambian.map { nombreOculto(it.nombre, ocultar) }) }) { resultado ->
            anotar("$titulo ${Operaciones.contar(resultado.hechos)}", resultado)
            // Lo que se acaba de ocultar no se puede dejar elegido si no se ve.
            if (Opciones.ocultos || !ocultar) verDespues(resultado)
            contarResultado(if (ocultar) "Oculto" else "Ya no está oculto", resultado, "Algunos elementos no se han podido cambiar")
        }
    }

    /** Lo encontrado en una búsqueda está en carpetas distintas: allí se comprueba al cambiarlo. */
    private fun ocupado(nombre: String, menos: List<Elemento> = emptyList()) =
        !zona.enBusqueda && lista.archivos.any { it.nombre.equals(nombre, ignoreCase = true) && it !in menos }

    private fun analizar(sitio: Elemento) {
        val unidad = Unidades.de(unidades, sitio.id) ?: return
        PanelEspacio(this, piezas, sitio, unidad, ::eliminar, ::abrirUbicacion).show()
    }

    /** A la papelera, sin preguntar: se puede deshacer. [alAcabar] recibe los que ya no están. */
    private fun eliminar(elegidos: List<Elemento>, alAcabar: (Set<String>) -> Unit = {}) {
        if (elegidos.isEmpty()) return
        // Depende de dónde están los elementos, no de lo que muestra esta ventana: pueden venir arrastrados de otra.
        val unidad = Unidades.de(unidades, elegidos.first().id)
        // En un servidor, como en Windows, no hay papelera.
        if (unidad is UnidadPapelera || unidad?.conPapelera == false) return borrarParaSiempre(elegidos, alAcabar)
        val enNube = unidad as? UnidadNube
        enseguida("Eliminar", { it.aPapelera(elegidos) }) { resultado ->
            anotar("Eliminar ${Operaciones.contar(resultado.hechos)}", resultado)
            val sitio = if (enNube == null) "En la papelera" else "En la papelera de ${enNube.nombre}"
            contarResultado(sitio, resultado, "Algunos elementos no se han podido eliminar")
            val quedan = resultado.fallos.map { it.elemento.id }.toSet()
            if (!resultado.cancelado) alAcabar(elegidos.map { it.id }.toSet() - quedan)
        }
    }

    /** Supr y los gestos. En el historial solo se quitan de la lista: el archivo no se toca. */
    private fun eliminarElegidos(paraSiempre: Boolean) {
        val elegidos = lista.seleccion.elementos
        when {
            elegidos.isEmpty() -> Unit
            zona.enRecientes -> quitarRecientes(elegidos)
            zona.enZip -> avisar("Dentro de un ZIP no se puede eliminar nada")
            paraSiempre -> borrarParaSiempre(elegidos)
            else -> eliminar(elegidos)
        }
    }

    private fun borrarParaSiempre(elegidos: List<Elemento>, alAcabar: (Set<String>) -> Unit = {}) {
        if (elegidos.isEmpty()) return
        val que = elegidos.singleOrNull()?.let { "«${it.nombre}»" } ?: Operaciones.contar(elegidos.size)
        val nube = (Unidades.de(unidades, elegidos.first().id) as? UnidadConCopias)?.takeIf { !it.conPapelera }?.nombre
        dialogos.confirmarBorrado(que, nube) {
            enseguida("Borrar", { it.borrar(elegidos) }) { resultado ->
                if (resultado.hechos > 0) Mega.actualizarEspacio()
                contarResultado("Borrado", resultado, "Algunos elementos no se han podido borrar")
                if (!resultado.cancelado) alAcabar(elegidos.map { it.id }.toSet() - resultado.fallos.map { it.elemento.id }.toSet())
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
        barraProgreso.mostrar(Operaciones.tareas, Pendientes.lista)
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

    fun crearPruebas() {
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

    fun avisar(mensaje: String) = Aviso.mostrar(this, mensaje)

    companion object {
        private const val NUMERO = "numero"
        const val CARPETA = "carpeta"
        const val MANTENER = "Mantener en este dispositivo"
        const val SINCRONIZAR = "Sincronizar ahora"
        const val NO_MANTENER = "No mantener en este dispositivo"
        const val POR_ABRIR = "porAbrir"

        /** Archivos pulsados en un widget. Otra aplicación puede abrir una ventana, pero no conoce estas claves. */
        private val pedidos = HashMap<String, String>()

        fun apuntarPorAbrir(archivo: String) = UUID.randomUUID().toString().also { pedidos[it] = archivo }
        private const val DISTRIBUCION = "distribucion"
        private const val REPARTO = "reparto"
        private const val OPCIONES = "opciones"
        private const val DESPLAZADO = "desplazado"

        /** Ancho mínimo de la ventana, en dp, para dejar el panel siempre a la vista. */
        private const val ANCHO_CON_PANEL = 600

        /** Ancho mínimo de la ventana, en dp, para poner dos vistas en columnas. */
        private const val ANCHO_DOBLE = 700
        private const val MAXIMO_COLA = 2000
        private var ultimoNumero = 0

        /** El número de la última ventana en la que se ha estado. */
        private var ultimaActiva = 0

        /** La tarea que se ha traído al frente al pulsar el icono. */
        private var traida: Int? = null
        private var pestanaPendiente = false
        private var cerrandoTodas = false
        private var selectorAvisado = false

        // Varios hilos: una lectura lenta de la nube no debe parar las demás ventanas.
        val lector = Executors.newCachedThreadPool()
        val interna get() = Elemento.de(Environment.getExternalStorageDirectory())

        /** Ventanas vivas y ventanas en pantalla; solo se usan desde el hilo principal. */
        val abiertas = mutableListOf<MainActivity>()
        val visibles = mutableListOf<MainActivity>()

        /** Cambia un elemento de la interfaz en todas las ventanas. */
        fun ajustar(nuevo: Ajuste) {
            val antes = Opciones.ajuste(nuevo.barra)
            Opciones.ajustar(nuevo)
            if (nuevo.barra == Barra.PANEL && antes.visibilidad != nuevo.visibilidad) {
                Opciones.olvidarPanel()
                abiertas.forEach { it.panelAbierto = it.panelInicial() }
            }
            val otraLetra = antes.letra != nuevo.letra || antes.fuente != nuevo.fuente
            abiertas.forEach { if (otraLetra) it.rehacer() else it.aplicarInterfaz(nuevo.barra) }
        }

        /** [lector] mira, fuera del hilo principal, si está oculto. */
        fun anotarReciente(archivo: Elemento, unidad: Unidad?, lector: Executor) {
            if (Opciones.maximoRecientes == 0) return
            val nuevo = Reciente(archivo.id, archivo.nombre, archivo.tamano, archivo.modificado, System.currentTimeMillis())
            lector.execute {
                // Si no se puede saber dónde está, mejor no guardarlo.
                val oculto = unidad != null && runCatching { Recientes.ocultoODentro(Unidades.cadena(unidad, archivo)) }.getOrDefault(true)
                if (oculto && !Opciones.recientesOcultos) return@execute
                Handler(Looper.getMainLooper()).post { ponerRecientes(Recientes.con(Recientes.lista, nuevo, Opciones.maximoRecientes)) }
            }
        }

        fun ponerRecientes(nuevos: List<Reciente>) {
            Recientes.poner(nuevos)
            abiertas.forEach { it.recientesHanCambiado() }
        }

        /** Cambia el color y el símbolo de las carpetas en todas las ventanas. */
        fun ponerAspectos(nuevos: Map<String, Aspecto>) {
            Opciones.aspectos = nuevos.filterValues { !it.esNormal }
            abiertas.firstOrNull()?.let(WidgetCarpeta::haCambiado)
            abiertas.forEach { ventana ->
                ventana.panel.rellenar(ventana.unidades, ventana.principal.carpeta)
                ventana.zonas.values.forEach { zona ->
                    zona.todas.forEach { it.lista.notifyDataSetChanged() }
                    zona.mostrarPestanas()
                    zona.refrescarInicio()
                }
            }
        }

        fun refrescarTodas() = abiertas.forEach(MainActivity::refrescar)

        /** Se ha elegido otra vista u otro orden, para una carpeta o para todas. */
        fun formasHanCambiado() {
            abiertas.firstOrNull()?.let(WidgetCarpeta::haCambiado)
            abiertas.forEach { ventana -> ventana.zonas.values.flatMap(Zona::todas).forEach(Zona::formaHaCambiado) }
        }

        /** Las opciones han cambiado enteras: todas las ventanas se vuelven a hacer, con sus pestañas. */
        fun rehacerTodas(contexto: Context) {
            Tema.elegir(contexto, Opciones.tema)
            ProveedorDocumentos.haCambiado(contexto)
            repintarTodas()
        }

        /** Un tema se lee al hacer cada ventana. */
        fun repintarTodas() = abiertas.forEach(MainActivity::recreate)

        fun ponerFavoritos(nuevos: List<Favorito>) {
            Opciones.favoritos = nuevos
            abiertas.firstOrNull()?.let(ProveedorDocumentos::haCambiado)
            abiertas.forEach {
                it.panel.rellenar(it.unidades, it.principal.carpeta)
                it.zonas.values.forEach(Zona::refrescarInicio)
                it.opciones?.alCambiarFuera()
            }
        }

        fun mostrarOcultos(mostrar: Boolean) {
            Opciones.ocultos = mostrar
            abiertas.forEach {
                it.refrescar()
                it.actualizarComandos()
                ProveedorDocumentos.haCambiado(it)
            }
        }

        /** Todas las ventanas ven las mismas unidades. */
        fun unidadesALaVista() = abiertas.lastOrNull()?.unidades.orEmpty()

        fun refrescarInicio() = abiertas.forEach { it.zonas.values.forEach(Zona::refrescarInicio) }

        /** Cada pregunta pendiente se hace en una ventana que se vea; mejor, en la que empezó la operación. */
        private fun repartirPreguntas() = Operaciones.tareas.forEach { tarea ->
            val pregunta = tarea.pregunta?.takeIf { it.ventana == null } ?: return@forEach
            val ventana = visibles.firstOrNull { it.numero == tarea.ventana } ?: visibles.lastOrNull()
            ventana?.preguntar(pregunta)
        }
    }
}
