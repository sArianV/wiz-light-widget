package com.sarianv.wizlight.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.sarianv.wizlight.model.ColorMath

/**
 * Selector de color: tono en horizontal, mezcla con blanco en vertical (arriba más blanco,
 * abajo color puro), como la app oficial, más un campo para escribir el código hexa.
 */
@Composable
fun ColorPickerDialog(
    currentColor: Int,
    onPick: (hue: Double, saturation: Double) -> Unit,
    onHex: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    // Posición del círculo en fracción (0..1); arranca donde está el color actual del foco.
    var thumb by remember {
        val (hue, saturation) = ColorMath.rgbToHueSaturation(currentColor)
        mutableStateOf(Offset((hue / 360.0).toFloat(), saturation.toFloat()))
    }
    var hexText by remember { mutableStateOf(ColorMath.toHex(currentColor)) }

    fun pickAt(position: Offset) {
        if (size.width <= 0 || size.height <= 0) return
        val fx = (position.x / size.width).coerceIn(0f, 1f)
        val fy = (position.y / size.height).coerceIn(0f, 1f)
        thumb = Offset(fx, fy)
        val hue = fx * 360.0
        val saturation = fy.toDouble()
        hexText = ColorMath.toHex(ColorMath.hsvToRgb(hue, saturation, 1.0))
        onPick(hue, saturation)
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(WizColors.Popup)
                .padding(16.dp),
        ) {
            Text(
                "Arriba = más brillo (mezcla con blanco) · Abajo = color más puro",
                fontSize = 11.sp,
                color = WizColors.TextMuted,
            )

            Canvas(
                modifier = Modifier
                    .padding(top = 10.dp)
                    .fillMaxWidth()
                    .height(170.dp)
                    .onSizeChanged { size = it }
                    .pointerInput(Unit) { detectTapGestures { pickAt(it) } }
                    .pointerInput(Unit) {
                        detectDragGestures(onDragStart = { pickAt(it) }) { change, _ ->
                            change.consume()
                            pickAt(change.position)
                        }
                    },
            ) {
                val corner = CornerRadius(10.dp.toPx())
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color(0xFFFF0000), Color(0xFFFFFF00), Color(0xFF00FF00),
                            Color(0xFF00FFFF), Color(0xFF0000FF), Color(0xFFFF00FF), Color(0xFFFF0000),
                        ),
                    ),
                    size = this.size,
                    cornerRadius = corner,
                )
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(Color.White, Color.Transparent)),
                    size = this.size,
                    cornerRadius = corner,
                )
                val center = Offset(thumb.x * this.size.width, thumb.y * this.size.height)
                // Círculo hueco (borde negro con halo blanco) para ver el color que hay debajo.
                drawCircle(Color.White, radius = 11.dp.toPx(), center = center, style = Stroke(4.dp.toPx()))
                drawCircle(Color.Black, radius = 11.dp.toPx(), center = center, style = Stroke(2.dp.toPx()))
            }

            Row(
                modifier = Modifier.padding(top = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Hexa", fontSize = 12.sp, color = WizColors.TextMuted)
                OutlinedTextField(
                    value = hexText,
                    onValueChange = { raw ->
                        val text = raw.uppercase().take(7)
                        hexText = text
                        // Se aplica solo cuando están los 6 dígitos completos (RRGGBB).
                        ColorMath.parseHex(text)?.let { color ->
                            val (hue, saturation) = ColorMath.rgbToHueSaturation(color)
                            thumb = Offset((hue / 360.0).toFloat(), saturation.toFloat())
                            onHex(color)
                        }
                    },
                    modifier = Modifier.width(130.dp),
                    singleLine = true,
                    isError = !ColorMath.isHexPrefix(hexText),
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp, textAlign = TextAlign.Start),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = WizColors.Accent,
                        unfocusedBorderColor = WizColors.Track,
                    ),
                )
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(ColorMath.parseHex(hexText) ?: currentColor)),
                )
            }

            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.End),
            ) { Text("Listo", color = WizColors.Accent) }
        }
    }
}
