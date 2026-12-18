package cn.jlu.schedule.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFF2F5DA8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE6FF),
    onPrimaryContainer = Color(0xFF0A1D3D),
    secondary = Color(0xFF2E7D6B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFC9EFE4),
    onSecondaryContainer = Color(0xFF062E25),
    tertiary = Color(0xFF8A5A2B),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE2C2),
    onTertiaryContainer = Color(0xFF3D1F00),
    background = Color(0xFFF6F8FC),
    onBackground = Color(0xFF141A22),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF141A22),
    surfaceVariant = Color(0xFFE7EDF6),
    onSurfaceVariant = Color(0xFF485365),
    surfaceTint = Color(0xFF2F5DA8),
    inverseSurface = Color(0xFF2B323D),
    inverseOnSurface = Color(0xFFEEF1F7),
    inversePrimary = Color(0xFFA9C6FF),
    outline = Color(0xFF7C889B),
    outlineVariant = Color(0xFFC9D3E2),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFF6F8FC),
    surfaceDim = Color(0xFFDCE4EF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF1F5FB),
    surfaceContainer = Color(0xFFECF1F9),
    surfaceContainerHigh = Color(0xFFE5ECF5),
    surfaceContainerHighest = Color(0xFFDEE6F1)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9EC1FF),
    onPrimary = Color(0xFF0A2D5C),
    primaryContainer = Color(0xFF1D3F73),
    onPrimaryContainer = Color(0xFFD8E5FF),
    secondary = Color(0xFF7ED6C0),
    onSecondary = Color(0xFF00382E),
    secondaryContainer = Color(0xFF145044),
    onSecondaryContainer = Color(0xFFC6F3E7),
    tertiary = Color(0xFFF2BE8A),
    onTertiary = Color(0xFF48290A),
    tertiaryContainer = Color(0xFF653E1B),
    onTertiaryContainer = Color(0xFFFFE2C4),
    background = Color(0xFF0F141B),
    onBackground = Color(0xFFE6EDF7),
    surface = Color(0xFF181F29),
    onSurface = Color(0xFFE6EDF7),
    surfaceVariant = Color(0xFF2A3545),
    onSurfaceVariant = Color(0xFFBCC8D9),
    surfaceTint = Color(0xFF9EC1FF),
    inverseSurface = Color(0xFFE6EDF7),
    inverseOnSurface = Color(0xFF1B2430),
    inversePrimary = Color(0xFF2F5DA8),
    outline = Color(0xFF8A97AA),
    outlineVariant = Color(0xFF3A4658),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF2A3646),
    surfaceDim = Color(0xFF0F141B),
    surfaceContainerLowest = Color(0xFF0B1016),
    surfaceContainerLow = Color(0xFF151C25),
    surfaceContainer = Color(0xFF1B2430),
    surfaceContainerHigh = Color(0xFF222D3B),
    surfaceContainerHighest = Color(0xFF2A3646)
)

val CoursePalette = listOf(
    Color(0xFF3B6FB6), Color(0xFFC27A32), Color(0xFF3C8F6E), Color(0xFF8B5CB8),
    Color(0xFF2C8A8A), Color(0xFFBC5C78), Color(0xFF7A8F36), Color(0xFF5866B8)
)

/** 主题色预设。 */
data class ThemePreset(
    val id: String,
    val label: String,
    val swatch: Color,
    val light: ColorScheme,
    val dark: ColorScheme
)

private fun blend(base: Color, tint: Color, amount: Float): Color = Color(
    red = base.red * (1f - amount) + tint.red * amount,
    green = base.green * (1f - amount) + tint.green * amount,
    blue = base.blue * (1f - amount) + tint.blue * amount,
    alpha = 1f
)

