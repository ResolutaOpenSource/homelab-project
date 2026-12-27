package com.rackpocket.app.ui.kit

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.rackpocket.app.core.model.ServiceKind
import com.rackpocket.app.core.store.ThemeChoice

/** Status-light colours used across the app. */
object Led {
    val ok = Color(0xFF3DDC84)
    val warn = Color(0xFFFFB020)
    val bad = Color(0xFFEF5350)
    val idle = Color(0xFF7A8494)
}

val ServiceKind.color: Color get() = Color(accent)

private val Graphite = darkColorScheme(
    primary = Color(0xFFFFB020),
    onPrimary = Color(0xFF2B1D00),
    primaryContainer = Color(0xFF4A3300),
    onPrimaryContainer = Color(0xFFFFDDA6),
    secondary = Color(0xFF8FB4FF),
    onSecondary = Color(0xFF0B2552),
    background = Color(0xFF111418),
    onBackground = Color(0xFFE4E7EC),
    surface = Color(0xFF111418),
    onSurface = Color(0xFFE4E7EC),
    surfaceVariant = Color(0xFF2A303A),
    onSurfaceVariant = Color(0xFFA9B2C0),
    surfaceContainerLowest = Color(0xFF0C0E11),
    surfaceContainerLow = Color(0xFF171B21),
    surfaceContainer = Color(0xFF1C2128),
    surfaceContainerHigh = Color(0xFF242A33),
    surfaceContainerHighest = Color(0xFF2D343F),
    outline = Color(0xFF596273),
    outlineVariant = Color(0xFF353C48),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF4A0A06),
    errorContainer = Color(0xFF5C1712),
    onErrorContainer = Color(0xFFFFDAD5),
)

private val Paper = lightColorScheme(
    primary = Color(0xFF8A5A00),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDDA6),
    onPrimaryContainer = Color(0xFF2B1D00),
    secondary = Color(0xFF2F5DB3),
    onSecondary = Color.White,
    background = Color(0xFFF6F7F9),
    onBackground = Color(0xFF181C22),
    surface = Color(0xFFF6F7F9),
    onSurface = Color(0xFF181C22),
    surfaceVariant = Color(0xFFE1E5EC),
    onSurfaceVariant = Color(0xFF4A5261),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEEF0F4),
    surfaceContainerHigh = Color(0xFFE7EAEF),
    surfaceContainerHighest = Color(0xFFDFE3EA),
    outline = Color(0xFF7A8494),
    outlineVariant = Color(0xFFCBD1DB),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

@Composable
fun RackTheme(choice: ThemeChoice, content: @Composable () -> Unit) {
    val dark = when (choice) {
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
        ThemeChoice.LIGHT -> false
        ThemeChoice.DARK -> true
    }
    MaterialTheme(colorScheme = if (dark) Graphite else Paper, content = content)
}
