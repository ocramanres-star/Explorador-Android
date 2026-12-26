package app.explorador

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.os.Environment
import android.os.SystemClock
import android.text.format.Formatter
import android.view.DragEvent
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import app.explorador.mega.DialogoMega
import app.explorador.mega.Mega
import app.explorador.nube.UnidadConCopias
import java.io.IOException

/** Una parte de la ventana que avisa en cuanto se toca, antes de que el toque haga nada. */
@SuppressLint("ViewConstructor")
class Marco(contexto: Context, private val alTocar: (MotionEvent) -> Unit) : Horizontal(contexto) {
    override fun dispatchTouchEvent(evento: MotionEvent): Boolean {
        if (evento.actionMasked == MotionEvent.ACTION_DOWN) alTocar(evento)
        return super.dispatchTouchEvent(evento)
    }
}

/**
 * Una de las vistas de la ventana: sus pestañas, su barra de direcciones, su lista y su barra de estado.
 * Son tres piezas ([cabeza], [cuerpo] y [pie]) para que la ventana las coloque donde corresponda.
 *
 * Una unidad abierta en la página de inicio es otra zona, dentro de su [madre]: solo tiene [cuerpo], con la
 * lista de su [raiz]. Al entrar en una carpeta, es la madre la que va a ella.
 */
