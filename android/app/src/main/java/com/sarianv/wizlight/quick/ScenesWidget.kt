package com.sarianv.wizlight.quick

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.GridCells
import androidx.glance.appwidget.lazy.LazyVerticalGrid
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.sarianv.wizlight.MainActivity
import com.sarianv.wizlight.data.Scene
import com.sarianv.wizlight.model.ColorMath
import com.sarianv.wizlight.wizApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private val Background = Color(0xFF242426)
private val ChipColor = Color(0xFF3A3A3C)
private val ChipActive = Color(0xFF5A4A26)
private val Accent = Color(0xFFFFC857)
private val TextPrimary = Color(0xFFF2F2F2)
private val TextSecondary = Color(0xFF9A9A9E)
private val OffDot = Color(0xFF55555A)

/**
 * Widget con un botón por escena guardada: al tocarlo la escena se aplica sin abrir la app.
 * Las columnas se ajustan al ancho y la lista se desplaza si no entran todas.
 */
class ScenesWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = context.wizApp.sceneStore
        provideContent {
            val scenes by store.flow.collectAsState()
            val status by ScenesWidgetStatus.state.collectAsState()
            Content(scenes, status)
        }
    }

    @Composable
    private fun Content(scenes: List<Scene>, status: ScenesWidgetStatus.State) {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(Background)
                .cornerRadius(24.dp)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().padding(start = 4.dp, bottom = 6.dp)
                    .clickable(actionStartActivity<MainActivity>()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Escenas",
                    style = TextStyle(color = ColorProvider(Accent), fontSize = 14.sp, fontWeight = FontWeight.Bold),
                )
                status.message?.let {
                    Spacer(GlanceModifier.width(8.dp))
                    Text(it, style = TextStyle(color = ColorProvider(TextSecondary), fontSize = 12.sp), maxLines = 1)
                }
            }

            if (scenes.isEmpty()) {
                Box(
                    modifier = GlanceModifier.fillMaxSize().clickable(actionStartActivity<MainActivity>()),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Todavía no hay escenas. Tocá para abrir la app y guardar una.",
                        style = TextStyle(color = ColorProvider(TextSecondary), fontSize = 13.sp),
                    )
                }
                return@Column
            }

            // Unas 120 dp por columna, entre 1 y 4 columnas.
            val columns = (LocalSize.current.width.value / 120f).toInt().coerceIn(1, 4)
            LazyVerticalGrid(gridCells = GridCells.Fixed(columns), modifier = GlanceModifier.fillMaxSize()) {
                items(scenes) { scene -> SceneChip(scene, applying = scene.name == status.applying) }
            }
        }
    }

    @Composable
    private fun SceneChip(scene: Scene, applying: Boolean) {
        Box(modifier = GlanceModifier.fillMaxWidth().padding(3.dp)) {
            Column(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .background(if (applying) ChipActive else ChipColor)
                    .cornerRadius(14.dp)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .clickable(actionRunCallback<ApplySceneCallback>(actionParametersOf(SceneNameKey to scene.name))),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    scene.name,
                    style = TextStyle(color = ColorProvider(TextPrimary), fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.height(4.dp))
                // Un puntito por foco con el color guardado (gris si la escena lo apaga).
                Row {
                    scene.bulbs.take(6).forEach { bulb ->
                        val color = if (bulb.isOn) Color(ColorMath.argb(bulb.r, bulb.g, bulb.b)) else OffDot
                        Box(
                            modifier = GlanceModifier.size(10.dp).background(color).cornerRadius(5.dp),
                        ) {}
                        Spacer(GlanceModifier.width(4.dp))
                    }
                }
            }
        }
    }

    companion object {
        /** Redibuja los widgets de escenas; se llama cuando cambia la lista de escenas en la app. */
        suspend fun refresh(context: Context) = ScenesWidget().updateAll(context)
    }
}

class ScenesWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ScenesWidget()
}

private val SceneNameKey = ActionParameters.Key<String>("scene")

/** Lo que el widget muestra mientras aplica una escena y justo después. */
object ScenesWidgetStatus {
    data class State(val applying: String? = null, val message: String? = null)

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()

    fun set(value: State) {
        _state.value = value
    }
}

class ApplySceneCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val name = parameters[SceneNameKey] ?: return
        ScenesWidgetStatus.set(ScenesWidgetStatus.State(applying = name, message = "Aplicando…"))
        val found = QuickActions.applyScene(context, name)
        ScenesWidgetStatus.set(
            ScenesWidgetStatus.State(message = if (found > 0) "\"$name\" aplicada" else "No se encontraron los focos"),
        )
        delay(3000)
        ScenesWidgetStatus.set(ScenesWidgetStatus.State())
    }
}
