// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.media.online

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/** Shared, capped cache for segments/ranges already requested by Media3. */
@OptIn(UnstableApi::class)
internal object PlaybackCache {
    private const val MAX_CACHE_BYTES = 1_610_612_736L // 1.5 GiB; old entries are evicted LRU.
    private val lock = Any()
    @Volatile private var instance: SimpleCache? = null

    private fun get(context: Context): SimpleCache = instance ?: synchronized(lock) {
        instance ?: SimpleCache(
            File(context.applicationContext.filesDir, "copyacgn/playback-cache").apply { mkdirs() },
            LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
            StandaloneDatabaseProvider(context.applicationContext),
        ).also { instance = it }
    }

    fun dataSourceFactory(context: Context, upstream: DataSource.Factory): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(get(context))
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
}