private fun keepLight(
    primary: Long, onPrimary: Long, primaryContainer: Long, onPrimaryContainer: Long,
    secondary: Long, onSecondary: Long, secondaryContainer: Long, onSecondaryContainer: Long,
    tertiary: Long, onTertiary: Long, tertiaryContainer: Long, onTertiaryContainer: Long,
    inversePrimary: Long
): ColorScheme {
    val p = Color(primary)
    return LightColors.copy(
        primary = p,
        onPrimary = Color(onPrimary),
        primaryContainer = Color(primaryContainer),
        onPrimaryContainer = Color(onPrimaryContainer),
        secondary = Color(secondary),
        onSecondary = Color(onSecondary),
        secondaryContainer = Color(secondaryContainer),
        onSecondaryContainer = Color(onSecondaryContainer),
        tertiary = Color(tertiary),
        onTertiary = Color(onTertiary),
        tertiaryContainer = Color(tertiaryContainer),
        onTertiaryContainer = Color(onTertiaryContainer),
        surfaceTint = p,
        inversePrimary = Color(inversePrimary),
        background = blend(Color(0xFFF7F8FB), p, 0.025f),
        surface = Color(0xFFFFFFFF),
        surfaceVariant = blend(Color(0xFFE8ECF3), p, 0.06f),
        outlineVariant = blend(Color(0xFFCFD6E2), p, 0.12f),
        surfaceBright = blend(Color(0xFFF7F8FB), p, 0.025f),
        surfaceDim = blend(Color(0xFFDDE3ED), p, 0.08f),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = blend(Color(0xFFF3F5F9), p, 0.04f),
        surfaceContainer = blend(Color(0xFFEFF2F7), p, 0.05f),
        surfaceContainerHigh = blend(Color(0xFFE9EDF4), p, 0.06f),
        surfaceContainerHighest = blend(Color(0xFFE2E8F0), p, 0.07f)
    )
}

private fun keepDark(
    primary: Long, onPrimary: Long, primaryContainer: Long, onPrimaryContainer: Long,
    secondary: Long, onSecondary: Long, secondaryContainer: Long, onSecondaryContainer: Long,
    tertiary: Long, onTertiary: Long, tertiaryContainer: Long, onTertiaryContainer: Long,
    inversePrimary: Long
): ColorScheme {
    val p = Color(primary)
    return DarkColors.copy(
        primary = p,
        onPrimary = Color(onPrimary),
        primaryContainer = Color(primaryContainer),
        onPrimaryContainer = Color(onPrimaryContainer),
        secondary = Color(secondary),
        onSecondary = Color(onSecondary),
        secondaryContainer = Color(secondaryContainer),
        onSecondaryContainer = Color(onSecondaryContainer),
        tertiary = Color(tertiary),
        onTertiary = Color(onTertiary),
        tertiaryContainer = Color(tertiaryContainer),
        onTertiaryContainer = Color(onTertiaryContainer),
        surfaceTint = p,
        inversePrimary = Color(inversePrimary),
        background = blend(Color(0xFF111418), p, 0.025f),
        surface = blend(Color(0xFF191D23), p, 0.03f),
        surfaceVariant = blend(Color(0xFF2B333F), p, 0.08f),
        outlineVariant = blend(Color(0xFF3D4857), p, 0.12f),
        surfaceBright = blend(Color(0xFF2C3745), p, 0.07f),
        surfaceDim = blend(Color(0xFF0F1318), p, 0.04f),
        surfaceContainerLowest = blend(Color(0xFF0C0F13), p, 0.03f),
        surfaceContainerLow = blend(Color(0xFF161B21), p, 0.04f),
        surfaceContainer = blend(Color(0xFF1C222A), p, 0.05f),
        surfaceContainerHigh = blend(Color(0xFF232B35), p, 0.05f),
        surfaceContainerHighest = blend(Color(0xFF2B3541), p, 0.06f)
    )
}

