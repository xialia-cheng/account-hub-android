package com.accounthub.app.ui.components

import android.content.Context
import android.graphics.RuntimeShader
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object HubMotion {
    val FancyTransitionEasing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)

    fun <T> springySpec() = spring<T>(
        dampingRatio = 0.72f,
        stiffness = Spring.StiffnessMedium,
    )

    fun <T> lessSpringySpec() = spring<T>(
        dampingRatio = 0.86f,
        stiffness = Spring.StiffnessMedium,
    )

    fun hubPageTransition(isForward: Boolean): ContentTransform = if (isForward) {
        slideInHorizontally(
            animationSpec = tween(durationMillis = 220, easing = FancyTransitionEasing),
            initialOffsetX = { fullWidth -> fullWidth / 7 },
        ) + fadeIn(tween(durationMillis = 160)) togetherWith
            slideOutHorizontally(
                animationSpec = tween(durationMillis = 180, easing = FancyTransitionEasing),
                targetOffsetX = { fullWidth -> -fullWidth / 10 },
            ) + fadeOut(tween(durationMillis = 130))
    } else {
        slideInHorizontally(
            animationSpec = tween(durationMillis = 220, easing = FancyTransitionEasing),
            initialOffsetX = { fullWidth -> -fullWidth / 7 },
        ) + fadeIn(tween(durationMillis = 160)) togetherWith
            slideOutHorizontally(
                animationSpec = tween(durationMillis = 180, easing = FancyTransitionEasing),
                targetOffsetX = { fullWidth -> fullWidth / 10 },
            ) + fadeOut(tween(durationMillis = 130))
    }
}

object HubShapes {
    val standaloneCard: Shape = RoundedCornerShape(22.dp)
    private val staticSingleCard: Shape = RoundedCornerShape(20.dp)
    private val staticFirstCard: Shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
    private val staticMiddleCard: Shape = RoundedCornerShape(4.dp)
    private val staticLastCard: Shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 20.dp, bottomEnd = 20.dp)

    fun staticByIndex(index: Int, size: Int): Shape = when {
        size <= 1 || index < 0 -> staticSingleCard
        index == 0 -> staticFirstCard
        index == size - 1 -> staticLastCard
        else -> staticMiddleCard
    }

    @Composable
    fun byIndex(
        index: Int,
        size: Int,
        outerCorner: Dp = 20.dp,
        innerCorner: Dp = 4.dp,
    ): Shape {
        val isSingle = size <= 1 || index < 0
        val isFirst = isSingle || index == 0
        val isLast = isSingle || index == size - 1
        val topCorner by animateDpAsState(
            targetValue = if (isFirst) outerCorner else innerCorner,
            animationSpec = HubMotion.lessSpringySpec(),
            label = "segmentTopCorner",
        )
        val bottomCorner by animateDpAsState(
            targetValue = if (isLast) outerCorner else innerCorner,
            animationSpec = HubMotion.lessSpringySpec(),
            label = "segmentBottomCorner",
        )
        return RoundedCornerShape(
            topStart = topCorner,
            topEnd = topCorner,
            bottomStart = bottomCorner,
            bottomEnd = bottomCorner,
        )
    }
}

@Composable
fun rememberInteractionShape(
    interactionSource: InteractionSource,
    idleCorner: Dp = 14.dp,
    pressedCorner: Dp = 8.dp,
): Shape {
    val pressed by interactionSource.collectIsPressedAsState()
    val radius by animateDpAsState(
        targetValue = if (pressed) pressedCorner else idleCorner,
        animationSpec = HubMotion.lessSpringySpec(),
        label = "interactionCorner",
    )
    return RoundedCornerShape(radius)
}

@Composable
fun Modifier.hubContainer(
    shape: Shape = HubShapes.standaloneCard,
    color: Color = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) {
        MaterialTheme.colorScheme.surfaceContainerLow
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    },
    borderAlpha: Float = 0.42f,
    borderWidth: Dp = Dp.Hairline,
): Modifier {
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = borderAlpha)
    return this
        .clip(shape)
        .background(color, shape)
        .then(if (borderAlpha > 0f) Modifier.border(borderWidth, borderColor, shape) else Modifier)
}

