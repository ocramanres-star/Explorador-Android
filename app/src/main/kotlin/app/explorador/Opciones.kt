package app.explorador

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import java.io.IOException

enum class Vista(val titulo: String) { ICONOS("Iconos"), LISTA("Lista"), DETALLES("Detalles") }

/** Preferencias comunes a todas las ventanas. La vista y el orden son los de las ventanas nuevas. */
object Opciones {
    private lateinit var datos: SharedPreferences

    fun iniciar(contexto: Context) {
        datos = contexto.applicationContext.getSharedPreferences("opciones", Context.MODE_PRIVATE)
    }

    var tema: Tema.Modo
        get() = leer("tema", Tema.Modo.SISTEMA)
        set(valor) = guardar("tema", valor)

    /** El nombre del tema elegido para cada modo; nulo es el de siempre. */
    fun temaElegido(oscuro: Boolean) = datos.getString(if (oscuro) "temaOscuro" else "temaClaro", null)

    fun elegirTema(oscuro: Boolean, nombre: String?) = datos.edit().putString(if (oscuro) "temaOscuro" else "temaClaro", nombre).apply()

    private var temasLeidos: List<TemaConNombre>? = null

    var temasPropios: List<TemaConNombre>
        get() = temasLeidos ?: Temas.leer(datos.getString("temasPropios", null)).also { temasLeidos = it }
        set(valor) {
            temasLeidos = valor
            datos.edit().putString("temasPropios", Temas.escribir(valor)).apply()
        }

    /** La vista y el orden generales: los de las carpetas en las que no se ha elegido otra cosa. */
    var vista: Vista
        get() = leer("vista", Vista.DETALLES)
        set(valor) = guardar("vista", valor)

    var orden: Orden
        get() = Orden(leer("criterio", Criterio.NOMBRE), datos.getBoolean("descendente", false))
        set(valor) {
            guardar("criterio", valor.criterio)
            datos.edit().putBoolean("descendente", valor.descendente).apply()
        }

    /** Si cada carpeta recuerda su vista y su orden. Si no, al cambiarlos cambian en todas. */
    var formaPorCarpeta: Boolean
        get() = datos.getBoolean("formaPorCarpeta", true)
        set(valor) = datos.edit().putBoolean("formaPorCarpeta", valor).apply()

    private var formasLeidas: Map<String, Forma>? = null

    var formas: Map<String, Forma>
        get() = formasLeidas ?: Formas.leer(datos.getString("formas", null)).also { formasLeidas = it }
        set(valor) {
            formasLeidas = valor
            datos.edit().putString("formas", Formas.escribir(valor)).apply()
        }

    /** El historial siempre tiene la suya. */
    private fun conFormaPropia(id: String) = formaPorCarpeta || id == UnidadRecientes.raiz.id

    /** Cómo se ve la carpeta que tiene ese identificador. */
    fun forma(id: String): Forma = formas[Formas.clave(id)]?.takeIf { conFormaPropia(id) } ?: Formas.normal(id, Forma(vista, orden))

    fun ponerForma(id: String, forma: Forma) {
        if (conFormaPropia(id)) {
            formas = Formas.con(formas, id, forma)
        } else {
            vista = forma.vista
            orden = forma.orden
        }
    }

    var ocultos: Boolean
        get() = datos.getBoolean("ocultos", false)
        set(valor) = datos.edit().putBoolean("ocultos", valor).apply()

    var extensiones: Boolean
        get() = datos.getBoolean("extensiones", true)
        set(valor) = datos.edit().putBoolean("extensiones", valor).apply()

    private val gestos = HashMap<Puntero, Gestos>()

    /** Las opciones siguen abiertas mientras se usa el explorador. */
    var opcionesFijas: Boolean
        get() = datos.getBoolean("opcionesFijas", false)
        set(valor) = datos.edit().putBoolean("opcionesFijas", valor).apply()

