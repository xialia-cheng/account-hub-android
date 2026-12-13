package com.accounthub.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.accounthub.app.BuildConfig
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.FontScale
import com.accounthub.app.ui.ThemePreference
import com.accounthub.app.ui.components.AdaptivePair
import com.accounthub.app.ui.components.HubDisclosureRow
import com.accounthub.app.ui.components.HubSegmentedControl
import com.accounthub.app.ui.components.HubShapes
import com.accounthub.app.ui.components.ProviderIconBadge
import com.accounthub.app.ui.components.allImportGuideSections
import com.accounthub.app.ui.components.asText
import com.accounthub.app.ui.components.description
import com.accounthub.app.ui.components.displayLabel
import com.accounthub.app.ui.components.errorGuideSections
import com.accounthub.app.ui.components.hubContainer
import com.accounthub.app.ui.components.inlineTextWidth
import com.accounthub.app.ui.theme.LocalHubDensity
import com.accounthub.app.ui.theme.tabularNumbers
import com.accounthub.app.ui.theme.useStackedRows
import com.accounthub.app.update.AppUpdater
import com.accounthub.app.update.DEFAULT_CN_UPDATE_MIRRORS
import com.accounthub.app.update.GITHUB_RELEASES_WEB_URL
import com.accounthub.app.update.UpdateDownloadSource
import com.accounthub.app.update.UpdateReleaseInfo
import com.accounthub.app.update.UpdateState
import java.util.Locale

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(
    theme: ThemePreference,
    fontScale: FontScale,
    updateState: UpdateState,
    hasGithubUpdateToken: Boolean,
    updateDownloadSource: UpdateDownloadSource,
    customUpdateMirror: String,
    onSelectTheme: (ThemePreference) -> Unit,
    onSelectFontScale: (FontScale) -> Unit,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: (UpdateReleaseInfo, UpdateDownloadSource?) -> Unit,
    onCancelUpdate: () -> Unit,
    onSaveGithubToken: (String) -> Unit,
    onSelectUpdateDownloadSource: (UpdateDownloadSource) -> Unit,
    onSaveCustomUpdateMirror: (String) -> Unit,
    onInstallApk: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenTutorial: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalHubDensity.current
    val stacked = useStackedRows()
    var themeOpen by rememberSaveable { mutableStateOf(false) }
    var fontsOpen by rememberSaveable { mutableStateOf(false) }
    var updateOpen by rememberSaveable { mutableStateOf(false) }
    var aboutOpen by rememberSaveable { mutableStateOf(false) }
    val updateLabel = when (updateState) {
        UpdateState.Idle -> "v${BuildConfig.VERSION_NAME}"
        UpdateState.Checking -> "正在检查"
        is UpdateState.UpToDate -> "已是最新"
        is UpdateState.Available -> "可更新至 ${updateState.release.tagName}"
        is UpdateState.Downloading -> "下载中"
        is UpdateState.ReadyToInstall -> "待安装"
        is UpdateState.Error -> "更新失败"
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = density.pagePadding, end = density.pagePadding, top = 4.dp, bottom = density.pagePadding),
        verticalArrangement = Arrangement.spacedBy(density.sectionSpacing),
    ) {
        item(key = "appearance") {
            SettingsPanel("外观") {
                HubDisclosureRow("主题", theme.displayLabel(), themeOpen) { themeOpen = !themeOpen }
                if (themeOpen) {
                    if (stacked) {
                        ThemePreference.entries.forEach { option ->
                            FilterChip(selected = option == theme, onClick = { onSelectTheme(option) }, label = { Text(option.displayLabel()) })
                        }
                    } else {
                        HubSegmentedControl(
                            options = ThemePreference.entries,
                            selected = theme,
                            labelOf = { it.displayLabel() },
                            onSelect = onSelectTheme,
                            fillWidth = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                HorizontalDivider(thickness = androidx.compose.ui.unit.Dp.Hairline)
                val activity = androidx.activity.compose.LocalActivity.current as? com.accounthub.app.ui.MainActivity
                if (activity != null) {
                    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("禁止截屏与录屏", Modifier.weight(1f))
                        androidx.compose.material3.Switch(activity.protectedScreen, activity::protectScreen)
                    }
                }
                HubDisclosureRow("字号", fontScale.displayLabel(), fontsOpen) { fontsOpen = !fontsOpen }
                if (fontsOpen) {
                    HubSegmentedControl(
                        options = FontScale.entries,
                        selected = fontScale,
                        labelOf = { it.displayLabel() },
                        onSelect = onSelectFontScale,
                        fillWidth = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(fontScale.description(), style = MaterialTheme.typography.bodySmall)
                    Column(
                        modifier = Modifier.fillMaxWidth()
                            .hubContainer(shape = RoundedCornerShape(12.dp))
                            .padding(density.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(density.rowSpacing),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ProviderIconBadge("gmail", Category.EMAIL, size = 28.dp)
                            Column {
                                Text("Gmail", style = MaterialTheme.typography.titleSmall)
                                Text("账号预览 · IMAP 已配置", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        HorizontalDivider(thickness = androidx.compose.ui.unit.Dp.Hairline)
                        Text("收件箱预览", style = MaterialTheme.typography.titleSmall)
                        Text("发件人 · 10:24", style = MaterialTheme.typography.bodySmall.tabularNumbers)
                    }
                }
            }
        }
        item(key = "updates") {
            SettingsPanel("更新") {
                HubDisclosureRow("应用更新", updateLabel, updateOpen) { updateOpen = !updateOpen }
                if (updateOpen || updateState is UpdateState.Downloading || updateState is UpdateState.ReadyToInstall) {
                    AppUpdateCard(
                        updateState = updateState,
                        hasGithubUpdateToken = hasGithubUpdateToken,
                        shape = HubShapes.standaloneCard,
                        onCheckUpdate = onCheckUpdate,
                        onDownloadUpdate = onDownloadUpdate,
                        onCancelUpdate = onCancelUpdate,
                        onSaveGithubToken = onSaveGithubToken,
                        updateDownloadSource = updateDownloadSource,
                        customUpdateMirror = customUpdateMirror,
                        onSelectUpdateDownloadSource = onSelectUpdateDownloadSource,
                        onSaveCustomUpdateMirror = onSaveCustomUpdateMirror,
                        onInstallApk = onInstallApk,
                        onOpenUrl = onOpenUrl,
                    )
                }
            }
        }
        item(key = "help_and_security") {
            SettingsPanel("帮助与安全") {
                TextButton(
                    onClick = onOpenTutorial,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("教程与排错")
                }
                HorizontalDivider(thickness = androidx.compose.ui.unit.Dp.Hairline)
                HubDisclosureRow("关于账号中枢", "v${BuildConfig.VERSION_NAME}", aboutOpen) { aboutOpen = !aboutOpen }
                if (aboutOpen) {
                    Text("构建 ${BuildConfig.VERSION_CODE}", style = MaterialTheme.typography.bodySmall.tabularNumbers)
                    Text(
                        "凭证由 Android Keystore 加密保存。网关仅监听本机。导出配置通过 POCKET_RELAY_TOKEN 引用令牌。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsPanel(title: String, content: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun AppUpdateCard(
    updateState: UpdateState,
    hasGithubUpdateToken: Boolean,
    updateDownloadSource: UpdateDownloadSource,
    customUpdateMirror: String,
    shape: Shape,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: (UpdateReleaseInfo, UpdateDownloadSource?) -> Unit,
    onCancelUpdate: () -> Unit,
    onSaveGithubToken: (String) -> Unit,
    onSelectUpdateDownloadSource: (UpdateDownloadSource) -> Unit,
    onSaveCustomUpdateMirror: (String) -> Unit,
    onInstallApk: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val density = LocalHubDensity.current
    var tokenExpanded by remember { mutableStateOf(false) }
    var tokenInput by remember { mutableStateOf("") }
    var tokenVisible by remember { mutableStateOf(false) }
    var mirrorInput by remember(customUpdateMirror) { mutableStateOf(customUpdateMirror) }

    LaunchedEffect(updateState) {
        if (updateState is UpdateState.Error &&
            (updateState.message.contains("404") || updateState.message.contains("401") || updateState.message.contains("私有"))
        ) {
            tokenExpanded = true
        }
    }
    val (badgeLabel, badgeContainer, badgeContent) = when (updateState) {
        UpdateState.Idle -> Triple(
            "当前 v${BuildConfig.VERSION_NAME}",
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        UpdateState.Checking -> Triple(
            "检查中…",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
        is UpdateState.UpToDate -> Triple(
            "已是最新",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        is UpdateState.Available -> Triple(
            "新版本 ${updateState.release.tagName}",
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.onPrimary,
        )
        is UpdateState.Downloading -> {
            val pct = updateState.progress?.let { "${(it * 100).toInt()}%" } ?: "下载中"
            Triple(pct, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
        }
        is UpdateState.ReadyToInstall -> Triple(
            "就绪待安装",
            MaterialTheme.colorScheme.tertiary,
            MaterialTheme.colorScheme.onTertiary,
        )
        is UpdateState.Error -> Triple(
            "检查失败",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .hubContainer(shape = shape)
            .padding(density.cardPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text("软件内自动更新", style = MaterialTheme.typography.titleMedium)
            }
            Surface(
                color = badgeContainer,
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(
                    text = badgeLabel,
                    style = MaterialTheme.typography.labelSmall.tabularNumbers,
                    color = badgeContent,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        Text(
            text = "当前版本：v${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE}) · 固定正式签名，下载后可直接覆盖升级并保留全部数据。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        val compactButtonPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
        when (updateState) {
            UpdateState.Idle, is UpdateState.UpToDate -> {
                AdaptivePair(
                    minimumCellWidth = inlineTextWidth("立即检查更新", MaterialTheme.typography.labelLarge) + 52.dp,
                    first = { cell ->
                        FilledTonalButton(
                            onClick = onCheckUpdate,
                            contentPadding = compactButtonPadding,
                            modifier = cell.heightIn(min = 48.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "立即检查更新",
                            )
                        }
                    },
                    second = { cell ->
                        OutlinedButton(
                            onClick = { onOpenUrl(GITHUB_RELEASES_WEB_URL) },
                            contentPadding = compactButtonPadding,
                            modifier = cell.heightIn(min = 48.dp),
                        ) {
                            Icon(
                                Icons.Rounded.OpenInBrowser,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "历史版本",
                            )
                        }
                    },
                )
            }

            UpdateState.Checking -> {
                LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = "正在连接 GitHub Releases 获取最新版本信息…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            is UpdateState.Available -> {
                val release = updateState.release
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .hubContainer(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            borderAlpha = 0.25f,
                        )
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "${release.title} · ${formatMegabytes(release.apkSizeBytes)}",
                        style = MaterialTheme.typography.labelLarge.tabularNumbers,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (release.notes.isNotBlank()) {
                        Text(
                            text = release.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            val source = if (updateDownloadSource == UpdateDownloadSource.CUSTOM) {
                                UpdateDownloadSource.CUSTOM
                            } else {
                                UpdateDownloadSource.CN_PROXY
                            }
                            onDownloadUpdate(release, source)
                        },
                        contentPadding = compactButtonPadding,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (updateDownloadSource == UpdateDownloadSource.CUSTOM) "镜像下载更新" else "国内加速下载",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FilledTonalButton(
                        onClick = { onDownloadUpdate(release, UpdateDownloadSource.DIRECT) },
                        contentPadding = compactButtonPadding,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            "直连",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val url = if (updateDownloadSource != UpdateDownloadSource.DIRECT) {
                                runCatching {
                                    val prefix = if (updateDownloadSource == UpdateDownloadSource.CUSTOM && customUpdateMirror.isNotBlank()) {
                                        customUpdateMirror
                                    } else {
                                        DEFAULT_CN_UPDATE_MIRRORS.first()
                                    }
                                    AppUpdater.buildMirroredDownloadUrl(release.downloadUrl, prefix)
                                }.getOrDefault(release.htmlUrl)
                            } else {
                                release.htmlUrl
                            }
                            onOpenUrl(url)
                        },
                        contentPadding = compactButtonPadding,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(
                            Icons.Rounded.OpenInBrowser,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "浏览器",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            is UpdateState.Downloading -> {
                val progress = updateState.progress
                if (progress != null) {
                    LinearWavyProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val progressText = if (updateState.totalBytes > 0L) {
                        "${formatMegabytes(updateState.downloadedBytes)} / ${formatMegabytes(updateState.totalBytes)}"
                    } else {
                        "已下载 ${formatMegabytes(updateState.downloadedBytes)}"
                    }
                    Text(
                        text = "正在下载 ${updateState.release.tagName}（$progressText）",
                        style = MaterialTheme.typography.bodySmall.tabularNumbers,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onCancelUpdate) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("取消")
                    }
                }
            }

            is UpdateState.ReadyToInstall -> {
                Text(
                    text = "安装包 ${updateState.release.apkName} 已下载完成，点击下方按钮立即调起系统安装器完成覆盖升级。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                AdaptivePair(
                    minimumCellWidth = inlineTextWidth("立即安装 ${updateState.release.tagName}", MaterialTheme.typography.labelLarge) + 52.dp,
                    first = { cell ->
                        Button(
                            onClick = { onInstallApk(updateState.apkPath) },
                            contentPadding = compactButtonPadding,
                            modifier = cell.heightIn(min = 48.dp),
                        ) {
                            Icon(
                                Icons.Rounded.InstallMobile,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "立即安装 ${updateState.release.tagName}",
                            )
                        }
                    },
                    second = { cell ->
                        OutlinedButton(
                            onClick = onCheckUpdate,
                            contentPadding = compactButtonPadding,
                            modifier = cell.heightIn(min = 48.dp),
                        ) {
                            Text(
                                "重查",
                            )
                        }
                    },
                )
            }

            is UpdateState.Error -> {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = updateState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = {
                            val rel = updateState.release
                            if (rel != null) {
                                onDownloadUpdate(rel, UpdateDownloadSource.CN_PROXY)
                            } else {
                                onCheckUpdate()
                            }
                        },
                        contentPadding = compactButtonPadding,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (updateState.release != null) "国内加速重试" else "重试",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (updateState.release != null) {
                        OutlinedButton(
                            onClick = { onDownloadUpdate(updateState.release, UpdateDownloadSource.DIRECT) },
                            contentPadding = compactButtonPadding,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                "直连",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { onOpenUrl(updateState.release?.htmlUrl ?: GITHUB_RELEASES_WEB_URL) },
                        contentPadding = compactButtonPadding,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(
                            Icons.Rounded.OpenInBrowser,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "浏览器",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "安装包下载线路",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HubSegmentedControl(
                options = UpdateDownloadSource.entries,
                selected = updateDownloadSource,
                onSelect = onSelectUpdateDownloadSource,
                labelOf = { source ->
                    when (source) {
                        UpdateDownloadSource.DIRECT -> "官方直连"
                        UpdateDownloadSource.CN_PROXY -> "国内加速"
                        UpdateDownloadSource.CUSTOM -> "自定义镜像"
                    }
                },
            )
            if (updateDownloadSource == UpdateDownloadSource.CUSTOM) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = mirrorInput,
                        onValueChange = { mirrorInput = it },
                        label = { Text("HTTPS 镜像前缀", maxLines = 1) },
                        placeholder = { Text("https://gh-proxy.com/") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(
                        onClick = { onSaveCustomUpdateMirror(mirrorInput) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("保存")
                    }
                }
                Text(
                    text = "安全提示：镜像仅用于公开安装包下载，绝不会发送 GitHub Token，且安装前会校验包名与签名证书。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable { tokenExpanded = !tokenExpanded }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = if (hasGithubUpdateToken) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(
                    text = if (hasGithubUpdateToken) {
                        "私有仓库更新 Token（已加密保存）"
                    } else {
                        "私有仓库更新 Token（可选）"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = if (tokenExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (tokenExpanded) "收起" else "展开",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        AnimatedVisibility(visible = tokenExpanded) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "公开仓库无需配置。若仓库为 Private，请填入仅具备 Contents: Read-only 权限的 GitHub Token（github_pat_ / ghp_），本地经 Keystore AES-256-GCM 加密保存。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("GitHub Token") },
                    placeholder = {
                        Text(if (hasGithubUpdateToken) "已加密保存，输入新值可覆盖" else "github_pat_... 或 ghp_...")
                    },
                    visualTransformation = if (tokenVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { tokenVisible = !tokenVisible }) {
                            Icon(
                                imageVector = if (tokenVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (tokenVisible) "隐藏" else "显示",
                            )
                        }
                    },
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = {
                            onSaveGithubToken(tokenInput)
                            tokenInput = ""
                            tokenExpanded = false
                        },
                        enabled = tokenInput.isNotBlank(),
                        contentPadding = compactButtonPadding,
                        modifier = Modifier
                            .heightIn(min = 48.dp),
                    ) {
                        Text(
                            "保存并检查更新",
                        )
                    }
                    if (hasGithubUpdateToken) {
                        OutlinedButton(
                            onClick = {
                                onSaveGithubToken("")
                                tokenInput = ""
                            },
                            contentPadding = compactButtonPadding,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                "清除",
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatMegabytes(bytes: Long): String {
    if (bytes <= 0L) return "未知大小"
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.2f MB", mb)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AllImportGuidesDialog(
    onCopyText: (String, String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val tutorials = remember { allImportGuideSections() }
    val errors = remember { errorGuideSections() }
    var showingErrors by rememberSaveable { mutableStateOf(false) }
    var expandedTitle by rememberSaveable { mutableStateOf<String?>(null) }
    val guides = if (showingErrors) errors else tutorials

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("教程与排错") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = !showingErrors,
                        onClick = { showingErrors = false },
                        label = { Text("全套教程") },
                    )
                    FilterChip(
                        selected = showingErrors,
                        onClick = { showingErrors = true },
                        label = { Text("错误提示") },
                    )
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 400.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(guides, key = { it.title }) { guide ->
                        val expanded = expandedTitle == guide.title
                        Column(
                            modifier = Modifier.hubContainer(shape = RoundedCornerShape(12.dp)),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { expandedTitle = guide.title.takeUnless { expanded } }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(guide.title, style = MaterialTheme.typography.titleSmall)
                                    if (showingErrors) {
                                        Text(
                                            guide.summary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Icon(
                                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = if (expanded) "收起" else "展开",
                                )
                            }
                            if (expanded) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp)) {
                                    SelectionContainer {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (!showingErrors) Text(guide.summary, style = MaterialTheme.typography.bodySmall)
                                            guide.steps.forEachIndexed { index, step ->
                                                Text("${index + 1}. $step", style = MaterialTheme.typography.bodySmall)
                                            }
                                            guide.tips?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                        }
                                    }
                                    val url = guide.actionUrl
                                    val label = guide.actionLabel
                                    if (url != null && label != null) {
                                        TextButton(onClick = { onOpenUrl(url) }) { Text(label) }
                                    }
                                    TextButton(onClick = { onCopyText(guide.title, guide.asText()) }) { Text("复制本节") }
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    val label = if (showingErrors) "错误提示" else "全套教程"
                    onCopyText(label, guides.joinToString("\n\n") { it.asText() })
                },
            ) { Text("复制全部") }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}
