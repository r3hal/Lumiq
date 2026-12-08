package app.lumiq.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

object Palette {
    val ink = Color(0xFF0B0B10)
    val panel = Color(0xFF16161F)
    val raised = Color(0xFF1F1F2B)
    val stroke = Color.White.copy(alpha = 0.07f)
    val glass = Color.White.copy(alpha = 0.10f)
    val onImage = Color(0x8C0B0B10)
    val frost = Color(0xA6141420)
    val frostEdge = Color.White.copy(alpha = 0.14f)
    val text = Color(0xFFF6F5FA)
    val muted = Color(0xFF9C9AAB)
    val accent = Color(0xFFAEA2FF)
    val accentStrong = Color(0xFF6551D8)
    val danger = Color(0xFFFF6B6B)
    val paper = Color(0.95f, 0.94f, 0.90f)
    val mint = Color(0.45f, 0.74f, 0.58f)
    val yellow = Color(237, 202, 103)
    val orange = Color(0xFFFF9F0A)

    val irisGradient: Brush get() = Brush.linearGradient(listOf(Color(0xFF7B67F0), Color(0xFF5140C4)))
}

object Brand {
    val ink = Color(0xFF15151D)
    val porcelain = Color(0xFFF6F5FA)
    val iris = Color(0xFF6551D8)
    val softIris = Color(0xFFAEA2FF)
}

@Composable
fun LumiqTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.accent,
            onPrimary = Color(0xFF14102E),
            secondary = Palette.mint,
            background = Palette.ink,
            onBackground = Palette.text,
            surface = Palette.ink,
            onSurface = Palette.text,
            surfaceVariant = Palette.panel,
            onSurfaceVariant = Palette.muted,
            surfaceTint = Color.Transparent,
            surfaceContainerLowest = Palette.ink,
            surfaceContainerLow = Palette.panel,
            surfaceContainer = Palette.raised,
            surfaceContainerHigh = Palette.raised,
            surfaceContainerHighest = Palette.raised,
            outline = Palette.stroke,
            outlineVariant = Palette.stroke,
            error = Palette.danger,
        ),
        content = content,
    )
}