    /** Dónde se ha dejado el panel de opciones: de 0, arriba o a la izquierda, a 1. Sin moverlo, nulo. */
    var sitioOpciones: Pair<Float, Float>?
        get() = datos.getString("sitioOpciones", null)?.split(";")?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 2 }?.let { it[0] to it[1] }
        set(valor) = datos.edit().putString("sitioOpciones", valor?.let { "${it.first};${it.second}" }).apply()

    fun gestos(puntero: Puntero) = gestos.getOrPut(puntero) { Gestos.leer(puntero, datos.getString("gestos${puntero.name}", null)) }

    fun ponerGestos(puntero: Puntero, nuevos: Gestos) {
        gestos[puntero] = nuevos
        datos.edit().putString("gestos${puntero.name}", nuevos.escribir()).apply()
    }

    private var leidos: Atajos? = null

    var atajos: Atajos
        get() = leidos ?: Atajos().leer(datos.getString("atajos", null)).also { leidos = it }
        set(valor) {
            leidos = valor
            datos.edit().putString("atajos", valor.escribir()).apply()
        }

    private var leidosVisor: AtajosVisor? = null

    var atajosVisor: AtajosVisor
        get() = leidosVisor ?: AtajosVisor().leer(datos.getString("atajosVisor", null)).also { leidosVisor = it }
        set(valor) {
            leidosVisor = valor
            datos.edit().putString("atajosVisor", valor.escribir()).apply()
        }

    var preguntar: Preguntar
        get() = leer("preguntar", Preguntar.DEDO)
        set(valor) = guardar("preguntar", valor)

    /** El recuadro solo selecciona lo que encierra por completo. */
    var encerrar: Boolean
        get() = datos.getBoolean("encerrar", false)
        set(valor) = datos.edit().putBoolean("encerrar", valor).apply()

    /** Milisegundos con un archivo encima de una pestaña hasta que se abre. */
    var esperaPestana: Int
        get() = datos.getInt("esperaPestana", ESPERA_PESTANA)
        set(valor) = datos.edit().putInt("esperaPestana", valor).apply()
    const val ESPERA_PESTANA = 700

    private val ajustes = HashMap<Barra, Ajuste>()

    fun ajuste(barra: Barra): Ajuste = ajustes.getOrPut(barra) {
        val guardado = datos.getString("barra${barra.name}", null)
        // Hasta la 0.5.0 solo se podía elegir el lado de las pestañas.
        if (guardado == null && barra == Barra.PESTANAS) Ajuste(barra, leer("ladoPestanas", barra.lado)) else Ajuste.leer(barra, guardado)
    }

    fun ajustar(nuevo: Ajuste) {
        ajustes[nuevo.barra] = nuevo
        datos.edit().putString("barra${nuevo.barra.name}", nuevo.escribir()).apply()
    }

    /** Si se dejó abierto el panel de navegación; nulo si nunca se ha abierto ni cerrado a mano. */
    fun panelAbierto(estrecha: Boolean): Boolean? = clavePanel(estrecha).let { if (datos.contains(it)) datos.getBoolean(it, true) else null }

    fun ponerPanelAbierto(estrecha: Boolean, valor: Boolean) = datos.edit().putBoolean(clavePanel(estrecha), valor).apply()

    fun olvidarPanel() = datos.edit().remove(clavePanel(true)).remove(clavePanel(false)).apply()

    private fun clavePanel(estrecha: Boolean) = if (estrecha) "panelEstrecha" else "panelAncha"

    /** La vista doble, con una vista encima de la otra. Se recuerda aparte para las ventanas estrechas. */
    fun enPila(estrecha: Boolean) = datos.getBoolean(if (estrecha) "pilaEstrecha" else "pilaAncha", estrecha)

    fun ponerEnPila(estrecha: Boolean, valor: Boolean) =
        datos.edit().putBoolean(if (estrecha) "pilaEstrecha" else "pilaAncha", valor).apply()

    var alPulsarIcono: AlPulsarIcono
        get() = leer("alPulsarIcono", AlPulsarIcono.VENTANA)
        set(valor) = guardar("alPulsarIcono", valor)

    var pestanaNueva: AlAbrirNueva
        get() = leer("pestanaNueva", AlAbrirNueva.ARRANQUE)
        set(valor) = guardar("pestanaNueva", valor)

    var ventanaNueva: AlAbrirNueva
        get() = leer("ventanaNueva", AlAbrirNueva.MISMA)
        set(valor) = guardar("ventanaNueva", valor)

    var aparte: Aparte
        get() = leer("aparte", Aparte.PESTANA)
        set(valor) = guardar("aparte", valor)

    var arranque: Arranque
        // Hasta la 0.7.0 solo se elegía si volvían las pestañas; si no, se abría el almacenamiento interno.
        get() = leer("arranque", if (datos.getBoolean("recuperar", true)) Arranque.RECUPERAR else Arranque.ALMACENAMIENTO)
        set(valor) = guardar("arranque", valor)

    /** Al recuperar lo último, vuelven todas las pestañas y no solo la carpeta en la que se estaba. */
    var todasLasPestanas: Boolean
        get() = datos.getBoolean("todasLasPestanas", true)
        set(valor) = datos.edit().putBoolean("todasLasPestanas", valor).apply()

    /** La raíz del almacenamiento que se abre al empezar; nulo es el interno. */
    var almacen: String?
        get() = datos.getString("almacen", null)
        set(valor) = datos.edit().putString("almacen", valor).apply()

    /** Cuántos archivos guarda el historial; con 0, ninguno. */
    var maximoRecientes: Int
        get() = datos.getInt("maximoRecientes", Recientes.MAXIMO)
        set(valor) = datos.edit().putInt("maximoRecientes", valor).apply()

    /** También los archivos ocultos y lo que está dentro de carpetas ocultas. */
    /** El historial de búsquedas, una en cada línea. */
    var busquedas: List<String>
        get() = datos.getString("busquedas", null).orEmpty().split('\n').filter { it.isNotEmpty() }
        set(valor) = datos.edit().putString("busquedas", valor.joinToString("\n")).apply()

    /** Las miniaturas de lo que hay en los ZIP se guardan entre los datos de la aplicación. */
    var guardarMiniaturasZip: Boolean
        get() = datos.getBoolean("guardarMiniaturasZip", true)
        set(valor) = datos.edit().putBoolean("guardarMiniaturasZip", valor).apply()

    var guardarBusquedas: Boolean
        get() = datos.getBoolean("guardarBusquedas", true)
        set(valor) = datos.edit().putBoolean("guardarBusquedas", valor).apply()

    /** Lo que se mantiene en el dispositivo solo se descarga y se sube con una conexión sin límite de datos. */
    var soloWifi: Boolean
        get() = datos.getBoolean("soloWifi", true)
        set(valor) = datos.edit().putBoolean("soloWifi", valor).apply()

    var recientesOcultos: Boolean
        get() = datos.getBoolean("recientesOcultos", false)
        set(valor) = datos.edit().putBoolean("recientesOcultos", valor).apply()

    /** Cuántos se ven en la página de inicio. */
    var recientesEnInicio: Int
        get() = datos.getInt("recientesEnInicio", 6)
        set(valor) = datos.edit().putInt("recientesEnInicio", valor).apply()

    /** Las unidades que se ven abiertas en la página de inicio, si se ha añadido ese elemento. */
    var unidadesInicio: List<Favorito>
        get() = leerLugares("unidadesInicio") ?: listOf(MainActivity.interna.let { Favorito(it.id, "Interno") })
        set(valor) = guardarLugares("unidadesInicio", valor)

    /** Lo que ocupa cada una, en dp. */
    var altoUnidades: Int
        get() = datos.getInt("altoUnidades", 420)
        set(valor) = datos.edit().putInt("altoUnidades", valor).apply()

    private var aspectosLeidos: Map<String, Aspecto>? = null

    /** El color y el símbolo de las carpetas a las que se les ha cambiado. */
    var aspectos: Map<String, Aspecto>
        get() = aspectosLeidos ?: Aspecto.leerTodos(datos.getString("aspectos", null)).also { aspectosLeidos = it }
        set(valor) {
            aspectosLeidos = valor
            datos.edit().putString("aspectos", Aspecto.escribir(valor)).apply()
        }

    private var favoritosLeidos: List<Favorito>? = null

    var favoritos: List<Favorito>
        get() = favoritosLeidos ?: (leerLugares("favoritos") ?: Favoritos.normales).also { favoritosLeidos = it }
        set(valor) {
            favoritosLeidos = valor
            guardarLugares("favoritos", valor)
        }

    private fun guardarLugares(clave: String, valor: List<Favorito>) =
        datos.edit().putString(clave, JSONArray(valor.map { JSONArray(listOf(it.id, it.nombre)) }).toString()).apply()

    /** Null si no se ha guardado nada. */
    private fun leerLugares(clave: String): List<Favorito>? = runCatching {
        val guardados = JSONArray(datos.getString(clave, null)!!)
        (0 until guardados.length()).map(guardados::getJSONArray).map { Favorito(it.getString(0), it.getString(1)) }
    }.getOrNull()

    fun menu(tipo: TipoMenu): List<AccionMenu> {
        val guardado = tipo.leer(datos.getString("menu${tipo.name}", null))
        // Quien ya había cambiado su menú también tiene que encontrar lo que se ha añadido después.
        val nuevas = buildSet {
            if (!datos.getBoolean("menu${tipo.name}ConOcultos", false)) addAll(setOf(AccionMenu.OCULTAR, AccionMenu.VER_OCULTOS))
            if (!datos.getBoolean("menu${tipo.name}ConAbrirCon", false)) add(AccionMenu.ABRIR_CON)
            if (!datos.getBoolean("menu${tipo.name}ConZip", false)) addAll(setOf(AccionMenu.EXTRAER, AccionMenu.COMPRIMIR, AccionMenu.ASPECTO))
            if (!datos.getBoolean("menu${tipo.name}ConPantallaInicio", false)) add(AccionMenu.PANTALLA_INICIO)
            if (!datos.getBoolean("menu${tipo.name}ConImprimir", false)) add(AccionMenu.IMPRIMIR)
            if (!datos.getBoolean("menu${tipo.name}ConCola", false)) addAll(setOf(AccionMenu.REPRODUCIR_DESPUES, AccionMenu.A_LA_COLA))
            if (!datos.getBoolean("menu${tipo.name}ConEspacio", false)) add(AccionMenu.ESPACIO)
            if (!datos.getBoolean("menu${tipo.name}ConAcceso", false)) addAll(setOf(AccionMenu.ACCESO, AccionMenu.PEGAR_ACCESO))
        }
        return tipo.conNuevas(guardado, nuevas)
    }

    fun ponerMenu(tipo: TipoMenu, acciones: List<AccionMenu>) =
        datos.edit().putString("menu${tipo.name}", tipo.escribir(acciones))
            .putBoolean("menu${tipo.name}ConOcultos", true).putBoolean("menu${tipo.name}ConAbrirCon", true)
            .putBoolean("menu${tipo.name}ConZip", true).putBoolean("menu${tipo.name}ConPantallaInicio", true)
            .putBoolean("menu${tipo.name}ConImprimir", true).putBoolean("menu${tipo.name}ConCola", true)
            .putBoolean("menu${tipo.name}ConEspacio", true).putBoolean("menu${tipo.name}ConAcceso", true).apply()

    var abreImagenes: AbreCon
        get() = leer("abreImagenes", AbreCon.VISOR)
        set(valor) = guardar("abreImagenes", valor)
    var abreZip: AbreZip
        get() = leer("abreZip", AbreZip.CARPETA)
        set(valor) = guardar("abreZip", valor)
    var abreVideos: AbreCon
        get() = leer("abreVideos", AbreCon.VISOR)
        set(valor) = guardar("abreVideos", valor)

    var abreAudio: AbreCon
        get() = leer("abreAudio", AbreCon.VISOR)
        set(valor) = guardar("abreAudio", valor)

    /** Al abrir una canción, detrás van las demás de su carpeta. */
    var audioCarpeta: Boolean
        get() = datos.getBoolean("audioCarpeta", true)
        set(valor) = datos.edit().putBoolean("audioCarpeta", valor).apply()

    /** Al cerrar el reproductor, la música no se para. */
    var audioSigue: Boolean
        get() = datos.getBoolean("audioSigue", true)
        set(valor) = datos.edit().putBoolean("audioSigue", valor).apply()
    var audioAleatorio: Boolean
        get() = datos.getBoolean("audioAleatorio", false)
        set(valor) = datos.edit().putBoolean("audioAleatorio", valor).apply()
    var ecualizador: Boolean
        get() = datos.getBoolean("ecualizador", false)
        set(valor) = datos.edit().putBoolean("ecualizador", valor).apply()
    var ecualizacion: Ecualizacion
        get() = leer("ecualizacion", Ecualizacion.PLANA)
        set(valor) = guardar("ecualizacion", valor)
    var curvaPropia: Curva
        get() = Curva.leer(datos.getString("curvaPropia", null))
        set(valor) = datos.edit().putString("curvaPropia", valor.escribir()).apply()

    /** De 0 a 1000. */
    var refuerzoGraves: Int
        get() = datos.getInt("refuerzoGraves", 0).coerceIn(0, 1000)
        set(valor) = datos.edit().putInt("refuerzoGraves", valor).apply()
    var audioRepetir: Repetir
        get() = leer("audioRepetir", Repetir.NO)
        set(valor) = guardar("audioRepetir", valor)

    /** El visor se abre en otra ventana, para seguir con los archivos mientras tanto. */
    var visorAparte: Boolean
        get() = datos.getBoolean("visorAparte", false)
        set(valor) = datos.edit().putBoolean("visorAparte", valor).apply()

    /** Segundos que avanza o retrocede un vídeo con un doble toque; con 0, nada. */
    var saltoVideo: Int
        get() = datos.getInt("saltoVideo", SALTO_VIDEO)
        set(valor) = datos.edit().putInt("saltoVideo", valor).apply()
    const val SALTO_VIDEO = 10

    var botonesVisor: List<BotonVisor>
        get() = BotonVisor.leer(datos.getString("botonesVisor", null))
        set(valor) = datos.edit().putString("botonesVisor", BotonVisor.escribir(valor)).apply()

    /** En dp, los iconos del visor y la barra que los lleva. */
    var iconosVisor: Int
        get() = datos.getInt("iconosVisor", ICONOS_VISOR).coerceIn(16, 64)
        set(valor) = datos.edit().putInt("iconosVisor", valor).apply()
    var barraVisor: Int
        get() = datos.getInt("barraVisor", BARRA_VISOR).coerceIn(36, 96)
        set(valor) = datos.edit().putInt("barraVisor", valor).apply()
    const val ICONOS_VISOR = 24
    const val BARRA_VISOR = 48

    var dobleVideo: DobleVisor
        get() = leer("dobleVideo", DobleVisor.SALTAR)
        set(valor) = guardar("dobleVideo", valor)
    var dobleFoto: DobleVisor
        get() = leer("dobleFoto", DobleVisor.AMPLIAR)
        set(valor) = guardar("dobleFoto", valor)
    var mantenerVisor: MantenerVisor
        get() = leer("mantenerVisor", MantenerVisor.AMPLIAR)
        set(valor) = guardar("mantenerVisor", valor)

    /** Deslizar a los lados en un vídeo lo avanza; si no, pasa a otro archivo, como en las fotos. */
    var deslizarAvanza: Boolean
        get() = datos.getBoolean("deslizarAvanza", true)
        set(valor) = datos.edit().putBoolean("deslizarAvanza", valor).apply()

    /** Un toque en los bordes pasa a otro archivo. */
    var bordesPasan: Boolean
        get() = datos.getBoolean("bordesPasan", true)
        set(valor) = datos.edit().putBoolean("bordesPasan", valor).apply()

    /** Al acabar un vídeo empieza el siguiente de la carpeta. */
    var videoSiguiente: Boolean
        get() = datos.getBoolean("videoSiguiente", false)
        set(valor) = datos.edit().putBoolean("videoSiguiente", valor).apply()

    /** Lo que se ve en el visor también pasa a Recientes. */
    var visorEnRecientes: Boolean
        get() = datos.getBoolean("visorEnRecientes", true)
        set(valor) = datos.edit().putBoolean("visorEnRecientes", valor).apply()

    /** Las carpetas en las que se eligió y se guardó por última vez desde otra aplicación. */
    var ultimaAlElegir: Favorito?
        get() = leerLugares("ultimaAlElegir")?.firstOrNull()
        set(valor) = guardarLugares("ultimaAlElegir", listOfNotNull(valor))
    var ultimaAlGuardar: Favorito?
        get() = leerLugares("ultimaAlGuardar")?.firstOrNull()
        set(valor) = guardarLugares("ultimaAlGuardar", listOfNotNull(valor))

    var sesion: String?
        get() = datos.getString("sesion", null)
        set(valor) = datos.edit().putString("sesion", valor).apply()

    // ---- Guardar y restaurar ----

    fun respaldo() = Respaldo.escribir(datos.all)

    /** Cambia todas las opciones por [nuevas]. Si alguna no se entiende, se queda todo como estaba. */
    @Throws(IOException::class)
    fun restaurar(nuevas: Map<String, Any>) {
        val anteriores = datos.all.filterKeys { it !in Respaldo.DEL_MOMENTO }
        sustituir(nuevas)
        try {
            comprobar()
        } catch (e: RuntimeException) {
            sustituir(anteriores)
            throw IOException("tiene opciones que esta versión no entiende", e)
        }
    }

    private fun sustituir(nuevas: Map<String, Any?>) {
        val cambio = datos.edit()
        datos.all.keys.filter { it !in Respaldo.DEL_MOMENTO }.forEach(cambio::remove)
        nuevas.forEach { (clave, valor) ->
            when (valor) {
                is String -> cambio.putString(clave, valor)
                is Boolean -> cambio.putBoolean(clave, valor)
                is Int -> cambio.putInt(clave, valor)
            }
        }
        cambio.apply()
        gestos.clear()
        ajustes.clear()
        leidos = null
        favoritosLeidos = null
        aspectosLeidos = null
        formasLeidas = null
        temasLeidos = null
    }

    /** Una opción guardada con otro tipo cerraría la aplicación al leerla: se leen todas. */
    private fun comprobar() {
        listOf(
            tema, vista, orden, formaPorCarpeta, formas, ocultos, extensiones, opcionesFijas, sitioOpciones, atajos, atajosVisor, preguntar, encerrar, esperaPestana, alPulsarIcono,
            pestanaNueva, ventanaNueva, aparte, arranque, todasLasPestanas, almacen, maximoRecientes, recientesOcultos, guardarBusquedas, guardarMiniaturasZip, soloWifi, recientesEnInicio,
            unidadesInicio, altoUnidades, favoritos, aspectos, abreImagenes, abreVideos, abreZip, visorAparte, saltoVideo, videoSiguiente, visorEnRecientes,
            temasPropios, botonesVisor, iconosVisor, barraVisor, dobleVideo, dobleFoto, mantenerVisor, deslizarAvanza, bordesPasan,
            abreAudio, audioCarpeta, audioSigue, audioAleatorio, audioRepetir, ecualizador, ecualizacion, curvaPropia, refuerzoGraves,
        )
        Barra.entries.forEach(::ajuste)
        Puntero.entries.forEach(::gestos)
        TipoMenu.entries.forEach(::menu)
        for (estrecha in listOf(false, true)) {
            temaElegido(estrecha)
            panelAbierto(estrecha)
            enPila(estrecha)
        }
    }

    private inline fun <reified T : Enum<T>> leer(clave: String, defecto: T): T =
        enumValues<T>().firstOrNull { it.name == datos.getString(clave, null) } ?: defecto

    private fun guardar(clave: String, valor: Enum<*>) = datos.edit().putString(clave, valor.name).apply()
}
