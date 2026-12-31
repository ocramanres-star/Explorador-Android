package app.explorador

import android.app.ActivityManager
import android.content.Context
import android.text.format.Formatter
import app.explorador.mega.Mega
import app.explorador.nube.Cuentas
import app.explorador.nube.Nubes
import app.explorador.nube.SinConexion
import app.explorador.red.Redes

/**
 * Todo lo que guarda la aplicación y se puede borrar. Lo que es [cache] sirve para ir más rápido o para recordar lo que se ha
 * hecho: se borra sin perder ningún archivo, ninguna opción ni ninguna cuenta. Con lo demás sí se pierde algo.
 */
enum class Guardado(val titulo: String, val alBorrar: String, val cache: Boolean = true) {
    MINIATURAS("Miniaturas", "Se vuelven a hacer al ver cada carpeta o cada ZIP."),
    COPIAS("Copias de archivos de la nube y de los ZIP", "Se descargan o se extraen otra vez al abrirlos. Si otra aplicación tiene uno abierto, puede dejar de verlo."),
    RECIENTES("Historial de recientes", "Los archivos no se borran."),
    BUSQUEDAS("Historial de búsquedas", "Deja de salir debajo de donde se escribe al buscar."),
    FORMAS("Vista y orden de cada carpeta", "Todas vuelven a la vista y al orden generales."),
    ULTIMAS("Últimas carpetas al adjuntar y al guardar", "Son las que se abren cuando otra aplicación te pide un archivo o te da uno."),
    REGISTRO("Registro de pruebas", "Es lo que sale en el informe del apartado «Pruebas»."),
    SIN_CONEXION(
        "Archivos disponibles sin conexión", "Dejan de estar en este dispositivo y siguen en la nube. Los que tengan cambios sin subir se quedan hasta que se suban.",
        cache = false,
    ),
    PENDIENTES("Copias sin terminar", "Ya no se podrán reintentar. Los archivos originales no se tocan.", cache = false),
    PAPELERA(
        "Papelera", "Los archivos que hay en la papelera de este dispositivo, y en la de las tarjetas que estén puestas, se borran para siempre. " +
            "No se podrán recuperar. Las papeleras de las nubes no se tocan.", cache = false,
    ),
    CUENTAS(
        "Cuentas y servidores", "Se cierra la sesión de MEGA, de Google Drive y de las demás nubes y se olvidan los servidores de la red, con sus contraseñas. " +
            "Tus archivos siguen en su sitio, pero dejan de estar disponibles sin conexión. Las copias en marcha con ellos se interrumpen.", cache = false,
    ),
    OPCIONES(
        "Opciones", "Vuelven a ser las del principio: la interfaz, los controles, los menús, los temas, los favoritos y el aspecto de las carpetas. " +
            "Si quieres conservarlas, guárdalas antes en un archivo, en «Guardar y restaurar las opciones».", cache = false,
    );

    /** Cuánto hay, para enseñarlo. Lee el disco: nunca desde el hilo principal. */
    fun cuanto(contexto: Context): String {
        fun bytes(cuantos: Long) = if (cuantos == 0L) NADA else Formatter.formatFileSize(contexto, cuantos)
        fun cosas(cuantas: Int, una: String, varias: String) = when (cuantas) { 0 -> NADA; 1 -> "1 $una"; else -> "$cuantas $varias" }
        return when (this) {
            MINIATURAS -> bytes(Miniaturas.ocupan())
            COPIAS -> bytes(CopiaTemporal.ocupan(contexto) + Cuentas.ocupanConvertidos())
            RECIENTES -> cosas(Recientes.lista.size, "archivo", "archivos")
            BUSQUEDAS -> cosas(Opciones.busquedas.size, "búsqueda", "búsquedas")
            FORMAS -> cosas(Opciones.formas.size, "carpeta", "carpetas")
            ULTIMAS -> cosas(listOfNotNull(Opciones.ultimaAlElegir, Opciones.ultimaAlGuardar).size, "carpeta", "carpetas")
            REGISTRO -> cosas(Pruebas.cuantas(contexto), "prueba", "pruebas")
            SIN_CONEXION -> bytes(SinConexion.ocupan())
            PENDIENTES -> cosas(Pendientes.lista.size, "copia", "copias")
            PAPELERA -> {
                val papeleras = Unidades.locales(contexto).map { it.papelera }
                val dentro = papeleras.sumOf { it.listar().size }
                if (dentro == 0) NADA else "${Operaciones.contar(dentro)}, ${bytes(papeleras.sumOf(Papelera::ocupa))}"
            }
            CUENTAS -> listOfNotNull(
                "MEGA".takeIf { Mega.estado !is Mega.Estado.Desconectada }, "Google Drive".takeIf { Cuentas.correoDrive != null },
            ).plus(Nubes.todas.map { it.nombre }).plus(Redes.unidades.map { it.nombre }).joinToString().ifEmpty { NADA }
            OPCIONES -> "La interfaz, los controles, los temas y los favoritos"
        }
    }

