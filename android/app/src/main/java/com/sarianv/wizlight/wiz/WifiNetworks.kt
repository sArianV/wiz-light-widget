package com.sarianv.wizlight.wiz

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.io.IOException
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Los focos WiZ viven en la red WiFi local. Si el teléfono tiene datos móviles activos,
 * Android puede mandar el tráfico por ahí, así que los sockets se atan explícitamente a la
 * red WiFi, y de ahí también se calcula la dirección de broadcast para descubrir focos.
 */
@Suppress("DEPRECATION")
class WifiNetworks(context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)

    private fun isWifi(network: Network) =
        cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true

    fun wifiNetwork(): Network? {
        cm.activeNetwork?.takeIf(::isWifi)?.let { return it }
        return cm.allNetworks.firstOrNull(::isWifi)
    }

    fun bind(socket: DatagramSocket) {
        try {
            wifiNetwork()?.bindSocket(socket)
        } catch (_: IOException) {
            // Sin red WiFi atable: se deja el enrutamiento por defecto.
        }
    }

    /** Direcciones de broadcast de la subred WiFi actual (ej. 192.168.1.255). */
    fun broadcastAddresses(): List<InetAddress> {
        val network = wifiNetwork() ?: return emptyList()
        val props = cm.getLinkProperties(network) ?: return emptyList()
        return props.linkAddresses.mapNotNull { link ->
            val address = link.address as? Inet4Address ?: return@mapNotNull null
            val prefix = link.prefixLength
            if (prefix !in 1..30) return@mapNotNull null // /31 y /32 no tienen broadcast

            val ip = address.address
            val ipInt = ((ip[0].toInt() and 0xFF) shl 24) or ((ip[1].toInt() and 0xFF) shl 16) or
                ((ip[2].toInt() and 0xFF) shl 8) or (ip[3].toInt() and 0xFF)
            val mask = -1 shl (32 - prefix)
            val broadcast = ipInt or mask.inv()
            InetAddress.getByAddress(
                byteArrayOf(
                    (broadcast ushr 24).toByte(),
                    (broadcast ushr 16).toByte(),
                    (broadcast ushr 8).toByte(),
                    broadcast.toByte(),
                ),
            )
        }
    }
}
