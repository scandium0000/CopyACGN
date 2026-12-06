package com.copyacgn.domain

import com.copyacgn.data.provider.MockCatalogFixture
import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProgressPayload
import com.copyacgn.domain.model.ReadingProgress
import com.copyacgn.domain.model.WorkDetail
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlinx.serialization.json.Json

class DomainModelTest {
    @Test
    fun workStructureMustMatchContentType() {
        assertFailsWith<IllegalArgumentException> {
            WorkDetail(
                summary = MockCatalogFixture.manga.summary.copy(type = ContentType.LIGHT_NOVEL),
                structure = ContentStructure.Manga(chapters = emptyList()),
            )
        }
    }

    @Test
    fun blankContentIdIsRejected() {
        assertFailsWith<IllegalArgumentException> { ContentId("  ") }
    }

    @Test
    fun novelProgressUsesContentAnchorInsteadOfListIndex() {
        val progress = ReadingProgress(
            contentId = MockCatalogFixture.lightNovel.summary.id,
            updatedAtEpochMs = 100,
            payload = ProgressPayload.Novel(
                chapterId = ChapterId("novel-chapter-2"),
                contentAnchor = "paragraph:block-42",
                characterOffset = 18,
                scrollPosition = 920,
            ),
        )

        val encoded = Json.encodeToString(ReadingProgress.serializer(), progress)
        val decoded = Json.decodeFromString(ReadingProgress.serializer(), encoded)
        val payload = assertIs<ProgressPayload.Novel>(decoded.payload)

        assertEquals(progress, decoded)
        assertEquals("paragraph:block-42", payload.contentAnchor)
        assertEquals(18, payload.characterOffset)
    }

    @Test
    fun invalidOffsetsAndPlaybackPositionsAreRejected() {
        assertFailsWith<IllegalArgumentException> {
            ProgressPayload.Manga(
                chapterId = ChapterId("chapter"),
                pageId = "page-1",
                pageIndex = -1,
            )
        }
        assertFailsWith<IllegalArgumentException> {
            ProgressPayload.Anime(
                seasonId = com.copyacgn.domain.model.SeasonId("season"),
                episodeId = com.copyacgn.domain.model.EpisodeId("episode"),
                positionMs = 101,
                durationMs = 100,
            )
        }
    }
}
