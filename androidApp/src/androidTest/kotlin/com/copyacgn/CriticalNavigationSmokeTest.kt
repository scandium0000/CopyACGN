package com.copyacgn

import android.content.Intent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.ElementNotFoundException
import androidx.test.uiautomator.UiAutomatorTestScope
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.scrollToElement
import androidx.test.uiautomator.textAsString
import androidx.test.uiautomator.uiAutomator
import java.io.ByteArrayOutputStream
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Emulator-backed smoke tests for the two Android navigation paths that
 * previously crashed on physical devices.
 *
 * Each route has its own test so a failure in Search does not prevent the
 * Network Toolbox route from being tested. The tests recreate the activity
 * task without clearing app data: `pm clear com.copyacgn` would kill this
 * instrumentation because it runs in the target package process.
 *
 * These tests verify launch, navigation and the expected editable fields.
 * They do not trigger searches or Provider network diagnostics.
 */
@RunWith(AndroidJUnit4::class)
class CriticalNavigationSmokeTest {

    @Test
    fun searchRouteOpensAndShowsItsInputField() = uiAutomator {
        launchHome()

        clickAppElement("search action") {
            contentDescription?.toString() == SEARCH_CONTENT_DESCRIPTION
        }

        findAppElement("search screen title") {
            textAsString() == SEARCH_SCREEN_TITLE
        }
        findAppElement("search query input") { isEditable }
    }

    @Test
    fun networkToolboxRouteOpensAndShowsItsUrlField() = uiAutomator {
        launchHome()

        clickAppElement("profile tab") {
            textAsString() == PROFILE_TAB_LABEL
        }
        findAppElement("profile screen title") {
            textAsString() == PROFILE_TAB_LABEL
        }

        scrollProfileToNetworkToolbox()
        clickAppElement("Network Toolbox action button") {
            textAsString() == NETWORK_TOOLBOX_ACTION_LABEL
        }

        findAppElement("Network Toolbox API endpoint card") {
            textAsString() == NETWORK_TOOLBOX_CARD_TITLE
        }
        // The in-memory profile loads asynchronously; its value identifies the
        // API URL field rather than accepting any editable node on the screen.
        findAppElement("Bangumi API Base URL input") {
            isEditable && textAsString() == BANGUMI_API_BASE_URL
        }
    }

    private fun UiAutomatorTestScope.launchHome() {
        // A launcher intent alone may resume the destination left by the other
        // test. CLEAR_TASK recreates only the activity task, not the test process.
        startApp(
            APP_PACKAGE,
            listOf(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        check(waitForAppToBeVisible(APP_PACKAGE, APP_VISIBLE_TIMEOUT_MS)) {
            "CopyACGN did not become visible after launch.\n${windowDiagnostics()}"
        }
        findAppElement("home screen title") { textAsString() == HOME_SCREEN_TITLE }
    }

    private fun UiAutomatorTestScope.findAppElement(
        description: String,
        predicate: AccessibilityNodeInfo.() -> Boolean,
    ): UiObject2 = try {
        onElement(ELEMENT_TIMEOUT_MS) { isInApp() && predicate() }
    } catch (error: Exception) {
        throw AssertionError(
            "Could not find $description in CopyACGN.\n${windowDiagnostics()}",
            error,
        )
    }

    private fun UiAutomatorTestScope.clickAppElement(
        description: String,
        predicate: AccessibilityNodeInfo.() -> Boolean,
    ) {
        val element = findAppElement(description, predicate)
        val clickable = element.closestClickable()
        check(clickable != null) {
            "Found $description, but neither it nor an ancestor is clickable.\n" +
                windowDiagnostics()
        }
        try {
            clickable.click()
        } catch (error: Exception) {
            throw AssertionError(
                "Could not click $description.\n${windowDiagnostics()}",
                error,
            )
        }
    }

    private fun UiAutomatorTestScope.scrollProfileToNetworkToolbox() {
        // Profile also contains a horizontal capability LazyRow. Start from the
        // screen-specific title so only its outer LazyColumn can be selected.
        val profileTitle = findAppElement("profile content title") {
            textAsString() == PROFILE_CONTENT_TITLE
        }
        val scrollContainer = generateSequence(profileTitle) { it.parent }
            .firstOrNull { it.isScrollable }
        check(scrollContainer != null) {
            "Could not find the Profile title's scrollable ancestor.\n" + windowDiagnostics()
        }
        try {
            // A tall lazy item can produce a temporarily unchanged accessibility
            // tree before Compose lays out the next item. Resume from the current
            // position with the same target predicate instead of treating that
            // first plateau as the end of Profile.
            repeat(PROFILE_SCROLL_ATTEMPTS) { attempt ->
                try {
                    // Scroll to the button itself; the "网络工具箱" card title is not
                    // clickable and clicking its ancestors would not open the route.
                    scrollContainer.scrollToElement(Direction.DOWN, ELEMENT_TIMEOUT_MS) {
                        isInApp() && textAsString() == NETWORK_TOOLBOX_ACTION_LABEL
                    }
                    return
                } catch (error: ElementNotFoundException) {
                    if (attempt == PROFILE_SCROLL_ATTEMPTS - 1) throw error
                }
            }
        } catch (error: Exception) {
            throw AssertionError(
                "Could not scroll Profile to the '$NETWORK_TOOLBOX_ACTION_LABEL' action button.\n" +
                    windowDiagnostics(),
                error,
            )
        }
    }

    private fun UiObject2.closestClickable(): UiObject2? =
        generateSequence(this) { it.parent }.firstOrNull { it.isClickable }

    private fun AccessibilityNodeInfo.isInApp(): Boolean =
        packageName?.toString() == APP_PACKAGE

    private fun UiAutomatorTestScope.windowDiagnostics(): String = try {
        val output = ByteArrayOutputStream()
        device.dumpWindowHierarchy(output)
        val hierarchy = output.toString("UTF-8")
        val suffix = if (hierarchy.length > MAX_DIAGNOSTIC_CHARS) {
            "\n... hierarchy truncated ..."
        } else {
            ""
        }
        "Current window package: ${device.currentPackageName}\n" +
            hierarchy.take(MAX_DIAGNOSTIC_CHARS) + suffix
    } catch (error: Exception) {
        "Current window package: ${device.currentPackageName}\n" +
            "Window hierarchy dump failed: $error"
    }

    private companion object {
        const val APP_PACKAGE = "com.copyacgn"
        const val APP_VISIBLE_TIMEOUT_MS = 15_000L
        const val ELEMENT_TIMEOUT_MS = 20_000L
        const val PROFILE_SCROLL_ATTEMPTS = 3
        const val MAX_DIAGNOSTIC_CHARS = 30_000

        const val HOME_SCREEN_TITLE = "CopyACGN"
        const val SEARCH_CONTENT_DESCRIPTION = "搜索"
        const val SEARCH_SCREEN_TITLE = "搜索作品"
        const val PROFILE_TAB_LABEL = "我的"
        const val PROFILE_CONTENT_TITLE = "个人中心"
        const val NETWORK_TOOLBOX_ACTION_LABEL = "打开网络工具箱"
        const val NETWORK_TOOLBOX_CARD_TITLE = "API 端点"
        const val BANGUMI_API_BASE_URL = "https://api.bgm.tv"
    }
}
