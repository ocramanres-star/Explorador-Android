package app.explorador

import android.app.AlertDialog
import android.os.Environment
import android.text.format.DateUtils
import android.text.format.Formatter
import app.explorador.mega.DialogoMega
import app.explorador.mega.Mega
import app.explorador.nube.Cuentas
import app.explorador.nube.DialogoNube
import app.explorador.nube.Nube
import app.explorador.nube.Nubes
import app.explorador.nube.SinConexion
import app.explorador.nube.UnidadConCopias
import app.explorador.red.DialogoServidor
import app.explorador.red.Redes
import app.explorador.red.UnidadRed

/** La primera página de las opciones. */
class PaginaOpciones(panel: PanelOpciones) : Pagina(panel, "Opciones") {
    override fun rellenar() {
        explicacion("Versión ${Pruebas.version(ventana)}")
        // Primero, lo que más se cambia.
        enlace(PaginaInterfaz.TITULO, "Barras, paneles, letra y página de inicio") { PaginaInterfaz(panel) }
        enlace(PaginaFormas.TITULO, "Iconos, lista o detalles, y si cada carpeta recuerda lo suyo") { PaginaFormas(panel) }
        enlace(PaginaVisor.TITULO, "Con qué se abren y cómo se manejan") { PaginaVisor(panel) }
        enlace(PaginaAudio.TITULO, "Con qué se abre la música, y su cola") { PaginaAudio(panel) }
        enlace(PaginaPrivacidad.TITULO, "Archivos ocultos, historiales y miniaturas guardadas") { PaginaPrivacidad(panel) }
        enlace(PaginaCache.TITULO, "Borrar miniaturas, historiales, papelera o cuentas, y restaurar de fábrica") { PaginaCache(panel) }
        enlace(PaginaTema.TITULO, "Claro, oscuro y tus propios colores") { PaginaTema(panel) }
        enlace("Controles", "Teclado, ratón, dedos y lápiz") { PaginaControles(panel) }
        enlace("Menú contextual", "Qué lleva y en qué orden") { PaginaMenus(panel) }
        enlace(PaginaVentanas.TITULO, "Qué hace el icono de la aplicación y qué abre cada una") { PaginaVentanas(panel) }
        enlace("Al abrir la aplicación", Opciones.arranque.titulo) { PaginaArranque(panel) }
        enlace("Cuentas y servicios", "MEGA, Google Drive, OneDrive y otras nubes, y servidores de la red local") { PaginaCuentas(panel) }
        enlace(PaginaRespaldo.TITULO, "En un archivo, para volver a ellas o llevarlas a otro dispositivo") { PaginaRespaldo(panel) }
        enlace("Pruebas") { PaginaPruebas(panel) }
        fila("Licencias") { DialogoMega.licencias(ventana) }
    }
}

/** Guardar todas las opciones en un archivo y volver a ponerlas. */
class PaginaRespaldo(panel: PanelOpciones) : Pagina(panel, TITULO) {
    override fun rellenar() {
        titulo("Guardar")
        explicacion("Guarda la interfaz, los controles, los menús, los favoritos y el aspecto de las carpetas. No incluye tus archivos, el historial ni la cuenta de MEGA.")
        boton("Guardar las opciones de ahora") { ventana.guardarOpciones(::volverARellenar) }
        titulo("Restaurar")
        val carpeta = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val guardadas = carpeta.listFiles().orEmpty().map(Elemento::de).filter(Respaldo::es).sortedByDescending { it.modificado }.take(20)
        guardadas.forEach { archivo ->
            fila(archivo.nombre, DateUtils.getRelativeTimeSpanString(archivo.modificado).toString()) {
                Unidades.de(ventana.unidades, archivo.id)?.let { ventana.restaurarOpciones(archivo, it) }
            }
        }
        explicacion(
            if (guardadas.isEmpty()) "Aquí verás las que guardes, mientras sigan en Descargas. Si las llevas a otra carpeta, ábrelas desde allí."
            else "Son las que hay en Descargas. Si las llevas a otra carpeta, ábrelas desde allí.",
        )
    }

    companion object {
        const val TITULO = "Guardar y restaurar las opciones"
    }
}

/** La vista y el orden generales, y si cada carpeta recuerda los suyos. */
class PaginaFormas(panel: PanelOpciones) : Pagina(panel, TITULO) {
    override val restablecer = {
        Opciones.vista = Vista.DETALLES
        Opciones.orden = Orden()
        Opciones.formaPorCarpeta = true
        MainActivity.formasHanCambiado()
    }

    private fun cambiar(accion: () -> Unit) {
        accion()
        MainActivity.formasHanCambiado()
    }

    override fun rellenar() {
        titulo("Al cambiar la vista o el orden")
        elegir(listOf(true, false), Opciones.formaPorCarpeta, 1, { if (it) "Se recuerda en esa carpeta" else "Cambia en todas las carpetas" }) {
            cambiar { Opciones.formaPorCarpeta = it }
        }
        explicacion("Se guarda solo, y sigue igual al cerrar la aplicación y volver a abrirla.")
        titulo(if (Opciones.formaPorCarpeta) "Vista de las que no has cambiado" else "Vista")
        elegir(Vista.entries, Opciones.vista, 3, { it.titulo }) { cambiar { Opciones.vista = it } }
        titulo(if (Opciones.formaPorCarpeta) "Orden de las que no has cambiado" else "Orden")
        val orden = Opciones.orden
        elegir(Criterio.entries, orden.criterio, 2, { it.titulo }) { cambiar { Opciones.orden = orden.copy(criterio = it) } }
        elegir(listOf(false, true), orden.descendente, 2, { if (it) "Descendente" else "Ascendente" }) { cambiar { Opciones.orden = orden.copy(descendente = it) } }
        val propias = Opciones.formas.size
        if (Opciones.formaPorCarpeta && propias > 0) {
            boton(if (propias == 1) "Olvidar la de 1 carpeta" else "Olvidar las de $propias carpetas") {
                cambiar { Opciones.formas = emptyMap() }
                volverARellenar()
            }
        }
    }

