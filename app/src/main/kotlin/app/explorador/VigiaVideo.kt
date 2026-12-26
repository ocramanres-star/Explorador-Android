package app.explorador

/**
 * Descubre los vídeos que se quedan parados sin que el códec dé ningún error: pasa con algunos que el dispositivo
 * dice que admite y de los que solo enseña la primera imagen.
 */
class VigiaVideo {
    private var ultima = -1L
    private var quietoDesde = 0L
    private var enMarchaDesde = -1L

    /**
     * Se llama cada poco. [enviadas] son las imágenes que se han dado al códec y [vistas], las que ha enseñado.
     * Devuelve verdadero si el vídeo se ha quedado parado.
     */
    fun revisar(ahora: Long, enMarcha: Boolean, posicion: Long, enviadas: Int, vistas: Int): Boolean {
        if (!enMarcha) {
            enMarchaDesde = -1
            return false
        }
        if (enMarchaDesde < 0) {
            enMarchaDesde = ahora
            quietoDesde = ahora
            ultima = posicion
        }
        if (posicion != ultima) {
            ultima = posicion
            quietoDesde = ahora
        }
        // Un vídeo con una sola imagen y sonido es normal: solo cuenta si al códec le han llegado más.
        val sinImagenes = vistas <= 1 && enviadas >= MUCHAS && ahora - enMarchaDesde >= ESPERA
        return sinImagenes || ahora - quietoDesde >= ESPERA
    }

    companion object {
        const val CADA = 1000L
        const val ESPERA = 6000L
        private const val MUCHAS = 12
    }
}
