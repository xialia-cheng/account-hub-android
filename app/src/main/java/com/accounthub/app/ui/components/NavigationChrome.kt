package com.accounthub.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.accounthub.app.ui.theme.useStackedRows

private val TopBarTriggerShape = RoundedCornerShape(16.dp)
private val TopBarMenuShape = RoundedCornerShape(20.dp)

enum class HubDestination(val label: String, val icon: ImageVector) {
    ACCOUNTS("账号池", Icons.Rounded.AccountBalanceWallet),
    INBOX("收件箱", Icons.Rounded.MailOutline),
    RELAY("反代网关", Icons.Rounded.Hub),
    SETTINGS("设置", Icons.Rounded.Settings),
}

@androidx.compose.runtime.Immutable
data class TopMenuEntry(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val badge: String? = null,
    val selected: Boolean = false,
    val dividerBefore: Boolean = false,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HubTopBar(
    current: HubDestination,
    pillLabel: String,
    pillIcon: ImageVector,
    menuEntries: List<TopMenuEntry>,
    searchQuery: String,
    searchExpanded: Boolean,
    onToggleSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    isBusy: Boolean,
) {
    val haptics = rememberHubHaptics()
    var menuExpanded by remember { mutableStateOf(false) }
    val titleInteraction = remember { MutableInteractionSource() }
    val titlePressed by titleInteraction.collectIsPressedAsState()
    val titleScale = animateFloatAsState(
        targetValue = if (titlePressed) 0.96f else 1f,
        animationSpec = HubMotion.lessSpringySpec(),
        label = "navTitleScale",
    )
    val chevronRotation = animateFloatAsState(
        targetValue = if (menuExpanded) 180f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "navChevron",
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        TopAppBar(
            expandedHeight = if (useStackedRows()) 64.dp else 56.dp,
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
            title = {
                Box {
                    Row(
                        modifier = Modifier
                            .graphicsLayer {
                                val s = titleScale.value
                                scaleX = s
                                scaleY = s
                            }
                            .heightIn(min = 48.dp)
                            .hubContainer(
                                shape = TopBarTriggerShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                borderAlpha = 0.45f,
                            )
                            .clickable(
                                interactionSource = titleInteraction,
                                indication = androidx.compose.material3.ripple(),
                            ) {
                                haptics.click()
                                menuExpanded = true
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = pillIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = pillLabel,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = "展开快捷菜单",
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer { rotationZ = chevronRotation.value },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        shape = TopBarMenuShape,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        menuEntries.forEach { entry ->
                            if (entry.dividerBefore) {
                                androidx.compose.material3.HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 4.dp),
                                )
                            }
                            DropdownMenuItem(
                                modifier = Modifier
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .then(
                                        if (entry.selected) {
                                            Modifier.background(MaterialTheme.colorScheme.primaryContainer)
                                        } else {
                                            Modifier
                                        },
                                    ),
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = entry.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (entry.selected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        entry.badge?.let { badgeText ->
                                            Surface(
                                                color = if (entry.selected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.secondaryContainer
                                                },
                                                shape = RoundedCornerShape(8.dp),
                                            ) {
                                                Text(
                                                    text = badgeText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (entry.selected) {
                                                        MaterialTheme.colorScheme.onPrimary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSecondaryContainer
                                                    },
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                )
                                            }
                                        }
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = entry.icon,
                                        contentDescription = null,
                                        tint = if (entry.selected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                },
                                trailingIcon = if (entry.selected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                                onClick = {
                                    haptics.click()
                                    menuExpanded = false
                                    entry.onClick()
                                },
                            )
                        }
                    }
                }
            },
            actions = {
                if (isBusy) {
                    ExpressiveLoadingBadge(size = 34.dp)
                    Spacer(Modifier.width(4.dp))
                }
                if (current == HubDestination.ACCOUNTS) {
                    IconButton(
                        onClick = {
                            haptics.click()
                            onToggleSearch()
                        },
                    ) {
                        Icon(
                            imageVector = if (searchExpanded) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = if (searchExpanded) "关闭搜索" else "搜索账号",
                        )
                    }
                }
            },
        )

        AnimatedVisibility(
            visible = current == HubDestination.ACCOUNTS && searchExpanded,
            enter = expandVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(),
            exit = shrinkVertically(animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(),
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                placeholder = { Text("搜索账号、平台或备注", maxLines = 1) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "清空搜索")
                        }
                    }
                },
            )
        }

        AnimatedVisibility(visible = isBusy) {
            LinearWavyProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun HubBottomBar(
    current: HubDestination,
    onSelectDestination: (HubDestination) -> Unit,
    relayRunningPort: Int?,
    hasUpdateAvailable: Boolean = false,
) {
    val haptics = rememberHubHaptics()
    val stacked = useStackedRows()
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .windowInsetsPadding(NavigationBarDefaults.windowInsets)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HubDestination.entries.forEach { destination ->
                val selected = destination == current
                Column(
                    modifier = Modifier.weight(1f)
                        .heightIn(min = if (stacked) 64.dp else 56.dp)
                        .selectable(selected = selected, role = Role.Tab) {
                            if (!selected) {
                                haptics.click()
                                onSelectDestination(destination)
                            }
                        }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    val iconColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(12.dp))
                            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val showBadge = (destination == HubDestination.RELAY && relayRunningPort != null) ||
                            (destination == HubDestination.SETTINGS && hasUpdateAvailable)
                        if (showBadge) {
                            BadgedBox(
                                badge = {
                                    Badge(
                                        containerColor = if (destination == HubDestination.SETTINGS) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.tertiary
                                        },
                                    )
                                },
                            ) {
                                Icon(destination.icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(20.dp))
                            }
                        } else {
                            Icon(destination.icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(20.dp))
                        }
                    }
                    Text(
                        destination.label,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
