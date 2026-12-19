package com.sarianv.wizlight.wiz

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

const val WIZ_PORT = 38899

/** Comandos UDP (setPilot / getPilot) del protocolo local de WiZ, igual que la app de escritorio. */
class WizControl(private val networks: WifiNetworks) {

    private fun message(method: String, params: JSONObject = JSONObject()): ByteArray =
        JSONObject().put("method", method).put("params", params).toString().toByteArray()

    private suspend fun send(ip: String, params: JSONObject) = withContext(Dispatchers.IO) {
        val payload = message("setPilot", params)
        DatagramSocket().use { socket ->
            networks.bind(socket)
            socket.send(DatagramPacket(payload, payload.size, InetAddress.getByName(ip), WIZ_PORT))
        }
    }

    suspend fun setPower(ip: String, on: Boolean) =
        send(ip, JSONObject().put("state", on))

    suspend fun setBrightness(ip: String, percent: Int) =
        send(ip, JSONObject().put("state", true).put("dimming", percent.coerceIn(10, 100)))

    suspend fun setColor(ip: String, r: Int, g: Int, b: Int) =
        send(ip, JSONObject().put("state", true).put("r", r).put("g", g).put("b", b))

    /**
     * Igual que [setColor] pero además inyecta blanco frío (c) o cálido (w) según el matiz,
     * para acercar el brillo al de la app oficial de WiZ (los focos son RGBCW). Solo lo usa
     * el selector de color al arrastrar, no los círculos ni el campo hexa.
     */
    suspend fun setColorBoosted(ip: String, r: Int, g: Int, b: Int) {
        val (cool, warm) = whiteBoost(r, g, b)
        send(
            ip,
            JSONObject().put("state", true).put("r", r).put("g", g).put("b", b)
                .put("c", cool).put("w", warm),
        )
    }

    suspend fun setColorAndBrightness(ip: String, r: Int, g: Int, b: Int, percent: Int) =
        send(
            ip,
            JSONObject().put("state", true).put("r", r).put("g", g).put("b", b)
                .put("dimming", percent.coerceIn(10, 100)),
        )

    suspend fun setColorTemp(ip: String, kelvin: Int) =
        send(ip, JSONObject().put("state", true).put("temp", kelvin.coerceIn(2200, 6500)))

    suspend fun getPilot(ip: String, timeoutMs: Int = 1500): WizBulbState? = withContext(Dispatchers.IO) {
        val payload = message("getPilot")
        DatagramSocket().use { socket ->
            networks.bind(socket)
            socket.soTimeout = timeoutMs
            socket.send(DatagramPacket(payload, payload.size, InetAddress.getByName(ip), WIZ_PORT))
            val buffer = ByteArray(2048)
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(packet)
                WizJson.parsePilot(ip, String(packet.data, 0, packet.length))
            } catch (_: SocketTimeoutException) {
                null
            }
        }
    }

    companion object {
        /** Devuelve (blanco frío, blanco cálido): rojos/naranjas/amarillos -> cálido; el resto -> frío. */
        fun whiteBoost(r: Int, g: Int, b: Int): Pair<Int, Int> {
            val max = maxOf(r, g, b)
            if (max == 0) return 0 to 0

            val min = minOf(r, g, b)
            val saturation = (max - min) / max.toDouble() // 0 = gris/blanco, 1 = color puro
            val amount = Math.round(max * saturation * 0.45).toInt().coerceIn(0, 255)

            val warm = r > b
            return if (warm) 0 to amount else amount to 0
        }
    }
}
