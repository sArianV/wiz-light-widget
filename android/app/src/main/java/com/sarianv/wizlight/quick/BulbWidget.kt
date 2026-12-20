package com.sarianv.wizlight.quick

import android.content.Context
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.Action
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
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.sarianv.wizlight.MainActivity
import com.sarianv.wizlight.model.ColorMath
import com.sarianv.wizlight.model.Swatch
import com.sarianv.wizlight.model.Swatches
import com.sarianv.wizlight.model.displayColor
import com.sarianv.wizlight.wiz.WizBulbState
import com.sarianv.wizlight.wizApp

private val Background = Color(0xFF242426)
private val Track = Color(0xFF3A3A3C)
private val Accent = Color(0xFFFFC857)
private val TextPrimary = Color(0xFFF5F5F7)
private val TextMuted = Color(0xFF8A8A8E)
private val Knob = Color(0xFFE6E6E8)

/** Estado de cada widget de foco: qué foco controla y lo último que se supo de él. */
object BulbWidgetState {
    val Mac = stringPreferencesKey("mac")
    val Name = stringPreferencesKey("name")
    val Ip = stringPreferencesKey("ip")
    val IsOn = booleanPreferencesKey("on")
    val Brightness = intPreferencesKey("brightness")
    val Color = intPreferencesKey("color")
    val Online = booleanPreferencesKey("online")

    fun nameOf(context: Context, mac: String) =
        context.wizApp.bulbStore.getName(mac, "Bombillo " + mac.takeLast(4))

    suspend fun macOf(context: Context, id: GlanceId): String? =
        getAppWidgetState(context, PreferencesGlanceStateDefinition, id)[Mac]

    /** Guarda el estado del foco (o lo marca sin conexión si [state] es null). */
    suspend fun save(context: Context, id: GlanceId, mac: String, state: WizBulbState?, change: (MutablePreferences) -> Unit = {}) {
        updateAppWidgetState(context, id) { p ->
            p[Mac] = mac
            p[Name] = nameOf(context, mac)
            p[Online] = state != null
            if (state != null) {
                p[Ip] = state.ip
                p[IsOn] = state.isOn
                p[Brightness] = state.brightness
                p[Color] = state.displayColor()
            }
            change(p)
        }
    }

    /** Vuelve a leer el foco de la red y guarda lo que reporta. */
    suspend fun refresh(context: Context, id: GlanceId) {
        val mac = macOf(context, id) ?: return
        save(context, id, mac, QuickActions.locate(context, mac))
    }

    /**
     * Manda un comando al foco del widget, guarda el resultado esperado y redibuja.
     * Si el foco no aparece en la red, el widget pasa a mostrarse sin conexión.
     */
    suspend fun act(
        context: Context,
        id: GlanceId,
        command: suspend (WizBulbState) -> Unit,
        expected: (MutablePreferences) -> Unit,
    ) {
        val mac = macOf(context, id) ?: return
        val state = QuickActions.locate(context, mac)
        if (state != null && runCatching { command(state) }.isSuccess) {
            save(context, id, mac, state, expected)
        } else {
            save(context, id, mac, state)
        }
        BulbWidget().update(context, id)
    }
}

/**
 * Widget de un solo foco con los mismos controles que su tarjeta en la app: encendido,
 * brillo (barra de 10 pasos que se toca donde se quiera) y los colores predeterminados.
 */
class BulbWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // Al empezar (agregado, reinicio, actualización periódica) se trae el estado real, salvo
        // con la pantalla apagada: la actualización cada 30 min despierta al teléfono y ahí
        // nadie ve el widget, así que se muestra lo último guardado sin tocar la red.
        if (context.getSystemService(PowerManager::class.java).isInteractive) {
            runCatching { BulbWidgetState.refresh(context, id) }
        }
        provideContent { Content(currentState()) }
    }

    @Composable
    private fun Content(p: Preferences) {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(Background)
                .cornerRadius(24.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (p[BulbWidgetState.Mac] == null) {
                Text(
                    "Mantené apretado el widget para elegir un foco.",
                    style = TextStyle(color = ColorProvider(TextMuted), fontSize = 13.sp),
                )
                return@Column
            }

            val name = p[BulbWidgetState.Name] ?: ""
            val online = p[BulbWidgetState.Online] ?: false
            val isOn = p[BulbWidgetState.IsOn] ?: false
            val brightness = p[BulbWidgetState.Brightness] ?: 100
            val color = p[BulbWidgetState.Color] ?: Swatches.WARM_WHITE

            Header(name, if (online) p[BulbWidgetState.Ip] ?: "" else "Sin conexión · tocá para reintentar", online, isOn)
            if (!online) return@Column

            Spacer(GlanceModifier.height(10.dp))
            BrightnessBar(brightness, isOn)
            Spacer(GlanceModifier.height(10.dp))
            SwatchRow(if (isOn) color else null)
        }
    }

    @Composable
    private fun Header(name: String, subtitle: String, online: Boolean, isOn: Boolean) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                modifier = GlanceModifier.defaultWeight().clickable(
                    if (online) actionStartActivity<MainActivity>() else actionRunCallback<RefreshBulbCallback>(),
                ),
            ) {
                Text(
                    name,
                    style = TextStyle(color = ColorProvider(TextPrimary), fontSize = 16.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                Text(subtitle, style = TextStyle(color = ColorProvider(TextMuted), fontSize = 11.sp), maxLines = 1)
            }
            if (online) Toggle(isOn)
        }
    }

    /** Interruptor dibujado a mano para que se vea igual que en la app en cualquier versión. */
    @Composable
    private fun Toggle(isOn: Boolean) {
        Box(
            modifier = GlanceModifier
                .width(52.dp)
                .height(30.dp)
                .background(if (isOn) Accent else Track)
                .cornerRadius(15.dp)
                .padding(3.dp)
                .clickable(actionRunCallback<TogglePowerCallback>()),
            contentAlignment = if (isOn) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(modifier = GlanceModifier.size(24.dp).background(Knob).cornerRadius(12.dp)) {}
        }
    }

    @Composable
    private fun BrightnessBar(brightness: Int, isOn: Boolean) {
        val filled = ((brightness + 5) / 10).coerceIn(1, 10)
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(modifier = GlanceModifier.defaultWeight().height(24.dp), verticalAlignment = Alignment.CenterVertically) {
                for (step in 1..10) {
                    // Cada tramo es un objetivo táctil de 24 dp de alto aunque la barra se vea fina.
                    Box(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .fillMaxHeight()
                            .padding(horizontal = 1.5.dp)
                            .clickable(actionRunCallback<SetBrightnessCallback>(actionParametersOf(BrightnessKey to step * 10))),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .height(12.dp)
                                .background(if (step <= filled) (if (isOn) Accent else TextMuted) else Track)
                                .cornerRadius(4.dp),
                        ) {}
                    }
                }
            }
            Text(
                "$brightness%",
                style = TextStyle(color = ColorProvider(TextPrimary), fontSize = 13.sp, textAlign = TextAlign.End),
                modifier = GlanceModifier.width(44.dp),
            )
        }
    }

    @Composable
    private fun SwatchRow(activeColor: Int?) {
        // Los colores y "…" agrupados al centro; si el widget es angosto, se achican para entrar.
        val slot = minOf((LocalSize.current.width - 28.dp) / (Swatches.widget.size + 1), 42.dp)
        val circle = minOf(slot - 6.dp, 26.dp).coerceAtLeast(18.dp)
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Swatches.widget.forEachIndexed { index, swatch ->
                SwatchCircle(slot, circle, swatch.color, swatch.color == activeColor,
                    actionRunCallback<SwatchCallback>(actionParametersOf(SwatchKey to index)))
            }
            Box(modifier = GlanceModifier.width(slot), contentAlignment = Alignment.Center) {
                Box(
                    modifier = GlanceModifier.size(circle).background(Track).cornerRadius(circle / 2)
                        .clickable(actionStartActivity<MainActivity>()),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("…", style = TextStyle(color = ColorProvider(TextPrimary), fontSize = 13.sp))
                }
            }
        }
    }

    @Composable
    private fun SwatchCircle(slot: Dp, size: Dp, color: Int, active: Boolean, action: Action) {
        Box(modifier = GlanceModifier.width(slot), contentAlignment = Alignment.Center) {
            // Activo: anillo blanco con un borde oscuro, igual que en la tarjeta de la app.
            Box(
                modifier = GlanceModifier.size(size).background(if (active) TextPrimary else Color(color))
                    .cornerRadius(size / 2).clickable(action),
                contentAlignment = Alignment.Center,
            ) {
                if (active) {
                    Box(
                        modifier = GlanceModifier.size(size - 4.dp).background(Background).cornerRadius((size - 4.dp) / 2),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(modifier = GlanceModifier.size(size - 8.dp).background(Color(color)).cornerRadius((size - 8.dp) / 2)) {}
                    }
                }
            }
        }
    }
}

class BulbWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BulbWidget()
}

private val BrightnessKey = ActionParameters.Key<Int>("brightness")
private val SwatchKey = ActionParameters.Key<Int>("swatch")

class TogglePowerCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        var turnOn = false
        BulbWidgetState.act(
            context, glanceId,
            command = { state -> turnOn = !state.isOn; context.wizApp.control.setPower(state.ip, turnOn) },
            expected = { it[BulbWidgetState.IsOn] = turnOn },
        )
    }
}

class SetBrightnessCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val percent = parameters[BrightnessKey] ?: return
        BulbWidgetState.act(
            context, glanceId,
            command = { state -> context.wizApp.control.setBrightness(state.ip, percent) },
            expected = { it[BulbWidgetState.IsOn] = true; it[BulbWidgetState.Brightness] = percent },
        )
    }
}

class SwatchCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val swatch = parameters[SwatchKey]?.let { Swatches.widget.getOrNull(it) } ?: return
        val control = context.wizApp.control
        BulbWidgetState.act(
            context, glanceId,
            command = { state ->
                when (swatch) {
                    is Swatch.Temp -> control.setColorTemp(state.ip, swatch.kelvin)
                    is Swatch.Rgb -> control.setColor(
                        state.ip, ColorMath.red(swatch.color), ColorMath.green(swatch.color), ColorMath.blue(swatch.color),
                    )
                }
            },
            expected = { it[BulbWidgetState.IsOn] = true; it[BulbWidgetState.Color] = swatch.color },
        )
    }
}

class RefreshBulbCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        BulbWidgetState.refresh(context, glanceId)
        BulbWidget().update(context, glanceId)
    }
}
