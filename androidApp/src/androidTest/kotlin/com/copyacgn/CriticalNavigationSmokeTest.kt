// Modified by CopyACGN V1-B.3.3: launch the online player Activity on the API 37 emulator.
package com.copyacgn

import android.content.Intent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiAutomatorTestScope
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.textAsString
import androidx.test.uiautomator.uiAutomator
import com.copyacgn.media.online.AnimeOnlinePlaybackActivity
import java.io.ByteArrayOutputStream
import org.junit.Test
import org.junit.runner.RunWith

/** Emulator-backed smoke tests for the critical navigation and online playback launch paths. */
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
        clickAppElement("local video profile row") { textAsString() == LOCAL_VIDEO_ACTION_LABEL }
        findAppElement("local video library title") { textAsString() == LOCAL_VIDEO_SCREEN_TITLE }
        findAppElement("local video empty state") { textAsString() == LOCAL_VIDEO_EMPTY_LABEL }
    }

    @Test
    fun onlinePlaybackActivityLaunchesAndShowsPlayerSurface() = uiAutomator {
        launchHome()
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(targetContext, AnimeOnlinePlaybackActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(AnimeOnlinePlaybackActivity.EXTRA_URI, "http://127.0.0.1:9/copyacgn-player-smoke.m3u8")
            putExtra(AnimeOnlinePlaybackActivity.EXTRA_TITLE, "CI 播放器启动检查")
            putExtra(AnimeOnlinePlaybackActivity.EXTRA_PROTOCOL, "HLS")
            putExtra(AnimeOnlinePlaybackActivity.EXTRA_PROGRESS_KEY, "ci::player-launch")
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            targetContext.startActivity(intent)
        }

        findAppElement("online player surface") {
            contentDescription?.toString() == AnimeOnlinePlaybackActivity.PLAYER_SURFACE_CONTENT_DESCRIPTION
        }
        device.pressBack()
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
        const val LOCAL_VIDEO_EMPTY_LABEL = "还没有添加视频"
        const val BANGUMI_API_BASE_URL = "https://api.bgm.tv"
    }
}
