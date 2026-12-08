package com.copyacgn.ui.state

import com.copyacgn.data.repository.InMemoryProgressRepository
import com.copyacgn.data.repository.InMemoryReaderPreferencesRepository
import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.MangaChapterContent
import com.copyacgn.domain.model.MangaPage
import com.copyacgn.domain.model.NovelContentBlock
import com.copyacgn.domain.model.NovelVolumeContent
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.ProgressPayload
import com.copyacgn.domain.model.VolumeId
import com.copyacgn.domain.repository.ReadingContentRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

class ReaderControllerTest {
    @Test
    fun controllerLoadsBothContentTypesThroughTheSharedContract() = runTest {
        val contentId = ContentId("copymanga:manga:test-work")
        val manga = MangaChapterContent(
            chapterId = ChapterId("chapter-7"),
            title = "第七话",
            pages = listOf(MangaPage("page-1", 0, "https://example.test/page-1.jpg")),
        )
        val novel = NovelVolumeContent(
            volumeId = VolumeId("volume-3"),
            title = "第三卷",
            blocks = listOf(
                NovelContentBlock.Paragraph(
                    anchor = "paragraph:1",
                    text = "A stable anchored paragraph.",
                    characterOffset = 0,
                ),
            ),
        )
        val repository = object : ReadingContentRepository {
            override suspend fun mangaChapter(
                providerId: ProviderId,
                contentId: ContentId,
                chapterId: ChapterId,
            ): MangaChapterContent = manga

            override suspend fun novelVolume(
                providerId: ProviderId,
                contentId: ContentId,
                volumeId: VolumeId,
            ): NovelVolumeContent = novel
        }
        val controller = ReaderController(
            parentScope = this,
            providerId = ProviderId("copyacgn"),
            contentId = contentId,
            contentRepository = repository,
            progressRepository = InMemoryProgressRepository(),
            preferencesRepository = InMemoryReaderPreferencesRepository(),
        )

        try {
            controller.openMangaChapter("chapter-7")
            advanceUntilIdle()
            assertEquals(manga, controller.state.value.mangaChapter)
            assertEquals("chapter-7", controller.state.value.requestedSectionId)
            assertEquals(false, controller.state.value.isLoading)

            controller.openNovelVolume("volume-3")
            advanceUntilIdle()
            assertEquals(novel, controller.state.value.novelVolume)
            assertEquals("volume-3", controller.state.value.requestedSectionId)
            assertEquals(null, controller.state.value.mangaChapter)
            assertEquals(false, controller.state.value.isLoading)
        } finally {
            controller.close()
        }
    }
    @Test
    fun progressIsAcceptedOnlyForTheActiveSectionAndTimestampsIncrease() = runTest {
        val contentId = ContentId("copymanga:reader-progress-test")
        val manga = MangaChapterContent(
            chapterId = ChapterId("chapter-7"),
            title = "第七话",
            pages = listOf(MangaPage("page-1", 0, "https://example.test/page-1.jpg")),
        )
        val novel = NovelVolumeContent(
            volumeId = VolumeId("volume-3"),
            title = "第三卷",
            blocks = listOf(
                NovelContentBlock.Paragraph("paragraph:1", "正文内容", 0),
            ),
        )
        val contentRepository = object : ReadingContentRepository {
            override suspend fun mangaChapter(
                providerId: ProviderId,
                contentId: ContentId,
                chapterId: ChapterId,
            ): MangaChapterContent = manga

            override suspend fun novelVolume(
                providerId: ProviderId,
                contentId: ContentId,
                volumeId: VolumeId,
            ): NovelVolumeContent = novel
        }
        val progressRepository = InMemoryProgressRepository()
        val controller = ReaderController(
            parentScope = this,
            providerId = ProviderId("copyacgn"),
            contentId = contentId,
            contentRepository = contentRepository,
            progressRepository = progressRepository,
            preferencesRepository = InMemoryReaderPreferencesRepository(),
        )

        try {
            controller.openMangaChapter("chapter-7")
            advanceUntilIdle()
            val firstPayload = ProgressPayload.Manga(
                chapterId = ChapterId("chapter-7"),
                pageId = "page-1",
                pageIndex = 0,
            )
            controller.saveProgress(firstPayload)
            advanceUntilIdle()
            val firstTimestamp = progressRepository.get(contentId)?.updatedAtEpochMs
            controller.saveProgress(firstPayload.copy(zoom = 2.4f))
            advanceUntilIdle()
            val second = progressRepository.get(contentId)
            check(firstTimestamp != null)
            check(second != null)
            assertEquals(ProgressPayload.Manga(
                chapterId = ChapterId("chapter-7"),
                pageId = "page-1",
                pageIndex = 0,
                zoom = 2.4f,
            ), second.payload)
            kotlin.test.assertTrue(second.updatedAtEpochMs > firstTimestamp)

            controller.openNovelVolume("volume-3")
            advanceUntilIdle()
            controller.saveProgress(firstPayload)
            advanceUntilIdle()
            assertEquals(second, progressRepository.get(contentId))

            val novelPayload = ProgressPayload.Novel(
                chapterId = ChapterId("volume-volume-3"),
                volumeId = VolumeId("volume-3"),
                contentAnchor = "paragraph:1",
                characterOffset = 2,
            )
            controller.saveProgress(novelPayload)
            advanceUntilIdle()
            assertEquals(novelPayload, progressRepository.get(contentId)?.payload)
        } finally {
            controller.close()
        }
    }

}
