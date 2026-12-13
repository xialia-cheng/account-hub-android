package com.accounthub.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.accounthub.app.data.preset.ProviderPreset
import com.accounthub.app.domain.adapter.QuotaProbeResult
import com.accounthub.app.domain.channel.Channel
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.BillingProbe
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.domain.model.CustomBillingProbe
import com.accounthub.app.domain.model.RelayRoute
import com.accounthub.app.ui.components.AdaptivePair
import com.accounthub.app.ui.components.ExpressiveChip
import com.accounthub.app.ui.components.ProviderIconBadge
import com.accounthub.app.ui.components.asText
import com.accounthub.app.ui.components.displayLabel
import com.accounthub.app.ui.components.extractTotpSecret
import com.accounthub.app.ui.components.guideForPreset
import com.accounthub.app.ui.components.horizontalFadingEdge
import com.accounthub.app.ui.components.hubContainer
import com.accounthub.app.ui.components.inlineTextWidth
import com.accounthub.app.ui.components.sanitizeAppPassword
import com.accounthub.app.ui.components.scaledFieldMinimum
import com.accounthub.app.ui.theme.LocalHubDensity
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AccountEditorSheet(
    editingAccount: Account?,
    presets: List<ProviderPreset>,
    onNewAccount: (ProviderPreset, String) -> Account,
    onSaveAndVerify: suspend (Account, Credentials?) -> Result<Unit>,
    onAutoProbe: (String) -> Unit,
    onDiscoverApiModels: suspend (Account, String?) -> QuotaProbeResult,
    onOpenUrl: (String) -> Unit,
    onOpenTutorial: () -> Unit,
    onCopyText: (String, String) -> Unit,
    /**
     * 订阅通道（CLIProxyAPI 反代）登录状态。
     *
     * 按账号 id 传整张表而不是单个值：新建账号时“开始登录”会先落一个草稿账号，
     * 草稿 id 只有本组件知道，父层还在 editingAccount == null，传单值会丢状态。
     */
    channelSignIn: Map<String, com.accounthub.app.domain.channel.ChannelSignIn> = emptyMap(),
    channelSignedInIds: Set<String> = emptySet(),
    channelRegions: Map<String, String> = emptyMap(),
    modelResults: Map<String, QuotaProbeResult> = emptyMap(),
    modelErrors: Map<String, String> = emptyMap(),
    onChannelStart: (String) -> Unit = {},
    onChannelVerify: (String) -> Unit = {},
    onChannelCode: (String, String) -> Unit = { _, _ -> },
    onChannelToken: (String, String) -> Unit = { _, _ -> },
    existingMail: com.accounthub.app.domain.mail.EffectiveMailConfig? = null,
    onChannelRegion: (String, String?) -> Unit = { _, _ -> },
    onLoadChannelRegion: (String) -> Unit = {},
    onChannelCancel: (String) -> Unit = {},
    onDiscardChannelDraft: (String) -> Unit = {},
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
    var showChannels by rememberSaveable { mutableStateOf(false) }
    var presetCategory by remember { mutableStateOf<Category?>(null) }
    var selectedAuthType by remember(editingAccount) { mutableStateOf(editingAccount?.authType) }
    var saving by remember { mutableStateOf(false) }
    var selectedRelayModel by remember(editingAccount, selectedPreset) { mutableStateOf<String?>(null) }
    var showAdvanced by remember(editingAccount) {
        mutableStateOf(
            editingAccount != null && (
                editingAccount.customGroup.isNotBlank() ||
                    editingAccount.customNote.isNotBlank() ||
                    editingAccount.relayEnabled ||
                    editingAccount.billingProbeType == BillingProbe.CUSTOM
                ),
        )
    }
    var showGuide by remember(editingAccount, selectedPreset) { mutableStateOf(false) }

    var title by remember(editingAccount) { mutableStateOf(editingAccount?.title.orEmpty()) }
    var planTier by remember(editingAccount) { mutableStateOf(editingAccount?.planTier.orEmpty()) }
    var customGroup by remember(editingAccount) { mutableStateOf(editingAccount?.customGroup.orEmpty()) }
    var customNote by remember(editingAccount) { mutableStateOf(editingAccount?.customNote.orEmpty()) }
    var baseUrl by remember(editingAccount) { mutableStateOf(editingAccount?.baseUrl.orEmpty()) }
    var billingProbe by remember(editingAccount) {
        mutableStateOf(editingAccount?.billingProbeType ?: BillingProbe.LOCAL)
    }
    var autoProbeOnSave by remember(editingAccount) { mutableStateOf(!isEditing) }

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

    var apiKey by remember(editingAccount?.id) { mutableStateOf("") }
    var password by remember(editingAccount?.id) { mutableStateOf("") }
    var oauthClientId by remember(editingAccount?.id) { mutableStateOf("") }
    var totpSecret by remember(editingAccount?.id) { mutableStateOf("") }
    var customUsername by remember(editingAccount?.id) { mutableStateOf("") }
    var validationError by remember(editingAccount?.id) { mutableStateOf<String?>(null) }

    // 订阅通道：未保存的草稿账号。登录必须先有账号 id，所以在点「开始登录」时先落一个草稿，
    // 用户最后按保存时复用同一个 id，不会重复建号。
    var draftAccount by remember(editingAccount?.id) { mutableStateOf<Account?>(null) }
    var pendingChannelRegion by remember(editingAccount?.id) { mutableStateOf<String?>(null) }

    androidx.compose.runtime.LaunchedEffect(editingAccount?.id) {
        val editing = editingAccount ?: return@LaunchedEffect
        if (Channel.of(editing.presetId) != null) {
            onLoadChannelRegion(editing.id)
        }
    }

    fun resetFormForPresetSelection() {
        draftAccount?.let { draft ->
            if (draft.id !in channelSignedInIds) {
                onDiscardChannelDraft(draft.id)
            } else {
                onChannelCancel(draft.id)
            }
        }
        draftAccount = null
        pendingChannelRegion = null
        selectedPreset = null
        selectedAuthType = null
        showGuide = false
        showAdvanced = false
        title = ""
        planTier = ""
        customGroup = ""
        customNote = ""
        baseUrl = ""
        billingProbe = BillingProbe.LOCAL
        autoProbeOnSave = true
        customPath = "/billing/wallet"
        customRemainingPtr = "/data/remaining"
        customLimitPtr = ""
        customResetPtr = ""
        customCurrency = ""
        relayEnabled = false
        poolIdsText = "default"
        enabledRoutes = emptySet()
        upstreamRoutes = emptySet()
        modelAliasesText = ""
        concurrencyText = "2"
        requestType = "standard"
        http400Cooldown = false
        apiKey = ""
        password = ""
        oauthClientId = ""
        totpSecret = ""
        customUsername = ""
        validationError = null
    }
    var customImapHost by remember(editingAccount) { mutableStateOf("") }
    var customImapPort by remember(editingAccount) { mutableStateOf("993") }
    var customSmtpHost by remember(editingAccount) { mutableStateOf("") }
    var customSmtpPort by remember(editingAccount) { mutableStateOf("465") }
    var customSmtpStartTls by remember(editingAccount) { mutableStateOf(false) }

    LaunchedEffect(editingAccount?.id, existingMail) {
        val server = existingMail?.server
        if (server != null && selectedPreset?.mail == null && customImapHost.isBlank()) {
            customImapHost = server.imapHost
            customImapPort = server.imapPort.toString()
            customSmtpHost = server.smtpHost
            customSmtpPort = server.smtpPort.toString()
            customSmtpStartTls = server.smtpStartTls
        }
    }

    fun dismissAndCleanup() {
        if (saving) return
        val draft = draftAccount
        if (!isEditing && draft != null) {
            if (draft.id !in channelSignedInIds) {
                onDiscardChannelDraft(draft.id)
            } else {
                onChannelCancel(draft.id)
            }
        }
        onDismiss()
    }
    val activeAccountId = editingAccount?.id ?: draftAccount?.id

    fun selectRelayModel(rawModel: String, nativeRoutes: Set<RelayRoute>) {
        val model = rawModel.trim()
        if (model.isEmpty() || model.length > 256 || model.any(Char::isISOControl)) {
            validationError = "请填写有效的模型 ID"
            return
        }
        val aliases = modelAliasesText.lineSequence()
            .filter { '=' in it }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
        val alias = aliases.entries.firstOrNull { it.value == model && it.key.isNotBlank() }?.key ?: run {
            val preferred = model.takeUnless { '=' in it } ?: "model"
            val unique = if (preferred !in aliases) {
                preferred
            } else {
                generateSequence(2) { it + 1 }.map { number ->
                    val suffix = "-$number"
                    preferred.take(256 - suffix.length) + suffix
                }.first { it !in aliases }
            }
            modelAliasesText = listOf(modelAliasesText.trim(), "$unique=$model")
                .filter(String::isNotBlank).joinToString("\n")
            unique
        }
        relayEnabled = true
        if (upstreamRoutes.isEmpty()) upstreamRoutes = nativeRoutes.ifEmpty { setOf(RelayRoute.CHAT) }
        enabledRoutes = enabledRoutes + RelayRoute.CHAT
        validationError = null
        selectedRelayModel = alias
    }

    val isPresetPicker = !isEditing && selectedPreset == null
    val density = LocalHubDensity.current
    val formScroll = rememberScrollState()
    var identityError by remember(editingAccount?.id, selectedPreset?.id) { mutableStateOf<String?>(null) }
    var addressError by remember(editingAccount?.id, selectedPreset?.id) { mutableStateOf<String?>(null) }
    val identityField = remember { BringIntoViewRequester() }
    val addressField = remember { BringIntoViewRequester() }

    ModalBottomSheet(
        onDismissRequest = ::dismissAndCleanup,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = density.pagePadding, vertical = density.rowSpacing),
            verticalArrangement = Arrangement.spacedBy(density.sectionSpacing),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = when {
                        isEditing -> "编辑账号"
                        selectedPreset == null -> "选择平台"
                        else -> "添加 ${selectedPreset?.name}"
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenTutorial, modifier = Modifier.heightIn(min = 48.dp)) { Text("教程与排错") }
            }

            if (isPresetPicker) {
                fun choose(preset: ProviderPreset) {
                    val channel = Channel.of(preset.id)
                    selectedPreset = preset
                    selectedAuthType = preset.authType
                    baseUrl = preset.baseUrl
                    billingProbe = preset.probe
                    enabledRoutes = channel?.nativeRoutes ?: preset.routes
                    upstreamRoutes = channel?.nativeRoutes ?: emptySet()
                    planTier = preset.tiers.firstOrNull().orEmpty()
                }

                OutlinedTextField(
                    value = presetQuery,
                    onValueChange = { presetQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("搜索平台或订阅通道", maxLines = 1) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                )
                val catScroll = rememberScrollState()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalFadingEdge(catScroll)
                        .horizontalScroll(catScroll),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExpressiveChip(
                        selected = presetCategory == null,
                        onClick = { presetCategory = null },
                        label = "全部",
                    )
                    Category.entries.forEach { cat ->
                        ExpressiveChip(
                            selected = presetCategory == cat,
                            onClick = { presetCategory = if (presetCategory == cat) null else cat },
                            label = cat.displayLabel(),
                        )
                    }
                }
                val query = presetQuery.trim()
                val filtered = remember(presets, query, presetCategory) {
                    presets.filter { preset ->
                        val channelName = Channel.of(preset.id)?.displayName.orEmpty()
                        val matchesQuery = query.isEmpty() || preset.name.contains(query, ignoreCase = true) ||
                            preset.id.contains(query, ignoreCase = true) || channelName.contains(query, ignoreCase = true) ||
                            (preset.id == "google_workspace" && "谷歌企业邮箱".contains(query))
                        matchesQuery && (presetCategory == null || preset.category == presetCategory)
                    }
                }
                val (channels, regular) = remember(filtered) { filtered.partition { Channel.of(it.id) != null } }
                val searching = query.isNotEmpty()
                val visiblePresets = if (searching) filtered else regular
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    if (!searching && channels.isNotEmpty()) {
                        item(key = "subscription_channels") {
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .hubContainer(shape = RoundedCornerShape(12.dp))
                                    .clickable(
                                        onClickLabel = if (showChannels) "收起订阅通道" else "展开订阅通道",
                                        onClick = { showChannels = !showChannels },
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("订阅通道（${channels.size}）", modifier = Modifier.weight(1f))
                                Icon(
                                    if (showChannels) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                )
                            }
                        }
                        if (showChannels) {
                            items(channels, key = { it.id }) { preset -> PlatformPresetRow(preset) { choose(preset) } }
                        }
                    }
                    items(visiblePresets, key = { it.id }) { preset -> PlatformPresetRow(preset) { choose(preset) } }
                    if (filtered.isEmpty()) {
                        item {
                            Text(
                                "未找到平台。可清除搜索词或切换分类。",
                                modifier = Modifier.padding(12.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            } else {
                val activePreset = selectedPreset
                val activeCategory = editingAccount?.category ?: activePreset?.category ?: Category.API
                val activeAuthType = selectedAuthType ?: editingAccount?.authType ?: activePreset?.authType ?: AuthType.API_KEY
                val isApiAccount = activeAuthType in setOf(AuthType.API_KEY, AuthType.AUTO_DETECT, AuthType.CUSTOM_API)
                // 订阅通道账号：凭据来自官方客户端 OAuth，不需要 API Key / 2FA 那套字段。
                val channel = (selectedPreset ?: editingAccount?.let { acc -> presets.firstOrNull { it.id == acc.presetId } })
                    ?.id
                    ?.let { Channel.of(it) }
                val needsCustomBaseUrl = isApiAccount &&
                    channel == null &&
                    (activePreset?.baseUrl.isNullOrBlank() || (isEditing && editingAccount?.baseUrl.isNullOrBlank()))

                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(formScroll),
                    verticalArrangement = Arrangement.spacedBy(density.sectionSpacing),
                ) {
                    if (!isEditing && activePreset != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ProviderIconBadge(presetId = activePreset.id, category = activePreset.category, size = 36.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activePreset.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = activeAuthType.displayLabel(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(
                                onClick = ::resetFormForPresetSelection,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("重选", maxLines = 1, softWrap = false)
                            }
                        }
                    }

                    // 1. Primary Identity Field (for Email, doubles as IMAP username automatically!)
                    OutlinedTextField(
                        value = title,
                        onValueChange = {
                            title = it
                            identityError = null
                        },
                        isError = identityError != null,
                        supportingText = identityError?.let { message ->
                            { CopyableAccountText("账号填写提示", message, onCopyText) }
                        },
                        trailingIcon = { CopyAccountValue("账号名称 / 邮箱", title, onCopyText) },
                        label = {
                            Text(
                                text = when (activeCategory) {
                                    Category.EMAIL -> "邮箱地址 *"
                                    else -> "账号名称 / 邮箱 *"
                                },
                                maxLines = 1,
                            )
                        },
                        placeholder = {
                            Text(
                                text = when (activeCategory) {
                                    Category.EMAIL -> "例如 name@gmail.com（自动作为登录名）"
                                    Category.API -> "例如 DeepSeek 主力 Key"
                                    else -> "例如 work@gmail.com"
                                },
                                maxLines = 1,
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(identityField),
                    )

                    // 2. Plan Tier (only for presets with tiers or non-email web memberships)
                    val tierOptions = activePreset?.tiers.orEmpty()
                    if (activeCategory != Category.EMAIL && (tierOptions.isNotEmpty() || planTier.isNotBlank())) {
                        if (tierOptions.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                tierOptions.forEach { tier ->
                                    FilterChip(
                                        selected = planTier == tier,
                                        onClick = { planTier = if (planTier == tier) "" else tier },
                                        label = { Text(tier, maxLines = 1, softWrap = false) },
                                    )
                                }
                            }
                        } else {
                            OutlinedTextField(
                                value = planTier,
                                onValueChange = { planTier = it },
                                label = { Text("订阅等级（可选）", maxLines = 1) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    // 3.5 订阅通道登录（CLIProxyAPI 反代）
                    if (channel != null) {
                        val effectiveChannelRegion = if (activeAccountId != null) channelRegions[activeAccountId] else pendingChannelRegion
                        ChannelSignInSection(
                            channel = channel,
                            step = activeAccountId?.let { channelSignIn[it] },
                            region = effectiveChannelRegion,
                            signedIn = activeAccountId in channelSignedInIds,
                            onVerify = { activeAccountId?.let(onChannelVerify) },
                            onStart = {
                                // 登录要先有库里的账号（要写 token），所以没保存过就先把草稿落库；
                                // 之后按保存时复用同一个 id，不会建出两个账号。
                                val existingId = activeAccountId
                                if (existingId != null) {
                                    onChannelStart(existingId)
                                } else {
                                    val preset = activePreset
                                    if (preset == null) {
                                        validationError = "先选择一个平台"
                                    } else {
                                        val draft = draftAccount ?: onNewAccount(
                                            preset,
                                            title.trim().ifBlank { channel.displayName },
                                        ).copy(billingProbeType = BillingProbe.LOCAL)
                                            .also { draftAccount = it }
                                        val initialCreds = pendingChannelRegion?.let { Credentials(channelRegion = it) }
                                        saving = true
                                        scope.launch {
                                            onSaveAndVerify(draft, initialCreds).fold(
                                                onSuccess = {
                                                    saving = false
                                                    validationError = null
                                                    onChannelStart(draft.id)
                                                },
                                                onFailure = { err ->
                                                    saving = false
                                                    validationError = err.message ?: "无法创建账号"
                                                },
                                            )
                                        }
                                    }
                                }
                            },
                            onSubmitCode = { raw -> activeAccountId?.let { onChannelCode(it, raw) } },
                            onSubmitToken = { raw -> activeAccountId?.let { onChannelToken(it, raw) } },
                            onSetRegion = { region ->
                                pendingChannelRegion = region
                                activeAccountId?.let { onChannelRegion(it, region) }
                            },
                            onOpenUrl = onOpenUrl,
                            onCancel = { activeAccountId?.let(onChannelCancel) },
                            onCopyText = onCopyText,
                        )
                        val channelAccountId = activeAccountId
                        if (channelAccountId != null && channelAccountId in channelSignedInIds) {
                            val result = modelResults[channelAccountId]
                            val refresh: (() -> Unit)? = if (channel.upstream.modelsPath != null) {
                                { onAutoProbe(channelAccountId) }
                            } else {
                                null
                            }
                            AccountModelPicker(
                                result = result,
                                error = modelErrors[channelAccountId],
                                selected = selectedRelayModel,
                                onRefresh = refresh,
                                onCopyText = onCopyText,
                                onSelect = { model -> selectRelayModel(model, channel.nativeRoutes) },
                            )
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    }

                    // 3. Minimal Credentials Section
                    val supportsOAuthSwitch = activeCategory == Category.EMAIL &&
                        (activePreset?.id in setOf("gmail", "google_workspace", "outlook") || activeAuthType == AuthType.OAUTH2)
                    if (supportsOAuthSwitch) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilterChip(
                                selected = activeAuthType == AuthType.IMAP_APP_PASSWORD,
                                onClick = { selectedAuthType = AuthType.IMAP_APP_PASSWORD },
                                label = { Text("应用密码 / 授权码") },
                            )
                            FilterChip(
                                selected = activeAuthType == AuthType.OAUTH2,
                                onClick = { selectedAuthType = AuthType.OAUTH2 },
                                label = { Text(if (activePreset?.id == "outlook") "OAuth 2.0" else "自有 OAuth 客户端") },
                            )
                        }
                    }

                    val guide = remember(activePreset, activeAuthType, billingProbe) {
                        guideForPreset(activePreset, activeAuthType, billingProbe)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .hubContainer(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                borderAlpha = 0.25f,
                            ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { showGuide = !showGuide }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "如何获取凭据？${guide.title}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = if (showGuide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        AnimatedVisibility(
                            visible = showGuide,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            Column(
                                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = guide.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                guide.steps.forEachIndexed { idx, step ->
                                    Text(
                                        text = "${idx + 1}. $step",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                guide.tips?.let { tip ->
                                    Text(
                                        text = "提示：$tip",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(
                                    onClick = { onCopyText("导入说明", guide.asText()) },
                                ) { Text("复制导入说明") }
                                val actionUrl = guide.actionUrl
                                val actionLabel = guide.actionLabel
                                if (!actionUrl.isNullOrBlank() && !actionLabel.isNullOrBlank()) {
                                    FilledTonalButton(
                                        onClick = { onOpenUrl(actionUrl) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp)
                                            .heightIn(min = 44.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.OpenInBrowser,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(actionLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    // 订阅通道凭据由上面的登录区产生，不再重复问 API Key / 2FA。
                    if (channel == null) {
                        when (activeAuthType) {
                            AuthType.IMAP_APP_PASSWORD -> {
                                var showPassword by remember { mutableStateOf(false) }
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = {
                                        Text(
                                            text = if (isEditing) "新应用密码 / 授权码（留空保留原密码）" else "应用专用密码 / 授权码",
                                            maxLines = 1,
                                        )
                                    },
                                    supportingText = {
                                        val cleanedLen = sanitizeAppPassword(password).length
                                        val hint = if (password.any(Char::isWhitespace) && cleanedLen > 0) {
                                            "保存时将自动去除空格（清理后 $cleanedLen 位）"
                                        } else {
                                            "粘贴 16 位应用密码 / 授权码时将自动去除空格"
                                        }
                                        Text(hint)
                                    },
                                    trailingIcon = {
                                        IconButton(onClick = { showPassword = !showPassword }) {
                                            Icon(
                                                imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = if (showPassword) "隐藏授权码" else "显示授权码",
                                            )
                                        }
                                    },
                                    singleLine = true,
                                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                if (activeCategory == Category.EMAIL && activePreset?.mail == null) {
                                    Text(
                                        text = if (isEditing) "自定义域名邮局协议（留空则保留已有配置）" else "自定义域名邮局 IMAP / SMTP",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = customImapHost,
                                            onValueChange = { customImapHost = it },
                                            label = { Text("IMAP 服务器", maxLines = 1) },
                                            placeholder = { Text("mail.yourdomain.com") },
                                            singleLine = true,
                                            modifier = Modifier.weight(2f),
                                        )
                                        OutlinedTextField(
                                            value = customImapPort,
                                            onValueChange = { customImapPort = it.filter(Char::isDigit).take(5) },
                                            label = { Text("端口", maxLines = 1) },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = customSmtpHost,
                                            onValueChange = { customSmtpHost = it },
                                            label = { Text("SMTP 服务器（可选）", maxLines = 1) },
                                            placeholder = { Text("默认同 IMAP") },
                                            singleLine = true,
                                            modifier = Modifier.weight(2f),
                                        )
                                        OutlinedTextField(
                                            value = customSmtpPort,
                                            onValueChange = { customSmtpPort = it.filter(Char::isDigit).take(5) },
                                            label = { Text("端口", maxLines = 1) },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "SMTP 使用 STARTTLS（587 端口常用）",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Switch(
                                            checked = customSmtpStartTls,
                                            onCheckedChange = { customSmtpStartTls = it },
                                        )
                                    }
                                }
                            }
                            AuthType.OAUTH2 -> {
                                OutlinedTextField(
                                    value = oauthClientId,
                                    onValueChange = { oauthClientId = it },
                                    label = {
                                        Text(
                                            text = if (isEditing) "新 OAuth Client ID（留空保留）" else "OAuth Client ID",
                                            maxLines = 1,
                                        )
                                    },
                                    supportingText = { Text("回调 URI：com.accounthub.app:/oauth2redirect") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            AuthType.WEB_TOTP -> {
                                var showTotpSecret by remember { mutableStateOf(false) }
                                val cleanedTotp = remember(totpSecret) { extractTotpSecret(totpSecret) }
                                OutlinedTextField(
                                    value = totpSecret,
                                    onValueChange = { totpSecret = it },
                                    label = { Text("2FA TOTP 密钥（可选，Base32）", maxLines = 1) },
                                    supportingText = {
                                        val msg = when {
                                            totpSecret.trim().startsWith("otpauth://", ignoreCase = true) && cleanedTotp.isNotEmpty() ->
                                                "已从 otpauth:// 链接自动提取 Base32 密钥（${cleanedTotp.length} 位）"
                                            (totpSecret.contains('-') || totpSecret.any(Char::isWhitespace)) && cleanedTotp.isNotEmpty() ->
                                                "保存时将自动清理横杠与空格（${cleanedTotp.length} 位 Base32）"
                                            else -> "支持直接粘贴 Base32 密钥或 otpauth:// 二维码链接"
                                        }
                                        Text(msg)
                                    },
                                    trailingIcon = {
                                        IconButton(onClick = { showTotpSecret = !showTotpSecret }) {
                                            Icon(
                                                imageVector = if (showTotpSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = if (showTotpSecret) "隐藏密钥" else "显示密钥",
                                            )
                                        }
                                    },
                                    singleLine = true,
                                    visualTransformation = if (showTotpSecret) VisualTransformation.None else PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            AuthType.API_KEY, AuthType.AUTO_DETECT, AuthType.CUSTOM_API -> {
                                if (needsCustomBaseUrl) {
                                    OutlinedTextField(
                                        value = baseUrl,
                                        onValueChange = {
                                            baseUrl = it
                                            addressError = null
                                        },
                                        isError = addressError != null,
                                        supportingText = addressError?.let { message ->
                                            { CopyableAccountText("地址填写提示", message, onCopyText) }
                                        },
                                        label = { Text("API Base URL (HTTPS) *", maxLines = 1) },
                                        placeholder = { Text("https://api.example.com/v1", maxLines = 1) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(addressField),
                                    )
                                }
                                var showApiKey by remember { mutableStateOf(false) }
                                val keyHint = remember(apiKey) { detectApiKeyHint(apiKey) }
                                OutlinedTextField(
                                    value = apiKey,
                                    onValueChange = { apiKey = it },
                                    label = {
                                        Text(
                                            text = if (isEditing) "新 API Key（留空保留原 Key）" else "API Key",
                                            maxLines = 1,
                                        )
                                    },
                                    supportingText = keyHint?.let { hint -> { Text("已识别密钥特征：$hint") } },
                                    trailingIcon = {
                                        IconButton(onClick = { showApiKey = !showApiKey }) {
                                            Icon(
                                                imageVector = if (showApiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = if (showApiKey) "隐藏 API Key" else "显示 API Key",
                                            )
                                        }
                                    },
                                    singleLine = true,
                                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                if (activePreset != null) {
                                    val sourceAccount = remember(activePreset.id, editingAccount) {
                                        editingAccount ?: onNewAccount(activePreset, activePreset.name)
                                    }
                                    val probeAccount = sourceAccount.copy(
                                        baseUrl = baseUrl.trim(),
                                        enabledRoutes = enabledRoutes,
                                        upstreamRoutes = upstreamRoutes,
                                    )
                                    val enteredKey = apiKey.trim().ifBlank { null }
                                    val storedAddress = editingAccount?.baseUrl?.trim()?.trimEnd('/')
                                    val canReadModels = probeAccount.baseUrl.isNotBlank() &&
                                        (enteredKey != null || (storedAddress != null && storedAddress == probeAccount.baseUrl.trimEnd('/')))
                                    key(activePreset.id, probeAccount.baseUrl, enteredKey) {
                                        ApiAccountModelPicker(
                                            savedResult = if (enteredKey == null && storedAddress == probeAccount.baseUrl.trimEnd('/')) {
                                                activeAccountId?.let(modelResults::get)
                                            } else {
                                                null
                                            },
                                            selected = selectedRelayModel,
                                            canReadModels = canReadModels,
                                            onRead = { onDiscoverApiModels(probeAccount, enteredKey) },
                                            onCopyText = onCopyText,
                                            onSelect = { model, result ->
                                                val native = result?.routeEvidence?.keys?.singleOrNull()?.let(::setOf)
                                                    ?: activePreset.routes.ifEmpty { enabledRoutes }
                                                selectRelayModel(model, native)
                                            },
                                        )
                                    }
                                }
                                if (baseUrl.isNotBlank() && apiKey.isNotBlank()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("保存后自动探测余额与协议", style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                text = "自动识别可用模型、查额接口与上游协议",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Switch(checked = autoProbeOnSave, onCheckedChange = { autoProbeOnSave = it })
                                    }
                                }
                            }
                        }
                    }
                    // 4. Collapsible Advanced Options (Group, Note, API/Relay/Custom Probe)
                    val supportsRelay = isApiAccount || channel != null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { showAdvanced = !showAdvanced }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = when {
                                isApiAccount -> "高级选项（分组、备注、查额与反代）"
                                supportsRelay -> "高级选项（分组、备注与反代）"
                                else -> "高级选项（分组与备注）"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Icon(
                            imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }

                    AnimatedVisibility(
                        visible = showAdvanced,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            AdaptivePair(
                                minimumCellWidth = scaledFieldMinimum(),
                                gap = density.rowSpacing,
                                first = { cell ->
                                    OutlinedTextField(
                                        value = customGroup,
                                        onValueChange = { customGroup = it },
                                        label = { Text("自定义分组", maxLines = 1) },
                                        singleLine = true,
                                        modifier = cell,
                                    )
                                },
                                second = { cell ->
                                    OutlinedTextField(
                                        value = customNote,
                                        onValueChange = { customNote = it },
                                        label = { Text("自定义备注", maxLines = 1) },
                                        singleLine = true,
                                        modifier = cell,
                                    )
                                },
                            )

                            if (activeCategory == Category.EMAIL) {
                                OutlinedTextField(
                                    value = customUsername,
                                    onValueChange = { customUsername = it },
                                    label = { Text("自定义登录用户名（默认同邮箱地址）", maxLines = 1) },
                                    trailingIcon = { CopyAccountValue("自定义登录用户名", customUsername, onCopyText) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            if (isApiAccount) {
                                HorizontalDivider()
                                if (!needsCustomBaseUrl) {
                                    OutlinedTextField(
                                        value = baseUrl,
                                        onValueChange = { baseUrl = it },
                                        label = { Text("API Base URL（已预填官方地址）", maxLines = 1) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }

                                Text("查额方式", style = MaterialTheme.typography.labelLarge)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    BillingProbe.entries.forEach { probe ->
                                        FilterChip(
                                            selected = billingProbe == probe,
                                            onClick = { billingProbe = probe },
                                            label = { Text(probe.displayLabel(), maxLines = 1, softWrap = false) },
                                        )
                                    }
                                }

                                if (billingProbe == BillingProbe.CUSTOM) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .hubContainer(
                                                shape = RoundedCornerShape(16.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainer,
                                            )
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text("自定义查额（JSON Pointer）", style = MaterialTheme.typography.labelLarge)
                                        OutlinedTextField(
                                            value = customPath,
                                            onValueChange = { customPath = it },
                                            label = { Text("路径 *（如 /billing/wallet）", maxLines = 1) },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        OutlinedTextField(
                                            value = customRemainingPtr,
                                            onValueChange = { customRemainingPtr = it },
                                            label = { Text("剩余量 Pointer *", maxLines = 1) },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        AdaptivePair(
                                            minimumCellWidth = scaledFieldMinimum(),
                                            first = { cell ->
                                                OutlinedTextField(
                                                    value = customLimitPtr,
                                                    onValueChange = { customLimitPtr = it },
                                                    label = { Text("限额 Pointer", maxLines = 1) },
                                                    singleLine = true,
                                                    modifier = cell,
                                                )
                                            },
                                            second = { cell ->
                                                OutlinedTextField(
                                                    value = customCurrency,
                                                    onValueChange = { customCurrency = it.uppercase() },
                                                    label = { Text("币种", maxLines = 1) },
                                                    singleLine = true,
                                                    modifier = cell,
                                                )
                                            },
                                        )
                                        OutlinedTextField(
                                            value = customResetPtr,
                                            onValueChange = { customResetPtr = it },
                                            label = { Text("重置时间 Pointer（可选）", maxLines = 1) },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }

                            if (supportsRelay) {
                                if (!isApiAccount) {
                                    HorizontalDivider()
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
                                    Text("入站接收协议", style = MaterialTheme.typography.labelLarge)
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
                                                label = { Text(route.displayLabel(), maxLines = 1, softWrap = false) },
                                            )
                                        }
                                    }

                                    Text("上游原生协议（留空沿用入站）", style = MaterialTheme.typography.labelLarge)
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
                                                label = { Text(route.displayLabel(), maxLines = 1, softWrap = false) },
                                            )
                                        }
                                    }

                                    AdaptivePair(
                                        minimumCellWidth = scaledFieldMinimum(),
                                        gap = density.rowSpacing,
                                        first = { cell ->
                                            OutlinedTextField(
                                                value = poolIdsText,
                                                onValueChange = { poolIdsText = it },
                                                label = { Text("调度池", maxLines = 1) },
                                                singleLine = true,
                                                modifier = cell,
                                            )
                                        },
                                        second = { cell ->
                                            OutlinedTextField(
                                                value = concurrencyText,
                                                onValueChange = { concurrencyText = it.filter(Char::isDigit) },
                                                label = { Text("并发上限", maxLines = 1) },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                modifier = cell,
                                            )
                                        },
                                    )

                                    OutlinedTextField(
                                        value = modelAliasesText,
                                        onValueChange = { modelAliasesText = it },
                                        label = { Text("模型别名（每行 alias=real-model）", maxLines = 1) },
                                        trailingIcon = { CopyAccountValue("模型别名", modelAliasesText, onCopyText) },
                                        minLines = 2,
                                        modifier = Modifier.fillMaxWidth(),
                                    )

                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text("请求类型（防 4× 扣费）", style = MaterialTheme.typography.labelLarge)
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            FilterChip(
                                                selected = requestType == "standard",
                                                onClick = { requestType = "standard" },
                                                label = { Text("standard", maxLines = 1, softWrap = false) },
                                            )
                                            FilterChip(
                                                selected = requestType == "agent",
                                                onClick = { requestType = "agent" },
                                                label = { Text("agent", maxLines = 1, softWrap = false) },
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "HTTP 400 触发账号冷却",
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Switch(checked = http400Cooldown, onCheckedChange = { http400Cooldown = it })
                                    }
                                }
                            }
                        }
                    }
                    validationError?.let { error ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Box(Modifier.padding(start = density.cardPadding)) {
                                CopyableAccountText("保存错误", error, onCopyText, color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                    }
                }
                androidx.compose.runtime.LaunchedEffect(identityError, addressError) {
                    if (identityError != null) {
                        identityField.bringIntoView()
                    } else if (addressError != null) addressField.bringIntoView()
                }
                androidx.compose.runtime.LaunchedEffect(validationError) {
                    if (validationError != null) formScroll.scrollTo(formScroll.maxValue)
                }

                AdaptivePair(
                    minimumCellWidth = inlineTextWidth("保存修改", MaterialTheme.typography.labelLarge) + 48.dp,
                    modifier = Modifier.padding(bottom = density.rowSpacing),
                    gap = density.rowSpacing,
                    first = { cell ->
                        OutlinedButton(
                            enabled = !saving,
                            onClick = ::dismissAndCleanup,
                            modifier = cell.heightIn(min = 48.dp),
                        ) {
                            Text("取消")
                        }
                    },
                    second = { cell ->
                        Button(
                            enabled = !saving,
                            onClick = {
                                val trimmedTitle = title.trim()
                                // 通道账号名字可以留空：默认用通道名，省掉一个必填项。
                                val resolvedTitle = trimmedTitle.ifBlank { channel?.displayName.orEmpty() }
                                if (resolvedTitle.isEmpty()) {
                                    identityError = if (activeCategory == Category.EMAIL) "请填写邮箱地址" else "请填写账号名称或邮箱"
                                    return@Button
                                }
                                val trimmedBaseUrl = baseUrl.trim()
                                if (needsCustomBaseUrl && trimmedBaseUrl.isEmpty()) {
                                    addressError = "请填写 HTTPS API Base URL"
                                    return@Button
                                }
                                if (trimmedBaseUrl.isNotEmpty()) {
                                    val parsed = trimmedBaseUrl.toHttpUrlOrNull()
                                    if (parsed == null || !parsed.isHttps || parsed.username.isNotEmpty() ||
                                        parsed.password.isNotEmpty() || parsed.query != null || parsed.fragment != null
                                    ) {
                                        val message = "API Base URL 必须为合法的 HTTPS 地址，且不能包含查询参数或锚点"
                                        if (needsCustomBaseUrl) addressError = message else validationError = message
                                        return@Button
                                    }
                                }
                                val trimmedApiKey = apiKey.trim().ifBlank { null }
                                if (isApiAccount &&
                                    trimmedApiKey != null &&
                                    !com.accounthub.app.util.isValidHeaderSecret(trimmedApiKey)
                                ) {
                                    validationError = "API Key 包含非法字符或换行，请重新粘贴"
                                    return@Button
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

                                val cleanedPassword = sanitizeAppPassword(password).ifBlank { null }
                                val cleanedTotp = extractTotpSecret(totpSecret).ifBlank { null }
                                val scopedTotp = cleanedTotp.takeIf { activeAuthType == AuthType.WEB_TOTP && channel == null }
                                if (scopedTotp != null &&
                                    runCatching {
                                        com.accounthub.app.domain.adapter.TotpGenerator.generate(scopedTotp, 0L)
                                    }.isFailure
                                ) {
                                    validationError = "2FA / TOTP 密钥不是有效的 Base32 格式"
                                    return@Button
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

                                // 登录时已经造过草稿就复用它，避免同一通道建出两个账号。
                                val baseAccount = editingAccount ?: draftAccount ?: onNewAccount(
                                    requireNotNull(activePreset),
                                    resolvedTitle,
                                )
                                val updatedAccount = baseAccount.copy(
                                    title = resolvedTitle,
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

                                // For email accounts, auto-use the entered email address as IMAP username only when safe.
                                val resolvedUsername = when {
                                    customUsername.isNotBlank() -> customUsername.trim()
                                    activeCategory == Category.EMAIL && (
                                        !isEditing ||
                                            (trimmedTitle.isNotEmpty() && trimmedTitle != editingAccount?.title && '@' in trimmedTitle) ||
                                            ('@' in resolvedTitle && (password.isNotBlank() || oauthClientId.isNotBlank()))
                                        ) -> resolvedTitle
                                    else -> null
                                }
                                val trimmedOAuthClientId = oauthClientId.trim().ifBlank { null }
                                val scopedApiKey = trimmedApiKey.takeIf { isApiAccount }
                                val scopedUsername = resolvedUsername.takeIf {
                                    activeAuthType == AuthType.IMAP_APP_PASSWORD ||
                                        (activeAuthType == AuthType.OAUTH2 && activeCategory == Category.EMAIL)
                                }
                                val scopedPassword = cleanedPassword.takeIf { activeAuthType == AuthType.IMAP_APP_PASSWORD }
                                val scopedOAuthClientId = trimmedOAuthClientId.takeIf { activeAuthType == AuthType.OAUTH2 }
                                val trimmedImapHost = customImapHost.trim()
                                val scopedCustomMail = if (activeCategory == Category.EMAIL &&
                                    activePreset?.mail == null &&
                                    activeAuthType == AuthType.IMAP_APP_PASSWORD &&
                                    trimmedImapHost.isNotEmpty()
                                ) {
                                    val imapPort = customImapPort.toIntOrNull()?.takeIf { it in 1..65535 } ?: run {
                                        validationError = "IMAP 端口需在 1-65535 之间"
                                        return@Button
                                    }
                                    val smtpPort = customSmtpPort.toIntOrNull()?.takeIf { it in 1..65535 } ?: run {
                                        validationError = "SMTP 端口需在 1-65535 之间"
                                        return@Button
                                    }
                                    com.accounthub.app.data.preset.MailPreset(
                                        imapHost = trimmedImapHost,
                                        smtpHost = customSmtpHost.trim().ifBlank { trimmedImapHost },
                                        imapPort = imapPort,
                                        smtpPort = smtpPort,
                                        smtpStartTls = customSmtpStartTls || smtpPort == 587,
                                    )
                                } else {
                                    if (!isEditing && activeCategory == Category.EMAIL && activePreset?.mail == null && activeAuthType == AuthType.IMAP_APP_PASSWORD) {
                                        validationError = "自定义域名邮箱需要填写 IMAP 服务器地址"
                                        return@Button
                                    }
                                    null
                                }
                                val hasAnyCredentialInput = listOf(
                                    scopedApiKey.orEmpty(),
                                    scopedUsername.orEmpty(),
                                    scopedPassword.orEmpty(),
                                    scopedOAuthClientId.orEmpty(),
                                    scopedTotp.orEmpty(),
                                ).any { it.isNotBlank() } || scopedCustomMail != null
                                val credentialsToSave = if (hasAnyCredentialInput) {
                                    Credentials(
                                        apiKey = scopedApiKey,
                                        username = scopedUsername,
                                        password = scopedPassword,
                                        oauthClientId = scopedOAuthClientId,
                                        totpSecret = scopedTotp,
                                        customMail = scopedCustomMail,
                                    )
                                } else {
                                    null
                                }
                                val shouldAutoProbe = autoProbeOnSave &&
                                    channel == null &&
                                    isApiAccount &&
                                    trimmedBaseUrl.isNotEmpty() &&
                                    !scopedApiKey.isNullOrBlank()

                                validationError = null
                                saving = true
                                scope.launch {
                                    val result = onSaveAndVerify(updatedAccount, credentialsToSave)
                                    saving = false
                                    result.onSuccess {
                                        onDismiss()
                                        if (shouldAutoProbe) onAutoProbe(updatedAccount.id)
                                    }.onFailure { err ->
                                        validationError = err.message ?: "无法保存账号，请检查必填项和 API 地址"
                                    }
                                }
                            },
                            modifier = cell.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = when {
                                    saving -> "保存中…"
                                    isEditing -> "保存修改"
                                    else -> "保存账号"
                                },
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun PlatformPresetRow(preset: ProviderPreset, onSelect: () -> Unit) {
    val channel = Channel.of(preset.id)
    Row(
        modifier = Modifier.fillMaxWidth()
            .hubContainer(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onSelect)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ProviderIconBadge(preset.id, preset.category, size = 32.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                channel?.displayName ?: preset.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (channel == null) "${preset.category.displayLabel()} · ${preset.authType.displayLabel()}" else "订阅通道",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ApiAccountModelPicker(
    savedResult: QuotaProbeResult?,
    selected: String?,
    canReadModels: Boolean,
    onRead: suspend () -> QuotaProbeResult,
    onCopyText: (String, String) -> Unit,
    onSelect: (String, QuotaProbeResult?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var localResult by remember { mutableStateOf<QuotaProbeResult?>(null) }
    var fetching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val result = localResult ?: savedResult
    AccountModelPicker(
        result = result,
        selected = selected,
        error = error,
        canRefresh = canReadModels && !fetching,
        fetching = fetching,
        onRefresh = {
            fetching = true
            error = null
            scope.launch {
                try {
                    localResult = com.accounthub.app.util.runSuspendCatching { onRead() }
                        .getOrElse { failure ->
                            error = failure.message ?: "无法读取模型列表"
                            null
                        }
                } finally {
                    fetching = false
                }
            }
        },
        onSelect = { onSelect(it, result) },
        onCopyText = onCopyText,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountModelPicker(
    result: QuotaProbeResult?,
    selected: String?,
    error: String?,
    canRefresh: Boolean = true,
    fetching: Boolean = false,
    onRefresh: (() -> Unit)?,
    onCopyText: (String, String) -> Unit,
    onSelect: (String) -> Unit,
) {
    val modelIds = result?.modelIds.orEmpty()
    var menuOpen by remember { mutableStateOf(false) }
    var manualId by remember { mutableStateOf("") }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (onRefresh != null) {
            TextButton(onClick = onRefresh, enabled = canRefresh) {
                Text(if (fetching) "正在读取…" else "读取模型")
            }
        }
        if (modelIds.isNotEmpty()) {
            Box {
                TextButton(onClick = { menuOpen = true }) { Text("选择模型（${modelIds.size}）") }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    modifier = Modifier.heightIn(max = 320.dp),
                ) {
                    modelIds.forEach { model ->
                        DropdownMenuItem(
                            text = { Text(model) },
                            trailingIcon = { CopyAccountValue("模型 ID", model, onCopyText) },
                            onClick = {
                                onSelect(model)
                                menuOpen = false
                            },
                        )
                    }
                }
            }
            CopyAccountValue("模型列表", modelIds.joinToString("\n"), onCopyText)
        }
    }
    if (modelIds.isEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = manualId,
                onValueChange = { manualId = it },
                label = { Text("模型 ID") },
                trailingIcon = { CopyAccountValue("模型 ID", manualId, onCopyText) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { onSelect(manualId) }, enabled = manualId.isNotBlank()) { Text("使用") }
        }
    }
    val detail = when {
        error != null -> error
        selected != null -> "已选择 $selected，保存后可用于反代"
        result != null && modelIds.isEmpty() -> "上游未返回可用模型，可手动填写"
        onRefresh == null -> "此通道暂未接入模型列表"
        else -> null
    }
    detail?.let {
        when {
            error != null -> CopyableAccountText("模型读取错误", it, onCopyText)
            selected != null -> CopyableAccountText("模型 ID", it, onCopyText, clipboardText = selected)
            else -> SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

private fun detectApiKeyHint(key: String): String? {
    val trimmed = key.trim()
    return when {
        trimmed.startsWith("sk-ant-") -> "Anthropic Claude 密钥格式"
        trimmed.startsWith("sk-or-") -> "OpenRouter 密钥格式"
        trimmed.startsWith("AIza") -> "Google Gemini / AI Studio 密钥格式"
        trimmed.startsWith("gsk_") -> "Groq 密钥格式"
        trimmed.startsWith("sk-proj-") -> "OpenAI Project 密钥格式"
        trimmed.startsWith("sk-") && trimmed.length >= 20 -> "OpenAI 兼容 Bearer 密钥格式"
        else -> null
    }
}
