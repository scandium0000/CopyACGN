package com.copyacgn.data.provider

import com.copyacgn.domain.model.*
import com.copyacgn.domain.provider.*

class MockProvider(
    works: List<WorkDetail> = MockCatalogFixture.works,
    private val failures: Map<Operation, ProviderException.Reason> = emptyMap(),
    providerId: String = "mock",
    displayName: String = "CopyACGN Offline Fixtures",
    supportedTypes: Set<ContentType> = ContentType.entries.toSet(),
) : CatalogProvider, SearchProvider, WorkDetailProvider, ContentStructureProvider {
    enum class Operation { CATALOG, SEARCH, DETAIL, STRUCTURE }
    override val descriptor = ProviderDescriptor(
        id = ProviderId(providerId),
        displayName = displayName,
        capabilities = setOf(
            ProviderCapability.CATALOG, ProviderCapability.SEARCH,
            ProviderCapability.WORK_DETAIL, ProviderCapability.CONTENT_STRUCTURE,
        ),
        supportedTypes = supportedTypes,
    )
    private val worksById = works.associateBy { it.summary.id }
    init { require(worksById.size == works.size) { "Mock work IDs must be unique." } }
    override suspend fun catalog(request: PageRequest): Page<WorkSummary> {
        failIfConfigured(Operation.CATALOG)
        return worksById.values.map { it.summary }.filter { request.type == null || it.type == request.type }.paginate(request)
    }
    override suspend fun search(query: String, request: PageRequest): Page<WorkSummary> {
        failIfConfigured(Operation.SEARCH)
        val q = query.trim()
        if (q.isEmpty()) return Page(emptyList())
        return worksById.values.filter { work ->
            work.summary.title.contains(q, true) || work.summary.authors.any { it.contains(q, true) } ||
                work.tags.any { it.contains(q, true) } || work.description.contains(q, true)
        }.map { it.summary }.filter { request.type == null || it.type == request.type }.paginate(request)
    }
    override suspend fun workDetail(contentId: ContentId): WorkDetail? { failIfConfigured(Operation.DETAIL); return worksById[contentId] }
    override suspend fun contentStructure(contentId: ContentId): ContentStructure? { failIfConfigured(Operation.STRUCTURE); return worksById[contentId]?.structure }
    private fun <T> List<T>.paginate(request: PageRequest): Page<T> {
        val offset = request.cursor?.let { it.toIntOrNull() ?: throw ProviderException(ProviderException.Reason.INVALID_DATA, "Mock cursor is invalid: $it") } ?: 0
        if (offset !in 0..size) throw ProviderException(ProviderException.Reason.INVALID_DATA, "Mock cursor is outside the fixture range: $offset")
        val end = minOf(offset + request.limit, size)
        return Page(subList(offset, end), if (end < size) end.toString() else null)
    }
    private fun failIfConfigured(operation: Operation) {
        val reason = failures[operation] ?: return
        throw ProviderException(reason, "Configured MockProvider failure for $operation: $reason")
    }
}
