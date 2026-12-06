package com.copyacgn

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.scrollToElement
import androidx.test.uiautomator.textAsString
import androidx.test.uiautomator.uiAutomator
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Emulator-backed smoke tests for the two Android navigation paths that
 * previously crashed on physical devices.
 *
 * Each route has its own test so a failure in Search does not prevent the
 * Network Toolbox route from being tested. The tests launch the app directly
 * because this instrumentation runs in the target package process; calling
 * clearAppData() would issue `pm clear com.copyacgn` and kill the test itself.
 *
 * These tests verify launch, navigation and the presence of editable fields.
 * They intentionally do not execute external network requests.
 */
@RunWith(AndroidJUnit4::class)
class CriticalNavigationSmokeTest {

    @Test
    fun searchRouteOpensAndShowsItsInputField() = uiAutomator {
        startApp(APP_PACKAGE)
        check(waitForAppToBeVisible(APP_PACKAGE, APP_VISIBLE_TIMEOUT_MS)) {
            "CopyACGN did not become visible after launch."
        }

        // The Icon child owns contentDescription while its parent owns click handling,
        // so do not require clickability on the same accessibility node.
        onElement(ELEMENT_TIMEOUT_MS) {
            contentDescription?.toString() == SEARCH_CONTENT_DESCRIPTION
        }.click()

        // Verify the destination title and that an editable text field exists.
        onElement(ELEMENT_TIMEOUT_MS) {
            textAsString() == SEARCH_SCREEN_TITLE
        }
        onElement(ELEMENT_TIMEOUT_MS) { isEditable }
    }

    @Test
    fun networkToolboxRouteOpensAndShowsItsUrlField() = uiAutomator {
        startApp(APP_PACKAGE)
        check(waitForAppToBeVisible(APP_PACKAGE, APP_VISIBLE_TIMEOUT_MS)) {
            "CopyACGN did not become visible after launch."
        }

        // NavigationBarItem's Text child carries the label, while the item parent
        // handles clicks; clicking the text node still clicks the same visual item.
        onElement(ELEMENT_TIMEOUT_MS) {
            textAsString() == PROFILE_TAB_LABEL
        }.click()

        // Profile is a LazyColumn; scroll to the Network Toolbox action.
        onElement(ELEMENT_TIMEOUT_MS) { isScrollable }
            .scrollToElement(Direction.DOWN, ELEMENT_TIMEOUT_MS) {
                textAsString() == OPEN_NETWORK_TOOLBOX_LABEL
            }
            .click()

        // NetworkToolboxScreen loads its in-memory profile asynchronously.
        onElement(ELEMENT_TIMEOUT_MS) {
            textAsString() == NETWORK_TOOLBOX_CARD_TITLE
        }
        onElement(ELEMENT_TIMEOUT_MS) { isEditable }
    }

    private companion object {
        const val APP_PACKAGE = "com.copyacgn"
        const val APP_VISIBLE_TIMEOUT_MS = 15_000L
        const val ELEMENT_TIMEOUT_MS = 20_000L

        const val SEARCH_CONTENT_DESCRIPTION = "搜索"
        const val SEARCH_SCREEN_TITLE = "搜索作品"
        const val PROFILE_TAB_LABEL = "我的"
        const val OPEN_NETWORK_TOOLBOX_LABEL = "打开网络工具箱"
        const val NETWORK_TOOLBOX_CARD_TITLE = "网络与数据源"
    }
}
