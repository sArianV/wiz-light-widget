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
    /** Estado actual de los focos objetivo (favoritos, o todos si no hay favoritos). */
    suspend fun targets(context: Context): List<WizBulbState> {
        val app = context.wizApp
        val found = app.discovery.discover(1500, app.bulbStore.knownIps())
        app.bulbStore.setLastIps(found.associate { it.mac to it.ip })

        return if (app.bulbStore.hasFavorites()) found.filter { app.bulbStore.isFavorite(it.mac) } else found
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
