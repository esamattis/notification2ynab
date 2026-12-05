package fi.esamatti.notification2ynab.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/*
 * Palette modeled on the official YNAB mobile app: a near-black navy background, slightly lighter
 * navy "cards", an indigo/periwinkle accent for buttons, links and the selected navigation item,
 * and a lime green reserved for positive amounts.
 */

private val Indigo = Color(0xFF5560FF)
private val IndigoLight = Color(0xFF7D86FF)
private val Lime = Color(0xFF8BC34A)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF4A52E8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE2E4FF),
    onPrimaryContainer = Color(0xFF14186B),
    secondary = Color(0xFF555A80),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE2E4FF),
    onSecondaryContainer = Color(0xFF1B1F5E),
    tertiary = Color(0xFF3F7D12),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD9F2BF),
    onTertiaryContainer = Color(0xFF173300),
    error = Color(0xFFC4283A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDADC),
    onErrorContainer = Color(0xFF41000A),
    background = Color(0xFFF3F4F9),
    onBackground = Color(0xFF12131F),
    surface = Color(0xFFF3F4F9),
    onSurface = Color(0xFF12131F),
    surfaceVariant = Color(0xFFE3E4EE),
    onSurfaceVariant = Color(0xFF555869),
    surfaceTint = Color(0xFF4A52E8),
    outline = Color(0xFF7A7D90),
    outlineVariant = Color(0xFFD5D7E3),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFE3E4EE),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFECEDF5),
    surfaceContainerHighest = Color(0xFFE3E4EE),
    inverseSurface = Color(0xFF15172A),
    inverseOnSurface = Color(0xFFF1F1F7),
    inversePrimary = IndigoLight,
)

private val DarkColorScheme = darkColorScheme(
    primary = Indigo,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF2D3170),
    onPrimaryContainer = Color(0xFFDDE0FF),
    secondary = IndigoLight,
    onSecondary = Color(0xFF0B0C1A),
    secondaryContainer = Color(0xFF2B2F66),
    onSecondaryContainer = Color(0xFFFFFFFF),
    tertiary = Lime,
    onTertiary = Color(0xFF102000),
    tertiaryContainer = Color(0xFF233A12),
    onTertiaryContainer = Color(0xFFCDEDA9),
    error = Color(0xFFFF6B78),
    onError = Color(0xFF3A0008),
    errorContainer = Color(0xFF5A1620),
    onErrorContainer = Color(0xFFFFDADC),
    background = Color(0xFF07080F),
    onBackground = Color(0xFFF1F1F7),
    surface = Color(0xFF07080F),
    onSurface = Color(0xFFF1F1F7),
    surfaceVariant = Color(0xFF22253A),
    onSurfaceVariant = Color(0xFFB4B6C8),
    surfaceTint = Indigo,
    outline = Color(0xFF6E7189),
    outlineVariant = Color(0xFF2A2D44),
    surfaceBright = Color(0xFF2A2D44),
    surfaceDim = Color(0xFF07080F),
    surfaceContainerLowest = Color(0xFF0E0F1C),
    surfaceContainerLow = Color(0xFF15172A),
    surfaceContainer = Color(0xFF181A2E),
    surfaceContainerHigh = Color(0xFF1F2238),
    surfaceContainerHighest = Color(0xFF282B44),
    inverseSurface = Color(0xFFF1F1F7),
    inverseOnSurface = Color(0xFF15172A),
    inversePrimary = Color(0xFF4A52E8),
)

/**
 * Generously rounded shapes in the YNAB style: cards and sheets use large radii, small elements
 * (chips, badges, menus) stay moderately rounded. Buttons keep Material's full pill shape.
 */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Default Material typography with heavier title/headline weights to match YNAB's bold headings. */
private val AppTypography = Typography().run {
    copy(
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Bold),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

/**
 * Material 3 theme for Notification2YNAB with a fixed YNAB-inspired palette for light and dark
 * modes. Dynamic (Material You) color is intentionally not used so the app keeps a consistent look.
 */
@Composable
fun Notification2YnabTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        shapes = AppShapes,
        typography = AppTypography,
        content = content,
    )
}

/**
 * Color for a signed money amount: inflows (positive) use the green accent like YNAB, outflows and
 * zero use the regular content color.
 */
@Composable
@ReadOnlyComposable
fun amountColor(milliunits: Long): Color =
    if (milliunits > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
