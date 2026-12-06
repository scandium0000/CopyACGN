package com.copyacgn.data

import com.copyacgn.data.repository.InMemoryContentMappingRepository
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ExternalContentId
import com.copyacgn.domain.model.ExternalContentKey
import com.copyacgn.domain.model.ExternalIdMapping
import com.copyacgn.domain.model.ProviderId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest

class ContentMappingRepositoryTest {
    private val repository = InMemoryContentMappingRepository()
    private val externalKey = ExternalContentKey(
        providerId = ProviderId("mock"),
        externalId = ExternalContentId("external-42"),
        contentType = ContentType.MANGA,
    )

    @Test
    fun resolvingSameExternalKeyReusesInternalId() = runTest {
        var factoryCalls = 0
        val first = repository.resolveOrCreate(externalKey) {
            factoryCalls++
            ContentId("internal-work")
        }
        val second = repository.resolveOrCreate(externalKey) {
            factoryCalls++
            ContentId("must-not-be-used")
        }

        assertEquals(first, second)
        assertEquals(1, factoryCalls)
        assertEquals(first, repository.findContentId(externalKey))
    }

    @Test
    fun sameExternalIdFromDifferentProviderDoesNotCollide() = runTest {
        val otherProvider = externalKey.copy(providerId = ProviderId("another"))
        val first = repository.resolveOrCreate(externalKey) { ContentId("work-from-mock") }
        val second = repository.resolveOrCreate(otherProvider) { ContentId("work-from-another") }

        assertEquals(ContentId("work-from-mock"), first)
        assertEquals(ContentId("work-from-another"), second)
        assertEquals(2, repository.findMappings(first).size + repository.findMappings(second).size)
    }

    @Test
    fun externalKeyCannotBeMovedToAnotherInternalId() = runTest {
        repository.link(ExternalIdMapping(ContentId("first"), externalKey))
        assertFailsWith<IllegalArgumentException> {
            repository.link(ExternalIdMapping(ContentId("second"), externalKey))
        }
    }

    @Test
    fun onlyOnePrimaryMappingExistsPerInternalWork() = runTest {
        val contentId = ContentId("merged-work")
        val secondKey = externalKey.copy(providerId = ProviderId("second"))
        repository.link(ExternalIdMapping(contentId, externalKey, isPrimary = true))
        repository.link(ExternalIdMapping(contentId, secondKey, isPrimary = true))

        val mappings = repository.findMappings(contentId)
        assertEquals(1, mappings.count { it.isPrimary })
        assertEquals(secondKey, mappings.first().externalKey)
    }

    @Test
    fun resolveOrCreateAlsoKeepsOnlyOnePrimaryMapping() = runTest {
        val contentId = ContentId("merged-work")
        val secondKey = externalKey.copy(providerId = ProviderId("second"))
        repository.link(ExternalIdMapping(contentId, externalKey, isPrimary = true))

        val resolved = repository.resolveOrCreate(secondKey) { contentId }

        val mappings = repository.findMappings(contentId)
        assertEquals(contentId, resolved)
        assertEquals(1, mappings.count { it.isPrimary })
        assertEquals(secondKey, mappings.first { it.isPrimary }.externalKey)
    }
}