    companion object {
        const val TITULO = "Vista y orden de las carpetas"
    }
}

class PaginaInterfaz(panel: PanelOpciones) : Pagina(panel, TITULO) {
    override fun rellenar() = Barra.entries.forEach { barra -> enlace(barra.titulo) { PaginaBarra(panel, barra) } }

    companion object {
        const val TITULO = "Configurar la interfaz"
    }
}

/** Configura un elemento de la interfaz. Cada cambio se ve en todas las ventanas. */
class PaginaBarra(panel: PanelOpciones, private val barra: Barra) : Pagina(panel, barra.titulo) {
    private val ajuste get() = Opciones.ajuste(barra)
    override val restablecer = { cambiar(Ajuste(barra)) }

    private fun cambiar(nuevo: Ajuste) {
        MainActivity.ajustar(nuevo)
        panel.medir()
    }

    override fun rellenar() {
        val colocable = barra.lados.isNotEmpty()
        if (barra == Barra.PANEL) enlace(Partes.FAVORITOS, "Añadir, quitar, ordenar y cambiar de nombre") { PaginaFavoritos(panel) }
        if (colocable) {
            titulo("Posición")
            elegir(barra.lados, ajuste.lado, 2, { it.titulo }) { cambiar(ajuste.copy(lado = it)) }
            titulo("Cuándo se ve")
            elegir(Visibilidad.entries, ajuste.visibilidad, 1, { it.titulo }) { cambiar(ajuste.copy(visibilidad = it)) }
            if (ajuste.visibilidad == Visibilidad.OCULTA) explicacion(comoVolver())
            medida(if (ajuste.lateral) "Ancho" else "Grosor", ajuste.grosores, ajuste.grosor()) { cambiar(ajuste.conGrosor(it)) }
        }
        if (barra == Barra.COMANDOS) {
            titulo("Los botones llevan")
            elegir(Rotulos.entries, ajuste.rotulos, 1, { it.titulo }) { cambiar(ajuste.copy(rotulos = it)) }
        }
        if (barra.iconos != null) {
            medida("Tamaño de los iconos", Ajuste.MENOR_ICONO..Ajuste.MAYOR_ICONO, ajuste.iconos, alSoltar = !colocable) {
                cambiar(ajuste.conIconos(it))
            }
        }
        medida("Tamaño de la letra", Ajuste.LETRAS, ajuste.letra, alSoltar = true) { cambiar(ajuste.copy(letra = it)) }
        enlace("Fuente", ajuste.fuente.nombre) { PaginaFuente(panel, barra) }
        if (barra == Barra.INICIO && Partes.UNIDAD in ajuste.visibles) unidadesAbiertas()
        if (barra == Barra.RECIENTES) historial()
        // Las de la papelera y de Recientes están siempre allí y solo allí: no hay nada que elegir.
        val grupos = barra.grupos.filter { grupo -> grupo.partes.any { it !in Partes.DE_SU_SITIO } }
        grupos.forEach { grupo ->
            titulo(if (grupos.size == 1) "Elementos y su orden" else grupo.titulo)
            val (quitadas, puestas) = ajuste.partes(grupo).partition { it in ajuste.quitadas }
            conjunto(
                puestas, quitadas, { it }, { it !in Partes.FIJAS },
                mover = { parte, i -> cambiar(ajuste.moverVisible(parte, i)) },
                quitar = { cambiar(ajuste.quitar(it)) }, poner = { cambiar(ajuste.poner(it)) },
            )
        }
    }

    private fun unidadesAbiertas() {
        titulo("Unidades abiertas en la página")
        explicacion("Se ve lo que contiene cada una. Al entrar en una carpeta, se abre en lugar de la página de inicio.")
        val puestas = Opciones.unidadesInicio
        val otras = ventana.almacenamientos().map { Favorito(it.raiz.id, it.nombre) }.filter { unidad -> puestas.none { it.id == unidad.id } }
        fun poner(nuevas: List<Favorito>) {
            Opciones.unidadesInicio = nuevas
            MainActivity.refrescarInicio()
        }
        conjunto(
            puestas, otras, { it.nombre }, { true },
            mover = { unidad, i -> poner(puestas.conEn(unidad, i)) }, quitar = { poner(puestas - it) }, poner = { poner(puestas + it) },
        )
        medida("Alto de cada una", 200..1000, Opciones.altoUnidades, alSoltar = true) {
            Opciones.altoUnidades = it
            MainActivity.refrescarInicio()
        }
    }

