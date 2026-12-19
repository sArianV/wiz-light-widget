package com.sarianv.wizlight.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sarianv.wizlight.model.Bulb
import com.sarianv.wizlight.model.Swatch
import com.sarianv.wizlight.model.Swatches
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BulbCard(
    bulb: Bulb,
    handleModifier: Modifier,
    onPower: (Boolean) -> Unit,
    onBrightness: (Int) -> Unit,
    onSwatch: (Swatch) -> Unit,
    onOpenPicker: () -> Unit,
    onRename: (String) -> Unit,
    onFavorite: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(WizColors.Card)
            .padding(start = 6.dp, end = 14.dp, top = 12.dp, bottom = 14.dp),
    ) {
        // La manija de reordenar queda siempre activa, incluso con el foco desconectado.
        Box(
            modifier = handleModifier.width(30.dp).height(40.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(width = 10.dp, height = 16.dp)) {
                val r = 1.6.dp.toPx()
                for (col in 0..1) for (row in 0..2) {
                    drawCircle(
                        Color(0xFF6A6A6E),
                        radius = r,
                        center = Offset(2.dp.toPx() + col * 6.dp.toPx(), 2.dp.toPx() + row * 6.dp.toPx()),
                    )
                }
            }
        }

        Column(Modifier.weight(1f).alpha(if (bulb.isOnline) 1f else 0.45f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "★",
                    fontSize = 22.sp,
                    color = if (bulb.isFavorite) WizColors.Accent else Color(0xFF4A4A4A),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = bulb.isOnline) { onFavorite(!bulb.isFavorite) }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                EditableName(bulb.name, enabled = bulb.isOnline, onRename = onRename, modifier = Modifier.weight(1f))
                Switch(
                    checked = bulb.isOn,
                    onCheckedChange = onPower,
                    enabled = bulb.isOnline,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = WizColors.Accent,
                        checkedBorderColor = WizColors.Accent,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color(0xFF3A3A3A),
                        uncheckedBorderColor = Color(0xFF3A3A3A),
                    ),
                )
            }

            Row(Modifier.padding(start = 6.dp, top = 2.dp)) {
                Text(bulb.ip, fontSize = 11.sp, color = WizColors.TextPrimary.copy(alpha = 0.45f))
                if (!bulb.isOnline) Text(" · desconectado", fontSize = 11.sp, color = WizColors.Danger)
            }

            Row(
                modifier = Modifier.padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Slider(
                    value = bulb.brightness.toFloat(),
                    onValueChange = { onBrightness(it.roundToInt()) },
                    valueRange = 10f..100f,
                    enabled = bulb.isOnline,
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = WizColors.Accent,
                        inactiveTrackColor = WizColors.Track,
                    ),
                )
                Text(
                    "${bulb.brightness}%",
                    fontSize = 12.sp,
                    color = WizColors.TextPrimary.copy(alpha = 0.7f),
                    modifier = Modifier.width(40.dp).padding(start = 6.dp),
                )
            }

            FlowRow(
                modifier = Modifier.padding(start = 6.dp, top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (swatch in Swatches.all) {
                    SwatchCircle(
                        color = Color(swatch.color),
                        active = bulb.color == swatch.color,
                        enabled = bulb.isOnline,
                        onClick = { onSwatch(swatch) },
                    )
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF2A2A2A))
                        .clickable(enabled = bulb.isOnline, onClick = onOpenPicker),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("…", color = Color(0xFFCCCCCC), fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun SwatchCircle(color: Color, active: Boolean, enabled: Boolean, onClick: () -> Unit) {
    // El anillo blanco marca el color que tiene ahora el foco.
    Box(
        modifier = Modifier
            .size(28.dp)
            .then(if (active) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
            .padding(3.dp)
            .clip(CircleShape)
            .background(color)
            .clickable(enabled = enabled, onClick = onClick),
    )
}

@Composable
private fun EditableName(name: String, enabled: Boolean, onRename: (String) -> Unit, modifier: Modifier = Modifier) {
    var editing by remember { mutableStateOf(false) }
    var text by remember(name) { mutableStateOf(name) }
    val focusRequester = remember { FocusRequester() }
    var wasFocused by remember { mutableStateOf(false) }

    fun commit() {
        if (!editing) return
        editing = false
        if (text.isNotBlank() && text != name) onRename(text) else text = name
    }

    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (editing) {
            LaunchedEffect(Unit) { focusRequester.requestFocus() }
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = TextStyle(color = WizColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                cursorBrush = SolidColor(WizColors.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commit() }),
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp)
                    .focusRequester(focusRequester)
                    .onFocusChanged {
                        // El primer aviso llega con foco=false antes de pedirlo: se ignora.
                        if (it.isFocused) {
                            wasFocused = true
                        } else if (wasFocused) {
                            wasFocused = false
                            commit()
                        }
                    },
            )
        } else {
            Text(
                name,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = WizColors.TextPrimary,
                maxLines = 1,
                modifier = Modifier.weight(1f, fill = false).padding(start = 4.dp),
            )
            Text(
                "✎",
                fontSize = 15.sp,
                color = WizColors.TextMuted,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(enabled = enabled) { editing = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}