class Zona(
    private val ventana: MainActivity,
    val grupo: Grupo,
    private val piezasNormales: Piezas,
    val madre: Zona? = null,
    private val raiz: Elemento = MainActivity.interna,
) {
    // Cada elemento lleva su letra.
    private val piezas = piezasNormales.para(Barra.LISTA)
    private val piezasNavegacion = piezas.para(Barra.DIRECCIONES)
    private val piezasEstado = piezas.para(Barra.ESTADO)
    private val tema = piezas.tema
    private val dp = piezas::dp

    /** Las unidades abiertas en la página de inicio, por su raíz. */
    private val interiores = LinkedHashMap<String, Zona>()
    private var enfocada: Zona? = null

    /** Aquella sobre la que actúan las órdenes: esta o, en la página de inicio, la unidad que se haya tocado. */
    val activa: Zona get() = enfocada?.takeIf { enInicio && it.cuerpo.isAttachedToWindow } ?: this

    val cabeza = Marco(ventana) { ventana.enfocar(activa) }.apply { orientation = LinearLayout.VERTICAL }
    val cuerpo: Marco = Marco(ventana) { ventana.enfocar(tocada(it)) }
    val pie = Marco(ventana) { ventana.enfocar(activa) }.apply { orientation = LinearLayout.VERTICAL }

    /** Lo que hay en pantalla; puede no ser todavía la pestaña activa. */
    private var mostrada: Pestana? = null
    val pestana get() = mostrada ?: grupo.activa
    val carpeta get() = pestana.carpeta
    val enPapelera get() = carpeta == UnidadPapelera.RAIZ
    val enInicio get() = carpeta == UnidadInicio.raiz
    val enRecientes get() = carpeta == UnidadRecientes.raiz
    val enZip get() = carpeta.id.startsWith(UnidadZip.PREFIJO)
    val enBusqueda get() = carpeta.id.startsWith(Consulta.PREFIJO)
    val forma get() = Opciones.forma(carpeta.id)
    val orden get() = forma.orden

    /** La que tiene la lista; puede no ser todavía la de la carpeta. */
    private var puesta: Forma? = null

    private var libres: Long? = null
    @Volatile private var lectura = 0

    /** La búsqueda cuyos resultados están ya completos en la lista. */
    private var buscada: String? = null
    private var buscando = false

    /** Identificadores que hay que seleccionar cuando aparezcan en la lista. */
    private var porVer = emptySet<String>()

    /** Se acaba de cambiar de pestaña: al leerla hay que dejarla como estaba. */
    private var porRecuperar = false
    private val vigilante = Vigilante { if (ventana in MainActivity.visibles) refrescar() }

    // ---- Piezas ----

    private val anclaMenu = View(ventana)
    val lista: ListaArchivos = ListaArchivos(ventana, piezas, ventana::abrir, ::mostrarEstado, ::alPedir) { vista, archivos, puntero ->
        ventana.empezarArrastre(this, vista, archivos, puntero)
    }
    private val gestos = object : Cuadricula.Oyente {
        override fun gesto(accion: AccionGesto, puntos: List<Pair<Float, Float>>) = ventana.gesto(this@Zona, accion, puntos)
        override fun pulsarHueco() = quitarSeleccion()
        override fun arrastrar(vista: View) = lista.arrastrar(vista, Puntero.S_PEN)
        override fun empezarRecuadro() = lista.empezarRecuadro()
        override fun recuadro(posiciones: Set<Int>) = lista.recuadro(posiciones)
    }
    val vistaLista: Cuadricula = Cuadricula(ventana, piezas, gestos).apply {
        adapter = lista
        selector = piezas.transparente
        setPadding(dp(4), dp(4), dp(4), dp(4))
        clipToPadding = false
        contentDescription = "Lista de archivos"
        setOnDragListener { vista, evento ->
            if (ArrastrePestana.actual != null) {
                ventana.recibirPestana(evento, madre ?: this@Zona) { alpha = if (it) 0.6f else 1f }
            } else {
                ventana.recibir(evento, this@Zona, vista, { destinoEn(evento) }) { destino ->
                    lista.destino = destino.takeIf { it != carpeta }
                }
            }
        }
    }
    private val vacia = piezas.texto(color = tema.textoSecundario).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(16), dp(48), dp(16), 0)
        visibility = View.GONE
    }
    private val inicio = PaginaInicio(ventana, piezas.para(Barra.INICIO), ventana.entradas, ventana.gestosRecientes, MainActivity.lector, ::interior) {
        ventana.abrirOpciones(PaginaInterfaz.TITULO, Barra.INICIO.titulo)
    }.apply { visibility = View.GONE }
    private val marcoLista = FrameLayout(ventana).apply {
        addView(vacia, MATCH_PARENT, WRAP_CONTENT)
        addView(vistaLista, MATCH_PARENT, MATCH_PARENT)
        addView(inicio, MATCH_PARENT, MATCH_PARENT)
        addView(anclaMenu, 1, 1)
        addOnLayoutChangeListener { _, izquierda, _, derecha, _, antesI, _, antesD, _ ->
            if (derecha - izquierda != antesD - antesI) post(::ajustarColumnas)
        }
    }
    private val textoAviso = piezas.texto().apply { maxLines = 4 }
    private val botonAviso = piezas.boton("") {}
    private val aviso = piezas.columna().apply {
        setPadding(dp(16), dp(16), dp(16), dp(16))
        addView(textoAviso)
        addView(botonAviso, WRAP_CONTENT, WRAP_CONTENT)
    }
    private val cabecera = piezas.fila().apply { setPadding(dp(4), 0, dp(4), 0) }
    private val filtros = piezas.fila().apply { setPadding(dp(8), 0, dp(8), 0) }
    private val filaFiltros = HorizontalScrollView(ventana).apply {
        isHorizontalScrollBarEnabled = false
        contentDescription = "Filtros de la búsqueda"
        addView(filtros, WRAP_CONTENT, MATCH_PARENT)
        visibility = View.GONE
    }
    private val contenido = piezas.columna().apply {
        setBackgroundColor(tema.fondoLista)
        addView(aviso, MATCH_PARENT, WRAP_CONTENT)
        addView(filaFiltros, MATCH_PARENT, WRAP_CONTENT)
        addView(cabecera, MATCH_PARENT, dp(maxOf(36, (tema.tamanoSecundario * 1.6f).toInt() + 12)))
        addView(marcoLista, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
    }

    /** Abre el panel de navegación. Solo lo lleva la primera vista. */
    val botonPanel = piezasNavegacion.botonIcono(R.drawable.ic_menu, "Panel de navegación") { ventana.alternarPanel() }.apply {
        // Con el panel oculto, llevar aquí lo arrastrado lo abre para soltarlo en otra carpeta.
        setOnDragListener { _, evento ->
            if (evento.action == DragEvent.ACTION_DRAG_ENTERED) ventana.asomarPanel()
            Arrastre.actual != null && evento.action != DragEvent.ACTION_DROP
        }
    }
    private val botonAtras = piezasNavegacion.botonIcono(R.drawable.ic_atras, "Atrás") { atras() }.also { Descripcion.ponerAtajo(it, "Atrás", AccionTecla.ATRAS) }
    private val botonAdelante = piezasNavegacion.botonIcono(R.drawable.ic_adelante, "Adelante") { adelante() }.also { Descripcion.ponerAtajo(it, "Adelante", AccionTecla.ADELANTE) }
    private val botonActualizar = piezasNavegacion.botonIcono(R.drawable.ic_actualizar, "Actualizar") { refrescar() }.also { Descripcion.ponerAtajo(it, "Actualizar", AccionTecla.ACTUALIZAR) }
    val direccion = BarraDirecciones(ventana, piezasNavegacion, ::ir, ::irA) { tramo, destino ->
        tramo.setOnDragListener { vista, evento ->
            ventana.recibir(evento, this, vista, { destino }) {
                vista.background = if (it != null) piezas.fondo(tema.destino) else piezas.pulsable()
            }
        }
    }
    private val botonBuscar = piezasNavegacion.botonIcono(R.drawable.ic_buscar, Partes.BUSCAR) { buscar() }.also { Descripcion.ponerAtajo(it, "Buscar", AccionTecla.BUSCAR) }
    private val lineaFoco = View(ventana)
    private val botonSubir = piezasNavegacion.botonIcono(R.drawable.ic_subir, "Subir") { subir() }.also { Descripcion.ponerAtajo(it, "Subir", AccionTecla.SUBIR) }
    private val navegacion = Horizontal(ventana).apply {
        setBackgroundColor(tema.fondoPanel)
        addOnLayoutChangeListener { _, izquierda, _, derecha, _, antesI, _, antesD, _ ->
            if (derecha - izquierda != antesD - antesI) post {
                ajustarBotones()
            }
        }
    }
    private val estado = piezasEstado.texto(tamano = piezasEstado.tema.tamanoSecundario)
    private val textoLibres = piezasEstado.texto(tamano = piezasEstado.tema.tamanoSecundario, color = tema.textoSecundario)
    private val quitar = piezasEstado.boton("Quitar selección") { activa.quitarSeleccion() }.apply { textSize = piezasEstado.tema.tamanoSecundario }
    private val barraEstado = Horizontal(ventana).apply {
        setBackgroundColor(tema.fondoPanel)
        contentDescription = "Barra de estado"
    }
    private val barraPestanas = BarraPestanas(ventana, piezas.para(Barra.PESTANAS), ventana.gestosPestanas(this))

    init {
        lista.extensiones = Opciones.extensiones
        lista.soloUno = (ventana.encargo as? Encargo.Elegir)?.varios == false
        // Casi siempre se acierta, y así no hay que hacer las filas dos veces.
        lista.columnas = columnasPara(ventana.windowManager.currentWindowMetrics.bounds.width())
    }

    /** Las barras de esta vista, de fuera hacia dentro. */
    val cajones = (
        if (madre != null) emptyMap() else linkedMapOf(
            Barra.PESTANAS to barraPestanas, Barra.DIRECCIONES to navegacion, Barra.ESTADO to barraEstado,
        )
    ).mapValues { (barra, vista) -> Cajon(ventana, piezas, barra, vista) }

    /** Las medidas con las que está montada cada barra. */
    private val montadas = HashMap<Barra, Pair<Ajuste, Int>>()

    init {
        for (pieza in listOf(cabeza, cuerpo)) {
            pieza.addOnLayoutChangeListener { vista, izquierda, _, derecha, _, antesI, _, antesD, _ ->
                if (derecha - izquierda != antesD - antesI) vista.post(::medirBarras)
            }
        }
        colocarBarras()
    }

    /** Pone cada barra en el borde elegido en las opciones. */
    fun colocarBarras() {
        interiores.values.forEach(Zona::colocarBarras)
        if (madre != null) {
            if (contenido.parent == null) cuerpo.addView(contenido, MATCH_PARENT, MATCH_PARENT)
            return
        }
        (cajones.values + lineaFoco + contenido).forEach { (it.parent as? ViewGroup)?.removeView(it) }
        fun en(lado: Lado) = cajones.values.filter { Opciones.ajuste(it.barra).lado == lado }
        fun poner(donde: LinearLayout, cajon: Cajon) {
            val (ancho, alto) = Cajon.medidas(Opciones.ajuste(cajon.barra).lateral)
            donde.addView(cajon, ancho, alto)
        }
        val arriba = en(Lado.ARRIBA)
        // La marca de la vista activa separa las pestañas de lo demás.
        arriba.filter { it.barra == Barra.PESTANAS }.forEach { poner(cabeza, it) }
        cabeza.addView(lineaFoco, MATCH_PARENT, dp(2))
        arriba.filter { it.barra != Barra.PESTANAS }.forEach { poner(cabeza, it) }
        en(Lado.IZQUIERDA).forEach { poner(cuerpo, it) }
        cuerpo.addView(contenido, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        en(Lado.DERECHA).reversed().forEach { poner(cuerpo, it) }
        // La de estado, si está abajo, es la última.
        en(Lado.ABAJO).sortedBy { it.barra != Barra.DIRECCIONES }.sortedBy { it.barra == Barra.ESTADO }.forEach { poner(pie, it) }
        medirBarras()
    }


    /** En dp. Entre todas las de los lados siempre dejan sitio para los archivos. */
    private fun grosor(ajuste: Ajuste): Int {
        val ancho = (cuerpo.width / ventana.resources.displayMetrics.density).toInt()
        val pedido = ajuste.grosor(estrecho = ancho in 1 until 560)
        return if (!ajuste.lateral || ancho == 0) pedido else pedido.coerceAtMost(maxOf(ajuste.barra.anchos.first, ancho * 3 / 10))
    }

    /** Da a cada barra su tamaño, y la vuelve a montar si ha cambiado. */
    fun medirBarras() {
        if (madre != null) return
        cajones.forEach { (barra, cajon) ->
            val ajuste = Opciones.ajuste(barra)
            val grosor = grosor(ajuste)
            if (montadas.put(barra, ajuste to grosor) == ajuste to grosor) return@forEach
            when (barra) {
                Barra.DIRECCIONES -> montarNavegacion(ajuste, grosor)
                Barra.ESTADO -> montarEstado(ajuste, grosor)
                else -> Unit
            }
            cajon.ajustar(ajuste, dp(grosor))
        }
        mostrarPestanas()
    }

    private fun montarNavegacion(ajuste: Ajuste, grosor: Int) {
        navegacion.children().filterIsInstance<ViewGroup>().filter { it !== direccion }.forEach { it.removeAllViews() }
        navegacion.removeAllViews()
        val botones = mapOf(
            Partes.PANEL to botonPanel, Partes.ATRAS to botonAtras, Partes.ADELANTE to botonAdelante,
            Partes.SUBIR to botonSubir, Partes.ACTUALIZAR to botonActualizar, Partes.BUSCAR to botonBuscar,
        )
        val margen = if (grosor < 48) 2 else 4
        val icono = ajuste.icono(grosor)
        direccion.orientar(ajuste.lateral)
        if (ajuste.lateral) {
            navegacion.orientation = LinearLayout.VERTICAL
            navegacion.gravity = Gravity.TOP
            navegacion.setPadding(dp(4), dp(4), dp(4), dp(4))
            // Los botones seguidos comparten línea mientras quepan.
            val lado = maxOf(40, icono + 12)
            val porFila = maxOf(1, (grosor - 8) / lado)
            var fila: LinearLayout? = null
            for (parte in ajuste.visibles) {
                val boton = botones[parte]
                if (boton == null) {
                    navegacion.addView(direccion, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { setMargins(0, dp(4), 0, dp(4)) })
                    fila = null
                } else {
                    if (fila == null || fila.childCount == porFila) fila = piezas.fila().also { navegacion.addView(it, MATCH_PARENT, WRAP_CONTENT) }
                    piezas.medir(boton, icono, lado, lado)
                    fila.addView(boton, dp(lado), dp(lado))
                }
            }
        } else {
            navegacion.orientation = LinearLayout.HORIZONTAL
            navegacion.gravity = Gravity.CENTER_VERTICAL
            navegacion.setPadding(dp(4), dp(margen), dp(4), dp(margen))
            val (ancho, alto) = maxOf(40, icono + 16) to grosor - 2 * margen
            for (parte in ajuste.visibles) {
                val boton = botones[parte]
                if (boton == null) {
                    navegacion.addView(direccion, LinearLayout.LayoutParams(0, dp(alto - if (margen == 4) 4 else 0), 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
                } else {
                    piezas.medir(boton, icono, ancho, alto)
                    navegacion.addView(boton, dp(ancho), dp(alto))
                }
            }
        }
        ajustarBotones()
    }

    private fun ajustarBotones() {
        val cabe = Opciones.ajuste(Barra.DIRECCIONES).lateral || navegacion.width >= dp(460)
        botonActualizar.visibility = if (cabe) View.VISIBLE else View.GONE
    }

    private fun montarEstado(ajuste: Ajuste, grosor: Int) {
        barraEstado.removeAllViews()
        val lateral = ajuste.lateral
        barraEstado.orientation = if (lateral) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        barraEstado.gravity = if (lateral) Gravity.START else Gravity.CENTER_VERTICAL
        if (lateral) barraEstado.setPadding(dp(8), dp(12), dp(8), dp(12)) else barraEstado.setPadding(dp(12), 0, dp(12), 0)
        listOf(estado, textoLibres, quitar).forEach { it.maxLines = if (lateral) 3 else 1 }
        val alto = if (lateral) 44 else grosor
        quitar.minHeight = dp(alto)
        quitar.minimumHeight = dp(alto)
        val margen = if (lateral) 0 else dp(10)
        quitar.setPadding(margen, 0, margen, 0)
        val vistas = mapOf(Partes.CUENTA to estado, Partes.QUITAR to quitar, Partes.LIBRE to textoLibres)
        ajuste.visibles.forEachIndexed { i, parte ->
            // El último va en el otro extremo.
            if (i == ajuste.visibles.lastIndex) {
                barraEstado.addView(View(ventana), if (lateral) LinearLayout.LayoutParams(1, 0, 1f) else LinearLayout.LayoutParams(0, 1, 1f))
            }
            barraEstado.addView(vistas.getValue(parte), if (lateral) MATCH_PARENT else WRAP_CONTENT, if (lateral || parte != Partes.QUITAR) WRAP_CONTENT else dp(alto))
        }
    }

    fun mostrarPestanas() {
        if (madre != null) return
        val ajuste = Opciones.ajuste(Barra.PESTANAS)
        val icono = ajuste.iconos
        // Como en Windows, se estrechan cuando son muchas, hasta un mínimo que todavía se lee.
        val sitio = (cabeza.width - dp(56)) / grupo.pestanas.size.coerceAtLeast(1) - dp(4)
        barraPestanas.mostrar(grupo, ventana.enFoco(this), ajuste, grosor(ajuste), sitio.coerceIn(dp(96 + icono), dp(190 + icono)))
        lineaFoco.setBackgroundColor(if (ventana.enDoble && ventana.enFoco(this)) tema.acento else tema.fondoPanel)
    }

    fun editarDireccion() {
        if (madre != null) return madre.editarDireccion()
        cajones[Barra.DIRECCIONES]?.asomar()
        direccion.editar()
    }

    // ---- Búsqueda ----

    /** Pide qué buscar, en la barra de direcciones. Desde una búsqueda, la cambia. */
    fun buscar() {
        if (madre != null) return madre.buscar()
        val antes = Consulta.leer(carpeta.id).takeIf { enBusqueda }
        val enCarpeta = Unidades.de(ventana.unidades, carpeta.id).let { it is UnidadLocal || it is UnidadDescargable }
        val consulta = antes ?: Consulta("", if (enCarpeta) carpeta.id else "")
        val donde = if (antes == null && enCarpeta) "en «${carpeta.nombre}»" else if (consulta.carpeta.isEmpty()) "en todo" else "otra cosa"
        cajones[Barra.DIRECCIONES]?.asomar()
        direccion.buscar(consulta.texto, "Buscar $donde") { escrito ->
            if (escrito.isBlank()) return@buscar
            if (Opciones.guardarBusquedas) Opciones.busquedas = Busquedas.con(Opciones.busquedas, escrito)
            buscar(consulta.copy(texto = escrito.trim()))
        }
    }

    /** Cambiar una búsqueda no añade pasos al historial. */
    private fun buscar(consulta: Consulta) {
        val nueva = consulta.elemento()
        if (enBusqueda && nueva != carpeta) cambiarA(nueva) else ir(nueva)
    }

    private fun mostrarFiltros() {
        filaFiltros.visibility = if (enBusqueda) View.VISIBLE else View.GONE
        filtros.removeAllViews()
        val consulta = Consulta.leer(carpeta.id).takeIf { enBusqueda } ?: return
        fun <T> filtro(nombre: String, valores: List<T>, actual: T, titulo: (T) -> String, cambiar: (T) -> Consulta) {
            val boton = piezas.boton("$nombre: ${titulo(actual)} ▾") { ancla ->
                ventana.menu(ancla) { opciones(this, 1, valores, actual, titulo) { buscar(cambiar(it)) } }
            }
            boton.textSize = tema.tamanoSecundario
            filtros.addView(boton)
        }
        // La carpeta en la que se empezó, aunque ahora se busque en todas.
        val origen = consulta.carpeta.ifEmpty { ultimaCarpeta }
        val sitios = listOfNotNull(origen, "").distinct()
        filtro("En", sitios, consulta.carpeta, { if (it.isEmpty()) "todo" else nombreDe(it) }) { consulta.copy(carpeta = it) }
        filtro("Tipo", TipoBuscado.entries, consulta.tipo, { it.titulo }) { consulta.copy(tipo = it) }
        filtro("Fecha", FechaBuscada.entries, consulta.fecha, { it.titulo }) { consulta.copy(fecha = it) }
        filtro("Tamaño", TamanoBuscado.entries, consulta.tamano, { it.titulo }) { consulta.copy(tamano = it) }
        if (consulta.carpeta.isNotEmpty()) ultimaCarpeta = consulta.carpeta
    }

    private var ultimaCarpeta: String? = null

    private fun nombreDe(id: String) = ventana.unidades.firstOrNull { it.raiz.id == id }?.nombre ?: id.substringAfterLast('/')

    /** Los resultados van apareciendo. Si ya estaban completos, solo cambian al acabar de buscar otra vez. */
    private fun leerBusqueda(unidad: UnidadBusqueda, leida: Pestana, turno: Int) {
        val pedida = leida.carpeta
        val consulta = Consulta.leer(pedida.id) ?: return
        val deNuevo = buscada != pedida.id
        puesta = puesta?.copy(orden = orden)
        if (puesta?.vista != forma.vista) aplicarVista()
        val (comoOrdenar, conOcultos) = orden to Opciones.ocultos
        buscando = true
        libres = null
        if (deNuevo) {
            lista.sitios = emptyMap()
            lista.mostrar(emptyList())
            vacia.text = "Buscando…"
            vacia.visibility = View.VISIBLE
        }
        MainActivity.lector.execute {
            val vigente = { turno == lectura && !ventana.isDestroyed }
            val ruta = runCatching { Unidades.cadena(unidad, pedida) }.getOrDefault(listOf(pedida))
            ventana.runOnUiThread { if (vigente()) mostrarRuta(ruta) }
            val hallados = ArrayList<Elemento>()
            val sitios = HashMap<String, String>()
            fun publicar(completa: Boolean) {
                val ordenados = comoOrdenar.aplicar(hallados)
                val suyos = HashMap(sitios)
                ventana.runOnUiThread {
                    if (!vigente()) return@runOnUiThread
                    buscando = !completa
                    if (completa) buscada = pedida.id
                    lista.sitios = suyos
                    lista.mostrar(ordenados)
                    vacia.text = if (completa) "No se ha encontrado nada" else "Buscando…"
                    vacia.visibility = if (ordenados.isEmpty()) View.VISIBLE else View.GONE
                    if (!completa) return@runOnUiThread
                    contenidoListo()
                    if (porRecuperar) recuperar(leida)
                    seleccionarPorVer()
                    if (hallados.size >= UnidadBusqueda.MAXIMO) ventana.avisar("Hay más: se muestran los primeros ${UnidadBusqueda.MAXIMO}")
                }
            }
            var ultima = SystemClock.uptimeMillis()
            runCatching {
                unidad.buscar(consulta, conOcultos, { !vigente() }) { hallado, sitio ->
                    hallados += hallado
                    sitios[hallado.id] = sitio
                    if (deNuevo && SystemClock.uptimeMillis() - ultima > CADA_PUBLICACION) {
                        publicar(completa = false)
                        ultima = SystemClock.uptimeMillis()
                    }
                }
            }
            publicar(completa = true)
        }
    }

    // ---- Contenido ----

    /** Pone en pantalla la pestaña activa, si no lo estaba ya. */
    fun mostrarActiva() {
        if (mostrada !== grupo.activa) {
            guardar()
            interiores.values.forEach(Zona::dejarDeVigilar)
            interiores.clear()
            enfocada = null
            inicio.olvidarUnidades()
            mostrada = grupo.activa
            porVer = emptySet()
            porRecuperar = true
            buscada = null
            // Hasta que se lea, que no se pueda tocar nada de la carpeta anterior.
            lista.seleccion.vaciar()
            lista.mostrar(emptyList())
            vacia.visibility = View.GONE
            direccion.cerrar()
            aplicarVista()
            refrescar()
        }
        mostrarPestanas()
    }

    /** Apunta lo elegido y por dónde va la lista, para cuando se vuelva a esta pestaña. */
    fun guardar() {
        interiores.values.forEach(Zona::guardar)
        val actual = mostrada ?: return
        if (porRecuperar) return
        actual.elegidos = lista.seleccion.elementos.map { it.id }.toSet()
        actual.primera = vistaLista.firstVisiblePosition
    }

    fun ponerVista(nueva: Vista) {
        Opciones.ponerForma(carpeta.id, forma.copy(vista = nueva))
        MainActivity.formasHanCambiado()
    }

    /** Se ha elegido otra vista u otro orden, aquí o en otro sitio en el que se ve la misma carpeta. */
    fun formaHaCambiado() {
        val antes = puesta ?: return
        if (enInicio || forma == antes) return
        if (forma.vista != antes.vista) aplicarVista()
        if (forma.orden == antes.orden) return
        puesta = forma
        rellenarCabecera()
        refrescar()
    }

    private fun aplicarVista() {
        val nueva = forma.vista
        puesta = Forma(nueva, puesta?.orden ?: orden)
        lista.vista = nueva
        vistaLista.stretchMode = GridView.STRETCH_COLUMN_WIDTH
        when (nueva) {
            Vista.DETALLES -> vistaLista.numColumns = 1
            Vista.LISTA, Vista.ICONOS -> {
                vistaLista.numColumns = GridView.AUTO_FIT
                vistaLista.columnWidth = if (nueva == Vista.LISTA) lista.ancho(230) else maxOf(lista.ancho(112), dp(lista.ladoGrande() + 24))
            }
        }
        // Las casillas de la vista anterior tienen otra forma y no se pueden reaprovechar.
        vistaLista.adapter = lista
        ponerContenido()
        rellenarCabecera()
    }

    /** Los archivos o la página de inicio. */
    private fun ponerContenido() {
        lista.alQuitar = if (enRecientes) { archivo -> ventana.quitarRecientes(listOf(archivo)) } else null
        if (!enBusqueda) lista.sitios = null
        mostrarFiltros()
        inicio.visibility = if (enInicio) View.VISIBLE else View.GONE
        vistaLista.visibility = if (enInicio) View.GONE else View.VISIBLE
        cabecera.visibility = if (lista.vista == Vista.DETALLES && !enInicio) View.VISIBLE else View.GONE
    }

    private fun ajustarColumnas() {
        lista.columnas = columnasPara(marcoLista.width)
        rellenarCabecera()
        mostrarPestanas()
    }

    private fun columnasPara(pixeles: Int): Columnas {
        val ancho = pixeles / ventana.resources.displayMetrics.density / tema.escala
        return when {
            ancho < 460 -> Columnas.SOLO_NOMBRE
            ancho < 700 -> Columnas.SIN_TIPO
            else -> Columnas.TODAS
        }
    }

    private fun rellenarCabecera() {
        val orden = orden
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
        cabecera.addView(View(ventana), dp(12), 1)
        columna(Criterio.NOMBRE, "Nombre", LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        if (lista.columnas != Columnas.SOLO_NOMBRE) {
            val fecha = if (enPapelera) "Eliminado" else if (enRecientes) "Abierto" else "Modificado"
            columna(Criterio.FECHA, fecha, LinearLayout.LayoutParams(lista.ancho(ListaArchivos.ANCHO_FECHA), MATCH_PARENT))
            if (lista.columnas == Columnas.TODAS) {
                columna(Criterio.TIPO, "Tipo", LinearLayout.LayoutParams(lista.ancho(ListaArchivos.ANCHO_TIPO), MATCH_PARENT))
            }
            columna(Criterio.TAMANO, "Tamaño", LinearLayout.LayoutParams(lista.ancho(ListaArchivos.ANCHO_TAMANO), MATCH_PARENT), alFinal = true)
        }
        cabecera.addView(View(ventana), dp(if (enRecientes) 12 + ListaArchivos.ANCHO_ASPA else 12), 1)
    }

    fun ordenarPor(nuevo: Orden) {
        Opciones.ponerForma(carpeta.id, forma.copy(orden = nuevo))
        MainActivity.formasHanCambiado()
    }

    /** Lo que se ve de una carpeta, leído fuera del hilo principal. */
    private class Lectura(val carpeta: Elemento, val ruta: List<Elemento>, val hijos: List<Elemento>, val libres: Long?)

    fun refrescar() {
        val leida = pestana
        val unidades = ventana.unidades
        if (Unidades.de(unidades, leida.carpeta.id) == null) leida.carpeta = raiz
        botonAtras.isEnabled = leida.historial.atras.isNotEmpty()
        botonAdelante.isEnabled = leida.historial.adelante.isNotEmpty()
        val pedida = leida.carpeta
        val unidad = Unidades.de(unidades, pedida.id) ?: return
        vigilar()
        val turno = ++lectura
        val sePuede = mostrarAviso(unidad)
        ponerContenido()
        interiores.values.forEach { if (enInicio) it.refrescar() else it.dejarDeVigilar() }
        if (!sePuede || enInicio) {
            buscada = null
            if (enInicio) inicio.mostrar(unidades)
            mostrarRuta(listOf(unidad.raiz))
            libres = null
            if (enInicio) porRecuperar = false
            vacia.visibility = View.GONE
            lista.mostrar(emptyList())
            contenidoListo()
            return
        }
        if (unidad is UnidadBusqueda) return leerBusqueda(unidad, leida, turno)
        buscada = null
        val comoOrdenar = orden
        puesta = puesta?.copy(orden = comoOrdenar)
        val conOcultos = Opciones.ocultos
        MainActivity.lector.execute {
            val resultado = runCatching { leer(unidad, pedida, comoOrdenar, conOcultos) }
            ventana.runOnUiThread {
                Cronometro.marcar("archivos leídos")
                if (ventana.isDestroyed || turno != lectura || leida !== pestana || pedida != leida.carpeta) return@runOnUiThread
                resultado.onSuccess {
                    leida.carpeta = it.carpeta
                    // Cada carpeta tiene su vista: se cambia al llegar sus archivos, no antes.
                    if (puesta?.vista != forma.vista) aplicarVista()
                    mostrarRuta(it.ruta)
                    libres = it.libres
                    vacia.text = if (enPapelera) "La papelera está vacía" else if (enRecientes) PanelRecientes.SIN_NADA else "Esta carpeta está vacía"
                    vacia.visibility = if (it.hijos.isEmpty() && aviso.visibility != View.VISIBLE) View.VISIBLE else View.GONE
                    lista.mostrar(it.hijos)
                    avisarSiEsDeAqui(unidad)
                    contenidoListo()
                    if (porRecuperar) recuperar(leida)
                    seleccionarPorVer()
                    if (it.carpeta != pedida) ventana.alCambiarCarpeta(this)
                    // La pedida ya no existía, y esta otra tiene su propio orden.
                    if (orden != comoOrdenar) refrescar()
                }.onFailure { ventana.avisar("No se puede abrir la carpeta: ${it.message}") }
            }
        }
    }

    /** En cuanto se dibuje. */
    private fun contenidoListo() = marcoLista.postOnAnimation { marcoLista.post(ventana::contenidoListo) }

    private fun leer(unidad: Unidad, pedida: Elemento, orden: Orden, conOcultos: Boolean): Lectura {
        // Otra aplicación puede querer solo algunos tipos de archivo.
        val pedido = ventana.encargo as? Encargo.Elegir
        // Si la han borrado mientras tanto, se vuelve a la raíz de su unidad.
        val actual = unidad.elemento(pedida.id)?.takeIf { it.esCarpeta } ?: unidad.raiz
        val hijos = try {
            unidad.listar(actual)
        } catch (e: IOException) {
            // Las carpetas protegidas de Android se muestran vacías.
            if (unidad is UnidadDescargable) throw e else emptyList()
        }
        val visibles = orden.aplicar(hijos.filter { (conOcultos || !estaOculto(it.nombre)) && (pedido?.admite(it) != false || Acceso.es(it)) })
        return Lectura(actual, Unidades.cadena(unidad, actual), visibles, unidad.libre(actual))
    }

    private fun recuperar(leida: Pestana) {
        porRecuperar = false
        lista.seleccion.vaciar()
        lista.seleccion.todo(lista.archivos.filter { it.id in leida.elegidos })
        lista.avisarSeleccion()
        vistaLista.setSelection(leida.primera)
    }

    /** Cuando la lista se actualice, deja elegido y a la vista lo que se acaba de crear o cambiar. */
    fun verDespues(ids: Set<String>) {
        porVer = ids
        refrescar()
    }

    private fun seleccionarPorVer() {
        val hallados = lista.archivos.filter { it.id in porVer }
        if (hallados.isEmpty()) return
        porVer = emptySet()
        lista.seleccion.vaciar()
        lista.seleccion.todo(hallados)
        lista.avisarSeleccion()
        vistaLista.smoothScrollToPosition(lista.archivos.indexOf(hallados.first()))
    }

    private fun mostrarRuta(ruta: List<Elemento>) {
        // Aquí ya se conoce el nombre con el que se ve; el de una raíz no es el de su carpeta.
        if (pestana.carpeta == ruta.last()) pestana.carpeta = ruta.last()
        direccion.mostrar(ruta)
        mostrarPestanas()
        ventana.mostrarTitulo()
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
        if (unidad === Mega.unidad) {
            val estado = Mega.estado
            // Lo que se mantiene en el dispositivo se ve mientras se conecta, y aunque no se pueda.
            if ((estado is Mega.Estado.Conectando || estado is Mega.Estado.Fallo) && Mega.unidad.copias.hayAlgo && Mega.unidad.copias.conoce(carpeta.id)) {
                poner(sinConexion(unidad), "Reintentar".takeIf { estado is Mega.Estado.Fallo }) { Mega.reanudar() }
                return true
            }
            when (estado) {
                is Mega.Estado.Conectada -> Unit
                is Mega.Estado.Conectando -> return poner(estado.detalle, null)
                is Mega.Estado.Desconectada -> return poner("Conecta tu cuenta de MEGA para ver aquí tus archivos.", "Conectar") {
                    DialogoMega.entrar(ventana) { ir(Mega.unidad.raiz) }
                }
                is Mega.Estado.Fallo ->
                    return poner("No se ha podido conectar con MEGA: ${estado.motivo}.", "Reintentar") { Mega.reanudar() }
            }
        } else if (unidad !is UnidadNube && !Environment.isExternalStorageManager()) {
            poner("Para ver tus archivos, la app necesita el permiso «Acceso a todos los archivos».", "Dar permiso") {
                ventana.pedirPermiso()
            }
            // Sin él, Android deja ver algunas carpetas.
            return true
        }
        aviso.visibility = View.GONE
        return true
    }

    private fun sinConexion(unidad: Unidad) = "Sin conexión con ${unidad.nombre}: se ve lo que tienes guardado en este dispositivo."

    /** Lo que se ve viene de aquí porque el servicio no responde. De MEGA ya se ha avisado antes de leer. */
    private fun avisarSiEsDeAqui(unidad: Unidad) {
        if (unidad !is UnidadConCopias || unidad === Mega.unidad || !unidad.desdeAqui) return
        aviso.visibility = View.VISIBLE
        textoAviso.text = sinConexion(unidad)
        botonAviso.visibility = View.VISIBLE
        botonAviso.text = "Reintentar"
        botonAviso.setOnClickListener { refrescar() }
    }

    /** Han cambiado las marcas de lo que se mantiene en el dispositivo y, con [archivos], también lo que hay. */
    fun copiasHanCambiado(archivos: Boolean) {
        if (enInicio) return interiores.values.forEach { it.copiasHanCambiado(archivos) }
        if (Unidades.de(ventana.unidades, carpeta.id) !is UnidadConCopias) return
        if (archivos) refrescar() else lista.notifyDataSetChanged()
    }

    fun megaHaCambiado(archivos: Boolean) {
        refrescarInicio()
        if (enInicio) interiores.values.forEach { it.megaHaCambiado(archivos) }
        if (!Mega.unidad.contiene(carpeta.id)) return
        if (archivos || Mega.estado !is Mega.Estado.Conectada) return refrescar()
        libres = Mega.unidad.libre(carpeta)
        mostrarEstado()
    }

    private fun mostrarEstado() {
        if (madre != null) return madre.mostrarEstado()
        val (lista, libres) = activa.lista to activa.libres
        val elegidos = lista.seleccion.elementos
        val tamano = elegidos.sumOf { it.tamano }
        estado.text = if (activa.enInicio) "" else if (elegidos.isEmpty()) {
            if (activa.buscando && activa.enBusqueda) "Buscando… ${Operaciones.contar(lista.count)}" else Operaciones.contar(lista.count)
        } else {
            "${elegidos.size} de ${lista.count}" +
                if (elegidos.none { it.esCarpeta }) " (${Formatter.formatShortFileSize(ventana, tamano)})" else ""
        }
        quitar.visibility = if (elegidos.isEmpty()) View.GONE else View.VISIBLE
        textoLibres.text = libres?.let { "${Formatter.formatShortFileSize(ventana, it)} libres" }.orEmpty()
        ventana.actualizarComandos()
    }

    fun quitarSeleccion() {
        lista.seleccion.vaciar()
        lista.avisarSeleccion()
    }

    fun seleccionarTodo() {
        lista.seleccion.todo(lista.archivos)
        lista.avisarSeleccion()
    }

    /** Han cambiado los favoritos u otra cosa que se ve en la página de inicio. */
    fun refrescarInicio() {
        if (enInicio) inicio.mostrar(ventana.unidades)
    }

    fun recientesHanCambiado() = if (enRecientes) refrescar() else refrescarInicio()

    /** Si la carpeta cambia desde fuera mientras se ve la ventana, se vuelve a leer. */
    fun vigilar() {
        val sePuede = Unidades.de(ventana.unidades, carpeta.id) is UnidadLocal && ventana in MainActivity.visibles
        vigilante.vigilar(carpeta.id.takeIf { sePuede })
        if (enInicio) interiores.values.forEach(Zona::vigilar)
    }

    fun dejarDeVigilar() {
        // Nadie va a ver los resultados: al volver se busca otra vez.
        if (enBusqueda && buscando) lectura++
        vigilante.vigilar(null)
        interiores.values.forEach(Zona::dejarDeVigilar)
    }

    // ---- Unidades abiertas en la página de inicio ----

    /** Esta zona y las que tiene dentro. */
    val todas get() = listOf(this) + interiores.values

    /** La de esa unidad, tal como quedó la última vez que se vio en esta pestaña. */
    private fun interior(unidad: Unidad): Zona = interiores.getOrPut(unidad.raiz.id) {
        val suyo = pestana.interiores.getOrPut(unidad.raiz.id) {
            Grupo(listOf(Pestana(unidad.raiz)))
        }
        Zona(ventana, suyo, piezasNormales, this, unidad.raiz).apply {
            vistaLista.isNestedScrollingEnabled = true
            mostrarActiva()
        }
    }

    /** Lleva las órdenes a esta zona o a una de las que tiene dentro. */
    fun activar(zona: Zona) {
        if (activa === zona) return
        enfocada = zona.takeIf { it !== this }
        mostrarEstado()
    }

    /** Fuera de la página de inicio, como en las barras, se sigue con la que estuviera activa. */
    private fun tocada(evento: MotionEvent): Zona {
        fun dentro(vista: View): Boolean {
            if (!vista.isShown) return false
            val sitio = Rect(0, 0, vista.width, vista.height)
            cuerpo.offsetDescendantRectToMyCoords(vista, sitio)
            return sitio.contains(evento.x.toInt(), evento.y.toInt())
        }
        if (!enInicio || !dentro(inicio)) return activa
        return interiores.values.firstOrNull { it.cuerpo.isAttachedToWindow && dentro(it.cuerpo) } ?: this
    }

    // ---- Navegación ----

    fun ir(destino: Elemento) {
        // Al entrar en una carpeta se deja la página de inicio.
        if (madre != null) return madre.ir(destino)
        if (destino == carpeta) return
        pestana.historial.salirDe(carpeta)
        cambiarA(destino)
    }

    /** Va a la dirección escrita; si es un archivo, lo abre. */
    private fun irA(escrito: String) {
        val donde = ventana.unidades
        MainActivity.lector.execute {
            val busqueda = runCatching { Unidades.buscar(donde, escrito) }
            val hallado = busqueda.getOrNull()
            ventana.runOnUiThread {
                // Sin el texto: el informe no lleva nombres.
                Pruebas.anotar("dirección: ${busqueda.exceptionOrNull() ?: if (hallado != null) "encontrada" else "no encontrada"}")
                when {
                    ventana.isDestroyed -> Unit
                    hallado == null -> ventana.avisar("No se encuentra «$escrito»")
                    hallado.esCarpeta -> ir(hallado)
                    else -> ventana.abrir(hallado)
                }
            }
        }
    }

    private fun cambiarA(destino: Elemento) {
        pestana.carpeta = destino
        enfocada = null
        lista.seleccion.vaciar()
        porVer = emptySet()
        porRecuperar = false
        rellenarCabecera()
        refrescar()
        mostrarPestanas()
        ventana.alCambiarCarpeta(this)
        vistaLista.setSelection(0)
    }

    fun subir(siNoHay: () -> Unit = {}) {
        if (madre != null) return madre.subir(siNoHay)
        val actual = carpeta
        val unidad = Unidades.de(ventana.unidades, actual.id) ?: return siNoHay()
        MainActivity.lector.execute {
            val padre = runCatching { unidad.padre(actual) }.getOrNull()
            ventana.runOnUiThread {
                if (!ventana.isDestroyed && carpeta == actual) {
                    if (padre == null) siNoHay() else ir(padre)
                }
            }
        }
    }

    fun atras() {
        if (madre != null) return madre.atras()
        pestana.historial.retroceder(carpeta)?.let(::cambiarA)
    }

    fun adelante() {
        if (madre != null) return madre.adelante()
        pestana.historial.avanzar(carpeta)?.let(::cambiarA)
    }

    // ---- Menús y arrastre ----

    /** Un punto de la lista del que cuelga el menú; sin coordenadas, uno cerca del principio. */
    fun ancla(x: Float = marcoLista.width / 3f, y: Float = marcoLista.height / 3f): View {
        anclaMenu.x = x.coerceIn(0f, marcoLista.width.toFloat())
        anclaMenu.y = y.coerceIn(0f, marcoLista.height.toFloat())
        return anclaMenu
    }

    /** Como en Windows, un menú largo sube lo que haga falta para verse entero, aunque se abra cerca del final. */
    fun subirAncla(entradas: Int) {
        val raiz = marcoLista.rootView
        val alto = (entradas * ENTRADA_MENU * ventana.resources.configuration.fontScale.coerceAtLeast(1f) + ENTRADA_MENU / 2) * ventana.resources.displayMetrics.density
        val arriba = IntArray(2).also(marcoLista::getLocationInWindow)[1]
        val abajo = raiz.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.systemBars())?.bottom ?: 0
        // Si no cabe de ninguna manera, desde lo más alto de la ventana.
        anclaMenu.y = minOf(anclaMenu.y, raiz.height - abajo - alto - arriba).coerceAtLeast(-arriba.toFloat())
    }

    /** El archivo que hay en un punto de la lista. */
    fun en(punto: Pair<Float, Float>) =
        lista.archivos.getOrNull(vistaLista.pointToPosition(punto.first.toInt(), punto.second.toInt()))

    private fun alPedir(accion: AccionGesto, casilla: View, x: Float, y: Float) =
        ventana.gesto(this, accion, listOf(casilla.x + x to casilla.y + y))

    private fun destinoEn(evento: DragEvent): Elemento {
        val posicion = vistaLista.pointToPosition(evento.x.toInt(), evento.y.toInt())
        val bajoPuntero = lista.archivos.getOrNull(posicion)
        val arrastrados = Arrastre.actual?.archivos.orEmpty()
        return bajoPuntero?.takeIf { it.esCarpeta && it !in arrastrados } ?: carpeta
    }

    private companion object {
        /** Cada cuánto se enseña lo que se va encontrando. */
        const val CADA_PUBLICACION = 300L

        /** Lo que ocupa cada entrada de un menú de Android, en dp. */
        const val ENTRADA_MENU = 48
    }

    private fun ViewGroup.children() = (0 until childCount).map(::getChildAt)
}
