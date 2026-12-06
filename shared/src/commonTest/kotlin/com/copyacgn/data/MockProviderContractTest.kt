package com.copyacgn.data

import com.copyacgn.data.provider.MockProvider
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderException
import com.copyacgn.domain.provider.ProviderRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class MockProviderContractTest {
    private val provider = MockProvider()

    @Test
    fun catalogSupportsDeterministicCursorPagination() = runTest {
        val first = provider.catalog(PageRequest(limit = 2))
        val second = provider.catalog(PageRequest(limit = 2, cursor = first.nextCursor))

        assertEquals(2, first.items.size)
        assertEquals("2", first.nextCursor)
        assertEquals(1, second.items.size)
        assertNull(second.nextCursor)
        assertEquals(3, (first.items + second.items).map { it.id }.distinct().size)
    }

    @Test
    fun searchCoversTitlesTagsAndBlankQueries() = runTest {
        assertEquals("Star Library", provider.search("star").items.single().title)
        assertEquals("Moonlit Index", provider.search("mystery").items.single().title)
        assertTrue(provider.search("   ").items.isEmpty())
    }

    @Test
    fun malformedCursorIsReportedAsInvalidProviderData() = runTest {
        val error = assertFailsWith<ProviderException> {
            provider.catalog(PageRequest(cursor = "not-a-cursor"))
        }
        assertEquals(ProviderException.Reason.INVALID_DATA, error.reason)
    }

    @Test
    fun configuredFailurePreservesProviderErrorReason() = runTest {
        val unavailable = MockProvider(
            failures = mapOf(MockProvider.Operation.CATALOG to ProviderException.Reason.UNAVAILABLE),
        )
        val error = assertFailsWith<ProviderException> { unavailable.catalog() }
        assertEquals(ProviderException.Reason.UNAVAILABLE, error.reason)
    }

    @Test
    fun catalogCapabilityDoesNotImplyPlayback() {
        assertTrue(ProviderCapability.CATALOG in provider.descriptor.capabilities)
        assertFalse(ProviderCapability.PLAYBACK in provider.descriptor.capabilities)
    }

    @Test
    fun registryRejectsDuplicateProviderIds() {
        assertFailsWith<IllegalArgumentException> {
            ProviderRegistry(listOf(MockProvider(), MockProvider()))
        }
    }
}