    private fun historial() {
        titulo("Cuántos archivos se guardan")
        elegir(listOf(0, 100, 250, 500, 1000, 2000), Opciones.maximoRecientes, 3, { if (it == 0) "Ninguno" else "$it" }) {
            Opciones.maximoRecientes = it
            MainActivity.ponerRecientes(Recientes.lista.take(it))
        }
        titulo("Cuántos se ven en la página de inicio")
        elegir(listOf(3, 6, 12, 24), Opciones.recientesEnInicio, 4, { "$it" }) {
            Opciones.recientesEnInicio = it
            MainActivity.ponerRecientes(Recientes.lista)
        }
        explicacion("Solo se guardan los archivos que abres desde PiExplorer. Quitar uno del historial no borra el archivo.")
        boton("Limpiar historial") { ventana.limpiarRecientes() }
        enlace(PaginaPrivacidad.TITULO, "Si se guardan los archivos ocultos, lo que se ve en el visor y lo que se busca") { PaginaPrivacidad(panel) }
        explicacion("Que salga en el panel de navegación o en la página de inicio se elige en el apartado de cada uno.")
    }

    private fun comoVolver() = when (barra) {
        Barra.PREVIA -> "Se muestra y se oculta con el botón «Vista previa» de la barra de herramientas o con ${atajo(AccionTecla.VISTA_PREVIA)}."
        Barra.RECIENTES -> "Este panel se muestra y se oculta con el botón «Historial de recientes» de la barra de herramientas o con ${atajo(AccionTecla.RECIENTES)}."
        Barra.PANEL -> "Se abre con el botón ☰ de la barra de direcciones y se queda abierto hasta que lo vuelvas a pulsar. Las opciones están también en el menú de un hueco de la carpeta: botón derecho o dos dedos."
        else -> "Para volver a verla, cambia aquí esta opción."
    }
}

/** Las fuentes de Android y las que tenga instaladas la tablet, cada una escrita con su letra. */
class PaginaFuente(panel: PanelOpciones, private val barra: Barra) : Pagina(panel, "Fuente") {
    override val restablecer = { elegida(Fuente.NORMAL) }

    private fun elegida(fuente: Fuente) = MainActivity.ajustar(Opciones.ajuste(barra).copy(fuente = fuente))

    override fun rellenar() {
        val actual = Opciones.ajuste(barra).fuente
        titulo("Estilos de Android")
        elegir(Fuente.DE_ANDROID, actual, 2, { it.nombre }, Fuentes::tipografia, ::elegida)
        titulo("Instaladas en el sistema")
        val sistema = Fuentes.sistema
        if (sistema == null) {
            explicacion("Buscando…")
            Fuentes.buscar { volverARellenar() }
            return
        }
        elegir(sistema, actual, 1, { it.nombre }, Fuentes::tipografia, ::elegida)
        if (sistema.isEmpty()) explicacion("El sistema no deja ver ninguna más.")
        explicacion("Android solo enseña a las aplicaciones las fuentes del sistema. Las descargadas de una tienda, como la de Samsung, pueden no aparecer aquí.")
    }
}

private fun atajo(accion: AccionTecla) = Opciones.atajos.de(accion).firstOrNull()?.nombre ?: "un atajo de teclado"

class PaginaFavoritos(panel: PanelOpciones) : Pagina(panel, Partes.FAVORITOS) {
    override val atenta get() = true
    override val restablecer = { MainActivity.ponerFavoritos(Favoritos.normales) }

    override fun rellenar() {
        explicacion(
            "También se añaden con el menú contextual de una carpeta, o arrastrándola hasta el título «Favoritos» del panel. " +
                "Quitar un favorito no borra la carpeta.",
        )
        val aqui = ventana.carpetaVisible
        if (aqui != null && Opciones.favoritos.none { it.id == aqui.id }) {
            boton("Añadir «${aqui.nombre}»", R.drawable.ic_mas) {
                MainActivity.ponerFavoritos(Favoritos.anadidos(Opciones.favoritos, listOf(aqui)))
                volverARellenar()
            }
        }
        val extras = listOf(
            Extra<Favorito>(R.drawable.ic_renombrar, { "Cambiar nombre de" }) { ventana.renombrarFavorito(it) },
            Extra<Favorito>(R.drawable.ic_cerrar, { "Quitar" }) {
                MainActivity.ponerFavoritos(Opciones.favoritos - it)
                volverARellenar()
            },
        )
        ordenar(Opciones.favoritos, { it.nombre }, extras) { favorito, i -> MainActivity.ponerFavoritos(Opciones.favoritos.conEn(favorito, i)) }
        if (Opciones.favoritos.isEmpty()) explicacion("No hay ninguno. «Restablecer» vuelve a poner los que trae la aplicación.")
    }
}

class PaginaMenus(panel: PanelOpciones) : Pagina(panel, "Menú contextual") {
    override fun rellenar() {
        explicacion("Es el que sale con el botón derecho o al tocar con dos dedos. De lo que elijas, solo aparece lo que se pueda hacer en cada momento.")
        TipoMenu.entries.forEach { tipo -> enlace(tipo.titulo) { PaginaMenu(panel, tipo) } }
    }
}

class PaginaMenu(panel: PanelOpciones, private val tipo: TipoMenu) : Pagina(panel, tipo.titulo) {
    override val restablecer = { Opciones.ponerMenu(tipo, tipo.normales) }

