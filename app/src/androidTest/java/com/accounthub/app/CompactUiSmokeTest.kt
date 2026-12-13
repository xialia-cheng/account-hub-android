package com.accounthub.app

import android.accessibilityservice.AccessibilityService
import android.app.UiAutomation
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.accounthub.app.domain.adapter.MailDetail
import com.accounthub.app.domain.adapter.MailHeader
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.FontScale
import com.accounthub.app.ui.MailDetailSheetState
import com.accounthub.app.ui.MailboxUiState
import com.accounthub.app.ui.MainActivity
import com.accounthub.app.ui.ThemePreference
import com.accounthub.app.ui.components.HubDisclosureRow
import com.accounthub.app.ui.screens.InboxScreen
import com.accounthub.app.ui.theme.AccountHubTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class CompactUiSmokeTest {
    private val waitMultiplier = InstrumentationRegistry.getArguments().getString("uiWaitMultiplier")
        ?.toLongOrNull()?.coerceIn(1L, 8L) ?: 1L

    @Test
    fun primaryNavigationAndDisclosuresStayReachableInAllFontSizes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as AccountHubApplication
        val original = runBlocking { app.preferences.values.first() }
        val mailbox = Account(
            id = UUID.randomUUID().toString(),
            presetId = "gmail",
            title = "compact-layout-very-long-fixture-address@example.test",
            category = Category.EMAIL,
            authType = AuthType.IMAP_APP_PASSWORD,
        )
        val automation = instrumentation.uiAutomation
        try {
            runBlocking { app.repository.save(mailbox) }
            for (size in FontScale.entries) {
                runBlocking {
                    app.preferences.setFontScale(size)
                    app.preferences.setTheme(if (size == FontScale.LARGE) ThemePreference.DARK else ThemePreference.LIGHT)
                }
                ActivityScenario.launch(MainActivity::class.java).use {
                    automation.awaitUi("compact-layout-very-long-fixture-address@example.test")
                    val add = automation.bounds("添加账号", clickable = true, matchPart = true)
                    val settingsTab = automation.bounds("设置", clickable = true)
                    val maxGap = (24 * app.resources.displayMetrics.density).roundToInt()
                    assertTrue("Add account stays on the right", add.centerX() >= settingsTab.left)
                    assertTrue("Add account stays just above the bottom navigation", settingsTab.top - add.bottom in 0..maxGap)
                    automation.tapUi("添加账号")
                    automation.awaitUi("搜索平台或订阅通道")
                    automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                    automation.tapUi("收件箱")
                    automation.awaitUi("邮箱操作")
                    automation.tapUi("邮箱操作")
                    automation.awaitUi("全量重同步")
                    automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                    automation.tapUi("反代网关")
                    automation.awaitUi("复制本地接口地址")
                    automation.awaitUi("复制令牌")
                    automation.awaitUi("本地自检")
                    val copy = automation.bounds("复制令牌", clickable = true)
                    val check = automation.bounds("展开本地自检")
                    assertTrue("Relay actions must not overlap", !Rect.intersects(copy, check))
                    automation.tapUi("展开本地自检")
                    automation.awaitUi("运行自检")
                    automation.tapUi("设置")
                    automation.tapUi("展开字号")
                    automation.awaitUi("账号预览 · IMAP 已配置")
                }
            }
        } finally {
            runBlocking {
                app.repository.delete(mailbox.id)
                app.preferences.setFontScale(original.fontScale)
                app.preferences.setTheme(original.theme)
            }
        }
    }

    @Test
    fun accountEditorKeepsSaveAboveTheKeyboard() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as AccountHubApplication
        val automation = instrumentation.uiAutomation
        val original = runBlocking { app.preferences.values.first() }
        val mailbox = Account(
            id = UUID.randomUUID().toString(),
            presetId = "gmail",
            title = "layout-fixture@example.test",
            category = Category.EMAIL,
            authType = AuthType.IMAP_APP_PASSWORD,
        )
        val keyboardSetting = "show_ime_with_hard_keyboard"
        val originalKeyboard = automation.shellText("settings get secure $keyboardSetting")
        val service = automation.serviceInfo
        val originalFlags = service.flags
        try {
            automation.shellText("settings put secure $keyboardSetting 1")
            service.flags = originalFlags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = service
            runBlocking {
                app.repository.save(mailbox)
                app.preferences.setFontScale(FontScale.LARGE)
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                automation.tapUi("账号更多操作")
                automation.tapUi("编辑账号")
                automation.tapUi("邮箱地址 *")
                val keyboard = automation.awaitKeyboard()
                val save = automation.bounds("保存修改", clickable = true)
                assertTrue("Save must remain above the keyboard", save.bottom <= keyboard.top + 1)
                automation.captureFixture(app, "account-editor-ime.png")
            }
        } finally {
            service.flags = originalFlags
            automation.serviceInfo = service
            if (originalKeyboard.matches(Regex("[01]"))) {
                automation.shellText("settings put secure $keyboardSetting $originalKeyboard")
            } else {
                automation.shellText("settings delete secure $keyboardSetting")
            }
            runBlocking {
                app.repository.delete(mailbox.id)
                app.preferences.setFontScale(original.fontScale)
            }
        }
    }

    private fun UiAutomation.shellText(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(executeShellCommand(command)).bufferedReader().use { it.readText().trim() }

    private fun UiAutomation.awaitKeyboard(): Rect {
        val deadline = SystemClock.uptimeMillis() + 10_000 * waitMultiplier
        do {
            val keyboard = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            if (keyboard != null) {
                val bounds = Rect()
                keyboard.getBoundsInScreen(bounds)
                if (!bounds.isEmpty) return bounds
            }
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("The account editor did not open the soft keyboard")
    }

    @Test
    fun inboxAndDisclosureGeometryAtPhoneWidths() {
        checkInboxLayout(checkGeometry = true)
    }

    @Test
    fun firstFourMessagesAreVisibleInTheDefaultInboxLayout() {
        checkInboxLayout(checkGeometry = false)
    }

    @Test
    fun captureDefaultInboxForComparison() {
        checkInboxLayout(checkGeometry = false, captureComparison = true)
    }

    @Test
    fun captureMainPagesForComparison() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as AccountHubApplication
        val automation = instrumentation.uiAutomation
        val previous = runBlocking { app.preferences.values.first() }
        val fixture = Account(
            id = "layout-screenshot-mailbox",
            presetId = "gmail",
            title = "layout-fixture@example.test",
            category = Category.EMAIL,
            authType = AuthType.IMAP_APP_PASSWORD,
        )
        try {
            runBlocking {
                app.repository.save(fixture)
                app.preferences.setTheme(ThemePreference.LIGHT)
                app.preferences.setFontScale(FontScale.DEFAULT)
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                automation.awaitUi("layout-fixture@example.test")
                automation.captureFixture(app, "accounts-default.png")
                automation.tapUi("反代网关")
                automation.awaitUi("复制本地接口地址")
                automation.captureFixture(app, "relay-default.png")
                automation.tapUi("设置")
                automation.awaitUi("展开主题")
                automation.captureFixture(app, "settings-default.png")
            }
        } finally {
            runBlocking {
                app.repository.delete(fixture.id)
                app.preferences.setTheme(previous.theme)
                app.preferences.setFontScale(previous.fontScale)
            }
        }
    }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun checkInboxLayout(checkGeometry: Boolean, captureComparison: Boolean = false) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as AccountHubApplication
        val emptyMailbox = Account(
            id = "inbox-layout-fixture",
            presetId = "gmail",
            title = "fixture-with-a-long-address@example.test",
            category = Category.EMAIL,
            authType = AuthType.IMAP_APP_PASSWORD,
        )
        val headers = (1L..8L).map { id ->
            MailHeader(id, "邮件主题 $id", "发件人 <long-test-address@example.test>", 1_700_000_000_000L, isUnread = id % 2 == 0L)
        }
        val providers = app.presets.associateBy { it.id }
        data class LayoutCase(val width: Int, val appFont: FontScale, val systemScale: Float)
        val fixture = mutableStateOf(LayoutCase(if (captureComparison) 360 else 390, FontScale.DEFAULT, 1f))
        val opened = mutableStateOf(false)
        val useHtml = mutableStateOf(false)
        val longSubject = "系统安全通知，包含完整标题和多个收件人，供小屏布局核验。".repeat(4)
        val mail = MailDetail(
            uid = 1L,
            subject = longSubject,
            sender = headers.first().sender,
            recipients = List(10) { "fixture-$it@example.test" },
            receivedAtEpochMs = headers.first().receivedAtEpochMs,
            plainText = "邮件正文第一行\n".repeat(60),
            htmlBody = null,
            attachments = emptyList(),
            extractedCode = "123456",
            extractedActionUrl = null,
            isUnread = true,
        )
        val automation = instrumentation.uiAutomation
        val density = app.resources.displayMetrics.density
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    val layout = fixture.value
                    val detail = if (opened.value) {
                        MailDetailSheetState(
                            emptyMailbox.id,
                            headers.first(),
                            loading = false,
                            detail = if (useHtml.value) mail.copy(plainText = "", htmlBody = "<p>深色邮件阅读场景</p>") else mail,
                        )
                    } else {
                        null
                    }
                    val hostDensity = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(hostDensity.density, layout.systemScale)) {
                        val theme = if (layout.systemScale == 2f) ThemePreference.DARK else ThemePreference.LIGHT
                        AccountHubTheme(theme, layout.appFont) {
                            Box(Modifier.fillMaxSize().systemBarsPadding(), contentAlignment = Alignment.TopCenter) {
                                Column(
                                    Modifier.width(layout.width.dp)
                                        .testTag("fixture-$layout")
                                        .semantics { testTagsAsResourceId = true },
                                ) {
                                    if (checkGeometry) {
                                        HubDisclosureRow("主题", "跟随系统", expanded = false, onToggle = {})
                                        HubDisclosureRow("字号", "小", expanded = false, onToggle = {})
                                        HubDisclosureRow(
                                            "本地网关配置详细说明与故障排查",
                                            "第三方应用服务地址及客户端设置",
                                            expanded = false,
                                            onToggle = {},
                                        )
                                    }
                                    InboxScreen(
                                        accounts = listOf(emptyMailbox),
                                        presetsById = providers,
                                        mailboxStates = mapOf(emptyMailbox.id to MailboxUiState(items = headers, loadedOnce = true)),
                                        mailDetailState = detail,
                                        onImportMailboxes = {},
                                        onRefreshMailbox = { _, _ -> },
                                        onFetchCapacity = {},
                                        onOpenMailDetail = { _, _, _ -> },
                                        onCloseMailDetail = {},
                                        onToggleMailSeen = { _, _, _ -> Result.success(Unit) },
                                        onDeleteMail = { _, _ -> Result.success(Unit) },
                                        onSendMail = { _, _, _, _, _, _ -> },
                                        onStartOAuth = { _, _ -> },
                                        onOpenConsole = {},
                                        onCopyText = { _, _, _ -> },
                                        onNotify = {},
                                        modifier = Modifier.fillMaxWidth().weight(1f).testTag("fixture-inbox"),
                                        externalSelectedAccountId = emptyMailbox.id,
                                        onSelectedAccountChange = {},
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (!checkGeometry) {
                if (captureComparison) {
                    automation.awaitUi("邮件主题 1")
                    automation.captureFixture(app, "inbox-360-default.png")
                } else {
                    for (id in 1..4) automation.awaitUi("邮件主题 $id")
                }
                return
            }
            val sizes = listOf(320, 360, 393, 412, 430)
            val layouts = sizes.flatMap { width ->
                FontScale.entries.flatMap { font -> listOf(1f, 1.3f).map { LayoutCase(width, font, it) } }
            } + LayoutCase(320, FontScale.LARGE, 2f)
            for (layout in layouts) {
                scenario.onActivity { fixture.value = layout }
                instrumentation.waitForIdleSync()
                val bounds = automation.snapshotBounds(
                    "fixture-$layout",
                    "展开主题", "展开字号", "跟随系统", "小",
                    "disclosure-label:本地网关配置详细说明与故障排查", "disclosure-value:本地网关配置详细说明与故障排查",
                    "已加载 8 封", "未读 4", "邮箱操作", "搜索邮件", "mail-time:1",
                )
                val themeRow = bounds.getValue("展开主题")
                val fontRow = bounds.getValue("展开字号")
                val themeValue = bounds.getValue("跟随系统")
                val fontValue = bounds.getValue("小")
                val longLabel = bounds.getValue("disclosure-label:本地网关配置详细说明与故障排查")
                val longValue = bounds.getValue("disclosure-value:本地网关配置详细说明与故障排查")
                val count = bounds.getValue("已加载 8 封")
                val unread = bounds.getValue("未读 4")
                val menu = bounds.getValue("邮箱操作")
                val search = bounds.getValue("搜索邮件")
                val time = bounds.getValue("mail-time:1")
                if (Rect.intersects(longLabel, longValue)) {
                    automation.captureFixture(app, "layout-failure.png")
                    fail("Disclosure label/value overlap in $layout: $longLabel and $longValue")
                }
                assertTrue("Touch target height in $layout", themeRow.height() >= (48 * density).roundToInt() - 1)
                assertTrue("Right aligned disclosure rows in $layout", abs(themeRow.right - fontRow.right) <= 1)
                assertTrue("Right aligned disclosure values in $layout: $themeValue vs $fontValue", abs(themeValue.right - fontValue.right) <= 1)
                assertTrue("Disclosure reserves its chevron in $layout", themeRow.right > themeValue.right)
                assertTrue("Inbox row/actions overlap in $layout", !Rect.intersects(count, search) && !Rect.intersects(unread, search))
                assertTrue("Inbox actions must stay ordered in $layout", search.right <= menu.left)
                assertTrue("Inbox time must stay visible in $layout", time.width() > 0 && time.right <= themeRow.right)
                if (layout == LayoutCase(412, FontScale.DEFAULT, 1f)) {
                    assertTrue("Inbox count and actions should share a row", abs(count.centerY() - menu.centerY()) < 8 * density)
                    automation.captureFixture(app, "layout-412-default.png")
                }
                if (layout.systemScale == 2f) automation.captureFixture(app, "layout-320-large-2x.png")
            }
            scenario.onActivity { opened.value = true }
            val collapsed = automation.bounds("邮件正文第一行", matchPart = true)
            assertTrue("Long metadata must leave a useful reading area", collapsed.height() >= 176 * density)
            automation.tapUi("展开邮件详情")
            automation.awaitUi("收起邮件详情")
            val expanded = automation.bounds("邮件正文第一行", matchPart = true)
            assertTrue("Expanded metadata must keep the reading area", expanded.height() >= 176 * density)
            val reply = automation.bounds("回复", clickable = true)
            assertTrue("Reply must remain below the reading area", reply.top >= expanded.bottom)
            automation.captureFixture(app, "mail-detail-large-2x.png")
            scenario.onActivity { useHtml.value = true }
            automation.awaitUi("深色邮件阅读场景")
            automation.captureFixture(app, "mail-detail-html-dark.png")
        }
    }

    private fun UiAutomation.captureFixture(app: AccountHubApplication, name: String) {
        val directory = File(app.filesDir, "layout-screenshots").apply { mkdirs() }
        val image = File(directory, name)
        ParcelFileDescriptor.AutoCloseInputStream(executeShellCommand("screencap -p")).use { input ->
            image.outputStream().use { output -> input.copyTo(output) }
        }
        assertTrue("Empty screenshot: $name", image.length() > 32)
    }

    private fun UiAutomation.snapshotBounds(fixture: String, vararg keys: String): Map<String, Rect> {
        val deadline = SystemClock.uptimeMillis() + 15_000 * waitMultiplier
        do {
            val root = rootInActiveWindow
            if (root != null && findUi(root, fixture, matchPart = false) { true }) {
                // A new fixture tag may arrive before the accessibility bounds for its children.
                waitForIdle(350, 15_000 * waitMultiplier)
                if (android.os.Build.VERSION.SDK_INT >= 33) clearCache()
                val settled = rootInActiveWindow ?: continue
                if (!findUi(settled, fixture, matchPart = false) { true }) continue
                val measured = mutableMapOf<String, Rect>()
                for (key in keys) {
                    findUi(settled, key, matchPart = false) { node ->
                        val rect = Rect()
                        node.getBoundsInScreen(rect)
                        if (!rect.isEmpty) measured[key] = rect
                        !rect.isEmpty
                    }
                }
                if (measured.size == keys.size) return measured
            }
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("No complete geometry snapshot for $fixture")
    }

    private fun UiAutomation.bounds(label: String, clickable: Boolean = false, matchPart: Boolean = false): Rect {
        val bounds = Rect()
        waitForUi(label, matchPart = matchPart) { node ->
            val target = if (clickable) generateSequence(node) { it.parent }.firstOrNull { it.isClickable } else node
            target?.getBoundsInScreen(bounds)
            !bounds.isEmpty
        }
        return bounds
    }

    private fun UiAutomation.awaitUi(label: String) {
        waitForUi(label) { true }
    }

    private fun UiAutomation.tapUi(label: String) {
        waitForUi(label) { node ->
            generateSequence(node) { it.parent }.any {
                it.isClickable && it.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
        }
    }

    private fun UiAutomation.waitForUi(
        label: String,
        matchPart: Boolean = true,
        action: (AccessibilityNodeInfo) -> Boolean,
    ) {
        val deadline = SystemClock.uptimeMillis() + 15_000 * waitMultiplier
        do {
            val root = rootInActiveWindow
            if (root != null && findUi(root, label, matchPart, action)) return
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        fail("UI control was unavailable: $label")
    }

    private fun findUi(
        node: AccessibilityNodeInfo,
        label: String,
        matchPart: Boolean,
        action: (AccessibilityNodeInfo) -> Boolean,
    ): Boolean {
        val matches = (if (matchPart) node.text?.toString()?.contains(label) == true else node.text?.toString() == label) ||
            node.viewIdResourceName == label ||
            node.contentDescription?.toString() == label ||
            node.actionList.any { it.label?.toString() == label }
        if (node.isVisibleToUser && matches) {
            if (action(node)) return true
        }
        return (0 until node.childCount).any { index -> node.getChild(index)?.let { findUi(it, label, matchPart, action) } == true }
    }
}
