package com.sarianv.wizlight.quick

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.unit.ColorProvider
import com.sarianv.wizlight.MainActivity
import com.sarianv.wizlight.R
import com.sarianv.wizlight.model.Swatches

/**
 * Widget de pantalla de inicio con los mismos cinco controles que la barra de tareas de la
 * app de escritorio: encender/apagar, bajar/subir brillo, blanco cálido y blanco frío.
 * Actúan sobre los favoritos (o todos los focos si no hay favoritos).
 */
class FavoritesWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { Content() }
    }

    @Composable
    private fun Content() {
        Row(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(Color(0xFF242426))
                .cornerRadius(24.dp)
                .padding(horizontal = 6.dp, vertical = 4.dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconButton(R.drawable.ic_power, "Encender o apagar", actionRunCallback<PowerCallback>())
            IconButton(R.drawable.ic_bright_down, "Bajar brillo", actionRunCallback<BrightDownCallback>())
            IconButton(R.drawable.ic_bright_up, "Subir brillo", actionRunCallback<BrightUpCallback>())
            ColorButton(Color(Swatches.WARM_WHITE), "Blanco cálido", actionRunCallback<WarmWhiteCallback>())
            ColorButton(Color(Swatches.COOL_WHITE), "Blanco frío", actionRunCallback<CoolWhiteCallback>())
        }
    }

    @Composable
    private fun IconButton(icon: Int, description: String, action: Action) {
        Box(
            modifier = GlanceModifier.size(52.dp).padding(2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = GlanceModifier
                    .size(44.dp)
                    .background(Color(0xFF3A3A3C))
                    .cornerRadius(22.dp)
                    .clickable(action),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(icon),
                    contentDescription = description,
                    modifier = GlanceModifier.size(24.dp),
                    colorFilter = ColorFilter.tint(ColorProvider(Color(0xFFFFC857))),
                )
            }
        }
    }

    @Composable
    private fun ColorButton(color: Color, description: String, action: Action) {
        Box(
            modifier = GlanceModifier.size(52.dp).padding(2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = GlanceModifier
                    .size(34.dp)
                    .background(color)
                    .cornerRadius(17.dp)
                    .clickable(action),
                contentAlignment = Alignment.Center,
            ) {}
        }
    }
}

class FavoritesWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = FavoritesWidget()
}

class PowerCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        QuickActions.run(context, QuickAction.Power)
    }
}

class BrightDownCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        QuickActions.run(context, QuickAction.BrightDown)
    }
}

class BrightUpCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        QuickActions.run(context, QuickAction.BrightUp)
    }
}

class WarmWhiteCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        QuickActions.run(context, QuickAction.WarmWhite)
    }
}

class CoolWhiteCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        QuickActions.run(context, QuickAction.CoolWhite)
    }
}
