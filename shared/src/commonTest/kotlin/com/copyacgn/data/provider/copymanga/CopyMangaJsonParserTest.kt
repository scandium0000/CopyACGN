package com.copyacgn.data.provider.copymanga

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.WorkStatus
import com.copyacgn.domain.provider.ProviderException
import kotlin.test.*

class CopyMangaJsonParserTest {
    @Test fun summaryMappingUsesStableIdsAndRejectsInsecureCover() {
        val results = CopyMangaJsonParser.unwrapResults(CopyMangaFixtures.mangaPage())
        val page = CopyMangaJsonParser.parsePagedSummaries(results, ContentType.MANGA, null, 0, 20)
        assertEquals(2, page.items.size)
        assertEquals(ContentId("copymanga:manga:star-library"), page.items[0].id)
        assertEquals("星海書庫", page.items[0].title)
        assertEquals("https://cdn.test/star.webp", page.items[0].coverUrl)
        assertNull(page.items[1].coverUrl)
    }
    @Test fun detailAndStructureFixturesPreserveOriginalTextAndSortInputLater() {
        val detail = CopyMangaJsonParser.parseMangaDetail(CopyMangaJsonParser.unwrapResults(CopyMangaFixtures.mangaDetail))
        val chapters = CopyMangaJsonParser.parseMangaChapters(CopyMangaJsonParser.unwrapResults(CopyMangaFixtures.mangaChapters))
        assertEquals("一段雲端簡介。", detail.description)
        assertEquals(WorkStatus.ONGOING, detail.status)
        assertEquals(listOf("奇幻", "校園"), detail.tags)
        assertEquals(listOf("chapter-b", "chapter-a"), chapters.items.map { it.id })
    }
    @Test fun novelVolumesAndBusinessErrorsAreExplicit() {
        val volumes = CopyMangaJsonParser.parseNovelVolumes(CopyMangaJsonParser.unwrapResults(CopyMangaFixtures.novelVolumes))
        assertEquals(listOf("volume-2", "volume-1"), volumes.map { it.id })
        val error = assertFailsWith<ProviderException> { CopyMangaJsonParser.unwrapResults("""{"code":429,"message":"slow down"}""") }
        assertEquals(ProviderException.Reason.RATE_LIMITED, error.reason)
        assertFailsWith<ProviderException> { CopyMangaJsonParser.unwrapResults("<html>maintenance</html>") }
    }
}
