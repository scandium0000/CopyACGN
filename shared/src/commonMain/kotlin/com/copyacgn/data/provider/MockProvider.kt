package com.copyacgn.data.provider

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.CatalogProvider
import com.copyacgn.domain.provider.ContentStructureProvider
import com.copyacgn.domain.provider.Page
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderDescriptor
import com.copyacgn.domain.provider.ProviderException
import com.copyacgn.domain.provider.SearchProvider
import com.copyacgn.domain.provider.WorkDetailProvider

class MockProvider(
    works: List<WorkDetail> = MockCatalogFixture.works,
    private val failures: Map<Operation, ProviderException.Reason> = emptyMap(),
) : CatalogProvider, SearchProvider, WorkDetailProvider, ContentStructureProvider {
    enum class Operation {
        CATALOG,
        SEARCH,
        DETAIL,
        STRUCTURE,
    }

    override val descriptor = ProviderDescriptor(
        id = ProviderId("mock"),
        displayName = "CopyACGN Offline Fixtures",
        capabilities = setOf(
            ProviderCapability.CATALOG,
            ProviderCapability.SEARCH,
            ProviderCapability.WORK_DETAIL,
            ProviderCapability.CONTENT_STRUCTURE,
        ),
    )

    private val worksById = works.associateBy { it.summary.id }

    init {
        require(worksById.size == works.size) { "Mock work IDs must be unique." }
    }

    override suspend fun catalog(request: PageRequest): Page<WorkSummary> {
        failIfConfigured(Operation.CATALOG)
        return worksById.values.map { it.summary }.paginate(request)
    }

    override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> {
        failIfConfigured(Operation.SEARCH)
        val normalizedQuery = query.trim()
        if (normalizedQuery.isEmpty()) return Page(emptyList())

        return worksById.values
            .filter { work ->
                work.summary.title.contains(normalizedQuery, ignoreCase = true) ||
                    work.summary.authors.any { it.contains(normalizedQuery, ignoreCase = true) } ||
                    work.tags.any { it.contains(normalizedQuery, ignoreCase = true) } ||
                    work.description.contains(normalizedQuery, ignoreCase = true)
            }
            .map { it.summary }
            .paginate(request)
    }

    override suspend fun workDetail(contentId: ContentId): WorkDetail? {
        failIfConfigured(Operation.DETAIL)
        return worksById[contentId]
    }

    override suspend fun contentStructure(contentId: ContentId): ContentStructure? {
        failIfConfigured(Operation.STRUCTURE)
        return worksById[contentId]?.structure
    }

    private fun <T> List<T>.paginate(request: PageRequest): Page<T> {
        val offset = request.cursor?.let { cursor ->
            cursor.toIntOrNull() ?: throw ProviderException(
                ProviderException.Reason.INVALID_DATA,
                "Mock cursor is invalid: $cursor",
            )
        } ?: 0
        if (offset !in 0..size) {
            throw ProviderException(
                ProviderException.Reason.INVALID_DATA,
                "Mock cursor is outside the fixture range: $offset",
            )
        }
        val end = minOf(offset + request.limit, size)
        return Page(
            items = subList(offset, end),
            nextCursor = if (end < size) end.toString() else null,
        )
    }

    private fun failIfConfigured(operation: Operation) {
        val reason = failures[operation] ?: return
        throw ProviderException(reason, "Configured MockProvider failure for $operation: $reason")
    }
}