fun Modifier.horizontalFadingEdge(
    scrollState: ScrollState,
    edgeWidth: Dp = 20.dp,
): Modifier = this
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithCache {
        val widthPx = edgeWidth.toPx().coerceAtMost(size.width / 3f)
        val leftBrush = if (widthPx > 0f) {
            Brush.horizontalGradient(
                colors = listOf(Color.Transparent, Color.Black),
                startX = 0f,
                endX = widthPx,
            )
        } else {
            null
        }
        val rightBrush = if (widthPx > 0f) {
            Brush.horizontalGradient(
                colors = listOf(Color.Black, Color.Transparent),
                startX = size.width - widthPx,
                endX = size.width,
            )
        } else {
            null
        }
        onDrawWithContent {
            drawContent()
            if (widthPx <= 0f) return@onDrawWithContent
            if (scrollState.canScrollBackward && leftBrush != null) {
                drawRect(
                    brush = leftBrush,
                    topLeft = Offset.Zero,
                    size = Size(widthPx, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
            if (scrollState.canScrollForward && rightBrush != null) {
                drawRect(
                    brush = rightBrush,
                    topLeft = Offset(size.width - widthPx, 0f),
                    size = Size(widthPx, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
        }
    }

@Immutable
class HubHaptics(private val view: View) {
    private val accessibilityManager: AccessibilityManager? =
        view.context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager

    private fun perform(constant: Int) {
        if (accessibilityManager?.isTouchExplorationEnabled == true) return
        runCatching {
            view.performHapticFeedback(constant)
        }
    }

    fun click() = perform(HapticFeedbackConstants.CONTEXT_CLICK)

    fun confirm() {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        perform(constant)
    }

    fun heavy() = perform(HapticFeedbackConstants.LONG_PRESS)
}

@Composable
fun rememberHubHaptics(): HubHaptics {
    val view = LocalView.current
    return remember(view) { HubHaptics(view) }
}

private val ChipSelectedShape = RoundedCornerShape(16.dp)
private val ChipIdleShape = RoundedCornerShape(13.dp)
private val SegmentedOuterShape = RoundedCornerShape(16.dp)
private val SegmentedItemShape = RoundedCornerShape(13.dp)
private val LoadingBadgeShape = RoundedCornerShape(12.dp)

@Composable
fun ExpressiveChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leadingContent: (@Composable () -> Unit)? = null,
) {
    val haptics = rememberHubHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val pressTravel = animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = tween(160, easing = HubMotion.FancyTransitionEasing),
        label = "chipTravel",
    )
    val shape = if (selected) ChipSelectedShape else ChipIdleShape
    val containerColorState = animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else if (isDark) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        animationSpec = HubMotion.lessSpringySpec(),
        label = "chipContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = HubMotion.lessSpringySpec(),
        label = "chipContent",
    )
    val borderColor = if (selected) {
        Color.Transparent
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    }

    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Row(
            modifier = modifier
                .graphicsLayer {
                    translationY = pressTravel.value.dp.toPx()
                }
                .defaultMinSize(minHeight = 48.dp)
                .clip(shape)
                .drawBehind { drawRect(containerColorState.value) }
                .border(0.75.dp, borderColor, shape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(),
                    role = Role.Button,
                    onClick = {
                        haptics.click()
                        onClick()
                    },
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            leadingContent?.invoke()
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun <T> HubSegmentedControl(
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = false,
) {
    val haptics = rememberHubHaptics()
    Row(
        modifier = modifier
            .hubContainer(
                shape = SegmentedOuterShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                borderAlpha = 0.48f,
            )
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            val bgColorState = animateColorAsState(
                targetValue = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    Color.Transparent
                },
                animationSpec = HubMotion.lessSpringySpec(),
                label = "segBg",
            )
            val textColor by animateColorAsState(
                targetValue = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = HubMotion.lessSpringySpec(),
                label = "segText",
            )
            val itemModifier = if (fillWidth) {
                Modifier.weight(1f)
            } else {
                Modifier
            }
            Box(
                modifier = itemModifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(SegmentedItemShape)
                    .drawBehind { drawRect(bgColorState.value) }
                    .clickable(role = Role.Button) {
                        if (!isSelected) {
                            haptics.click()
                            onSelect(option)
                        }
                    }
                    .padding(horizontal = if (fillWidth) 8.dp else 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = labelOf(option),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = textColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveLoadingBadge(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .hubContainer(
                shape = LoadingBadgeShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                borderAlpha = 0.32f,
            ),
        contentAlignment = Alignment.Center,
    ) {
        LoadingIndicator(
            modifier = Modifier.size(size * 0.72f),
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

private const val ENERGY_SHEEN_AGSL = """
uniform float2 uSize;
uniform float uTime;
uniform half4 uColorA;
uniform half4 uColorB;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(uSize, float2(1.0));
    float wave = 0.5 + 0.5 * sin(uv.x * 3.1 + uTime * 1.0 + cos(uv.y * 2.4 - uTime * 2.0));
    half4 tint = mix(uColorA, uColorB, half(wave));
    half alpha = tint.a * 0.14;
    return half4(tint.rgb * alpha, alpha);
}
"""

fun Modifier.agslEnergySheen(
    active: Boolean,
    primary: Color,
    tertiary: Color,
): Modifier = composed {
    if (!active || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@composed this
    val shader = remember { runCatching { RuntimeShader(ENERGY_SHEEN_AGSL) }.getOrNull() }
        ?: return@composed this
    val shaderBrush = remember(shader) { ShaderBrush(shader) }
    val transition = rememberInfiniteTransition(label = "energySheen")
    val phaseState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 6.2831855f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "energyPhase",
    )
    drawBehind {
        if (size.width <= 0f || size.height <= 0f) return@drawBehind
        shader.setFloatUniform("uSize", size.width, size.height)
        shader.setFloatUniform("uTime", phaseState.value)
        shader.setFloatUniform("uColorA", primary.red, primary.green, primary.blue, primary.alpha)
        shader.setFloatUniform("uColorB", tertiary.red, tertiary.green, tertiary.blue, tertiary.alpha)
        drawRect(brush = shaderBrush)
    }
}
