// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.download

import com.copyacgn.data.repository.SettingsDownloadTaskRepository
import com.russhwolf.settings.Settings

/**
 * One process-wide repository instance shared by UI, WorkManager workers and queue operations.
 * Separate repository instances would each hold a stale StateFlow snapshot and could overwrite
 * each other's serialized task lists during concurrent transfers.
 */
internal object AndroidDownloadTaskStore {
    val repository: SettingsDownloadTaskRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        SettingsDownloadTaskRepository(Settings())
    }
}
