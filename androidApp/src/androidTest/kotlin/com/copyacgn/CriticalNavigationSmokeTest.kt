// SPDX-License-Identifier: Apache-2.0
package com.copyacgn

import android.content.Intent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiAutomatorTestScope
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.textAsString
import androidx.test.uiautomator.uiAutomator
import com.copyacgn.download.DownloadCenterActivity
import com.copyacgn.media.online.AnimeOnlinePlaybackActivity
import java.io.ByteArrayOutputStream
import org.junit.Test
import org.junit.runner.RunWith

/** Emulator-backed smoke tests for critical navigation, downloads and playback startup. */
@RunWith(AndroidJUnit4::class)
class CriticalNavigationSmokeTest {

    @Test
    fun searchRouteOpensAndShowsItsInputField() = uiAutomator {
        launchHome()
        clickAppElement("search action") { contentDescription?.toString() == SEARCH_CONTENT_DESCRIPTION }
        findAppElement("search screen title") { textAsString() == SEARCH_SCREEN_TITLE }
        findAppElement("search query input") { isEditable }
    }

    @Test
    fun networkToolboxRouteOpensAndShowsItsUrlField() = uiAutomator {
        launchHome()
        clickAppElement("profile tab") { textAsString() == PROFILE_TAB_LABEL }
        findAppElement("profile screen title") { textAsString() == PROFILE_TAB_LABEL }
        findAppElement("local user profile card") { textAsString() == PROFILE_CONTENT_TITLE }
        clickAppElement("Network Toolbox profile row") { textAsString() == NETWORK_TOOLBOX_ACTION_LABEL }
        findAppElement("Network Toolbox API endpoint card") { textAsString() == NETWORK_TOOLBOX_CARD_TITLE }
        findAppElement("Bangumi API Base URL input") {
            isEditable && textAsString() == BANGUMI_API_BASE_URL
        }
    }

    @Test
    fun localVideoLibraryOpensFromProfile() = uiAutomator {
        launchHome()
        clickAppElement("profile tab") { textAsString() == PROFILE_TAB_LABEL }
        val row = scrollToAppElement("local video profile row") { textAsString() == LOCAL_VIDEO_ACTION_LABEL }
        val clickable = row.closestClickable()
        check(clickable != null) { "Found local video row, but it is not clickable.\n${windowDiagnostics()}" }
        clickable.click()
        findAppElement("local video library title") { textAsString() == LOCAL_VIDEO_SCREEN_TITLE }
    }

