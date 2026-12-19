package com.sarianv.wizlight.wiz

import android.content.Context
import android.net.wifi.WifiManager
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * Busca focos con un broadcast UDP de getPilot a la subred WiFi y junta las respuestas.
 * [knownIps] (focos vistos antes) se consultan además de forma directa: algunos routers
 * filtran el broadcast, y así los focos ya conocidos siguen apareciendo igual.
 */
class WizDiscovery(context: Context, private val networks: WifiNetworks) {
    private val appContext = context.applicationContext

    suspend fun discover(
        timeoutMs: Long = 3000,
        knownIps: Collection<String> = emptyList(),
    ): List<WizBulbState> = withContext(Dispatchers.IO) {
        val wifi = appContext.getSystemService(WifiManager::class.java)
        val lock = wifi?.createMulticastLock("wiz-discovery")?.apply {
            setReferenceCounted(false)
            acquire()
        }
        try {
            val found = LinkedHashMap<String, WizBulbState>()
            DatagramSocket().use { socket ->
                networks.bind(socket)
                socket.broadcast = true

                val payload = """{"method":"getPilot","params":{}}""".toByteArray()
                val direct = knownIps.mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
                val targets = (networks.broadcastAddresses() + InetAddress.getByName("255.255.255.255") + direct).distinct()
                fun sendAll() {
                    for (target in targets) {
                        try {
                            socket.send(DatagramPacket(payload, payload.size, target, WIZ_PORT))
                        } catch (_: IOException) {
                            // Dirección inalcanzable: se ignora.
                        }
                    }
                }

                val deadline = SystemClock.elapsedRealtime() + timeoutMs
                sendAll()
                var resent = false

                val buffer = ByteArray(2048)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val remaining = deadline - SystemClock.elapsedRealtime()
                    if (remaining <= 0) break

                    // UDP puede perder el primer paquete: se reenvía una vez a los 700 ms.
                    if (!resent && timeoutMs - remaining >= 700) {
                        sendAll()
                        resent = true
                    }

                    socket.soTimeout = minOf(remaining, 300L).toInt().coerceAtLeast(1)
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }

                    val ip = packet.address.hostAddress ?: continue
                    WizJson.parsePilot(ip, String(packet.data, 0, packet.length))?.let { found[it.ip] = it }
                }
            }
            found.values.sortedBy { it.ip }
        } finally {
            lock?.release()
        }
    }
}
