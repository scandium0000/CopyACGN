// SPDX-License-Identifier: Apache-2.0
package com.copyacgn

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copyacgn.download.AndroidDownloadTaskStore
import com.copyacgn.download.CopyDownloadManager
import com.copyacgn.domain.model.DownloadContentType
import com.copyacgn.domain.model.DownloadFormat
import com.copyacgn.domain.model.DownloadStatus
import com.copyacgn.domain.model.DownloadTask
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

@RunWith(AndroidJUnit4::class)
class DownloadProgressPersistenceTest {
    @Test
    fun unknownAggregateTotalClearsPreviouslyStoredResourceLength() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "r10-progress-unknown"
        val now = System.currentTimeMillis().coerceAtLeast(0L)
        val repository = AndroidDownloadTaskStore.repository
        repository.upsert(DownloadTask(
            id = id,
            contentId = "r10:multi-resource",
            contentTitle = "R10 multi-resource",
            contentType = DownloadContentType.MANGA,
            sourceId = "test",
            outputFormat = DownloadFormat.CBZ,
            status = DownloadStatus.DOWNLOADING,
            progressBytes = 4_100_000L,
            totalBytes = 4_000_000L,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        ))
        try {
            CopyDownloadManager.updateTask(
                context, id, DownloadStatus.DOWNLOADING,
                progressBytes = 4_100_000L,
                totalBytes = null,
                clearTotalBytes = true,
            )
            assertNull(repository.observeTasks().first().firstOrNull { it.id == id }?.totalBytes)
        } finally {
            repository.remove(id)
        }
    }

    @Test
    fun completedTaskStoresFinalPackageLengthAsBothProgressAndTotal() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "r10-progress-final"
        val now = System.currentTimeMillis().coerceAtLeast(0L)
        val repository = AndroidDownloadTaskStore.repository
        repository.upsert(DownloadTask(
            id = id,
            contentId = "r10:completed-package",
            contentTitle = "R10 final package",
            contentType = DownloadContentType.MANGA,
            sourceId = "test",
            outputFormat = DownloadFormat.CBZ,
            status = DownloadStatus.DOWNLOADING,
            createdAtEpochMs = now,
        ))
        try {
            val length = 9_000_000L
            CopyDownloadManager.updateTask(
                context, id, DownloadStatus.COMPLETED,
                progressBytes = length,
                totalBytes = length,
                outputPath = "${context.filesDir}/r10-test.cbz",
            )
            val saved = repository.observeTasks().first().firstOrNull { it.id == id }
            assertEquals(length, saved!!.progressBytes)
            assertEquals(length, saved!!.totalBytes)
        } finally {
            repository.remove(id)
        }
    }

}