    @Test
    fun downloadCenterOpensAndShowsTaskAndOfflineSections() = uiAutomator {
        launchHome()
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(targetContext, DownloadCenterActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync { targetContext.startActivity(intent) }
        findAppElement("download center title") { textAsString() == DOWNLOAD_CENTER_TITLE }
        findAppElement("download task section") { textAsString() == DOWNLOAD_TASKS_TITLE }
        findAppElement("offline files section") { textAsString()?.startsWith(OFFLINE_FILES_PREFIX) == true }
    }

    @Test
    fun onlinePlaybackActivityLaunchesAndShowsPlayerSurface() = uiAutomator {
        launchHome()
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        // The real Activity and PlayerView are created, but the test-only flag
        // prevents any network request or media-source initialization.
        val intent = Intent(targetContext, AnimeOnlinePlaybackActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(AnimeOnlinePlaybackActivity.EXTRA_TITLE, "CI 播放器启动检查")
            putExtra(AnimeOnlinePlaybackActivity.EXTRA_SKIP_SOURCE_FOR_TEST, true)
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync { targetContext.startActivity(intent) }
        findAppElement("online player surface") {
            contentDescription?.toString() == AnimeOnlinePlaybackActivity.PLAYER_SURFACE_CONTENT_DESCRIPTION
        }
        device.pressBack()
        // Android may briefly show its immersive-mode confirmation overlay.
        // Dismiss that system overlay once if it still owns the foreground.
        if (!waitForAppToBeVisible(APP_PACKAGE, 3_000L)) {
            device.pressBack()
        }
        check(waitForAppToBeVisible(APP_PACKAGE, APP_VISIBLE_TIMEOUT_MS)) {
            "CopyACGN did not return to the foreground after closing the player and dismissing any system overlay.\n${windowDiagnostics()}"
        }
        findAppElement("home screen after closing player") { textAsString() == HOME_SCREEN_TITLE }
    }

    private fun UiAutomatorTestScope.launchHome() {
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
        throw AssertionError("Could not find $description in CopyACGN.\n${windowDiagnostics()}", error)
    }

    private fun UiAutomatorTestScope.scrollToAppElement(
        description: String,
        predicate: AccessibilityNodeInfo.() -> Boolean,
    ): UiObject2 {
        repeat(MAX_PROFILE_SCROLLS + 1) { attempt ->
            val found = runCatching { onElement(SCROLL_ELEMENT_TIMEOUT_MS) { isInApp() && predicate() } }.getOrNull()
            if (found != null) return found
            if (attempt < MAX_PROFILE_SCROLLS) {
                val width = device.displayWidth
                val height = device.displayHeight
                device.swipe(width / 2, height * 3 / 4, width / 2, height / 3, 18)
                device.waitForIdle()
            }
        }
        throw AssertionError("Could not find $description after scrolling the profile.\n${windowDiagnostics()}")
    }

    private fun UiAutomatorTestScope.clickAppElement(
        description: String,
        predicate: AccessibilityNodeInfo.() -> Boolean,
    ) {
        val element = findAppElement(description, predicate)
        val clickable = element.closestClickable()
        check(clickable != null) {
            "Found $description, but neither it nor an ancestor is clickable.\n${windowDiagnostics()}"
        }
        try {
            clickable.click()
        } catch (error: Exception) {
            throw AssertionError("Could not click $description.\n${windowDiagnostics()}", error)
        }
    }

    private fun UiObject2.closestClickable(): UiObject2? =
        generateSequence(this) { it.parent }.firstOrNull { it.isClickable }

    private fun AccessibilityNodeInfo.isInApp(): Boolean = packageName?.toString() == APP_PACKAGE

    private fun UiAutomatorTestScope.windowDiagnostics(): String = try {
        val output = ByteArrayOutputStream()
        device.dumpWindowHierarchy(output)
        val hierarchy = output.toString("UTF-8")
        val suffix = if (hierarchy.length > MAX_DIAGNOSTIC_CHARS) "\n... hierarchy truncated ..." else ""
        "Current window package: ${device.currentPackageName}\n" + hierarchy.take(MAX_DIAGNOSTIC_CHARS) + suffix
    } catch (error: Exception) {
        "Current window package: ${device.currentPackageName}\nWindow hierarchy dump failed: $error"
    }

    private companion object {
        const val APP_PACKAGE = "com.copyacgn"
        const val APP_VISIBLE_TIMEOUT_MS = 15_000L
        const val ELEMENT_TIMEOUT_MS = 20_000L
        const val SCROLL_ELEMENT_TIMEOUT_MS = 1_200L
        const val MAX_PROFILE_SCROLLS = 8
        const val MAX_DIAGNOSTIC_CHARS = 30_000
        const val HOME_SCREEN_TITLE = "CopyACGN"
        const val SEARCH_CONTENT_DESCRIPTION = "搜索"
        const val SEARCH_SCREEN_TITLE = "搜索作品"
        const val PROFILE_TAB_LABEL = "我的"
        const val PROFILE_CONTENT_TITLE = "本地用户"
        const val NETWORK_TOOLBOX_ACTION_LABEL = "网络工具箱"
        const val NETWORK_TOOLBOX_CARD_TITLE = "API 端点"
        const val LOCAL_VIDEO_ACTION_LABEL = "本地视频"
        const val LOCAL_VIDEO_SCREEN_TITLE = "本地视频"
        const val DOWNLOAD_CENTER_TITLE = "下载与离线"
        const val DOWNLOAD_TASKS_TITLE = "下载任务"
        const val OFFLINE_FILES_PREFIX = "离线文件"
        const val BANGUMI_API_BASE_URL = "https://api.bgm.tv"
    }
}
