package app.explorador.nube

import app.explorador.Borrado
import app.explorador.ComoCopia
import app.explorador.Contenido
import app.explorador.Control
import app.explorador.Elemento
import app.explorador.UnidadLocal
import app.explorador.UnidadNube
import app.explorador.Traslado
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** Lo que se mantiene en el dispositivo, con una nube de mentira. */
class CopiasTest {
    @get:Rule val temporal = TemporaryFolder()

    private val nube = NubeDePrueba()
    private lateinit var copias: Copias
    private lateinit var unidad: UnidadConCopias

    private val control = object : Control {
        override val cancelado get() = false
        override fun avance(bytes: Long) = Unit
    }

    @Before fun preparar() {
        copias = Copias(File(temporal.root, "copias"))
        unidad = UnidadConCopias(nube, { copias }, { nube.conexion })
        nube.poner("viaje", null)
        nube.poner("a", "hola", "viaje", "a.txt")
        nube.poner("dentro", null, "viaje")
        nube.poner("b", "adiós", "dentro", "b.txt")
        nube.poner("suelto", "otro", nombre = "c.txt")
    }

    private fun repasar(): Repaso.Hecho {
        val repaso = Repaso(nube, copias)
        repaso.mirar()
        return repaso.transferir(control) { _, _ -> }.also { assertEquals(emptyList<Any>(), it.fallos) }
    }

    private fun elemento(id: String) = unidad.elemento("n:$id")!!
    private fun texto(id: String) = copias.paraUsar(elemento(id))?.readText()
    private fun estado(id: String) = copias.estado("n:$id")
    private fun nombres(id: String) = unidad.listar(elemento(id)).map { it.nombre }.toSet()

    private fun escribir(id: String, texto: String) {
        copias.paraUsar(elemento(id))!!.apply {
            writeText(texto)
            setLastModified(5_000_000)
        }
        copias.revisar()
    }

    @Test fun siElIdentificadorEsLaRutaLoGuardadoSigueALaCarpeta() {
        nube.poner("Fotos", null)
        nube.poner("Fotos/a", "hola", "Fotos", "a")
        nube.poner("Fotos 2", null)
        copias.mantener(elemento("Fotos"))
        copias.mantener(elemento("Fotos 2"))
        repasar()
        copias.seHaMovido("n:Fotos", "n:Viajes")
        assertFalse(copias.conoce("n:Fotos") || copias.conoce("n:Fotos/a"))
        assertTrue("La que empieza igual no se toca", copias.mantiene("n:Fotos 2"))
        assertEquals(EstadoNube.AQUI, estado("Viajes"))
        assertEquals("a", copias.listar("n:Viajes").single().nombre)
        assertEquals("hola", copias.paraUsar(copias.elemento("n:Viajes/a")!!)?.readText())
    }

    @Test fun unaCarpetaSeVeYSeAbreSinConexion() {
        copias.mantener(elemento("viaje"))
        assertEquals(EstadoNube.PENDIENTE, estado("viaje"))
        repasar()
        assertEquals(EstadoNube.AQUI, estado("viaje"))
        assertEquals(EstadoNube.AQUI, estado("b"))
        assertEquals(EstadoNube.NUBE, estado("suelto"))
        nube.conexion = false
        assertEquals("Solo lo que lleva a lo guardado", setOf("viaje"), unidad.listar(nube.raiz).map { it.nombre }.toSet())
        assertEquals(setOf("a.txt", "dentro"), nombres("viaje"))
        assertEquals("adiós", texto("b"))
        assertEquals(nube.raiz, unidad.padre(elemento("viaje")))
        assertThrows(IOException::class.java) { unidad.elemento("n:suelto") }
    }

    @Test fun sinConexionTambienSeCopiaALaTablet() {
        copias.mantener(elemento("viaje"))
        repasar()
        nube.conexion = false
        val tablet = temporal.newFolder("tablet")
        val local = UnidadLocal("Interno", tablet, extraible = false)
        val resultado = Traslado().transferir(listOf(elemento("viaje")), unidad, local.raiz, local, mover = false)
        assertEquals(emptyList<String>(), resultado.fallos.map { it.toString() })
        assertEquals("adiós", File(tablet, "viaje/dentro/b.txt").readText())
    }

    @Test fun loAnotadoSobreviveAlCerrar() {
        copias.mantener(elemento("viaje"))
        repasar()
        copias.estaAlDia(1234)
        copias.guardarIndice()
        copias = Copias(File(temporal.root, "copias"))
        assertEquals(1234L, copias.ultimaVez)
        nube.conexion = false
        assertEquals(EstadoNube.AQUI, estado("viaje"))
        assertEquals("hola", texto("a"))
        assertEquals(0 to 0, copias.faltan())
    }

