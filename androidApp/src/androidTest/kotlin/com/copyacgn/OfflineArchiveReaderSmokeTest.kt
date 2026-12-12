// SPDX-License-Identifier: Apache-2.0
package com.copyacgn

import android.content.Intent
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiAutomatorTestScope
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.textAsString
import androidx.test.uiautomator.uiAutomator
import com.copyacgn.download.CopyDownloadManager
import com.copyacgn.download.OfflineArchiveReaderActivity
import com.copyacgn.download.compareOfflineArchiveNames
import com.copyacgn.download.validateOfflineArchiveEntryPath
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineArchiveReaderSmokeTest {
    @Test
    fun cbzNaturalOrderingSortsNumericNames() {
        val names = listOf("10.png", "2.png", "1.png")
        assertEquals(listOf("1.png", "2.png", "10.png"), names.sortedWith(Comparator(::compareOfflineArchiveNames)))
    }

    @Test
    fun cbzOpensInNativeReaderAndReadsComicInfo() = uiAutomator {
        val file = createArchive("r10-cbz-smoke.cbz") {
            add("ComicInfo.xml", """<ComicInfo><Title>R10 CBZ Smoke</Title><Writer>Offline Author</Writer><PageCount>1</PageCount></ComicInfo>""")
            add("10.png", PNG)
            add("2.png", PNG)
        }
        try {
            launchArchive(file)
            assertArchiveReady("R10 CBZ Smoke", "pages=2")
            findTitle("R10 CBZ Smoke")
            findTitle("Offline Author")
            findTitle("1 / 2")
        } finally {
            file.delete()
        }
    }

    @Test
    fun epubUsesSpineOrderAndRendersTextAndIllustration() = uiAutomator {
        val file = createArchive("r10-epub-smoke.epub") {
            add("mimetype", "application/epub+zip")
            add("META-INF/container.xml", """<?xml version="1.0"?><container><rootfiles><rootfile full-path="OPS/book.opf"/></rootfiles></container>""")
            // Manifest order is deliberately reversed. The spine must control chapter order.
            add("OPS/book.opf", """<?xml version="1.0"?><package xmlns:dc="http://purl.org/dc/elements/1.1/"><metadata><dc:title>R10 EPUB Smoke</dc:title><dc:creator>EPUB Author</dc:creator></metadata><manifest><item id="second" href="Text/second.xhtml" media-type="application/xhtml+xml"/><item id="first" href="Text/first.xhtml" media-type="application/xhtml+xml"/><item id="picture" href="Images/picture.png" media-type="image/png"/></manifest><spine><itemref idref="first"/><itemref idref="second"/></spine></package>""")
            add("OPS/Text/first.xhtml", """<?xml version="1.0"?><html xmlns="http://www.w3.org/1999/xhtml"><body><h1>Spine First Chapter</h1><p>Offline EPUB paragraph.</p><figure><img src="../Images/picture.png" alt="Cover"/><figcaption>Image caption</figcaption></figure></body></html>""")
            add("OPS/Text/second.xhtml", """<?xml version="1.0"?><html xmlns="http://www.w3.org/1999/xhtml"><body><h1>Spine Second Chapter</h1><p>Second spine paragraph.</p></body></html>""")
            add("OPS/Images/picture.png", PNG)
        }
        try {
            launchArchive(file)
            // Fail immediately with the parser's actual error if EPUB parsing did not finish.
            assertArchiveReady(
                "R10 EPUB Smoke",
                "blocks=5,images=1;headings=Spine First Chapter>Spine Second Chapter",
            )
            findTitle("R10 EPUB Smoke")
            findTitle("EPUB Author")
            findTitle("Spine First Chapter")
            findTitle("Offline EPUB paragraph")
            // Illustrations are intentionally placed on their own page by NovelPaginator.
            // Verify the visible image's accessibility description rather than expecting its
            // caption to be a separate text node in paged mode.
            device.swipe(device.displayWidth * 4 / 5, device.displayHeight / 2,
                device.displayWidth / 5, device.displayHeight / 2, 24)
            device.waitForIdle()
            findDescription("Image caption")
            val cacheRoot = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "offline-reader")
            assertEquals(
                true,
                cacheRoot.walkTopDown().any { it.isFile && it.name == "epub-0.png" },
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun zipSlipArchiveIsRejected() = uiAutomator {
        val cacheRoot = File(
            InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
            "offline-reader",
        )
        val escapedFile = File(cacheRoot, "r10-zipslip-escaped-smoke.png").canonicalFile
        assertFalse("The traversal target must not pre-exist", escapedFile.exists())
        val file = createArchive("r10-zipslip.cbz") {
            add("../r10-zipslip-escaped-smoke.png", PNG)
        }
        try {
            launchArchive(file)
            // Any explicit parse error is acceptable here: Android's ZipFile implementation may
            // reject the entry before our own path validator emits its localized message.
            assertArchiveError()
            assertFalse("A traversal entry must never be extracted outside the cache", escapedFile.exists())
        } finally {
            file.delete()
            escapedFile.delete()
        }
    }

    @Test
    fun zipSlipEntryPathIsRejectedByValidator() {
        val failure = runCatching { validateOfflineArchiveEntryPath("../escape.png") }.exceptionOrNull()
        assertTrue("Traversal path must be rejected", failure is IllegalArgumentException)
        assertEquals("ZIP 路径逃逸被拒绝。", failure?.message)
    }

    @Test
    fun dtdEpubIsRejectedWithoutExternalEntityResolution() = uiAutomator {
        val file = createArchive("r10-xxe.epub") {
            add("META-INF/container.xml", """<!DOCTYPE container [<!ENTITY x SYSTEM "file:///etc/passwd">]><container><rootfiles><rootfile full-path="OPS/book.opf"/></rootfiles></container>""")
            add("OPS/book.opf", """<package><metadata><title>Unsafe</title></metadata><manifest/><spine/></package>""")
        }
        try {
            launchArchive(file)
            assertArchiveError("DTD/ENTITY")
        } finally {
            file.delete()
        }
    }

    private fun UiAutomatorTestScope.launchArchive(file: File) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, OfflineArchiveReaderActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra(OfflineArchiveReaderActivity.EXTRA_FILE_PATH, file.absolutePath)
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync { context.startActivity(intent) }
        device.waitForIdle()
    }

    private fun UiAutomatorTestScope.assertArchiveReady(expectedTitle: String, expectedSummary: String) {
        val stateNode = awaitStateNode("offline-archive-ready:", "offline-archive-error:", "offline-archive-reader-error:")
        val state = stateNode.contentDescription?.toString().orEmpty()
        assertTrue(
            "Offline archive did not load into the native reader. Actual state: $state\n${windowDiagnostics()}",
            state.startsWith("offline-archive-ready:") && state.contains(expectedTitle) && state.contains(expectedSummary),
        )
    }

    private fun UiAutomatorTestScope.assertArchiveError(expectedMessage: String? = null) {
        val stateNode = try {
            onElement(20_000L) {
                packageName?.toString() == "com.copyacgn" &&
                    (contentDescription?.toString()?.startsWith("offline-archive-error:") == true ||
                        contentDescription?.toString()?.startsWith("offline-archive-reader-error:") == true)
            }
        } catch (error: Exception) {
            throw AssertionError("Archive rejection did not expose an error state.\n${windowDiagnostics()}", error)
        }
        val state = stateNode.contentDescription?.toString().orEmpty()
        val details = state.substringAfter(':', "").trim()
        assertTrue("Archive rejection must expose a non-empty error. Actual state: $state\n${windowDiagnostics()}", details.isNotBlank())
        if (expectedMessage != null) {
            assertTrue("Expected archive rejection containing '$expectedMessage'. Actual state: $state\n${windowDiagnostics()}", state.contains(expectedMessage))
        }
    }

    private fun UiAutomatorTestScope.awaitStateNode(vararg prefixes: String): UiObject2 = try {
        onElement(20_000L) {
            val state = contentDescription?.toString().orEmpty()
            packageName?.toString() == "com.copyacgn" && prefixes.any { prefix -> state.startsWith(prefix) }
        }
    } catch (error: Exception) {
        throw AssertionError("Offline archive did not expose one of ${prefixes.toList()}\n${windowDiagnostics()}", error)
    }

    private fun UiAutomatorTestScope.findTitle(value: String) {
        try {
            onElement(20_000L) { packageName?.toString() == "com.copyacgn" && textAsString()?.contains(value) == true }
        } catch (error: Exception) {
            throw AssertionError("Could not find reader text '$value'.\n${windowDiagnostics()}", error)
        }
    }

    private fun UiAutomatorTestScope.findDescription(value: String) {
        try {
            onElement(10_000L) {
                packageName?.toString() == "com.copyacgn" && contentDescription?.toString()?.contains(value) == true
            }
        } catch (error: Exception) {
            throw AssertionError("Could not find reader image description '$value'.\n${windowDiagnostics()}", error)
        }
    }

    private fun UiAutomatorTestScope.windowDiagnostics(): String = try {
        val output = ByteArrayOutputStream()
        device.dumpWindowHierarchy(output)
        val hierarchy = output.toString("UTF-8")
        val suffix = if (hierarchy.length > 24_000) "\n... hierarchy truncated ..." else ""
        "Current window package: ${device.currentPackageName}\n${hierarchy.take(24_000)}$suffix"
    } catch (error: Exception) {
        "Current window package: ${device.currentPackageName}; hierarchy dump failed: $error"
    }

    private fun createArchive(name: String, build: ArchiveBuilder.() -> Unit): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = CopyDownloadManager.outputRoot(context)
        val file = File(root, name)
        ZipOutputStream(file.outputStream()).use { zip ->
            val builder = ArchiveBuilder(zip)
            builder.build()
        }
        return file
    }

    private class ArchiveBuilder(private val zip: ZipOutputStream) {
        fun add(path: String, content: String) = add(path, content.toByteArray(Charsets.UTF_8))
        fun add(path: String, content: ByteArray) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(content)
            zip.closeEntry()
        }
    }

    private companion object {
        val PNG = Base64.decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/p8sAAAAASUVORK5CYII=",
            Base64.DEFAULT,
        )
    }
}
