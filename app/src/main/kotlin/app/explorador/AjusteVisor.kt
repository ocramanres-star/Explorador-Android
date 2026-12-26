package app.explorador

/** Lo que se puede poner en la barra de abajo del visor. */
enum class BotonVisor(val titulo: String, val soloVideo: Boolean = true) {
    BUCLE("Repetir en bucle"),
    SEGUIR("Seguir con el siguiente vídeo"),
    VELOCIDAD("Velocidad"),
    ANTERIOR("Anterior", soloVideo = false),
    RETROCEDER("Retroceder unos segundos"),
    MARCHA("Reproducir y pausa"),
    AVANZAR("Avanzar unos segundos"),
    SIGUIENTE("Siguiente", soloVideo = false),
    SONIDO("Quitar el sonido"),
    VOLUMEN("Volumen, si hay sitio");

    companion object {
        val normales = listOf(BUCLE, SEGUIR, VELOCIDAD, ANTERIOR, MARCHA, SIGUIENTE, SONIDO, VOLUMEN)

        fun escribir(botones: List<BotonVisor>) = botones.joinToString(",") { it.name }

        /** Nulo si no se ha cambiado nada. Los que no se conozcan, de una versión más nueva, no cuentan. */
        fun leer(texto: String?) = texto?.split(',')?.mapNotNull { nombre -> entries.firstOrNull { it.name == nombre } }?.distinct() ?: normales
    }
}

/** Dos toques seguidos con el dedo o con el lápiz. */
enum class DobleVisor(val titulo: String) { SALTAR("Avanza o retrocede, según el lado"), AMPLIAR("Acerca o vuelve a verlo entero"), PAUSA("Lo para o lo sigue"), NADA("Nada") }

/** Dejar el dedo quieto y después moverlo sin levantarlo. */
enum class MantenerVisor(val titulo: String) {
    AMPLIAR("Al moverlo, hacia arriba acerca y hacia abajo aleja"), RAPIDO("Los vídeos van al doble de velocidad hasta que se levanta"), NADA("Nada")
}

object Velocidades {
    val todas = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f)

    fun nombre(velocidad: Float) = (if (velocidad % 1 == 0f) "${velocidad.toInt()}" else "$velocidad".replace('.', ',')) + "×"
}
