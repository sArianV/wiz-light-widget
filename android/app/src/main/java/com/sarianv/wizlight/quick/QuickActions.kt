package com.sarianv.wizlight.quick

import android.content.Context
import com.sarianv.wizlight.wiz.WizBulbState
import com.sarianv.wizlight.wizApp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

enum class QuickAction { Power, BrightDown, BrightUp, WarmWhite, CoolWhite }

/**
 * Acciones del widget y del tile, equivalentes a los botones de la barra de tareas de la app
 * de escritorio: actúan sobre los focos favoritos (o sobre todos si no hay ninguno marcado).
 * No dependen de la pantalla: buscan los focos en el momento para tener su estado real.
 */
object QuickActions {
    /**
     * Estado actual de un foco puntual: primero lo consulta en su última IP conocida y, si no
     * responde ahí (el router le cambió la IP), lo busca en toda la red. null si no aparece.
     */
    suspend fun locate(context: Context, mac: String): WizBulbState? {
        val app = context.wizApp
        app.bulbStore.lastIp(mac)?.let { ip ->
            runCatching { app.control.getPilot(ip, 800) }.getOrNull()?.takeIf { it.mac == mac }?.let { return it }
        }
        return discoverAll(context).firstOrNull { it.mac == mac }
    }

    /** Busca los focos en la red y guarda sus IPs para que la próxima búsqueda sea más rápida. */
    suspend fun discoverAll(context: Context): List<WizBulbState> {
        val app = context.wizApp
        val found = app.discovery.discover(1500, app.bulbStore.knownIps(), stopWhenKnownAnswer = true)
        app.bulbStore.setLastIps(found.associate { it.mac to it.ip })
        return found
    }

    /** Estado actual de los focos objetivo (favoritos, o todos si no hay favoritos). */
    suspend fun targets(context: Context): List<WizBulbState> {
        val app = context.wizApp
        val found = discoverAll(context)
        return if (app.bulbStore.hasFavorites()) found.filter { app.bulbStore.isFavorite(it.mac) } else found
    }

    /**
     * Aplica una escena guardada a los focos que estén en la red, igual que desde la app.
     * Devuelve cuántos focos de la escena se encontraron.
     */
    suspend fun applyScene(context: Context, sceneName: String): Int {
        val app = context.wizApp
        val scene = app.sceneStore.all().firstOrNull { it.name == sceneName } ?: return 0
        val byMac = discoverAll(context).associateBy { it.mac }
        val entries = scene.bulbs.mapNotNull { entry -> byMac[entry.mac]?.let { entry to it.ip } }

        coroutineScope {
            entries.map { (entry, ip) ->
                async {
                    runCatching {
                        if (entry.isOn) {
                            app.control.setColorAndBrightness(ip, entry.r, entry.g, entry.b, entry.brightness)
                        } else {
                            app.control.setPower(ip, false)
                        }
                    }
                }
            }.awaitAll()
        }
        return entries.size
    }

    /** Ejecuta la acción y devuelve true si había algún foco al que mandársela. */
    suspend fun run(context: Context, action: QuickAction): Boolean {
        val control = context.wizApp.control
        val targets = targets(context)
        if (targets.isEmpty()) return false

        coroutineScope {
            targets.map { bulb ->
                async {
                    runCatching {
                        when (action) {
                            QuickAction.Power -> control.setPower(bulb.ip, !targets.any { it.isOn })
                            QuickAction.BrightDown -> control.setBrightness(bulb.ip, bulb.brightness - 10)
                            QuickAction.BrightUp -> control.setBrightness(bulb.ip, bulb.brightness + 10)
                            QuickAction.WarmWhite -> control.setColorTemp(bulb.ip, 2700)
                            QuickAction.CoolWhite -> control.setColorTemp(bulb.ip, 6500)
                        }
                    }
                }
            }.awaitAll()
        }
        return true
    }
}
