package com.sarianv.wizlight.model

import com.sarianv.wizlight.wiz.WizBulbState

/** Foco tal como lo muestra la interfaz. [color] es ARGB opaco. */
data class Bulb(
    val mac: String,
    val ip: String,
    val name: String,
    val isOn: Boolean,
    val brightness: Int,
    val color: Int,
    val isOnline: Boolean = true,
    val isFavorite: Boolean = false,
)

/** Colores de los círculos predeterminados de cada foco (mismos que la app de escritorio). */
sealed interface Swatch {
    val color: Int
    val label: String?

    /** Blanco nativo del foco por temperatura de color (llega al brillo máximo real). */
    data class Temp(val kelvin: Int, override val color: Int, override val label: String) : Swatch

    data class Rgb(override val color: Int) : Swatch {
        override val label: String? = null
    }
}

object Swatches {
    const val WARM_WHITE = 0xFFFFD9A6.toInt()
    const val COOL_WHITE = 0xFFEAF4FF.toInt()

    val all: List<Swatch> = listOf(
        Swatch.Temp(2700, WARM_WHITE, "Blanco cálido"),
        Swatch.Temp(6500, COOL_WHITE, "Blanco frío"),
        Swatch.Rgb(0xFFFF3F3F.toInt()),
        Swatch.Rgb(0xFFFF6F60.toInt()),
        Swatch.Rgb(0xFFFFD93D.toInt()),
        Swatch.Rgb(0xFF6BCB77.toInt()),
        Swatch.Rgb(0xFF4D96FF.toInt()),
        Swatch.Rgb(0xFF9B5DE5.toInt()),
    )

    /** Los que se muestran en los widgets: los dos blancos, rojo, naranja y amarillo. */
    val widget: List<Swatch> = all.take(5)
}

/** Color que se muestra para un foco según lo que reporta getPilot. */
fun WizBulbState.displayColor(): Int = when {
    isColorMode -> (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    colorTempKelvin != null && colorTempKelvin <= 3500 -> Swatches.WARM_WHITE
    colorTempKelvin != null -> Swatches.COOL_WHITE
    else -> 0xFFFFFFFF.toInt()
}