    override fun rellenar() {
        val puestas = Opciones.menu(tipo)
        titulo("En el menú")
        conjunto(
            puestas, tipo.todas - puestas.toSet(), { it.titulo }, tipo::sePuedeQuitar,
            mover = { accion, i -> Opciones.ponerMenu(tipo, puestas.conEn(accion, i)) },
            quitar = { Opciones.ponerMenu(tipo, puestas - it) }, poner = { Opciones.ponerMenu(tipo, puestas + it) },
        )
    }
}

class PaginaControles(panel: PanelOpciones) : Pagina(panel, "Controles") {
    override fun rellenar() {
        enlace("Atajos de teclado") { PaginaTeclado(panel) }
        Puntero.entries.forEach { enlace(it.titulo) { PaginaGestos(panel, it) } }
    }
}

class PaginaArranque(panel: PanelOpciones) : Pagina(panel, "Al abrir la aplicación") {
    override fun rellenar() {
        titulo("Se muestra")
        elegir(Arranque.entries, Opciones.arranque, 1, { it.titulo }) { Opciones.arranque = it }
        when (Opciones.arranque) {
            Arranque.RECUPERAR -> {
                titulo("Vuelve")
                elegir(listOf(true, false), Opciones.todasLasPestanas, 1, { if (it) "Todas las pestañas" else "Solo la última carpeta" }) {
                    Opciones.todasLasPestanas = it
                }
                explicacion("Si la carpeta ya no está disponible, por ejemplo al sacar la tarjeta, se abre la página de inicio.")
            }
            Arranque.INICIO -> {
                enlace(Barra.INICIO.titulo, "Qué lleva, en qué orden y con qué letra") { PaginaBarra(panel, Barra.INICIO) }
            }
            Arranque.ALMACENAMIENTO -> {
                titulo("Almacenamiento")
                val unidades = ventana.almacenamientos()
                val elegido = Opciones.almacen ?: MainActivity.interna.id
                elegir(unidades, unidades.firstOrNull { it.raiz.id == elegido }, 1, { it?.nombre.orEmpty() }) { Opciones.almacen = it?.raiz?.id }
                explicacion("Si no está disponible, se abre la página de inicio.")
            }
        }
    }
}

/** Cuándo se abre otra ventana u otra pestaña, y qué se ve en ella. */
class PaginaVentanas(panel: PanelOpciones) : Pagina(panel, TITULO) {
    override val restablecer = {
        Opciones.alPulsarIcono = AlPulsarIcono.VENTANA
        Opciones.pestanaNueva = AlAbrirNueva.ARRANQUE
        Opciones.ventanaNueva = AlAbrirNueva.MISMA
        Opciones.aparte = Aparte.PESTANA
    }

    override fun rellenar() {
        titulo("Al pulsar el icono de la aplicación, si ya está abierta")
        elegir(AlPulsarIcono.entries, Opciones.alPulsarIcono, 1, { it.titulo }) { Opciones.alPulsarIcono = it }
        if (Opciones.alPulsarIcono != AlPulsarIcono.VENTANA) {
            explicacion("Con varias ventanas, va a la última que hayas usado. Para abrir otra, usa «Ventana nueva» en la barra de herramientas o mantén pulsado el icono.")
        }
        enlace("Al abrir la aplicación", Opciones.arranque.titulo) { PaginaArranque(panel) }
        titulo("Una pestaña nueva abre")
        elegir(AlAbrirNueva.entries, Opciones.pestanaNueva, 1, { it.titulo }) { Opciones.pestanaNueva = it }
        titulo("«Ventana nueva» abre")
        elegir(AlAbrirNueva.entries, Opciones.ventanaNueva, 1, { it.titulo }) { Opciones.ventanaNueva = it }
        if (Opciones.arranque == Arranque.RECUPERAR && AlAbrirNueva.ARRANQUE in listOf(Opciones.pestanaNueva, Opciones.ventanaNueva)) {
            explicacion("Al abrir la aplicación vuelve lo último que tenías. En una pestaña o ventana nueva, en su lugar, se abre el almacenamiento interno.")
        }
        titulo("Ctrl + doble clic en una carpeta abre")
        elegir(Aparte.entries, Opciones.aparte, 1, { it.titulo }) { Opciones.aparte = it }
    }

    companion object {
        const val TITULO = "Ventanas y pestañas"
    }
}

/** Las cuentas de los servicios en la nube. */
class PaginaCuentas(panel: PanelOpciones) : Pagina(panel, "Cuentas y servicios") {
    override val atenta get() = true

