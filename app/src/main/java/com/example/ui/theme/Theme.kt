package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

data class SemanticCodeColors(
    val keyword: Color,
    val type: Color,
    val string: Color,
    val comment: Color,
    val macro: Color,
    val number: Color,
    val warn: Color,
    val ok: Color,
    val isDark: Boolean
)

val LocalCodeColors = staticCompositionLocalOf {
    SemanticCodeColors(
        keyword = CodeKeywordDark,
        type = CodeTypeDark,
        string = CodeStringDark,
        comment = CodeCommentDark,
        macro = CodeMacroDark,
        number = CodeNumberDark,
        warn = AmberSolder,
        ok = PhosphorGreen,
        isDark = true
    )
}

private val DarkColorScheme = darkColorScheme(
    primary = SignalRed,
    onPrimary = Color.White,
    primaryContainer = SignalRedContainerDark,
    onPrimaryContainer = SignalRedSoft,
    secondary = UartCyan,
    onSecondary = Color(0xFF062030),
    secondaryContainer = UartCyanContainerDark,
    onSecondaryContainer = UartCyan,
    tertiary = PhosphorGreen,
    onTertiary = Color(0xFF052410),
    tertiaryContainer = PhosphorGreenContainerDark,
    onTertiaryContainer = PhosphorGreen,
    background = ObsidianBg,
    onBackground = InkDark,
    surface = CarbonSurface,
    onSurface = InkDark,
    surfaceVariant = SteelSurfaceHigh,
    onSurfaceVariant = InkMutedDark,
    surfaceContainerLowest = NavBarDark,
    surfaceContainerLow = ObsidianBg,
    surfaceContainer = CarbonSurface,
    surfaceContainerHigh = SteelSurfaceHigh,
    surfaceContainerHighest = SteelSurfaceHighest,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
    error = Color(0xFFFF5A52),
    onError = Color(0xFF2B0000),
    errorContainer = Color(0xFF4F1412),
    onErrorContainer = Color(0xFFFFB4AB)
)

private val LightColorScheme = lightColorScheme(
    primary = SignalRedDark,
    onPrimary = Color.White,
    primaryContainer = SignalRedContainerLight,
    onPrimaryContainer = SignalRedDark,
    secondary = UartCyanDark,
    onSecondary = Color.White,
    secondaryContainer = UartCyanContainerLight,
    onSecondaryContainer = UartCyanDark,
    tertiary = PhosphorGreenDark,
    onTertiary = Color.White,
    tertiaryContainer = PhosphorGreenContainerLight,
    onTertiaryContainer = PhosphorGreenDark,
    background = PaperBg,
    onBackground = InkLight,
    surface = PaperSurface,
    onSurface = InkLight,
    surfaceVariant = PaperSurfaceHigh,
    onSurfaceVariant = InkMutedLight,
    surfaceContainerLowest = PaperSurface,
    surfaceContainerLow = PaperBg,
    surfaceContainer = PaperSurface,
    surfaceContainerHigh = PaperSurfaceHigh,
    surfaceContainerHighest = PaperSurfaceHighest,
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

private val WorkbenchShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

@Composable
fun IdfStudioTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val codeColors = if (darkTheme) {
        SemanticCodeColors(
            keyword = CodeKeywordDark,
            type = CodeTypeDark,
            string = CodeStringDark,
            comment = CodeCommentDark,
            macro = CodeMacroDark,
            number = CodeNumberDark,
            warn = AmberSolder,
            ok = PhosphorGreen,
            isDark = true
        )
    } else {
        SemanticCodeColors(
            keyword = CodeKeywordLight,
            type = CodeTypeLight,
            string = CodeStringLight,
            comment = CodeCommentLight,
            macro = CodeMacroLight,
            number = CodeNumberLight,
            warn = AmberSolderDark,
            ok = PhosphorGreenDark,
            isDark = false
        )
    }

    CompositionLocalProvider(LocalCodeColors provides codeColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = WorkbenchShapes,
            content = content
        )
    }
}
