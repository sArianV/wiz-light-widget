package com.sarianv.wizlight.data

import org.json.JSONObject
import java.io.File

/**
 * Preferencias por foco (nombre, favorito, orden), indexadas por MAC y guardadas en bulbs.json
 * con el mismo esquema que la app de escritorio. "LastIp" es extra: lo usan el widget y el
 * tile para saber dónde buscar los focos sin abrir la app.
 */
class BulbStore(private val file: File) {
    private class Prefs(
        var name: String = "",
        var isFavorite: Boolean = false,
        var order: Int? = null,
        var lastIp: String? = null,
    )

    private val prefs = LinkedHashMap<String, Prefs>()

    init {
        load()
    }

    @Synchronized
    private fun load() {
        if (!file.exists()) return
        try {
            val root = JSONObject(file.readText())
            for (mac in root.keys()) {
                val p = root.getJSONObject(mac)
                prefs[mac] = Prefs(
                    name = p.optString("Name", ""),
                    isFavorite = p.optBoolean("IsFavorite", false),
                    order = if (p.has("Order") && !p.isNull("Order")) p.getInt("Order") else null,
                    lastIp = if (p.has("LastIp") && !p.isNull("LastIp")) p.getString("LastIp") else null,
                )
            }
        } catch (_: Exception) {
            prefs.clear()
        }
    }

    @Synchronized
    private fun save() {
        try {
            val root = JSONObject()
            for ((mac, p) in prefs) {
                val o = JSONObject().put("Name", p.name).put("IsFavorite", p.isFavorite)
                p.order?.let { o.put("Order", it) }
                p.lastIp?.let { o.put("LastIp", it) }
                root.put(mac, o)
            }
            file.writeText(root.toString(2))
        } catch (_: Exception) {
            // Si no se puede guardar, la app sigue funcionando con lo que tiene en memoria.
        }
    }

    private fun prefsFor(mac: String) = prefs.getOrPut(mac) { Prefs() }

    @Synchronized
    fun getName(mac: String, fallback: String): String =
        prefs[mac]?.name?.takeIf { it.isNotBlank() } ?: fallback

    @Synchronized
    fun isFavorite(mac: String): Boolean = prefs[mac]?.isFavorite == true

    @Synchronized
    fun hasFavorites(): Boolean = prefs.values.any { it.isFavorite }

    @Synchronized
    fun getOrder(mac: String, fallback: Int): Int = prefs[mac]?.order ?: fallback

    @Synchronized
    fun setName(mac: String, name: String) {
        prefsFor(mac).name = name
        save()
    }

    @Synchronized
    fun setFavorite(mac: String, isFavorite: Boolean) {
        prefsFor(mac).isFavorite = isFavorite
        save()
    }

    /** Guarda el orden de todos los focos de una sola vez (un solo guardado a disco). */
    @Synchronized
    fun setOrders(macsInOrder: List<String>) {
        macsInOrder.forEachIndexed { index, mac -> prefsFor(mac).order = index }
        save()
    }

    /** Últimas IP conocidas de los focos, para consultarlas directamente al escanear. */
    @Synchronized
    fun knownIps(): List<String> = prefs.values.mapNotNull { it.lastIp }.distinct()

    @Synchronized
    fun lastIp(mac: String): String? = prefs[mac]?.lastIp

    @Synchronized
    fun setLastIps(ips: Map<String, String>) {
        var changed = false
        for ((mac, ip) in ips) {
            val p = prefsFor(mac)
            if (p.lastIp != ip) {
                p.lastIp = ip
                changed = true
            }
        }
        if (changed) save()
    }
}