    override fun rellenar() {
        titulo("MEGA")
        val estado = Mega.estado
        explicacion(
            when (estado) {
                is Mega.Estado.Desconectada -> "No hay ninguna cuenta conectada."
                is Mega.Estado.Conectando -> estado.detalle
                is Mega.Estado.Conectada -> estado.correo
                is Mega.Estado.Fallo -> "Sin conexión: ${estado.motivo}"
            },
        )
        Mega.espacio?.takeIf { estado is Mega.Estado.Conectada }?.let {
            explicacion("${Formatter.formatShortFileSize(ventana, it.usado)} usados de ${Formatter.formatShortFileSize(ventana, it.total)}")
        }
        if (estado is Mega.Estado.Desconectada) {
            boton("Conectar una cuenta", R.drawable.ic_mas) { DialogoMega.entrar(ventana) {} }
        } else {
            if (estado is Mega.Estado.Fallo) boton("Reintentar") { Mega.reanudar() }
            boton("Cambiar de cuenta") { salir("Cambiar de cuenta") { DialogoMega.entrar(ventana) {} } }
            boton("Cerrar sesión") { salir("Cerrar sesión") {} }
        }
        titulo("Google Drive")
        val correo = Cuentas.correoDrive
        explicacion(correo ?: "No hay ninguna cuenta conectada.")
        if (correo == null) {
            boton("Conectar una cuenta", R.drawable.ic_nube) { ventana.entrarEnDrive() }
        } else {
            boton("Quitar la cuenta") {
                AlertDialog.Builder(ventana)
                    .setTitle("Quitar Google Drive")
                    .setMessage("Esta app deja de tener permiso para usar tu cuenta. Tus archivos seguirán en Google Drive; las copias en marcha con él se interrumpirán." + alSalir(Cuentas.suDrive))
                    .setPositiveButton("Quitar") { _, _ -> Cuentas.quitarDrive() }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
        }
        titulo("Otras nubes")
        if (Nubes.todas.isEmpty()) explicacion("OneDrive, Dropbox, Box, pCloud, Koofr, Nextcloud y las que admiten WebDAV.")
        Nubes.todas.forEach { nube ->
            fila(nube.nombre, nube.tipo.titulo, R.drawable.ic_nube) {
                val acciones = listOfNotNull(
                    if (nube.tipo.vuelta == null) null else "Volver a entrar" to { DialogoNube.volverAEntrar(ventana, nube) }, "Quitar la cuenta" to { quitar(nube) },
                )
                AlertDialog.Builder(ventana)
                    .setTitle(nube.nombre)
                    .setItems(acciones.map { it.first }.toTypedArray()) { _, cual -> acciones[cual].second() }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
        }
        boton("Añadir una nube", R.drawable.ic_mas) { DialogoNube.elegir(ventana) { Aviso.mostrar(ventana, "${it.nombre} añadido") } }
        titulo(SIN_CONEXION)
        elegir(listOf(true, false), Opciones.soloWifi, 1, { if (it) "Descargar y subir solo con wifi" else "También con datos móviles" }) {
            Opciones.soloWifi = it
            SinConexion.haCambiadoLaOpcion()
        }
        explicacion("Con wifi quiere decir sin límite de datos: el que comparte un móvil no suele contar. Los archivos se eligen con el botón de la nube de la barra de herramientas.")
        val conAlgo = SinConexion.unidades.filter { it.copias.hayAlgo }
        if (conAlgo.isNotEmpty()) boton(MainActivity.SINCRONIZAR, R.drawable.ic_actualizar) { Aviso.mostrar(ventana, SinConexion.sincronizarAhora()) }
        conAlgo.forEach { nube ->
            explicacion("${nube.nombre}. ${ventana.ultimaSincronizacion(nube.copias) ?: "Aún no se ha terminado de sincronizar"}")
            nube.copias.elegidos().forEach { elegido ->
                val cuanto = Formatter.formatShortFileSize(ventana, nube.copias.ocupa(elegido.id))
                fila(elegido.nombre, "${nube.nombre} · ${nube.copias.estado(elegido.id).titulo} · $cuanto", R.drawable.ic_nube) { ventana.preguntarSiMantener(listOf(elegido)) }
            }
        }
        titulo("Servidores de la red local")
        if (Redes.unidades.isEmpty()) explicacion("Ordenadores y discos de tu red con carpetas compartidas, como los que Windows muestra en «Red».")
        Redes.unidades.forEach { unidad ->
            fila("${unidad.nombre}: ${unidad.servidor.direccion}") {
                AlertDialog.Builder(ventana)
                    .setTitle(unidad.nombre)
                    .setItems(arrayOf("Cambiar sus datos", "Quitarlo de la lista")) { _, cual ->
                        if (cual == 0) DialogoServidor.abrir(ventana, unidad) else quitar(unidad)
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
        }
        boton("Añadir un servidor", R.drawable.ic_mas) { DialogoServidor.abrir(ventana) }
        explicacion("Todo se abre desde el panel de navegación, en «Almacenamiento externo».")
    }

    companion object {
        const val SIN_CONEXION = "Archivos disponibles sin conexión"

        /** Lo que hay que saber antes de cerrar una sesión. */
        fun alSalir(nube: UnidadConCopias?): String {
            if (nube?.copias?.hayAlgo != true) return ""
            val sinSubir = nube.copias.faltan().second
            return "\n\nLo que tienes disponible sin conexión se borrará de este dispositivo." +
                if (sinSubir == 0) "" else " Hay ${Operaciones.contar(sinSubir)} con cambios sin subir: solo se subirán si vuelves a entrar en la misma cuenta."
        }
    }

    private fun quitar(nube: Nube) {
        AlertDialog.Builder(ventana)
            .setTitle("Quitar «${nube.nombre}»")
            .setMessage(
                "Esta app olvida cómo entrar en tu cuenta. Tus archivos seguirán en ${nube.nombre}; las copias en marcha con él se interrumpirán." +
                    (if (nube.tipo.vuelta == null) "" else " El permiso que le diste se retira en la web del servicio.") + alSalir(nube.unidad),
            )
            .setPositiveButton("Quitar") { _, _ -> Nubes.quitar(nube) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun quitar(unidad: UnidadRed) {
        AlertDialog.Builder(ventana)
            .setTitle("Quitar «${unidad.nombre}»")
            .setMessage("Se olvidan su dirección y su contraseña. Los archivos del servidor no se tocan; las copias en marcha con él se interrumpirán.")
            .setPositiveButton("Quitar") { _, _ -> Redes.quitar(unidad) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun salir(que: String, despues: () -> Unit) {
        AlertDialog.Builder(ventana)
            .setTitle(que)
            .setMessage("Se cerrará en esta tablet la sesión de MEGA. Tus archivos seguirán en MEGA; las copias en marcha con esta cuenta se interrumpirán." + alSalir(Mega.unidad))
            .setPositiveButton(que) { _, _ ->
                Mega.salir()
                despues()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}

/** Qué se ve y qué se queda guardado de lo que se hace. */
class PaginaPrivacidad(panel: PanelOpciones) : Pagina(panel, TITULO) {
    override val restablecer = {
        MainActivity.mostrarOcultos(false)
        Opciones.recientesOcultos = false
        Opciones.visorEnRecientes = true
        Opciones.guardarBusquedas = true
        Opciones.guardarMiniaturasZip = true
    }

    override fun rellenar() {
        titulo("Archivos ocultos")
        elegir(listOf(true, false), Opciones.ocultos, 1, ::comoEstan) { MainActivity.mostrarOcultos(it) }
        explicacion("También se cambia con el botón del ojo de la barra de herramientas, en el menú «Ver» y con ${atajo(AccionTecla.VER_OCULTOS)}.")
        titulo("Ocultar un archivo o una carpeta")
        explicacion(
            "Elígelo y usa «Ocultar» en su menú contextual. En Android, ocultar es poner un punto delante del nombre: " +
                "deja de verse en la galería y en otras aplicaciones, pero no lo protege. Para recuperarlo, muestra los archivos ocultos y usa «Dejar de ocultar».",
        )
        titulo("Archivos ocultos y de carpetas ocultas, en Recientes")
        elegir(listOf(false, true), Opciones.recientesOcultos, 2, { if (it) "Guardarlos" else "No guardarlos" }) {
            Opciones.recientesOcultos = it
        }
        explicacion("Son los que empiezan por un punto y todo lo que hay dentro de una carpeta así, por lejos que esté. Se aplica a lo que abras a partir de ahora.")
        titulo("Lo que se abre en el visor o en el reproductor de audio")
        elegir(listOf(true, false), Opciones.visorEnRecientes, 1, { if (it) "Pasa a Recientes" else "No pasa a Recientes" }) { Opciones.visorEnRecientes = it }
        explicacion(
            "Los archivos ocultos y los de carpetas ocultas siguen lo que hayas elegido arriba. No se recuerda por dónde iba un vídeo. " +
                "Lo que se descarga para verlo se borra al cerrar el visor. Si usas otra aplicación, esa sí puede guardar su propio historial.",
        )
        boton("Limpiar el historial de recientes") { ventana.limpiarRecientes() }
        titulo("Lo que se busca")
        elegir(listOf(true, false), Opciones.guardarBusquedas, 2, { if (it) "Guardarlo" else "No guardarlo" }) {
            Opciones.guardarBusquedas = it
            if (!it) Opciones.busquedas = emptyList()
        }
        explicacion("Sale debajo de donde se escribe al buscar. Ahí se puede quitar cada búsqueda o borrarlas todas.")
        boton("Borrar el historial de búsquedas") {
            Opciones.busquedas = emptyList()
            Aviso.mostrar(ventana, "Historial de búsquedas borrado")
        }
        titulo("Miniaturas de lo que hay en un ZIP")
        elegir(listOf(true, false), Opciones.guardarMiniaturasZip, 1, { if (it) "Guardarlas en la aplicación" else "Solo en memoria, hasta que se cierre" }) {
            Opciones.guardarMiniaturasZip = it
            if (!it) Miniaturas.borrarZip()
        }
        explicacion("Las guardadas no las pueden ver otras aplicaciones, y se borran cuando el ZIP se borra o cambia. Al elegir «Solo en memoria» se borran las que haya.")
        boton("Borrar las miniaturas de todos los ZIP") {
            Miniaturas.borrarZip { ocupaban ->
                Aviso.mostrar(ventana, if (ocupaban == 0L) "No había miniaturas guardadas" else "Miniaturas borradas: ${Formatter.formatFileSize(ventana, ocupaban)}")
            }
        }
    }

    companion object {
        const val TITULO = "Privacidad"
        fun comoEstan(seVen: Boolean) = if (seVen) "Se muestran" else "No se muestran"
    }
}

/** Todo lo que la aplicación guarda y se puede borrar, junto. */
class PaginaCache(panel: PanelOpciones) : Pagina(panel, TITULO) {
    /** Cuánto hay de cada cosa, o null mientras se mira. */
    private var medidas: Map<Guardado, String>? = null

    override fun rellenar() {
        explicacion("Aquí está todo lo que guarda PiExplorer. Toca una cosa para borrarla.")
        titulo("Caché e historiales")
        poner(Guardado.deCache)
        boton("Borrar toda la caché", R.drawable.ic_papelera) {
            preguntar("¿Borrar toda la caché?", Guardado.deCache.joinToString("\n") { "• ${it.titulo}" }, "Borrar") { Guardado.borrarCache(ventana, acabado("la caché")) }
        }
        titulo("Datos y opciones")
        explicacion("Antes de borrar cada una se explica qué se pierde.")
        poner(Guardado.entries - Guardado.deCache.toSet())
        titulo("Empezar de cero")
        fila(DE_FABRICA, "Como si se acabara de instalar", R.drawable.ic_restaurar) { restaurarDeFabrica() }
        if (medidas == null) medir()
    }

    private fun poner(cosas: List<Guardado>) = cosas.forEach { cual ->
        fila(cual.titulo, medidas?.get(cual) ?: "Mirando cuánto hay…") {
            preguntar(cual.titulo, cual.alBorrar, if (cual == Guardado.PAPELERA) "Borrar para siempre" else "Borrar") {
                cual.borrar(ventana, acabado(cual.titulo.replaceFirstChar(Char::lowercase)))
            }
        }
    }

    private fun medir() = MainActivity.lector.execute {
        val leidas = Guardado.entries.associateWith { runCatching { it.cuanto(ventana) }.getOrDefault("No se sabe") }
        ventana.runOnUiThread {
            if (ventana.isDestroyed) return@runOnUiThread
            medidas = leidas
            volverARellenar()
        }
    }

    private fun preguntar(pregunta: String, quePasa: String, si: String, hacer: () -> Unit) {
        AlertDialog.Builder(ventana)
            .setTitle(pregunta)
            .setMessage(quePasa)
            .setPositiveButton(si) { _, _ -> hacer() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun acabado(que: String) = { fallo: String? ->
        if (!ventana.isDestroyed) {
            Aviso.mostrar(ventana, if (fallo == null) "Borrado: $que" else "No se ha podido borrar $que: $fallo")
            medir()
        }
    }

    private fun restaurarDeFabrica() {
        if (Operaciones.tareas.isNotEmpty()) return Aviso.mostrar(ventana, "Espera a que terminen las copias en marcha, o cancélalas")
        preguntar(
            "¿Restaurar de fábrica?",
            "PiExplorer queda como recién instalado. Se borran para siempre los archivos de la papelera de este dispositivo y de las tarjetas que estén puestas, " +
                "y se pierden las opciones, los favoritos, las pestañas, los historiales, las cuentas y los servidores.\n\n" +
                "El resto de tus archivos no se toca, tampoco los de las nubes.\n\n" +
                "Al terminar, la aplicación se cierra. Cuando la abras te volverá a pedir permiso para ver los archivos.",
            DE_FABRICA,
        ) {
            // Mientras se preguntaba ha podido empezar alguna.
            if (Operaciones.tareas.isNotEmpty()) return@preguntar Aviso.mostrar(ventana, "Espera a que terminen las copias en marcha, o cancélalas")
            val espera = AlertDialog.Builder(ventana).setTitle("Restaurando…").setMessage("La aplicación se cerrará sola.").setCancelable(false).show()
            Guardado.restaurarDeFabrica(ventana) { fallo ->
                if (ventana.isDestroyed) return@restaurarDeFabrica
                espera.dismiss()
                AlertDialog.Builder(ventana).setTitle("No se ha podido restaurar").setMessage("$fallo.").setPositiveButton("Cerrar", null).show()
            }
        }
    }

    companion object {
        const val TITULO = "Caché y datos guardados"
        const val DE_FABRICA = "Restaurar de fábrica"
    }
}

/** Con qué se abren las fotos y los vídeos, y cómo se comporta el visor. */
class PaginaAudio(panel: PanelOpciones) : Pagina(panel, TITULO) {
    override val restablecer = {
        Opciones.abreAudio = AbreCon.VISOR
        Opciones.audioCarpeta = true
        Opciones.audioSigue = true
    }

    override fun rellenar() {
        titulo("Abrir la música y los demás sonidos con")
        elegir(AbreCon.entries, Opciones.abreAudio, 1, { if (it == AbreCon.VISOR) "El reproductor de PiExplorer" else it.titulo }) { Opciones.abreAudio = it }
        titulo("Al abrir una canción")
        elegir(listOf(true, false), Opciones.audioCarpeta, 1, { if (it) "Detrás van las demás de su carpeta" else "Suena solo esa" }) { Opciones.audioCarpeta = it }
        explicacion("Sustituye a la cola que hubiera. Para no perderla, usa «${AccionMenu.REPRODUCIR_DESPUES.titulo}» o «${AccionMenu.A_LA_COLA.titulo}» en el menú contextual; cuando ya suena algo, también sobre una carpeta.")
        titulo("Al cerrar el reproductor")
        elegir(listOf(true, false), Opciones.audioSigue, 1, { if (it) "La música sigue" else "La música se para" }) { Opciones.audioSigue = it }
        explicacion("Mientras suena, se maneja desde la barra de abajo de cada ventana, la notificación, la pantalla de bloqueo y las teclas de los auriculares.")
        enlace(PaginaPrivacidad.TITULO, "Si lo que se oye pasa a Recientes") { PaginaPrivacidad(panel) }
    }

    companion object {
        const val TITULO = VentanaAudio.TITULO
    }
}

class PaginaVisor(panel: PanelOpciones) : Pagina(panel, TITULO) {
    override val restablecer = {
        Opciones.abreImagenes = AbreCon.VISOR
        Opciones.abreVideos = AbreCon.VISOR
        Opciones.abreZip = AbreZip.CARPETA
        Opciones.visorAparte = false
        Opciones.videoSiguiente = false
    }

    override fun rellenar() {
        titulo("Abrir las imágenes con")
        elegir(AbreCon.entries, Opciones.abreImagenes, 1, { it.titulo }) { Opciones.abreImagenes = it }
        titulo("Abrir los vídeos con")
        elegir(AbreCon.entries, Opciones.abreVideos, 1, { it.titulo }) { Opciones.abreVideos = it }
        titulo("Abrir los ZIP con")
        elegir(AbreZip.entries, Opciones.abreZip, 1, { it.titulo }) { Opciones.abreZip = it }
        explicacion("Para usar otra aplicación solo una vez, elige «Abrir con» en el menú contextual o en el visor.")
        titulo("El visor se abre")
        elegir(listOf(false, true), Opciones.visorAparte, 1, { if (it) "En otra ventana" else "Encima de los archivos" }) { Opciones.visorAparte = it }
        enlace(PaginaBotonesVisor.TITULO, "Cuáles se ven, en qué orden y de qué tamaño") { PaginaBotonesVisor(panel) }
        enlace(PaginaGestosVisor.TITULO, "Dos toques, mantener el dedo, deslizar y los bordes") { PaginaGestosVisor(panel) }
        enlace(PaginaTecladoVisor.TITULO, "Qué hace cada tecla mientras se ve una imagen o un vídeo") { PaginaTecladoVisor(panel) }
        titulo("Al acabar un vídeo")
        elegir(listOf(false, true), Opciones.videoSiguiente, 1, { if (it) "Empieza el siguiente de la carpeta" else "Se queda al final" }) { Opciones.videoSiguiente = it }
        explicacion("También se cambia en el visor, junto al botón para repetir un vídeo en bucle.")
        enlace(PaginaPrivacidad.TITULO, "Si lo que se ve pasa a Recientes, y las miniaturas de los ZIP") { PaginaPrivacidad(panel) }
    }

    companion object {
        const val TITULO = "Visor de imágenes y vídeos"
    }
}

class PaginaBotonesVisor(panel: PanelOpciones) : Pagina(panel, TITULO) {
    override val restablecer = {
        Opciones.botonesVisor = BotonVisor.normales
        Opciones.iconosVisor = Opciones.ICONOS_VISOR
        Opciones.barraVisor = Opciones.BARRA_VISOR
    }

    override fun rellenar() {
        medida("Tamaño de los iconos", 16..64, Opciones.iconosVisor) { Opciones.iconosVisor = it }
        medida("Alto de la barra", 36..96, Opciones.barraVisor) { Opciones.barraVisor = it }
        titulo("Botones")
        val puestos = Opciones.botonesVisor
        conjunto(
            puestos, BotonVisor.entries - puestos.toSet(), { it.titulo }, { true },
            mover = { boton, sitio -> Opciones.botonesVisor = (Opciones.botonesVisor - boton).toMutableList().apply { add(sitio.coerceIn(0, size), boton) } },
            quitar = { Opciones.botonesVisor -= it },
            poner = { Opciones.botonesVisor += it },
        )
        explicacion("En las fotos solo se ven «Anterior» y «Siguiente». Si no caben todos, la barra se desplaza. Se aplica la próxima vez que se abra el visor.")
    }

    companion object {
        const val TITULO = "Botones del visor"
    }
}

class PaginaGestosVisor(panel: PanelOpciones) : Pagina(panel, TITULO) {
    override val restablecer = {
        Opciones.dobleVideo = DobleVisor.SALTAR
        Opciones.dobleFoto = DobleVisor.AMPLIAR
        Opciones.saltoVideo = Opciones.SALTO_VIDEO
        Opciones.mantenerVisor = MantenerVisor.AMPLIAR
        Opciones.deslizarAvanza = true
        Opciones.bordesPasan = true
    }

    override fun rellenar() {
        titulo("Dos toques en un vídeo")
        elegir(DobleVisor.entries, Opciones.dobleVideo, 1, { it.titulo }) { Opciones.dobleVideo = it }
        medida("Lo que avanza o retrocede", 0..60, Opciones.saltoVideo, " s") { Opciones.saltoVideo = it }
        titulo("Dos toques en una foto")
        elegir(listOf(DobleVisor.AMPLIAR, DobleVisor.NADA), Opciones.dobleFoto, 1, { it.titulo }) { Opciones.dobleFoto = it }
        titulo("Dejar el dedo quieto")
        elegir(MantenerVisor.entries, Opciones.mantenerVisor, 1, { it.titulo }) { Opciones.mantenerVisor = it }
        titulo("Deslizar a los lados en un vídeo")
        elegir(listOf(true, false), Opciones.deslizarAvanza, 1, { if (it) "Avanza o retrocede" else "Pasa a otro archivo, como en las fotos" }) { Opciones.deslizarAvanza = it }
        titulo("Tocar en un borde")
        elegir(listOf(true, false), Opciones.bordesPasan, 1, { if (it) "Pasa al anterior o al siguiente" else "Como en el resto de la pantalla" }) { Opciones.bordesPasan = it }
        explicacion("Con dos dedos siempre se acerca y se aleja. El lápiz hace lo mismo que el dedo.")
    }

    companion object {
        const val TITULO = "Gestos del visor"
    }
}

class PaginaPruebas(panel: PanelOpciones) : Pagina(panel, "Pruebas") {
    override fun rellenar() {
        fila("Crear archivos de prueba", "En Descargas, dentro de «Prueba Explorador»") { ventana.crearPruebas() }
        fila("Informe", "Lo que se ha comprobado en esta tablet") { DialogosPrueba.informe(ventana) }
    }
}
