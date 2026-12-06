package com.accounthub.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.accounthub.app.data.preset.ProviderPreset
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.BillingProbe
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.domain.model.CustomBillingProbe
import com.accounthub.app.domain.model.RelayRoute
import com.accounthub.app.ui.components.ProviderIconBadge
import com.accounthub.app.ui.components.displayLabel
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AccountEditorSheet(
    editingAccount: Account?,
    presets: List<ProviderPreset>,
    onNewAccount: (ProviderPreset, String) -> Account,
    onSaveAndVerify: suspend (Account, Credentials?) -> Result<Unit>,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val isEditing = editingAccount != null
    var selectedPreset by remember(editingAccount) {
        mutableStateOf(
            editingAccount?.let { acc -> presets.firstOrNull { it.id == acc.presetId } },
        )
    }
    var presetQuery by remember { mutableStateOf("") }
    var presetCategory by remember { mutableStateOf<Category?>(null) }
    var selectedAuthType by remember(editingAccount) {
        mutableStateOf(editingAccount?.authType)
    }
    var saving by remember { mutableStateOf(false) }

    var title by remember(editingAccount) { mutableStateOf(editingAccount?.title.orEmpty()) }
    var planTier by remember(editingAccount) { mutableStateOf(editingAccount?.planTier.orEmpty()) }
    var customGroup by remember(editingAccount) { mutableStateOf(editingAccount?.customGroup.orEmpty()) }
    var customNote by remember(editingAccount) { mutableStateOf(editingAccount?.customNote.orEmpty()) }
    var baseUrl by remember(editingAccount) { mutableStateOf(editingAccount?.baseUrl.orEmpty()) }
    var billingProbe by remember(editingAccount) {
        mutableStateOf(editingAccount?.billingProbeType ?: BillingProbe.LOCAL)
    }

    var customPath by remember(editingAccount) {
        mutableStateOf(editingAccount?.customBillingProbe?.path ?: "/billing/wallet")
    }
    var customRemainingPtr by remember(editingAccount) {
        mutableStateOf(editingAccount?.customBillingProbe?.remainingPointer ?: "/data/remaining")
    }
    var customLimitPtr by remember(editingAccount) {
        mutableStateOf(editingAccount?.customBillingProbe?.limitPointer.orEmpty())
    }
    var customResetPtr by remember(editingAccount) {
        mutableStateOf(editingAccount?.customBillingProbe?.resetAtPointer.orEmpty())
    }
    var customCurrency by remember(editingAccount) {
        mutableStateOf(editingAccount?.customBillingProbe?.currency.orEmpty())
    }

    var relayEnabled by remember(editingAccount) { mutableStateOf(editingAccount?.relayEnabled ?: false) }
    var poolIdsText by remember(editingAccount) {
        mutableStateOf(editingAccount?.poolIds?.joinToString(", ") ?: "default")
    }
    var enabledRoutes by remember(editingAccount) {
        mutableStateOf(editingAccount?.enabledRoutes ?: emptySet())
    }
    var upstreamRoutes by remember(editingAccount) {
        mutableStateOf(editingAccount?.upstreamRoutes ?: emptySet())
    }
    var modelAliasesText by remember(editingAccount) {
        mutableStateOf(
            editingAccount?.modelAliases?.entries?.joinToString("\n") { "${it.key}=${it.value}" }.orEmpty(),
        )
    }
    var concurrencyText by remember(editingAccount) {
        mutableStateOf((editingAccount?.concurrencyLimit ?: 2).toString())
    }
    var requestType by remember(editingAccount) {
        mutableStateOf(editingAccount?.requestType ?: "standard")
    }
    var http400Cooldown by remember(editingAccount) {
        mutableStateOf(editingAccount?.http400TriggersCooldown ?: false)
    }

    // Credentials are only held transiently during form entry; leaving them blank when editing preserves existing credentials.
    var apiKey by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var oauthClientId by remember { mutableStateOf("") }
    var totpSecret by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = when {
                    isEditing -> "编辑账号"
                    selectedPreset == null -> "选择平台预设"
                    else -> "添加 ${selectedPreset?.name}"
                },
                style = MaterialTheme.typography.headlineSmall,
            )

            if (!isEditing && selectedPreset == null) {
                OutlinedTextField(
                    value = presetQuery,
                    onValueChange = { presetQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("搜索 74 个平台预设（如 Gmail、Antigravity、DeepSeek）") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = presetCategory == null,
                        onClick = { presetCategory = null },
                        label = { Text("全部") },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                    Category.entries.forEach { cat ->
                        FilterChip(
                            selected = presetCategory == cat,
                            onClick = { presetCategory = if (presetCategory == cat) null else cat },
                            label = { Text(cat.displayLabel()) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
                val filteredPresets = remember(presets, presetQuery, presetCategory) {
                    val q = presetQuery.trim()
                    presets.filter { preset ->
                        (presetCategory == null || preset.category == presetCategory) &&
                            (
                                q.isEmpty() ||
                                    preset.name.contains(q, ignoreCase = true) ||
                                    preset.id.contains(q, ignoreCase = true)
                                )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    filteredPresets.forEach { preset ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable {
                                    selectedPreset = preset
                                    selectedAuthType = preset.authType
                                    baseUrl = preset.baseUrl
                                    billingProbe = preset.probe
                                    enabledRoutes = preset.routes
                                    planTier = preset.tiers.firstOrNull().orEmpty()
                                },
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                ProviderIconBadge(
                                    presetId = preset.id,
                                    category = preset.category,
                                    size = 36.dp,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = preset.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "${preset.category.displayLabel()} · ${preset.authType.displayLabel()}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            } else {
                val activePreset = selectedPreset
                val activeCategory = editingAccount?.category ?: activePreset?.category ?: Category.API
                val activeAuthType = selectedAuthType ?: editingAccount?.authType ?: activePreset?.authType ?: AuthType.API_KEY

                if (!isEditing && activePreset != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            ProviderIconBadge(presetId = activePreset.id, category = activePreset.category, size = 34.dp)
                            Text(
                                text = "${activePreset.name} · ${activeAuthType.displayLabel()}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(onClick = { selectedPreset = null }) {
                            Text("重选")
                        }
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("账号标识 / 邮箱 / 别名 *") },
                    placeholder = { Text("例如 work@gmail.com 或 DeepSeek 主力") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = planTier,
                    onValueChange = { planTier = it },
                    label = { Text("订阅等级（可选）") },
                    placeholder = { Text("例如 AI Pro / Plus / Max") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                val tierOptions = activePreset?.tiers.orEmpty()
                if (tierOptions.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        tierOptions.forEach { tier ->
                            FilterChip(
                                selected = planTier == tier,
                                onClick = { planTier = tier },
                                label = { Text(tier) },
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = customGroup,
                        onValueChange = { customGroup = it },
                        label = { Text("自定义分组") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = customNote,
                        onValueChange = { customNote = it },
                        label = { Text("自定义备注") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                HorizontalDivider()
                Text(
                    text = if (isEditing) "凭证更新（仅填写需更新的字段，留空将保留既有加密凭证）" else "凭证配置（Keystore 加密本地隔离）",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )

                if (activeCategory == Category.EMAIL && activePreset?.mail != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = activeAuthType == AuthType.IMAP_APP_PASSWORD,
                            onClick = { selectedAuthType = AuthType.IMAP_APP_PASSWORD },
                            label = { Text("应用专用密码 / 授权码") },
                        )
                        FilterChip(
                            selected = activeAuthType == AuthType.OAUTH2,
                            onClick = { selectedAuthType = AuthType.OAUTH2 },
                            label = { Text("OAuth 2.0") },
                        )
                    }
                }

                when (activeAuthType) {
                    AuthType.IMAP_APP_PASSWORD -> {
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("邮箱用户名") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("应用专用密码 / IMAP 授权码") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    AuthType.OAUTH2 -> {
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("邮箱地址") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = oauthClientId,
                            onValueChange = { oauthClientId = it },
                            label = { Text("OAuth Client ID（回调：com.accounthub.app:/oauth2redirect）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    AuthType.WEB_TOTP -> {
                        OutlinedTextField(
                            value = totpSecret,
                            onValueChange = { totpSecret = it },
                            label = { Text("TOTP 密钥（Base32，可选，用于生成 2FA 验证码）") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    AuthType.API_KEY, AuthType.AUTO_DETECT, AuthType.CUSTOM_API -> {
                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            label = { Text("上游 API Key") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (activeCategory != Category.EMAIL) {
                    HorizontalDivider()
                    Text(
                        text = "查额与反代参数",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        label = { Text("API Base URL（HTTPS）") },
                        placeholder = { Text("https://api.example.com/v1") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Text(
                        text = "查额方式",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        BillingProbe.entries.forEach { probe ->
                            FilterChip(
                                selected = billingProbe == probe,
                                onClick = { billingProbe = probe },
                                label = { Text(probe.displayLabel()) },
                            )
                        }
                    }

                    if (billingProbe == BillingProbe.CUSTOM) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "自定义查额（同源根相对路径 + JSON Pointer）",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                OutlinedTextField(
                                    value = customPath,
                                    onValueChange = { customPath = it },
                                    label = { Text("路径 *（如 /billing/wallet）") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = customRemainingPtr,
                                    onValueChange = { customRemainingPtr = it },
                                    label = { Text("剩余量 Pointer *（如 /data/remaining）") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedTextField(
                                        value = customLimitPtr,
                                        onValueChange = { customLimitPtr = it },
                                        label = { Text("限额 Pointer") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = customCurrency,
                                        onValueChange = { customCurrency = it.uppercase() },
                                        label = { Text("币种 (USD/CNY)") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                OutlinedTextField(
                                    value = customResetPtr,
                                    onValueChange = { customResetPtr = it },
                                    label = { Text("重置时间 Pointer（需配合限额 Pointer）") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("加入本地反代网关（Pocket Relay）", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "仅在 127.0.0.1 本地代理时参与调度",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = relayEnabled, onCheckedChange = { relayEnabled = it })
                    }

                    if (relayEnabled || enabledRoutes.isNotEmpty() || upstreamRoutes.isNotEmpty()) {
                        Text("入站接收协议（enabledRoutes）", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RelayRoute.entries.forEach { route ->
                                FilterChip(
                                    selected = route in enabledRoutes,
                                    onClick = {
                                        enabledRoutes = if (route in enabledRoutes) {
                                            enabledRoutes - route
                                        } else {
                                            enabledRoutes + route
                                        }
                                    },
                                    label = { Text(route.displayLabel()) },
                                )
                            }
                        }

                        Text("上游原生协议（upstreamRoutes，留空沿用入站）", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RelayRoute.entries.forEach { route ->
                                FilterChip(
                                    selected = route in upstreamRoutes,
                                    onClick = {
                                        upstreamRoutes = if (route in upstreamRoutes) {
                                            upstreamRoutes - route
                                        } else {
                                            upstreamRoutes + route
                                        }
                                    },
                                    label = { Text(route.displayLabel()) },
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedTextField(
                                value = poolIdsText,
                                onValueChange = { poolIdsText = it },
                                label = { Text("调度池（逗号分隔）") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = concurrencyText,
                                onValueChange = { concurrencyText = it.filter(Char::isDigit) },
                                label = { Text("并发上限") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.width(110.dp),
                            )
                        }

                        OutlinedTextField(
                            value = modelAliasesText,
                            onValueChange = { modelAliasesText = it },
                            label = { Text("模型别名映射（每行 alias=real-model）") },
                            placeholder = { Text("gpt-4o-mini=deepseek-chat") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("请求类型（防 4× 扣费默认 standard）", style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = requestType == "standard",
                                    onClick = { requestType = "standard" },
                                    label = { Text("standard") },
                                )
                                FilterChip(
                                    selected = requestType == "agent",
                                    onClick = { requestType = "agent" },
                                    label = { Text("agent") },
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("HTTP 400 触发账号冷却", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = http400Cooldown, onCheckedChange = { http400Cooldown = it })
                        }
                    }
                }

                validationError?.let { error ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text("取消")
                    }
                    Button(
                        enabled = !saving,
                        onClick = {
                            val trimmedTitle = title.trim()
                            if (trimmedTitle.isEmpty()) {
                                validationError = "请填写账号标识或名称"
                                return@Button
                            }
                            val trimmedBaseUrl = baseUrl.trim()
                            if (trimmedBaseUrl.isNotEmpty()) {
                                val parsed = trimmedBaseUrl.toHttpUrlOrNull()
                                if (parsed == null || !parsed.isHttps || parsed.username.isNotEmpty() ||
                                    parsed.password.isNotEmpty() || parsed.query != null || parsed.fragment != null
                                ) {
                                    validationError = "API Base URL 必须为合法的 HTTPS 地址，且不能包含查询参数、锚点或内嵌凭据"
                                    return@Button
                                }
                            }
                            val parsedConcurrency = concurrencyText.toIntOrNull()?.takeIf { it > 0 } ?: run {
                                validationError = "并发上限需为大于 0 的整数"
                                return@Button
                            }
                            val parsedPools = poolIdsText.split(',')
                                .map(String::trim)
                                .filter(String::isNotEmpty)
                                .toSet()
                            if (relayEnabled && parsedPools.isEmpty()) {
                                validationError = "开启反代时至少需要一个调度池（例如 default）"
                                return@Button
                            }
                            val customProbe = if (billingProbe == BillingProbe.CUSTOM) {
                                val path = customPath.trim()
                                val remaining = customRemainingPtr.trim()
                                val limit = customLimitPtr.trim().ifBlank { null }
                                val reset = customResetPtr.trim().ifBlank { null }
                                val currency = customCurrency.trim().uppercase().ifBlank { null }
                                if (!path.startsWith('/') || path.endsWith('/')) {
                                    validationError = "自定义查额路径需以 / 开头且不能以 / 结尾"
                                    return@Button
                                }
                                if (!remaining.startsWith('/')) {
                                    validationError = "剩余量 JSON Pointer 需以 / 开头"
                                    return@Button
                                }
                                if (currency == null && limit == null) {
                                    validationError = "自定义查额需至少填写币种或限额 Pointer"
                                    return@Button
                                }
                                if (currency != null && !currency.matches(Regex("[A-Z]{3}"))) {
                                    validationError = "币种需为 3 位大写字母（如 USD、CNY）"
                                    return@Button
                                }
                                if (reset != null && limit == null) {
                                    validationError = "填写重置时间 Pointer 时必须同时填写限额 Pointer"
                                    return@Button
                                }
                                CustomBillingProbe(
                                    path = path,
                                    remainingPointer = remaining,
                                    currency = currency,
                                    limitPointer = limit,
                                    resetAtPointer = reset,
                                )
                            } else {
                                null
                            }

                            val aliases = modelAliasesText.lineSequence()
                                .map(String::trim)
                                .filter { '=' in it }
                                .mapNotNull { line ->
                                    val idx = line.indexOf('=')
                                    val k = line.substring(0, idx).trim()
                                    val v = line.substring(idx + 1).trim()
                                    if (k.isNotEmpty() && v.isNotEmpty()) k to v else null
                                }
                                .toMap()

                            val baseAccount = editingAccount ?: onNewAccount(
                                requireNotNull(activePreset),
                                trimmedTitle,
                            )
                            val updatedAccount = baseAccount.copy(
                                title = trimmedTitle,
                                authType = activeAuthType,
                                planTier = planTier.trim(),
                                customGroup = customGroup.trim(),
                                customNote = customNote.trim(),
                                baseUrl = trimmedBaseUrl,
                                billingProbeType = billingProbe,
                                customBillingProbe = customProbe,
                                relayEnabled = relayEnabled,
                                poolIds = parsedPools.ifEmpty { setOf("default") },
                                enabledRoutes = enabledRoutes,
                                upstreamRoutes = upstreamRoutes,
                                modelAliases = aliases,
                                concurrencyLimit = parsedConcurrency,
                                requestType = requestType,
                                http400TriggersCooldown = http400Cooldown,
                            )

                            val hasAnyCredentialInput = listOf(apiKey, username, password, oauthClientId, totpSecret)
                                .any { it.isNotBlank() }
                            val credentialsToSave = if (hasAnyCredentialInput) {
                                Credentials(
                                    apiKey = apiKey.trim().ifBlank { null },
                                    username = username.trim().ifBlank { null },
                                    password = password.ifBlank { null },
                                    oauthClientId = oauthClientId.trim().ifBlank { null },
                                    totpSecret = totpSecret.trim().ifBlank { null },
                                )
                            } else {
                                null
                            }
                            validationError = null
                            saving = true
                            scope.launch {
                                val result = onSaveAndVerify(updatedAccount, credentialsToSave)
                                saving = false
                                result.onSuccess {
                                    onDismiss()
                                }.onFailure { err ->
                                    validationError = err.message ?: "无法保存账号，请检查必填项和 API 地址"
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(
                            when {
                                saving -> "保存中…"
                                isEditing -> "保存修改"
                                else -> "保存账号"
                            },
                        )
                    }
                }
            }
        }
    }
}