    /** Desde el hilo principal. Lo que tarda se hace aparte. Al terminar, [alAcabar] recibe qué ha fallado, o null. */
    fun borrar(contexto: Context, alAcabar: (String?) -> Unit) {
        when (this) {
            MINIATURAS -> return Miniaturas.borrarTodas { alAcabar(null) }
            COPIAS -> {
                val app = contexto.applicationContext
                MainActivity.lector.execute {
                    CopiaTemporal.borrar(app)
                    Cuentas.borrarConvertidos()
                    contexto.mainExecutor.execute { alAcabar(null) }
                }
                return
            }
            RECIENTES -> MainActivity.ponerRecientes(emptyList())
            BUSQUEDAS -> Opciones.busquedas = emptyList()
            FORMAS -> {
                Opciones.formas = emptyMap()
                MainActivity.formasHanCambiado()
            }
            ULTIMAS -> {
                Opciones.ultimaAlElegir = null
                Opciones.ultimaAlGuardar = null
            }
            REGISTRO -> Pruebas.reiniciar(contexto)
            SIN_CONEXION -> return SinConexion.borrarTodo { quedan ->
                alAcabar(if (quedan == 0) null else "${Operaciones.contar(quedan)} con cambios sin subir")
            }
            PENDIENTES -> Pendientes.quitar(Pendientes.lista)
            PAPELERA -> {
                val locales = Unidades.locales(contexto)
                MainActivity.lector.execute {
                    val fallo = runCatching { locales.forEach { it.papelera.vaciar() } }.exceptionOrNull()
                    contexto.mainExecutor.execute {
                        MainActivity.refrescarTodas()
                        alAcabar(fallo?.let(::motivo))
                    }
                }
                return
            }
            CUENTAS -> salirDeTodas()
            OPCIONES -> {
                Opciones.restaurar(emptyMap())
                MainActivity.rehacerTodas(contexto)
            }
        }
        alAcabar(null)
    }

    companion object {
        const val NADA = "Nada guardado"

        val deCache get() = entries.filter { it.cache }

        /** Solo la caché: lo demás se borra de uno en uno, o al restaurar de fábrica. */
        fun borrarCache(contexto: Context, alAcabar: (String?) -> Unit) {
            var quedan = deCache.size
            deCache.forEach { cual -> cual.borrar(contexto) { if (--quedan == 0) alAcabar(null) } }
        }

        private fun salirDeTodas() {
            if (Mega.estado !is Mega.Estado.Desconectada) Mega.salir()
            if (Cuentas.correoDrive != null) Cuentas.quitarDrive()
            Nubes.todas.toList().forEach(Nubes::quitar)
            Redes.unidades.toList().forEach(Redes::quitar)
        }

        /**
         * Deja la aplicación como recién instalada. Si todo va bien, Android la cierra y no se llega a avisar: [alFallar] solo
         * se llama si no se ha podido. Con copias en marcha no se debe pedir.
         */
        fun restaurarDeFabrica(contexto: Context, alFallar: (String) -> Unit) {
            val app = contexto.applicationContext
            val locales = Unidades.locales(app)
            MainActivity.lector.execute {
                // Primero, lo que Android no borra: está en el almacenamiento, no entre los datos de la aplicación.
                val fallo = runCatching { locales.forEach { it.papelera.quitarDelTodo() } }.exceptionOrNull()
                if (fallo != null) return@execute app.mainExecutor.execute { alFallar("No se ha podido vaciar la papelera: ${motivo(fallo)}") }
                val conSesion = Mega.estado !is Mega.Estado.Desconectada || Cuentas.correoDrive != null
                app.mainExecutor.execute(::salirDeTodas)
                // MEGA y Google tienen que enterarse de que se cierra la sesión antes de que se cierre la aplicación.
                if (conSesion) Thread.sleep(3000)
                app.mainExecutor.execute {
                    if (!app.getSystemService(ActivityManager::class.java).clearApplicationUserData()) alFallar("Android no ha dejado borrar los datos de la aplicación")
                }
            }
        }
    }
}
