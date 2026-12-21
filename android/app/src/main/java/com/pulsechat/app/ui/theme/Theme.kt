package com.pulsechat.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = PulseTealLight,
    onPrimary = PulseOnTealLight,
    primaryContainer = PulseTealContainerLight,
    onPrimaryContainer = PulseOnTealContainerLight,
    secondary = PulseSecondaryLight,
    onSecondary = PulseOnSecondaryLight,
    secondaryContainer = PulseSecondaryContainerLight,
    onSecondaryContainer = PulseOnSecondaryContainerLight,
    tertiary = PulseTertiaryLight,
    onTertiary = PulseOnTertiaryLight,
    tertiaryContainer = PulseTertiaryContainerLight,
    onTertiaryContainer = PulseOnTertiaryContainerLight,
    background = PulseBackgroundLight,
    onBackground = PulseOnBackgroundLight,
    surface = PulseSurfaceLight,
    onSurface = PulseOnSurfaceLight,
    surfaceVariant = PulseSurfaceVariantLight,
    onSurfaceVariant = PulseOnSurfaceVariantLight,
    surfaceContainerLowest = PulseSurfaceContainerLowestLight,
    surfaceContainerLow = PulseSurfaceContainerLowLight,
    surfaceContainer = PulseSurfaceContainerLight,
    surfaceContainerHigh = PulseSurfaceContainerHighLight,
    surfaceContainerHighest = PulseSurfaceContainerHighestLight,
    outline = PulseOutlineLight,
    outlineVariant = PulseOutlineVariantLight,
    error = PulseErrorLight,
    onError = PulseOnErrorLight,
    errorContainer = PulseErrorContainerLight,
    onErrorContainer = PulseOnErrorContainerLight
)

private val DarkColorScheme = darkColorScheme(
    primary = PulseTealDark,
    onPrimary = PulseOnTealDark,
    primaryContainer = PulseTealContainerDark,
    onPrimaryContainer = PulseOnTealContainerDark,
    secondary = PulseSecondaryDark,
    onSecondary = PulseOnSecondaryDark,
    secondaryContainer = PulseSecondaryContainerDark,
    onSecondaryContainer = PulseOnSecondaryContainerDark,
    tertiary = PulseTertiaryDark,
    onTertiary = PulseOnTertiaryDark,
    tertiaryContainer = PulseTertiaryContainerDark,
    onTertiaryContainer = PulseOnTertiaryContainerDark,
    background = PulseBackgroundDark,
    onBackground = PulseOnBackgroundDark,
    surface = PulseSurfaceDark,
    onSurface = PulseOnSurfaceDark,
    surfaceVariant = PulseSurfaceVariantDark,
    onSurfaceVariant = PulseOnSurfaceVariantDark,
    surfaceContainerLowest = PulseSurfaceContainerLowestDark,
    surfaceContainerLow = PulseSurfaceContainerLowDark,
    surfaceContainer = PulseSurfaceContainerDark,
    surfaceContainerHigh = PulseSurfaceContainerHighDark,
    surfaceContainerHighest = PulseSurfaceContainerHighestDark,
    outline = PulseOutlineDark,
    outlineVariant = PulseOutlineVariantDark,
    error = PulseErrorDark,
    onError = PulseOnErrorDark,
    errorContainer = PulseErrorContainerDark,
    onErrorContainer = PulseOnErrorContainerDark
)

val PulseShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun PulseChatTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = PulseTypography,
        shapes = PulseShapes,
        content = content
    )
}
