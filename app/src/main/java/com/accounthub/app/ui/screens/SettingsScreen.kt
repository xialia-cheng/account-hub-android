package com.accounthub.app.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.accounthub.app.BuildConfig
import com.accounthub.app.domain.model.FontScale
import com.accounthub.app.ui.ThemePreference
import com.accounthub.app.ui.components.HubSegmentedControl
import com.accounthub.app.ui.components.HubShapes
import com.accounthub.app.ui.components.allImportGuideSections
import com.accounthub.app.ui.components.description
import com.accounthub.app.ui.components.displayLabel
import com.accounthub.app.ui.components.hubContainer
import com.accounthub.app.ui.theme.LocalHubDensity
import com.accounthub.app.ui.theme.tabularNumbers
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
    modifier: Modifier = Modifier,
) {
    val density = LocalHubDensity.current
    var showGuideDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        item(key = "app_update_card", contentType = "settings_card") {
            AppUpdateCard(
                updateState = updateState,
                hasGithubUpdateToken = hasGithubUpdateToken,
                updateDownloadSource = updateDownloadSource,
                customUpdateMirror = customUpdateMirror,
                shape = HubShapes.staticByIndex(index = 0, size = 5),
                onCheckUpdate = onCheckUpdate,
                onDownloadUpdate = onDownloadUpdate,
                onCancelUpdate = onCancelUpdate,
                onSaveGithubToken = onSaveGithubToken,
                onSelectUpdateDownloadSource = onSelectUpdateDownloadSource,
                onSaveCustomUpdateMirror = onSaveCustomUpdateMirror,
                onInstallApk = onInstallApk,
                onOpenUrl = onOpenUrl,
            )
        }

        item(key = "theme_card", contentType = "settings_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .hubContainer(shape = HubShapes.staticByIndex(index = 1, size = 5))
                    .padding(density.cardPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("外观主题", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        "已启用 Android 12+ Material You 动态配色与 tonal 分层容器。"
                    } else {
                        "当前系统采用静态 Material 3 tonal 配色方案。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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

        item(key = "font_scale_card", contentType = "settings_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .hubContainer(shape = HubShapes.staticByIndex(index = 2, size = 5))
                    .padding(density.cardPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("字号与排版密度", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = fontScale.description(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HubSegmentedControl(
                    options = FontScale.entries,
                    selected = fontScale,
                    labelOf = { it.displayLabel() },
                    onSelect = onSelectFontScale,
                    fillWidth = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .hubContainer(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            borderAlpha = 0.22f,
                        )
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "实时排版预览",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Claude Code · Max 20x",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "82%",
                            style = MaterialTheme.typography.titleSmall.tabularNumbers.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { 0.82f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(density.quotaBarHeight)
                            .clip(RoundedCornerShape(99.dp)),
                    )
                    Text(
                        text = "5小时额度（估算） · 3小时18分后重置",
                        style = MaterialTheme.typography.bodySmall.tabularNumbers,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item(key = "import_guide_card", contentType = "settings_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .hubContainer(shape = HubShapes.staticByIndex(index = 3, size = 5))
                    .padding(density.cardPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("全量导入教程", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "覆盖邮箱应用密码、OAuth 2.0、网页会员 2FA、官方 API、中转站自定义查额与反代客户端导入。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = { showGuideDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("查看全部 6 类导入教程")
                }
            }
        }

        item(key = "security_about_card", contentType = "settings_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .hubContainer(shape = HubShapes.staticByIndex(index = 4, size = 5))
                    .padding(density.cardPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("安全与版本信息", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "账号中枢 v${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE})（Android 原生 Material 3 Expressive）",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "• 上游凭证与本地网关令牌均经 Android Keystore AES-256-GCM 加密隔离。\n" +
                        "• 反代网关默认关闭，开启后仅监听 127.0.0.1 回环地址并提供前台保活。\n" +
                        "• 导出的客户端配置仅引用环境变量 POCKET_RELAY_TOKEN。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showGuideDialog) {
        AllImportGuidesDialog(onDismiss = { showGuideDialog = false })
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = onCheckUpdate,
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
                            "立即检查更新",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = { onOpenUrl(GITHUB_RELEASES_WEB_URL) },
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
                            "历史版本",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onInstallApk(updateState.apkPath) },
                        contentPadding = compactButtonPadding,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Icon(
                            Icons.Rounded.InstallMobile,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "立即安装 ${updateState.release.tagName}",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = onCheckUpdate,
                        contentPadding = compactButtonPadding,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            "重查",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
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
                Row(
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
                            .weight(1f)
                            .heightIn(min = 44.dp),
                    ) {
                        Text(
                            "保存并检查更新",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (hasGithubUpdateToken) {
                        OutlinedButton(
                            onClick = {
                                onSaveGithubToken("")
                                tokenInput = ""
                            },
                            contentPadding = compactButtonPadding,
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Text(
                                "清除",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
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

@Composable
fun AllImportGuidesDialog(onDismiss: () -> Unit) {
    val guides = remember { allImportGuideSections() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("全量导入方式教程") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                guides.forEachIndexed { idx, guide ->
                    if (idx > 0) HorizontalDivider()
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = guide.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = guide.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        guide.steps.forEachIndexed { stepIdx, step ->
                            Text(
                                text = "${stepIdx + 1}. $step",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("我知道了")
            }
        },
    )
}
