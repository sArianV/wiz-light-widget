package com.sarianv.wizlight.quick

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.lifecycleScope
import com.sarianv.wizlight.model.displayColor
import com.sarianv.wizlight.ui.WizColors
import com.sarianv.wizlight.ui.WizTheme
import com.sarianv.wizlight.wiz.WizBulbState
import com.sarianv.wizlight.wizApp
import kotlinx.coroutines.launch

/**
 * Se abre al agregar el widget de un foco (o al reconfigurarlo): lista los focos de la red y
 * guarda en el widget el que se elija.
 */
class BulbWidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val appWidgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // Si se sale sin elegir, el sistema no agrega el widget.
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        setContent {
            WizTheme {
                PickBulbScreen(onPick = { state -> lifecycleScope.launch { choose(appWidgetId, state) } })
            }
        }
    }

    private suspend fun choose(appWidgetId: Int, state: WizBulbState) {
        try {
            val glanceId = GlanceAppWidgetManager(this).getGlanceIdBy(appWidgetId)
            BulbWidgetState.save(this, glanceId, state.mac, state)
            BulbWidget().update(this, glanceId)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        } catch (_: IllegalArgumentException) {
            // El widget ya no existe (se quitó mientras se elegía): se cierra sin agregar nada.
        }
        finish()
    }
}

@Composable
private fun PickBulbScreen(onPick: (WizBulbState) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = context.wizApp
    var found by remember { mutableStateOf<List<WizBulbState>?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(attempt) {
        found = null
        val results = runCatching { QuickActions.discoverAll(context) }.getOrDefault(emptyList())
        found = results.sortedBy { app.bulbStore.getOrder(it.mac, Int.MAX_VALUE) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(WizColors.Background)
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Text("Elegí el foco del widget", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = WizColors.TextPrimary)

        val list = found
        when {
            list == null -> Text(
                "Buscando focos en tu red...",
                fontSize = 14.sp,
                color = WizColors.TextMuted,
                modifier = Modifier.padding(vertical = 20.dp),
            )

            list.isEmpty() -> Column(Modifier.padding(vertical = 20.dp)) {
                Text(
                    "No se encontraron focos. Verificá que estén encendidos y en la misma red WiFi.",
                    fontSize = 14.sp,
                    color = WizColors.TextMuted,
                )
                TextButton(onClick = { attempt++ }) { Text("Buscar de nuevo", color = WizColors.Accent) }
            }

            else -> LazyColumn(
                Modifier.padding(top = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(list, key = { it.mac }) { state ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(WizColors.Card)
                            .clickable { onPick(state) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(if (state.isOn) Color(state.displayColor()) else WizColors.Track),
                        )
                        Column(Modifier.padding(start = 14.dp)) {
                            Text(BulbWidgetState.nameOf(context, state.mac), fontSize = 16.sp, color = WizColors.TextPrimary)
                            Text(state.ip, fontSize = 12.sp, color = WizColors.TextMuted)
                        }
                    }
                }
            }
        }
    }
}
