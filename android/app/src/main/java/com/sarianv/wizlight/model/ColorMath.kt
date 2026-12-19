package com.sarianv.wizlight.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ColorMath {
    fun argb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    fun red(argb: Int) = (argb shr 16) and 0xFF
    fun green(argb: Int) = (argb shr 8) and 0xFF
    fun blue(argb: Int) = argb and 0xFF

    /** hue 0..360, saturación y valor 0..1 -> ARGB opaco. */
    fun hsvToRgb(hue: Double, saturation: Double, value: Double): Int {
        val h = ((hue % 360) + 360) % 360
        val c = value * saturation
        val x = c * (1 - abs(h / 60.0 % 2 - 1))
        val m = value - c
        val (r1, g1, b1) = when {
            h < 60 -> Triple(c, x, 0.0)
            h < 120 -> Triple(x, c, 0.0)
            h < 180 -> Triple(0.0, c, x)
            h < 240 -> Triple(0.0, x, c)
            h < 300 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        return argb(
            ((r1 + m) * 255).roundToInt(),
            ((g1 + m) * 255).roundToInt(),
            ((b1 + m) * 255).roundToInt(),
        )
    }

    /** ARGB -> (hue 0..360, saturación 0..1). */
    fun rgbToHueSaturation(argb: Int): Pair<Double, Double> {
        val rf = red(argb) / 255.0
        val gf = green(argb) / 255.0
        val bf = blue(argb) / 255.0
        val max = max(rf, max(gf, bf))
        val min = min(rf, min(gf, bf))
        val delta = max - min

        var hue = when {
            delta < 1e-9 -> 0.0
            max == rf -> 60 * (((gf - bf) / delta) % 6)
            max == gf -> 60 * (((bf - rf) / delta) + 2)
            else -> 60 * (((rf - gf) / delta) + 4)
        }
        if (hue < 0) hue += 360
        val saturation = if (max <= 1e-9) 0.0 else delta / max
        return hue to saturation
    }

    fun toHex(argb: Int): String = "#%02X%02X%02X".format(red(argb), green(argb), blue(argb))

    /** Texto con o sin '#' a ARGB; null si no son exactamente 6 dígitos hexadecimales. */
    fun parseHex(text: String): Int? {
        val digits = text.trim().removePrefix("#")
        if (digits.length != 6 || !digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        val value = digits.toInt(16)
        return argb(red(value), green(value), blue(value))
    }

    /** true si el texto (sin el '#') solo tiene dígitos hexadecimales, aunque esté incompleto. */
    fun isHexPrefix(text: String): Boolean =
        text.trim().removePrefix("#").all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
}
