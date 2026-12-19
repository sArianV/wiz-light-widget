package com.sarianv.wizlight.wiz

import org.json.JSONException
import org.json.JSONObject

/** Estado de un foco tal como lo reporta getPilot. */
data class WizBulbState(
    val ip: String,
    val mac: String,
    val isOn: Boolean,
    val brightness: Int,
    val r: Int,
    val g: Int,
    val b: Int,
    val isColorMode: Boolean,
    val colorTempKelvin: Int?,
)

object WizJson {
    /** Interpreta la respuesta de getPilot; null si no es una respuesta válida de WiZ. */
    fun parsePilot(ip: String, json: String): WizBulbState? = try {
        val result = JSONObject(json).optJSONObject("result")
        if (result == null) {
            null
        } else {
            val isColorMode = result.has("r") && result.has("g") && result.has("b")
            WizBulbState(
                ip = ip,
                mac = result.optString("mac", ip).ifBlank { ip },
                isOn = result.optBoolean("state", false),
                brightness = result.optInt("dimming", 100),
                r = if (isColorMode) result.getInt("r") else 0,
                g = if (isColorMode) result.getInt("g") else 0,
                b = if (isColorMode) result.getInt("b") else 0,
                isColorMode = isColorMode,
                colorTempKelvin = if (result.has("temp")) result.getInt("temp") else null,
            )
        }
    } catch (_: JSONException) {
        null
    }
}
