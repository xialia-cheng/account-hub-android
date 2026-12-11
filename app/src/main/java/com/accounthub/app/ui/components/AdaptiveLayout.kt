package com.accounthub.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun inlineTextWidth(text: String, style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    val width = measurer.measure(text, style, softWrap = false, maxLines = 1).size.width
    return with(LocalDensity.current) { width.toDp() }
}

internal fun fitsAlongside(available: Dp, first: Dp, second: Dp, gap: Dp): Boolean =
    first + second + gap <= available

@Composable
internal fun AdaptivePair(
    minimumCellWidth: Dp,
    modifier: Modifier = Modifier,
    gap: Dp = 8.dp,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (fitsAlongside(maxWidth, minimumCellWidth, minimumCellWidth, gap)) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
@ReadOnlyComposable
internal fun scaledFieldMinimum(): Dp = with(LocalDensity.current) {
    (120.dp * fontScale.coerceAtLeast(1f))
}
