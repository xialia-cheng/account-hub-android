package com.accounthub.app.ui.screens

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

@Composable
fun SettingsScreen(
    theme: ThemePreference,
    fontScale: FontScale,
    onSelectTheme: (ThemePreference) -> Unit,
    onSelectFontScale: (FontScale) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalHubDensity.current
    var showGuideDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        item(key = "theme_card", contentType = "settings_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .hubContainer(shape = HubShapes.staticByIndex(index = 0, size = 4))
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
                    .hubContainer(shape = HubShapes.staticByIndex(index = 1, size = 4))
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
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "排版预览",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Google Antigravity · AI Pro",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "82% · ~4.1M tok",
                            style = MaterialTheme.typography.labelLarge.tabularNumbers.copy(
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
                    .hubContainer(shape = HubShapes.staticByIndex(index = 2, size = 4))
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
                    .hubContainer(shape = HubShapes.staticByIndex(index = 3, size = 4))
                    .padding(density.cardPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("安全与版本信息", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "账号中枢 v${com.accounthub.app.BuildConfig.VERSION_NAME} (#${com.accounthub.app.BuildConfig.VERSION_CODE})（Android 原生 Material 3 Expressive）",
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
        val guides = remember { allImportGuideSections() }
        AlertDialog(
            onDismissRequest = { showGuideDialog = false },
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
                TextButton(onClick = { showGuideDialog = false }) {
                    Text("我知道了")
                }
            },
        )
    }
}
