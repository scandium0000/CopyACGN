package com.copyacgn.data.provider.copymanga

import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.provider.FilterDimension
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CopyMangaFilterParserTest {
    private val providerId = ProviderId("copymanga")

    @Test
    fun mangaFilterOptionsAreMappedFromDynamicSourceFields() {
        val options = CopyMangaFilterParser.parseMangaFilterOptions(
            """{
                "theme":[{"path_word":"fantasy","name":"奇幻","count":120}],
                "top":[
                    {"path_word":"finish","name":"已完结"},
                    {"path_word":"korea","name":"韩漫"},
                    {"path_word":"west","name":"美漫"},
                    {"path_word":"unknown","name":"忽略未知值"}
                ]
            }""",
            providerId,
        )

        assertEquals(providerId, options.providerId)
        assertEquals(ContentType.MANGA, options.contentType)
        val genre = options.groups.single { it.dimension == FilterDimension.GENRE }
        assertEquals("奇幻", genre.options.single().label)
        assertEquals("fantasy", genre.options.single().value)
        assertTrue(options.groups.single { it.dimension == FilterDimension.REGION }.options.map { it.value }.toSet() == setOf("korea", "west"))
        assertEquals(listOf("finish"), options.groups.single { it.dimension == FilterDimension.STATUS }.options.map { it.value })
        assertFalse(options.groups.any { group -> group.options.any { it.value == "unknown" } })
        assertTrue(FilterDimension.STATUS in options.groups.single { it.dimension == FilterDimension.REGION }.mutuallyExclusiveDimensions)
    }

    @Test
    fun novelFilterOptionsExposeOnlySupportedDimensionsAndSorts() {
        val options = CopyMangaFilterParser.parseNovelFilterOptions(
            """{"list":[{"path_word":"mystery","name":"悬疑","count":8}]}""",
            providerId,
        )
        assertEquals(ContentType.LIGHT_NOVEL, options.contentType)
        assertEquals(setOf(FilterDimension.GENRE, FilterDimension.SORT), options.groups.map { it.dimension }.toSet())
        assertEquals("mystery", options.groups.first().options.single().value)
        assertTrue(options.groups.single { it.dimension == FilterDimension.SORT }.options.none { it.value == "popular" })
    }

    @Test
    fun fallbackDoesNotInventRegionOrStatusOptions() {
        val options = CopyMangaFilterParser.parseMangaThemeCountOptions(
            """{"list":[{"path_word":"fantasy","name":"奇幻"}]}""",
            providerId,
        )
        assertEquals(setOf(FilterDimension.GENRE, FilterDimension.SORT), options.groups.map { it.dimension }.toSet())
    }
}
