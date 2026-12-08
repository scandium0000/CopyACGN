package com.copyacgn.data.repository

import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.MangaChapterContent
import com.copyacgn.domain.model.MangaPage
import com.copyacgn.domain.model.NovelContentBlock
import com.copyacgn.domain.model.NovelVolumeContent
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.VolumeId
import com.copyacgn.domain.provider.MangaContentProvider
import com.copyacgn.domain.provider.NovelContentProvider
import com.copyacgn.domain.provider.Provider
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderDescriptor
import com.copyacgn.domain.provider.ProviderException
import com.copyacgn.domain.provider.ProviderRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest

class ProviderReadingContentRepositoryTest {
    private val provider = FakeReadingProvider()
    private val repository = ProviderReadingContentRepository(ProviderRegistry(listOf(provider)))

    @Test
    fun delegatesMangaAndNovelContentToMatchingProviderCapabilities() = runTest {
        val manga = repository.mangaChapter(provider.descriptor.id, ContentId("copymanga:manga:work"), ChapterId("chapter"))
        val novel = repository.novelVolume(provider.descriptor.id, ContentId("copymanga:novel:work"), VolumeId("volume"))

        assertEquals("chapter", manga.chapterId.value)
        assertEquals("volume", novel.volumeId.value)
    }

    @Test
    fun missingCapabilityIsReportedExplicitly() = runTest {
        val catalogOnly = FakeReadingProvider(withCapabilities = false)
        val repository = ProviderReadingContentRepository(ProviderRegistry(listOf(catalogOnly)))
        val error = assertFailsWith<ProviderException> {
            repository.mangaChapter(catalogOnly.descriptor.id, ContentId("copymanga:manga:work"), ChapterId("chapter"))
        }
        assertEquals(ProviderException.Reason.UNSUPPORTED_CAPABILITY, error.reason)
    }

    private class FakeReadingProvider(
        withCapabilities: Boolean = true,
    ) : Provider, MangaContentProvider, NovelContentProvider {
        override val descriptor = ProviderDescriptor(
            id = ProviderId("fake-reading"),
            displayName = "Fake Reading Provider",
            capabilities = if (withCapabilities) {
                setOf(ProviderCapability.MANGA_PAGES, ProviderCapability.NOVEL_CONTENT)
            } else {
                emptySet()
            },
            supportedTypes = setOf(ContentType.MANGA, ContentType.LIGHT_NOVEL),
        )

        override suspend fun mangaChapterContent(
            contentId: ContentId,
            chapterId: ChapterId,
        ) = MangaChapterContent(
            chapterId = chapterId,
            title = "Chapter",
            pages = listOf(MangaPage("page-1", 0, "https://cdn.example.org/page.webp")),
        )

        override suspend fun novelVolumeContent(
            contentId: ContentId,
            volumeId: VolumeId,
        ) = NovelVolumeContent(
            volumeId = volumeId,
            title = "Volume",
            blocks = listOf(NovelContentBlock.Paragraph("anchor-1", "Text", 0)),
        )
    }
}
