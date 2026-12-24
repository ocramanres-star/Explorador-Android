package app.explorador

import org.json.JSONArray
import org.json.JSONObject

/** Guarda las vistas y las pestañas de una ventana como texto, para recuperarlas o pasarlas a otra. */
object Sesion {
    private const val MAXIMO_HISTORIAL = 20

    fun escribir(distribucion: Distribucion): String = JSONObject()
        .put("foco", distribucion.grupos.indexOf(distribucion.actual))
        .put("vistas", JSONArray(distribucion.grupos.map { grupo ->
            JSONObject()
                .put("activa", grupo.pestanas.indexOf(grupo.activa))
                .put("pestanas", JSONArray(grupo.pestanas.map(::pestana)))
        }))
        .toString()

    fun escribir(pestana: Pestana) = escribir(Distribucion(listOf(Grupo(listOf(pestana)))))

    /** Null si el texto no sirve: es mejor empezar de cero que no abrir la ventana. */
    fun leer(texto: String?): Distribucion? = runCatching {
        val raiz = JSONObject(texto!!)
        val grupos = raiz.getJSONArray("vistas").objetos().take(2).map { grupo ->
            Grupo(grupo.getJSONArray("pestanas").objetos().map(::pestana), grupo.getInt("activa"))
        }
        Distribucion(grupos, raiz.getInt("foco"))
    }.getOrNull()

    private fun pestana(p: Pestana) = JSONObject()
        .put("carpeta", carpeta(p.carpeta))
        .put("atras", JSONArray(p.historial.atras.takeLast(MAXIMO_HISTORIAL).map(::carpeta)))
        .put("adelante", JSONArray(p.historial.adelante.takeLast(MAXIMO_HISTORIAL).map(::carpeta)))
        .put("vista", p.vista.name)
        .put("criterio", p.orden.criterio.name)
        .put("descendente", p.orden.descendente)

    private fun pestana(o: JSONObject) = Pestana(
        carpeta(o.getJSONObject("carpeta")),
        Historial(o.getJSONArray("atras").objetos().map(::carpeta), o.getJSONArray("adelante").objetos().map(::carpeta)),
        Vista.valueOf(o.getString("vista")),
        Orden(Criterio.valueOf(o.getString("criterio")), o.getBoolean("descendente")),
    )

    private fun carpeta(e: Elemento) = JSONObject().put("id", e.id).put("nombre", e.nombre)

    /** Los demás datos se completan al leer la carpeta. */
    private fun carpeta(o: JSONObject) = Elemento(o.getString("id"), o.getString("nombre"), esCarpeta = true)

    private fun JSONArray.objetos() = (0 until length()).map(::getJSONObject)
}
