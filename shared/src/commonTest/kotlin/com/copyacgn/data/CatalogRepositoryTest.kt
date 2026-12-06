package com.copyacgn.data

import com.copyacgn.data.provider.MockCatalogFixture
import com.copyacgn.data.provider.MockProvider
import com.copyacgn.data.repository.ProviderCatalogRepository
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.provider.ProviderException
import com.copyacgn.domain.provider.ProviderRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlinx.coroutines.test.runTest

class CatalogRepositoryTest {
    private val provider = MockProvider()
    private val repository = ProviderCatalogRepository(ProviderRegistry(listOf(provider)))

    @Test
    fun catalogToDetailToStructureWorksForEveryContentType() = runTest {
        val catalog = repository.catalog(provider.descriptor.id)

        catalog.items.forEach { summary ->
            val detail = repository.workDetail(provider.descriptor.id, summary.id)
            val structure = repository.contentStructure(provider.descriptor.id, summary.id)
            assertEquals(summary, detail.summary)
            assertEquals(detail.structure, structure)
        }

        assertIs<ContentStructure.Manga>(
            repository.workDetail(provider.descriptor.id, MockCatalogFixture.manga.summary.id).structure,
        )
        assertIs<ContentStructure.LightNovel>(
            repository.workDetail(provider.descriptor.id, MockCatalogFixture.lightNovel.summary.id).structure,
        )
        assertIs<ContentStructure.Anime>(
            repository.workDetail(provider.descriptor.id, MockCatalogFixture.anime.summary.id).structure,
        )
    }

    @Test
    fun missingWorkHasExplicitNotFoundError() = runTest {
        val error = assertFailsWith<ProviderException> {
            repository.workDetail(provider.descriptor.id, ContentId("missing"))
        }
        assertEquals(ProviderException.Reason.NOT_FOUND, error.reason)
    }

    @Test
    fun unknownProviderHasExplicitNotFoundError() = runTest {
        val error = assertFailsWith<ProviderException> {
            repository.catalog(ProviderId("unknown"))
        }
        assertEquals(ProviderException.Reason.NOT_FOUND, error.reason)
    }
}
