package app.explorador

import android.content.Context
import android.text.format.Formatter
import app.explorador.nube.Cuentas

/**
 * Lo que la aplicación guarda para ir más rápido o para recordar lo que se ha hecho, y que se puede borrar sin perder
 * ningún archivo, ninguna opción ni ninguna cuenta.
 */
enum class Guardado(val titulo: String, val alBorrar: String) {
    MINIATURAS("Miniaturas", "Se vuelven a hacer al ver cada carpeta o cada ZIP."),
    COPIAS("Copias de archivos de la nube y de los ZIP", "Se descargan o se extraen otra vez al abrirlos. Si otra aplicación tiene uno abierto, puede dejar de verlo."),
    RECIENTES("Historial de recientes", "Los archivos no se borran."),
    BUSQUEDAS("Historial de búsquedas", "Deja de salir debajo de donde se escribe al buscar."),
    FORMAS("Vista y orden de cada carpeta", "Todas vuelven a la vista y al orden generales."),
    ULTIMAS("Últimas carpetas al adjuntar y al guardar", "Son las que se abren cuando otra aplicación te pide un archivo o te da uno.");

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
        }
    }

    /** Desde el hilo principal. Lo que tarda se hace aparte, y [alAcabar] llega cuando ya no queda nada. */
    fun borrar(contexto: Context, alAcabar: () -> Unit) {
        when (this) {
            MINIATURAS -> return Miniaturas.borrarTodas(alAcabar)
            COPIAS -> {
                val app = contexto.applicationContext
                MainActivity.lector.execute {
                    CopiaTemporal.borrar(app)
                    Cuentas.borrarConvertidos()
                    contexto.mainExecutor.execute(alAcabar)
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
        }
        alAcabar()
    }

    companion object {
        const val NADA = "Nada guardado"

        fun borrarTodo(contexto: Context, alAcabar: () -> Unit) {
            var quedan = entries.size
            entries.forEach { cual -> cual.borrar(contexto) { if (--quedan == 0) alAcabar() } }
        }
    }
}
