package com.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.intui.standalone.theme.IntUiTheme
import org.jetbrains.jewel.intui.standalone.theme.dark
import org.jetbrains.jewel.intui.standalone.theme.darkThemeDefinition
import org.jetbrains.jewel.intui.standalone.theme.default
import org.jetbrains.jewel.intui.standalone.theme.light
import org.jetbrains.jewel.intui.standalone.theme.lightThemeDefinition
import org.jetbrains.jewel.ui.ComponentStyling

object AppColors {
    var isDark by mutableStateOf(true)

    val Background: Color get() = if (isDark) Color(0xFF1E1F22) else Color(0xFFF7F8FA)
    val Surface: Color get() = if (isDark) Color(0xFF2B2D30) else Color(0xFFFFFFFF)
    val SurfaceElevated: Color get() = if (isDark) Color(0xFF313438) else Color(0xFFEBECF0)
    val Border: Color get() = if (isDark) Color(0xFF393B40) else Color(0xFFD3D5DB)
    val Primary: Color get() = if (isDark) Color(0xFF3574F0) else Color(0xFF3574F0)
    val Secondary: Color get() = if (isDark) Color(0xFF57965C) else Color(0xFF369650)
    val Warning: Color get() = if (isDark) Color(0xFFE0A526) else Color(0xFFC27D0E)
    val Danger: Color get() = if (isDark) Color(0xFFDB5C5C) else Color(0xFFD93838)
    val TextPrimary: Color get() = if (isDark) Color(0xFFDFE1E5) else Color(0xFF1E1F22)
    val TextSecondary: Color get() = if (isDark) Color(0xFFB4B8BF) else Color(0xFF4E5157)
    val TextMuted: Color get() = if (isDark) Color(0xFF6F737A) else Color(0xFF818594)
}

private val AppDarkColorScheme = darkColorScheme(
    primary = Color(0xFF3574F0),
    secondary = Color(0xFF57965C),
    tertiary = Color(0xFFE0A526),
    background = Color(0xFF1E1F22),
    surface = Color(0xFF2B2D30),
    surfaceVariant = Color(0xFF313438),
    outline = Color(0xFF393B40),
    onBackground = Color(0xFFDFE1E5),
    onSurface = Color(0xFFDFE1E5),
    onSurfaceVariant = Color(0xFFB4B8BF),
    error = Color(0xFFDB5C5C)
)

private val AppLightColorScheme = lightColorScheme(
    primary = Color(0xFF3574F0),
    secondary = Color(0xFF369650),
    tertiary = Color(0xFFC27D0E),
    background = Color(0xFFF7F8FA),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFEBECF0),
    outline = Color(0xFFD3D5DB),
    onBackground = Color(0xFF1E1F22),
    onSurface = Color(0xFF1E1F22),
    onSurfaceVariant = Color(0xFF4E5157),
    error = Color(0xFFD93838)
)

val MonospaceFont = FontFamily.Monospace

@Composable
fun HaroDbTheme(isDark: Boolean = AppColors.isDark, content: @Composable () -> Unit) {
    AppColors.isDark = isDark
    val themeDef = if (isDark) JewelTheme.darkThemeDefinition() else JewelTheme.lightThemeDefinition()
    val styling = if (isDark) ComponentStyling.default().dark() else ComponentStyling.default().light()

    IntUiTheme(
        theme = themeDef,
        styling = styling,
        swingCompatMode = true
    ) {
        MaterialTheme(
            colorScheme = if (isDark) AppDarkColorScheme else AppLightColorScheme,
            content = content
        )
    }
}
