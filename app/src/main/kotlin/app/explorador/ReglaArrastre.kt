package app.explorador

enum class Accion { COPIAR, MOVER, PREGUNTAR }

/**
 * Regla de Windows (requisito 5): Ctrl copia, Mayús mueve; sin teclas, se mueve dentro de la
 * misma unidad y se copia entre unidades distintas. Con el dedo o el S Pen se pregunta al soltar,
 * salvo que haya una tecla pulsada.
 */
fun decidirAccion(ctrl: Boolean, mayus: Boolean, mismaUnidad: Boolean, conDedo: Boolean): Accion =
    when {
        ctrl && !mayus -> Accion.COPIAR
        mayus && !ctrl -> Accion.MOVER
        conDedo -> Accion.PREGUNTAR
        mismaUnidad -> Accion.MOVER
        else -> Accion.COPIAR
    }
