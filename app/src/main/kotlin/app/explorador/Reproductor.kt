package app.explorador

import android.view.TextureView
import java.io.File

/** Lo que el visor necesita de un reproductor de vídeo. Para cambiar de motor basta con escribir otro. */
interface Reproductor {
    /** Avisos, siempre en el hilo principal. */
    interface Oyente {
        fun alMedir(ancho: Int, alto: Int)

        /** Ha empezado, se ha parado o ya se sabe cuánto dura. */
        fun alCambiarMarcha()
        fun alAcabar()

        /** El dispositivo no puede con el vídeo o, si solo es [elSonido], se ve pero no se oye. */
        fun alFallar(elSonido: Boolean)
    }

    /** Si está en marcha o lo estará en cuanto pueda. */
    var enMarcha: Boolean
    var enSilencio: Boolean

    /** 1 es la normal. El tono del sonido no cambia. */
    var velocidad: Float

    /** Al acabar vuelve a empezar, y entonces no avisa de que ha acabado. */
    var enBucle: Boolean

    /** En milisegundos; la duración es 0 mientras no se sabe. */
    val posicion: Long
    val duracion: Long
    val acabado: Boolean

    fun abrir(archivo: File, pantalla: TextureView, desde: Long, enMarcha: Boolean)

    /** Si no hace falta que sea [exacto], salta al punto cercano que antes se pueda enseñar. */
    fun ir(posicion: Long, exacto: Boolean = true)

    fun cerrar()

    /** Después no se puede volver a usar. */
    fun soltar()
}
