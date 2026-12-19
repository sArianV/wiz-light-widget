package com.sarianv.wizlight.quick

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Tile de ajustes rápidos: enciende o apaga los focos favoritos (o todos si no hay favoritos). */
class LightsTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var refreshJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        setState(Tile.STATE_INACTIVE, "Buscando…")
        refresh()
    }

    override fun onClick() {
        super.onClick()
        refreshJob?.cancel()
        refreshJob = scope.launch {
            setState(qsTile?.state ?: Tile.STATE_INACTIVE, "Enviando…")
            val reached = QuickActions.run(applicationContext, QuickAction.Power)
            if (reached) refresh() else setState(Tile.STATE_INACTIVE, "Sin focos")
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun refresh() {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            val targets = runCatching { QuickActions.targets(applicationContext) }.getOrDefault(emptyList())
            when {
                targets.isEmpty() -> setState(Tile.STATE_INACTIVE, "Sin focos")
                targets.any { it.isOn } -> setState(Tile.STATE_ACTIVE, "Encendidas")
                else -> setState(Tile.STATE_INACTIVE, "Apagadas")
            }
        }
    }

    private fun setState(state: Int, subtitle: String) {
        val tile = qsTile ?: return
        tile.state = state
        tile.label = "Luces"
        // El subtítulo existe desde Android 10; antes solo se ve el estado activo/inactivo.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = subtitle
        tile.updateTile()
    }
}
