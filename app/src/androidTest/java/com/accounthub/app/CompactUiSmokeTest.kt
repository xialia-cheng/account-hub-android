package com.accounthub.app

import android.accessibilityservice.AccessibilityService
import android.app.UiAutomation
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.accounthub.app.domain.adapter.MailHeader
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.FontScale
import com.accounthub.app.ui.MailboxUiState
import com.accounthub.app.ui.MainActivity
import com.accounthub.app.ui.ThemePreference
import com.accounthub.app.ui.screens.InboxScreen
import com.accounthub.app.ui.theme.AccountHubTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CompactUiSmokeTest {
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
                    automation.awaitUi("添加账号")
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
    fun firstFourMessagesAreVisibleInTheDefaultInboxLayout() {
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
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    AccountHubTheme(ThemePreference.LIGHT, FontScale.DEFAULT) {
                        Box(Modifier.fillMaxSize().systemBarsPadding(), contentAlignment = Alignment.TopCenter) {
                            InboxScreen(
                                accounts = listOf(emptyMailbox),
                                presetsById = providers,
                                mailboxStates = mapOf(emptyMailbox.id to MailboxUiState(items = headers, loadedOnce = true)),
                                mailDetailState = null,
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
                                modifier = Modifier.width(390.dp),
                                externalSelectedAccountId = emptyMailbox.id,
                                onSelectedAccountChange = {},
                            )
                        }
                    }
                }
            }
            for (id in 1..4) instrumentation.uiAutomation.awaitUi("邮件主题 $id")
        }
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

    private fun UiAutomation.waitForUi(label: String, action: (AccessibilityNodeInfo) -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15_000
        do {
            val root = rootInActiveWindow
            if (root != null && findUi(root, label, action)) return
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        fail("UI control was unavailable: $label")
    }

    private fun findUi(node: AccessibilityNodeInfo, label: String, action: (AccessibilityNodeInfo) -> Boolean): Boolean {
        val matches = node.text?.toString()?.contains(label) == true ||
            node.contentDescription?.toString() == label ||
            node.actionList.any { it.label?.toString() == label }
        if (node.isVisibleToUser && matches) {
            if (action(node)) return true
        }
        return (0 until node.childCount).any { index -> node.getChild(index)?.let { findUi(it, label, action) } == true }
    }
}