val ThemePresets: List<ThemePreset> = listOf(
    ThemePreset("blue", "海蓝", Color(0xFF2F5DA8), LightColors, DarkColors),
    ThemePreset(
        id = "green", label = "松绿", swatch = Color(0xFF2E7D5B),
        light = keepLight(
            0xFF2E7D5B, 0xFFFFFFFF, 0xFFD5F4E3, 0xFF06301F,
            0xFF3A7F6A, 0xFFFFFFFF, 0xFFCCEFE3, 0xFF052C21,
            0xFF9A6A2F, 0xFFFFFFFF, 0xFFFFE4C2, 0xFF3E2200, 0xFF96D8B8
        ),
        dark = keepDark(
            0xFF8ED9B6, 0xFF063824, 0xFF1F5A40, 0xFFD0F6E3,
            0xFF7DD3BC, 0xFF05372C, 0xFF1B5144, 0xFFC7F3E7,
            0xFFF0BD86, 0xFF482A0A, 0xFF633F1C, 0xFFFFE2C4, 0xFF2E7D5B
        )
    ),
    ThemePreset(
        id = "purple", label = "紫罗兰", swatch = Color(0xFF6A4FB8),
        light = keepLight(
            0xFF6A4FB8, 0xFFFFFFFF, 0xFFE8DEFF, 0xFF23104F,
            0xFF7A5EA8, 0xFFFFFFFF, 0xFFEADDF8, 0xFF29163F,
            0xFFA25A80, 0xFFFFFFFF, 0xFFFFD9E8, 0xFF42122A, 0xFFC9B7FF
        ),
        dark = keepDark(
            0xFFC9B7FF, 0xFF321C69, 0xFF49318A, 0xFFE9DEFF,
            0xFFD3BFF7, 0xFF3A2857, 0xFF523E74, 0xFFEDDFFF,
            0xFFF5B4D2, 0xFF591D38, 0xFF7A3456, 0xFFFFD9E8, 0xFF6A4FB8
        )
    ),
    ThemePreset(
        id = "orange", label = "琥珀橙", swatch = Color(0xFFB5651D),
        light = keepLight(
            0xFFB5651D, 0xFFFFFFFF, 0xFFFFE2C4, 0xFF3F2000,
            0xFF8A6A3B, 0xFFFFFFFF, 0xFFF3E2C7, 0xFF2C1E08,
            0xFF2F7D8E, 0xFFFFFFFF, 0xFFC9EEF5, 0xFF04323C, 0xFFFFB77A
        ),
        dark = keepDark(
            0xFFFFB77A, 0xFF4B2500, 0xFF6A3C12, 0xFFFFE2C4,
            0xFFE2C28F, 0xFF422F12, 0xFF5B4524, 0xFFF6E3C5,
            0xFF8FD3E0, 0xFF04333D, 0xFF1E4E5A, 0xFFC9EEF5, 0xFFB5651D
        )
    ),
    ThemePreset(
        id = "pink", label = "樱粉", swatch = Color(0xFFB3476C),
        light = keepLight(
            0xFFB3476C, 0xFFFFFFFF, 0xFFFFD9E4, 0xFF45091F,
            0xFF7E5A8C, 0xFFFFFFFF, 0xFFF1DDF5, 0xFF2F1738,
            0xFF3F7F8F, 0xFFFFFFFF, 0xFFC9EEF5, 0xFF04323C, 0xFFFFB1C8
        ),
        dark = keepDark(
            0xFFFFB1C8, 0xFF5E1130, 0xFF7D2A4A, 0xFFFFD9E4,
            0xFFD9BCE2, 0xFF452352, 0xFF5C3568, 0xFFF1DDF5,
            0xFF8FD3E0, 0xFF04333D, 0xFF1E4E5A, 0xFFC9EEF5, 0xFFB3476C
        )
    )
)

fun themePreset(id: String?): ThemePreset =
    ThemePresets.firstOrNull { it.id == id } ?: ThemePresets.first()

@Composable
fun JluTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    themeColor: String = "blue",
    content: @Composable () -> Unit
) {
    val typography = Typography(
        headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp),
        titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, lineHeight = 25.sp),
        titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 21.sp),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
        labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, lineHeight = 14.sp)
    )
    val preset = themePreset(themeColor)
    MaterialTheme(colorScheme = if (darkTheme) preset.dark else preset.light, typography = typography, content = content)
}