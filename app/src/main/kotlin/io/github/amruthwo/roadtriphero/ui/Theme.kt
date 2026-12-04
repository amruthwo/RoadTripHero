// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** The palette from the RTH icon art. Used for the kids' screens. */
object Kid {
    val Teal = Color(0xFF23BCC2)
    val Yellow = Color(0xFFFDBE00)
    val Purple = Color(0xFF7923E7)
    val Red = Color(0xFFFF4733)
    val Ink = Color(0xFF1B1B1F)
}

private val LightScheme = lightColorScheme(
    primary = Color(0xFF00696D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF9CF0F4),
    onPrimaryContainer = Color(0xFF002021),
    secondary = Color(0xFF6A3FC8),
    secondaryContainer = Color(0xFFE9DDFF),
    tertiary = Color(0xFF7A5900),
    tertiaryContainer = Color(0xFFFFDEA1),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF80D4D8),
    onPrimary = Color(0xFF003739),
    primaryContainer = Color(0xFF004F52),
    onPrimaryContainer = Color(0xFF9CF0F4),
    secondary = Color(0xFFD0BCFF),
    secondaryContainer = Color(0xFF5225AE),
    tertiary = Color(0xFFF8BD2A),
    tertiaryContainer = Color(0xFF5C4200),
)

/** HQ follows the system (and Material You colors on Android 12+); kid screens are always dark. */
@Composable
fun RthTheme(forceDark: Boolean = false, content: @Composable () -> Unit) {
    val dark = forceDark || isSystemInDarkTheme()
    val scheme = when {
        !forceDark && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(LocalContext.current) else dynamicLightColorScheme(LocalContext.current)
        dark -> DarkScheme
        else -> LightScheme
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
