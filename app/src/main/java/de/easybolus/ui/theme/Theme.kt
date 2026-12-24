package de.easybolus.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import de.easybolus.data.settings.AccentColorOption
import de.easybolus.data.settings.ThemeMode

private val LightColorScheme = lightColorScheme(
    primary = GmailPrimaryLight,
    onPrimary = CardWhite,
    primaryContainer = GmailContainerLight,
    onPrimaryContainer = OnGmailContainerLight,
    secondary = GmailPrimaryLight,
    onSecondary = CardWhite,
    secondaryContainer = GmailContainerLight,
    onSecondaryContainer = OnGmailContainerLight,
    background = SurfaceLight,
    onBackground = TextPrimary,
    surface = CardWhite,
    onSurface = TextPrimary,
    surfaceContainer = NavBarLight,
    surfaceContainerLow = CardWhite,
    surfaceContainerHigh = Color(0xFFE6E8EF),
    surfaceVariant = Color(0xFFE8EAEE),
    onSurfaceVariant = TextSecondary,
    outlineVariant = Color(0xFFDADCE0)
)

private val DarkColorScheme = darkColorScheme(
    primary = GmailPrimaryDark,
    onPrimary = Color(0xFF1A2949),
    primaryContainer = GmailContainerDark,
    onPrimaryContainer = OnGmailContainerDark,
    secondary = GmailPrimaryDark,
    onSecondary = Color(0xFF1A2949),
    secondaryContainer = GmailContainerDark,
    onSecondaryContainer = OnGmailContainerDark,
    background = SurfaceDark,
    onBackground = TextPrimaryDark,
    surface = CardDark,
    onSurface = TextPrimaryDark,
    surfaceContainer = NavBarDark,
    surfaceContainerLow = CardDark,
    surfaceContainerHigh = Color(0xFF26282D),
    surfaceVariant = Color(0xFF25272C),
    onSurfaceVariant = TextSecondaryDark,
    outlineVariant = Color(0xFF2C2E33)
)

@Composable
fun isEasyBolusDarkTheme(themeMode: ThemeMode): Boolean = when (themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun EasyBolusTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accentColor: AccentColorOption = AccentColorOption.SYSTEM,
    content: @Composable () -> Unit
) {
    val isDark = isEasyBolusDarkTheme(themeMode)
    val context = LocalContext.current

    val baseScheme = if (accentColor == AccentColorOption.SYSTEM && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (isDark) {
            val dynamic = dynamicDarkColorScheme(context)
            DarkColorScheme.copy(
                primary = dynamic.primary,
                onPrimary = dynamic.onPrimary,
                primaryContainer = dynamic.primaryContainer,
                onPrimaryContainer = dynamic.onPrimaryContainer,
                secondary = dynamic.secondary,
                onSecondary = dynamic.onSecondary,
                secondaryContainer = dynamic.secondaryContainer,
                onSecondaryContainer = dynamic.onSecondaryContainer,
                tertiary = dynamic.tertiary,
                onTertiary = dynamic.onTertiary
            )
        } else {
            val dynamic = dynamicLightColorScheme(context)
            LightColorScheme.copy(
                primary = dynamic.primary,
                onPrimary = dynamic.onPrimary,
                primaryContainer = dynamic.primaryContainer,
                onPrimaryContainer = dynamic.onPrimaryContainer,
                secondary = dynamic.secondary,
                onSecondary = dynamic.onSecondary,
                secondaryContainer = dynamic.secondaryContainer,
                onSecondaryContainer = dynamic.onSecondaryContainer,
                tertiary = dynamic.tertiary,
                onTertiary = dynamic.onTertiary
            )
        }
    } else {
        val seed = Color(accentColor.colorHex ?: 0xFF1A73E8L)
        if (isDark) {
            val primary = lerp(seed, Color.White, 0.16f)
            val onPrimary = if (primary.luminance() > 0.55f) Color(0xFF111215) else Color.White
            val container = lerp(seed, Color(0xFF1C1D21), 0.65f)
            val onContainer = lerp(seed, Color.White, 0.80f)
            DarkColorScheme.copy(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = container,
                onPrimaryContainer = onContainer,
                secondary = primary,
                onSecondary = onPrimary,
                secondaryContainer = container,
                onSecondaryContainer = onContainer
            )
        } else {
            val onPrimary = if (seed.luminance() > 0.55f) Color(0xFF111215) else Color.White
            val container = lerp(seed, Color.White, 0.84f)
            val onContainer = lerp(seed, Color.Black, 0.55f)
            LightColorScheme.copy(
                primary = seed,
                onPrimary = onPrimary,
                primaryContainer = container,
                onPrimaryContainer = onContainer,
                secondary = seed,
                onSecondary = onPrimary,
                secondaryContainer = container,
                onSecondaryContainer = onContainer
            )
        }
    }

    MaterialTheme(
        colorScheme = baseScheme,
        content = content
    )
}
