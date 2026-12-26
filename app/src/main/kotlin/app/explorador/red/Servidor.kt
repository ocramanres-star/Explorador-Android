package app.explorador.red

/** Un ordenador o un disco de la red local, con carpetas compartidas como las de Windows. */
data class Servidor(
    val clave: String,
    val nombre: String,
    val direccion: String,
    /** Solo esta carpeta compartida. Vacía para verlas todas. */
    val compartida: String = "",
    /** Vacío para entrar como invitado. Puede llevar delante el dominio, como «OFICINA\ana». */
    val usuario: String = "",
) {
    val prefijo get() = "$PREFIJO$clave/"

    fun escribir() = listOf(clave, nombre, direccion, compartida, usuario).joinToString("\t")

    companion object {
        const val PREFIJO = "smb:"

        fun leer(linea: String): Servidor? {
            val campos = linea.split('\t')
            if (campos.size != 5 || campos[0].isEmpty() || campos[2].isEmpty()) return null
            return Servidor(campos[0], campos[1], campos[2], campos[3], campos[4])
        }

        /** Entiende «nas», «192.168.1.20:4450», «\\nas\fotos» y «smb://nas/fotos». Null si no hay ninguna dirección. */
        fun direccion(escrita: String): Pair<String, String>? {
            val partes = escrita.trim().replace('\\', '/').removePrefix("smb:").split('/').filter { it.isNotBlank() }
            val servidor = partes.firstOrNull()?.trim() ?: return null
            if (servidor.any(Char::isWhitespace)) return null
            return servidor to partes.getOrElse(1) { "" }.trim()
        }

        /** Separa el puerto, si se ha escrito. Una dirección IPv6 lleva muchos «:» y va entre corchetes para ponerlo. */
        fun puerto(direccion: String): Pair<String, Int> {
            val corchete = direccion.startsWith("[")
            val corte = direccion.lastIndexOf(':')
            val conPuerto = if (corchete) corte > direccion.indexOf(']') else corte > 0 && direccion.indexOf(':') == corte
            val sitio = (if (conPuerto) direccion.substring(0, corte) else direccion).removeSurrounding("[", "]")
            return sitio to ((if (conPuerto) direccion.substring(corte + 1).toIntOrNull() else null) ?: NORMAL)
        }

        private const val NORMAL = 445
    }
}
