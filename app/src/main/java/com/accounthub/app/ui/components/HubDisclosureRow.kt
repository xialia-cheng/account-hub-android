package com.accounthub.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.accounthub.app.ui.theme.LocalHubDensity

@Composable
internal fun HubDisclosureRow(
    label: String,
    value: String?,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val density = LocalHubDensity.current
    val labelStyle = MaterialTheme.typography.titleSmall
    val valueStyle = MaterialTheme.typography.bodySmall
    val arrow = 18.dp
    val gap = 8.dp
    val labelWidth = inlineTextWidth(label, labelStyle)
    val valueWidth = if (value != null) inlineTextWidth(value, valueStyle) else 0.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val inlineValue = value != null && fitsAlongside(maxWidth - arrow - gap, labelWidth, valueWidth, gap)
        Row(
            modifier = Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(
                    role = Role.Button,
                    onClickLabel = if (expanded) "收起$label" else "展开$label",
                    onClick = onToggle,
                )
                .padding(vertical = density.rowSpacing),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = labelStyle, modifier = Modifier.testTag("disclosure-label:$label"))
                if (!inlineValue && value != null) {
                    Text(
                        value,
                        style = valueStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("disclosure-value:$label"),
                    )
                }
            }
            if (inlineValue) {
                Text(
                    value,
                    style = valueStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("disclosure-value:$label"),
                )
            }
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(arrow).testTag("disclosure-arrow:$label"),
            )
        }
    }
}
