package com.accounthub.app.ui.theme

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.accounthub.app.domain.model.FontScale
import com.accounthub.app.ui.ThemePreference

internal val HubAccent = Color(0xFF13745D)
internal val HubDarkCanvas = Color(0xFF08080A)

private fun hubColors(dark: Boolean): androidx.compose.material3.ColorScheme {
    val canvas = if (dark) HubDarkCanvas else Color.White
    val surface = if (dark) Color(0xFF121215) else Color(0xFFF5F5F7)
    val ink = if (dark) Color.White else Color.Black
    val onInk = if (dark) Color.Black else Color.White
    val secondaryInk = ink.copy(alpha = 0.55f).compositeOver(surface)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = ink,
        onPrimary = onInk,
        primaryContainer = surface,
        onPrimaryContainer = ink,
        inversePrimary = onInk,
        secondary = ink,
        onSecondary = onInk,
        secondaryContainer = surface,
        onSecondaryContainer = ink,
        tertiary = ink,
        onTertiary = onInk,
        tertiaryContainer = surface,
        onTertiaryContainer = ink,
        error = ink,
        onError = onInk,
        errorContainer = surface,
        onErrorContainer = ink,
        background = canvas,
        onBackground = ink,
        surface = canvas,
        onSurface = ink,
        surfaceVariant = surface,
        onSurfaceVariant = secondaryInk,
        surfaceTint = canvas,
        inverseSurface = ink,
        inverseOnSurface = onInk,
        outline = secondaryInk,
        outlineVariant = ink.copy(alpha = 0.24f).compositeOver(surface),
        scrim = Color.Black,
        surfaceBright = canvas,
        surfaceDim = surface,
        surfaceContainerLowest = canvas,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surface,
        surfaceContainerHighest = surface,
        primaryFixed = ink,
        primaryFixedDim = ink,
        onPrimaryFixed = onInk,
        onPrimaryFixedVariant = onInk,
        secondaryFixed = ink,
        secondaryFixedDim = ink,
        onSecondaryFixed = onInk,
        onSecondaryFixedVariant = onInk,
        tertiaryFixed = ink,
        tertiaryFixedDim = ink,
        onTertiaryFixed = onInk,
        onTertiaryFixedVariant = onInk,
    )
}

private val StaticLightColors = hubColors(false)
private val StaticDarkColors = hubColors(true)

@Immutable
data class HubDensity(
    val pagePadding: Dp,
    val cardPadding: Dp,
    val cardSpacing: Dp,
    val sectionSpacing: Dp,
    val rowSpacing: Dp,
    val iconBadgeSize: Dp,
    val quotaBarHeight: Dp,
    val largeText: Boolean = false,
)

val LocalHubDensity = staticCompositionLocalOf { densityFor(FontScale.DEFAULT) }

fun densityFor(fontScale: FontScale): HubDensity = when (fontScale) {
    FontScale.SMALL -> HubDensity(12.dp, 12.dp, 8.dp, 8.dp, 4.dp, 32.dp, 6.dp)
    FontScale.DEFAULT -> HubDensity(16.dp, 14.dp, 10.dp, 10.dp, 6.dp, 36.dp, 7.dp)
    FontScale.LARGE -> HubDensity(16.dp, 16.dp, 12.dp, 12.dp, 8.dp, 40.dp, 8.dp, largeText = true)
}

internal fun useStackedRows(widthDp: Int, systemFontScale: Float, largeText: Boolean): Boolean =
    widthDp in 1..359 || systemFontScale >= 1.3f || largeText

@Composable
internal fun useStackedRows(): Boolean =
    useStackedRows(LocalConfiguration.current.screenWidthDp, LocalDensity.current.fontScale, LocalHubDensity.current.largeText)

fun typographyFor(fontScale: FontScale): Typography {
    val factor = when (fontScale) {
        FontScale.SMALL -> 0.88f
        FontScale.DEFAULT -> 1.0f
        FontScale.LARGE -> 1.15f
    }
    fun scaled(size: Float, line: Float, weight: FontWeight = FontWeight.Normal, letter: Float = 0f): TextStyle =
        TextStyle(
            fontSize = (size * factor).coerceAtLeast(if (size >= 14f) 14f else 12f).sp,
            lineHeight = (line * factor).coerceAtLeast(16f).sp,
            fontWeight = weight,
            letterSpacing = letter.sp,
            fontFeatureSettings = "tnum",
        )
    return Typography(
        headlineSmall = scaled(22f, 28f, FontWeight.SemiBold),
        titleLarge = scaled(20f, 26f, FontWeight.SemiBold),
        titleMedium = scaled(16f, 22f, FontWeight.SemiBold, 0.1f),
        titleSmall = scaled(14f, 20f, FontWeight.Medium, 0.1f),
        bodyLarge = scaled(15f, 22f, FontWeight.Normal, 0.15f),
        bodyMedium = scaled(16f, 22f, FontWeight.Normal, 0.15f),
        bodySmall = scaled(12f, 17f, FontWeight.Normal, 0.2f),
        labelLarge = scaled(14f, 20f, FontWeight.Medium, 0.1f),
        labelMedium = scaled(12f, 16f, FontWeight.Medium, 0.25f),
        labelSmall = scaled(11f, 15f, FontWeight.Medium, 0.25f),
    )
}

val TextStyle.tabularNumbers: TextStyle
    get() = copy(fontFeatureSettings = "tnum")

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AccountHubTheme(
    themePreference: ThemePreference,
    fontScale: FontScale,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }
    val context = LocalContext.current
    val activity = context.findComponentActivity()
    DisposableEffect(activity, darkTheme) {
        if (activity != null) {
            val style = if (darkTheme) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                )
            }
            activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        }
        onDispose { }
    }
    val colorScheme = if (darkTheme) StaticDarkColors else StaticLightColors
    val pagePadding = if (LocalConfiguration.current.screenWidthDp >= 360) 20.dp else 16.dp
    CompositionLocalProvider(LocalHubDensity provides densityFor(fontScale).copy(pagePadding = pagePadding, sectionSpacing = 16.dp)) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            typography = typographyFor(fontScale),
            motionScheme = MotionScheme.standard(),
            content = content,
        )
    }
}

private tailrec fun Context.findComponentActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findComponentActivity()
    else -> null
}
