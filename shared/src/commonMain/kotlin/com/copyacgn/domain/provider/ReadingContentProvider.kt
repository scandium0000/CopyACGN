package com.copyacgn.domain.provider

import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.MangaChapterContent
import com.copyacgn.domain.model.NovelVolumeContent
import com.copyacgn.domain.model.VolumeId

/** Provider capability for fetching the readable image pages of a manga chapter. */
interface MangaContentProvider : Provider {
    suspend fun mangaChapterContent(contentId: ContentId, chapterId: ChapterId): MangaChapterContent?
}

/** Provider capability for fetching and structuring the text blocks of a novel volume. */
interface NovelContentProvider : Provider {
    suspend fun novelVolumeContent(contentId: ContentId, volumeId: VolumeId): NovelVolumeContent?
}
