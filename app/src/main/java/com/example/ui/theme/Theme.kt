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
    primary = EspressifRed,
    onPrimary = Color.White,
    primaryContainer = EspressifRedContainerDark,
    onPrimaryContainer = EspressifOnContainerDark,
    secondary = UartCyan,
    onSecondary = Color(0xFF052030),
    secondaryContainer = UartCyanContainerDark,
    onSecondaryContainer = UartCyan,
    tertiary = PhosphorGreen,
    onTertiary = Color(0xFF06230F),
    tertiaryContainer = PhosphorGreenContainerDark,
    onTertiaryContainer = PhosphorGreen,
    background = VscEditorBg,
    onBackground = VscInkStrong,
    surface = VscPanelBg,
    onSurface = VscInk,
    surfaceVariant = VscSurfaceHigh,
    onSurfaceVariant = VscInkMuted,
    surfaceContainerLowest = VscChromeBg,
    surfaceContainerLow = VscEditorBg,
    surfaceContainer = VscPanelBg,
    surfaceContainerHigh = VscSurfaceHigh,
    surfaceContainerHighest = VscSurfaceHighest,
    outline = VscOutline,
    outlineVariant = VscOutlineVariant,
    error = SignalRed,
    onError = Color(0xFF3B0004),
    errorContainer = Color(0xFF521419),
    onErrorContainer = Color(0xFFFFC7C4)
)

private val LightColorScheme = lightColorScheme(
    primary = EspressifRedDark,
    onPrimary = Color.White,
    primaryContainer = EspressifRedContainerLight,
    onPrimaryContainer = EspressifOnContainerLight,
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
    error = SignalRedDark,
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

// Crisp minimalist IDE geometry (VS Code / Eclipse proportions)
private val WorkbenchShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(12.dp)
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