    @Test fun sigueLosCambiosDeLaNube() {
        copias.mantener(elemento("viaje"))
        repasar()
        nube.poner("a", "hola a todos", "viaje", "nuevo.txt", fecha = 9_000_000)
        nube.poner("d", "más", "dentro", "d.txt")
        nube.quitar("b")
        repasar()
        assertEquals("hola a todos", texto("a"))
        assertEquals("más", texto("d"))
        assertNull(copias.elemento("n:b"))
        assertEquals(EstadoNube.AQUI, estado("viaje"))
        assertEquals(15L + 1, copias.ocupaTodo())
        assertEquals("nuevo.txt", copias.paraUsar(elemento("a"))!!.name)
    }

    @Test fun siCambiaElIdentificadorSigueSiendoElMismo() {
        copias.mantener(elemento("a"))
        copias.mantener(elemento("dentro"))
        repasar()
        nube.versionNueva("a", "a2", "otra versión")
        nube.versionNueva("b", "b2", "otra b")
        repasar()
        assertEquals("otra versión", texto("a2"))
        assertEquals("otra b", texto("b2"))
        assertTrue(copias.mantiene("n:a2"))
        assertFalse(copias.conoce("n:a"))
        assertFalse(copias.conoce("n:b"))
    }

    @Test fun subeLoCambiadoAqui() {
        copias.mantener(elemento("a"))
        repasar()
        nube.conexion = false
        escribir("a", "hola desde aquí")
        assertEquals(EstadoNube.POR_SUBIR, estado("a"))
        assertEquals("Se ve con su tamaño nuevo", 16L, elemento("a").tamano)
        nube.conexion = true
        assertEquals(emptyList<String>(), repasar().avisos)
        assertEquals("hola desde aquí", nube.texto("a"))
        assertEquals(EstadoNube.AQUI, estado("a"))
        assertEquals(0 to 0, copias.faltan())
        repasar()
        assertEquals("hola desde aquí", texto("a"))
    }

    @Test fun siHaCambiadoEnLosDosSitiosSeConservanLasDos() {
        copias.mantener(elemento("viaje"))
        repasar()
        escribir("a", "lo mío")
        nube.poner("a", "lo de otro", "viaje", "a.txt", fecha = 9_000_000)
        assertEquals(1, repasar().avisos.size)
        assertEquals(setOf("a.txt", "a (de este dispositivo).txt", "dentro"), nombres("viaje"))
        repasar()
        assertEquals("lo de otro", texto("a"))
        assertEquals("lo mío", nube.textoDe("a (de este dispositivo).txt"))
        assertEquals(EstadoNube.AQUI, estado("viaje"))
    }

    @Test fun loCambiadoNoSePierdeAunqueSeBorreAlliOSeDejeDeMantener() {
        copias.mantener(elemento("a"))
        copias.mantener(elemento("dentro"))
        repasar()
        escribir("a", "cambio en a")
        escribir("b", "cambio en b")
        assertThrows("No se borra en la nube lo que falta por subir", IOException::class.java) { unidad.aPapelera(elemento("viaje")) }
        copias.noMantener("n:a")
        nube.quitar("b")
        assertEquals(1, repasar().avisos.size)
        assertEquals("cambio en a", nube.texto("a"))
        assertEquals("cambio en b", nube.textoDe("b.txt"))
        // Una vez arriba, lo que no se mantiene deja de ocupar.
        assertFalse(copias.conoce("n:a"))
    }

    @Test fun dejarDeMantenerLiberaElEspacio() {
        copias.mantener(elemento("viaje"))
        repasar()
        val archivo = copias.paraUsar(elemento("a"))!!
        copias.noMantener("n:dentro")
        assertEquals("Lo demás de la carpeta sigue", EstadoNube.AQUI, estado("a"))
        assertEquals(EstadoNube.NUBE, estado("b"))
        nube.poner("e", "nuevo", "dentro", "e.txt")
        repasar()
        assertEquals("Ni se vuelve a bajar", EstadoNube.NUBE, estado("e"))
        assertEquals(EstadoNube.AQUI, estado("viaje"))
        copias.noMantener("n:viaje")
        assertFalse(archivo.exists())
        assertFalse(copias.hayAlgo)
        assertEquals(0L, copias.ocupaTodo())
        assertNotNull("En la nube no se toca", nube.texto("a"))
    }

