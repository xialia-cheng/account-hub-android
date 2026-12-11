package com.accounthub.app.ui.theme

import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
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

private val StaticLightColors = lightColorScheme(
    primary = Color(0xFF1A56DB),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDBE4FF),
    onPrimaryContainer = Color(0xFF001947),
    secondary = Color(0xFF4B5E78),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD6E3F7),
    onSecondaryContainer = Color(0xFF0D1D33),
    tertiary = Color(0xFF006A60),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF9DF2E4),
    onTertiaryContainer = Color(0xFF00201C),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF8F9FC),
    onBackground = Color(0xFF191C20),
    surface = Color(0xFFF8F9FC),
    onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFE0E2EC),
    onSurfaceVariant = Color(0xFF43474E),
    outline = Color(0xFF74777F),
    outlineVariant = Color(0xFFC4C6D0),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2F4F8),
    surfaceContainer = Color(0xFFECEEF4),
    surfaceContainerHigh = Color(0xFFE6E8EE),
    surfaceContainerHighest = Color(0xFFE0E2E9),
)

private val StaticDarkColors = darkColorScheme(
    primary = Color(0xFFB3C5FF),
    onPrimary = Color(0xFF002B74),
    primaryContainer = Color(0xFF0040A3),
    onPrimaryContainer = Color(0xFFDBE4FF),
    secondary = Color(0xFFB9C7DD),
    onSecondary = Color(0xFF233146),
    secondaryContainer = Color(0xFF39485E),
    onSecondaryContainer = Color(0xFFD6E3F7),
    tertiary = Color(0xFF81D5C8),
    onTertiary = Color(0xFF003731),
    tertiaryContainer = Color(0xFF005048),
    onTertiaryContainer = Color(0xFF9DF2E4),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF111318),
    onBackground = Color(0xFFE2E2E9),
    surface = Color(0xFF111318),
    onSurface = Color(0xFFE2E2E9),
    surfaceVariant = Color(0xFF43474E),
    onSurfaceVariant = Color(0xFFC4C6D0),
    outline = Color(0xFF8E9099),
    outlineVariant = Color(0xFF43474E),
    surfaceContainerLowest = Color(0xFF0C0E13),
    surfaceContainerLow = Color(0xFF191C20),
    surfaceContainer = Color(0xFF1D2024),
    surfaceContainerHigh = Color(0xFF282A2F),
    surfaceContainerHighest = Color(0xFF33353A),
)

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
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && darkTheme -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !darkTheme -> dynamicLightColorScheme(context)
        darkTheme -> StaticDarkColors
        else -> StaticLightColors
    }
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
