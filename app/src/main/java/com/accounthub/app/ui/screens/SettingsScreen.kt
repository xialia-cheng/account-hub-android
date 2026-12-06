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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        item(key = "theme_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .hubContainer(shape = HubShapes.byIndex(index = 0, size = 3))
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

        item(key = "font_scale_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .hubContainer(shape = HubShapes.byIndex(index = 1, size = 3))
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

        item(key = "security_about_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .hubContainer(shape = HubShapes.byIndex(index = 2, size = 3))
                    .padding(density.cardPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("安全与版本信息", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "账号中枢 v0.1.0（Android 原生 Material 3 Expressive）",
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
}
