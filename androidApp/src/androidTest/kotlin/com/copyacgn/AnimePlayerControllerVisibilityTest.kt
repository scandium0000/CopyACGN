// SPDX-License-Identifier: Apache-2.0
package com.copyacgn

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copyacgn.media.online.AnimeOnlinePlaybackActivity
import org.junit.Test
import org.junit.runner.RunWith

// Preserve Kotlin Test's (condition, message) call order while using JUnit 4.
private fun assertTrue(actual: Boolean, message: String? = null) {
    org.junit.Assert.assertTrue(message, actual)
}

private fun assertFalse(actual: Boolean, message: String? = null) {
    org.junit.Assert.assertFalse(message, actual)
}

/** Exercises the real PlayerView controller without a failing network media source. */
@RunWith(AndroidJUnit4::class)
class AnimePlayerControllerVisibilityTest {
    @Test
    fun nativeRewindAndForwardControlsAreEpisodeSwitchersWithoutCustomTopBarButtons() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, AnimeOnlinePlaybackActivity::class.java).apply {
            putExtra(AnimeOnlinePlaybackActivity.EXTRA_TITLE, "原生切集按钮检查")
            putExtra(AnimeOnlinePlaybackActivity.EXTRA_SKIP_SOURCE_FOR_TEST, true)
        }
        ActivityScenario.launch<AnimeOnlinePlaybackActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                assertTrue(activity.nativeEpisodeControlsBoundForTest(), "Media3 rewind/forward controls must be rebound as episode controls")
                org.junit.Assert.assertEquals("Custom top-bar episode buttons must be removed", 0, activity.customEpisodeButtonCountForTest())
            }
        }
    }

    @Test
    fun customTopBarFollowsControllerHideAndShow() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val intent = Intent(context, AnimeOnlinePlaybackActivity::class.java).apply {
            putExtra(AnimeOnlinePlaybackActivity.EXTRA_TITLE, "控制器显隐检查")
            putExtra(AnimeOnlinePlaybackActivity.EXTRA_SKIP_SOURCE_FOR_TEST, true)
        }

        ActivityScenario.launch<AnimeOnlinePlaybackActivity>(intent).use { scenario ->
            // A failed/paused player may auto-show Media3 controls. This test
            // checks explicit show/hide events, so disable only that auto behavior.
            scenario.onActivity { activity -> activity.setControllerAutoShowForTest(false) }
            instrumentation.waitForIdleSync()

            scenario.onActivity { activity -> activity.setControllerVisibleForTest(true) }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                assertTrue(activity.isTopBarVisibleForTest(), "Top bar must be visible with Media3 controls")
                assertFalse(
                    activity.isNavigationBarVisibleForTest(),
                    "Android navigation bar must stay hidden while Media3 controls are visible",
                )
            }

            scenario.onActivity { activity -> activity.setControllerVisibleForTest(false) }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                assertFalse(activity.isTopBarVisibleForTest(), "Top bar must hide with Media3 controls")
            }

            scenario.onActivity { activity -> activity.setControllerVisibleForTest(true) }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                assertTrue(activity.isTopBarVisibleForTest(), "Top bar must return with Media3 controls")
            }
        }
    }
}
