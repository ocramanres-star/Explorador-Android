package app.explorador

import android.content.Context
import android.content.SharedPreferences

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

    var vista: Vista
        get() = leer("vista", Vista.DETALLES)
        set(valor) = guardar("vista", valor)

    var orden: Orden
        get() = Orden(leer("criterio", Criterio.NOMBRE), datos.getBoolean("descendente", false))
        set(valor) {
            guardar("criterio", valor.criterio)
            datos.edit().putBoolean("descendente", valor.descendente).apply()
        }

    var ocultos: Boolean
        get() = datos.getBoolean("ocultos", false)
        set(valor) = datos.edit().putBoolean("ocultos", valor).apply()

    var extensiones: Boolean
        get() = datos.getBoolean("extensiones", true)
        set(valor) = datos.edit().putBoolean("extensiones", valor).apply()

    var ladoPestanas: Lado
        get() = leer("ladoPestanas", Lado.ARRIBA)
        set(valor) = guardar("ladoPestanas", valor)

    var aparte: Aparte
        get() = leer("aparte", Aparte.PESTANA)
        set(valor) = guardar("aparte", valor)

    /** Al abrir la app sin ninguna otra ventana, vuelven las pestañas de la última. */
    var recuperar: Boolean
        get() = datos.getBoolean("recuperar", true)
        set(valor) = datos.edit().putBoolean("recuperar", valor).apply()

    var sesion: String?
        get() = datos.getString("sesion", null)
        set(valor) = datos.edit().putString("sesion", valor).apply()

    private inline fun <reified T : Enum<T>> leer(clave: String, defecto: T): T =
        enumValues<T>().firstOrNull { it.name == datos.getString(clave, null) } ?: defecto

    private fun guardar(clave: String, valor: Enum<*>) = datos.edit().putString(clave, valor.name).apply()
}
