package app.explorador.red

import android.content.Context
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Busca en la red local los que comparten carpetas. Los discos de red y Samba se anuncian con su nombre; Windows no,
 * así que además se llama a la puerta de cada dirección cercana. No se envía ningún dato.
 */
class Buscador(contexto: Context, private val alHallar: (Map<String, String>) -> Unit, private val alAcabar: () -> Unit) {
    private val principal = Handler(Looper.getMainLooper())
    private val conexiones = contexto.getSystemService(ConnectivityManager::class.java)
    private val anuncios = contexto.getSystemService(NsdManager::class.java)
    private val obreros = Executors.newFixedThreadPool(A_LA_VEZ)

    /** De la dirección al nombre, que puede ser la misma dirección. */
    private val hallados = sortedMapOf<String, String>(compareBy({ it.length }, { it }))
    private val pedidos = mutableListOf<NsdManager.ServiceInfoCallback>()
    private var parado = false
    private val oyente = object : NsdManager.DiscoveryListener {
        override fun onServiceFound(servicio: NsdServiceInfo) {
            principal.post { pedir(servicio) }
        }

        override fun onServiceLost(servicio: NsdServiceInfo) = Unit
        override fun onDiscoveryStarted(tipo: String) = Unit
        override fun onDiscoveryStopped(tipo: String) = Unit
        override fun onStartDiscoveryFailed(tipo: String, error: Int) = Unit
        override fun onStopDiscoveryFailed(tipo: String, error: Int) = Unit
    }

    fun empezar() {
        runCatching { anuncios.discoverServices("_smb._tcp", NsdManager.PROTOCOL_DNS_SD, oyente) }
        val direcciones = vecinas()
        val quedan = AtomicInteger(direcciones.size)
        if (direcciones.isEmpty()) principal.postDelayed({ if (!parado) alAcabar() }, 3000)
        direcciones.forEach { direccion ->
            obreros.execute {
                val abre = runCatching { Socket().use { it.connect(InetSocketAddress(direccion, PUERTO), ESPERA) } }.isSuccess
                principal.post {
                    if (abre) apuntar(direccion, null)
                    if (quedan.decrementAndGet() == 0 && !parado) alAcabar()
                }
            }
        }
    }

    fun parar() {
        parado = true
        obreros.shutdownNow()
        runCatching { anuncios.stopServiceDiscovery(oyente) }
        pedidos.forEach { runCatching { anuncios.unregisterServiceInfoCallback(it) } }
        pedidos.clear()
    }

    private fun pedir(servicio: NsdServiceInfo) {
        if (parado) return
        val respuesta = object : NsdManager.ServiceInfoCallback {
            override fun onServiceUpdated(completo: NsdServiceInfo) {
                completo.hostAddresses.filterIsInstance<Inet4Address>().firstOrNull()?.hostAddress?.let { direccion ->
                    val puerto = completo.port
                    apuntar(if (puerto == PUERTO || puerto == 0) direccion else "$direccion:$puerto", completo.serviceName)
                }
            }

            override fun onServiceLost() = Unit
            override fun onServiceInfoCallbackRegistrationFailed(error: Int) = Unit
            override fun onServiceInfoCallbackUnregistered() = Unit
        }
        pedidos += respuesta
        runCatching { anuncios.registerServiceInfoCallback(servicio, { principal.post(it) }, respuesta) }
    }

    private fun apuntar(direccion: String, nombre: String?) {
        if (parado || nombre == null && direccion in hallados) return
        hallados[direccion] = nombre ?: direccion
        alHallar(hallados.toMap())
    }

    /** Las otras 253 direcciones del mismo tramo. En redes mayores solo se miran las de alrededor. */
    private fun vecinas(): List<String> {
        val propia = conexiones.getLinkProperties(conexiones.activeNetwork ?: return emptyList())
            ?.linkAddresses?.map { it.address }?.filterIsInstance<Inet4Address>()?.firstOrNull { it.isSiteLocalAddress }?.hostAddress ?: return emptyList()
        return vecinas(propia)
    }

    companion object {
        private const val PUERTO = 445
        private const val ESPERA = 600
        private const val A_LA_VEZ = 40

        fun vecinas(propia: String): List<String> {
            val tramo = propia.substringBeforeLast('.')
            return (1..254).map { "$tramo.$it" } - propia
        }
    }
}
