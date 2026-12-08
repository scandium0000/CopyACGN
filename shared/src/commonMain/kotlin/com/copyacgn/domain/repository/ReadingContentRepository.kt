package com.copyacgn.domain.repository

import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.MangaChapterContent
import com.copyacgn.domain.model.NovelVolumeContent
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.VolumeId

/** Reading-content access is separate from catalog metadata and anime playback. */
interface ReadingContentRepository {
    suspend fun mangaChapter(
        providerId: ProviderId,
        contentId: ContentId,
        chapterId: ChapterId,
    ): MangaChapterContent

    suspend fun novelVolume(
        providerId: ProviderId,
        contentId: ContentId,
        volumeId: VolumeId,
    ): NovelVolumeContent
}