    @Test fun siLaNubeFallaNoSeBorraNada() {
        copias.mantener(elemento("viaje"))
        repasar()
        nube.conexion = false
        assertThrows(IOException::class.java) { Repaso(nube, copias).mirar() }
        assertEquals("hola", texto("a"))
        assertEquals(EstadoNube.AQUI, estado("viaje"))
    }

    @Test fun loQueNoSePuedeBajarNoCuentaYLoConvertidoNoSeCambia() {
        nube.como["n:a"] = ComoCopia.IMPOSIBLE
        nube.como["n:b"] = ComoCopia.CONVERTIDA
        copias.mantener(elemento("viaje"))
        repasar()
        assertEquals(EstadoNube.AQUI, estado("viaje"))
        assertEquals(EstadoNube.NUBE, estado("a"))
        assertFalse(copias.sePuedeCambiar(elemento("b")))
    }

    private class NubeDePrueba : UnidadNube {
        private class Nodo(val padre: String, val nombre: String, val texto: String?, val fecha: Long)

        private val nodos = LinkedHashMap<String, Nodo>()
        private val versiones = HashMap<String, String>()
        val como = HashMap<String, ComoCopia>()
        var conexion = true
        private var cuenta = 0
        override val nombre = "Nube"
        override val raiz = Elemento("n:", "Nube", esCarpeta = true)
        override val extraible = false

        fun poner(id: String, texto: String?, padre: String = "", nombre: String = id, fecha: Long = 1_000_000) {
            nodos["n:$id"] = Nodo("n:$padre", nombre, texto, fecha)
        }

        fun quitar(id: String) = nodos.remove("n:$id")
        fun versionNueva(id: String, otro: String, texto: String) {
            val antes = nodos.remove("n:$id")!!
            nodos["n:$otro"] = Nodo(antes.padre, antes.nombre, texto, 7_000_000)
            versiones["n:$id"] = "n:$otro"
        }

        fun texto(id: String) = nodos["n:$id"]?.texto
        fun textoDe(nombre: String) = nodos.values.single { it.nombre == nombre }.texto

        private fun red() {
            if (!conexion) throw IOException("no hay conexión")
        }

        private fun de(id: String, nodo: Nodo) = Elemento(id, nodo.nombre, nodo.texto == null, nodo.texto?.toByteArray()?.size?.toLong() ?: 0, nodo.fecha)

        override fun contiene(id: String) = id.startsWith("n:")
        override fun elemento(id: String): Elemento? {
            red()
            if (id == raiz.id) return raiz
            val ahora = versiones[id] ?: id
            return nodos[ahora]?.let { de(ahora, it) }
        }

        override fun listar(carpeta: Elemento): List<Elemento> {
            red()
            return nodos.filterValues { it.padre == carpeta.id }.map { (id, nodo) -> de(id, nodo) }
        }

        override fun padre(elemento: Elemento): Elemento? {
            red()
            return nodos[elemento.id]?.padre?.let(::elemento)
        }

        override fun comoCopia(elemento: Elemento) = como[elemento.id] ?: ComoCopia.IGUAL
        override fun libre(carpeta: Elemento): Long? = null
        override fun contenido(elemento: Elemento) = Contenido(1, elemento.tamano)
        override fun descargar(origen: Elemento, carpeta: File, nombre: String, control: Control) {
            red()
            File(carpeta, nombre).writeText(nodos.getValue(origen.id).texto!!)
        }

        override fun subir(origen: File, destino: Elemento, nombre: String, control: Control): Elemento {
            red()
            val id = "s${++cuenta}"
            poner(id, origen.readText(), destino.id.removePrefix("n:"), nombre, origen.lastModified())
            return elemento("n:$id")!!
        }

        override fun reemplazar(elemento: Elemento, origen: File, control: Control): Elemento {
            red()
            val antes = nodos.getValue(elemento.id)
            nodos[elemento.id] = Nodo(antes.padre, antes.nombre, origen.readText(), origen.lastModified())
            return elemento(elemento.id)!!
        }

        override fun pausar(pausa: Boolean) = Unit
        override fun copiar(origen: Elemento, destino: Elemento, nombre: String) = throw IOException()
        override fun crearCarpeta(padre: Elemento, nombre: String) = throw IOException()
        override fun renombrar(elemento: Elemento, nombre: String) = throw IOException()
        override fun mover(origen: Elemento, destino: Elemento, nombre: String) = throw IOException()
        override fun aPapelera(elemento: Elemento): Borrado = throw AssertionError("no debía llegar")
        override fun restaurar(borrado: Borrado) = throw IOException()
        override fun borrar(elemento: Elemento) = throw IOException()
    }
}
