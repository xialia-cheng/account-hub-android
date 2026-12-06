package com.accounthub.app.ui.screens

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.accounthub.app.domain.model.FontScale
import com.accounthub.app.ui.ThemePreference
import com.accounthub.app.ui.components.description
import com.accounthub.app.ui.components.displayLabel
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
        verticalArrangement = Arrangement.spacedBy(density.cardSpacing),
    ) {
        item(key = "theme_card") {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(density.cardPadding),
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
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        ThemePreference.entries.forEachIndexed { index, pref ->
                            SegmentedButton(
                                selected = theme == pref,
                                onClick = { onSelectTheme(pref) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = ThemePreference.entries.size,
                                ),
                                label = { Text(pref.displayLabel()) },
                            )
                        }
                    }
                }
            }
        }

        item(key = "font_scale_card") {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(density.cardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("字号与排版密度", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = fontScale.description(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        FontScale.entries.forEachIndexed { index, scale ->
                            SegmentedButton(
                                selected = fontScale == scale,
                                onClick = { onSelectFontScale(scale) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = FontScale.entries.size,
                                ),
                                label = { Text(scale.displayLabel()) },
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "排版预览",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Google Antigravity · AI Pro", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "82% · ~4.1M tok",
                                    style = MaterialTheme.typography.labelLarge.tabularNumbers.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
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
            }
        }

        item(key = "security_about_card") {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(density.cardPadding),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("安全与版本信息", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "账号中枢 v0.1.0（Android 原生 Material 3 Expressive）",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "• 上游凭证由本地存储层隔离保存，界面仅在录入时临时持有。\n" +
                            "• 反代网关默认关闭，开启后仅监听 127.0.0.1 回环地址。\n" +
                            "• 导出的客户端配置仅引用环境变量 POCKET_RELAY_TOKEN。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
