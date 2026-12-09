package com.copyacgn.domain.provider

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.PlaybackRequest
import com.copyacgn.domain.model.PlaybackSource
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkSummary

enum class ProviderCapability {
    CATALOG, SEARCH, WORK_DETAIL, CONTENT_STRUCTURE, MANGA_PAGES, NOVEL_CONTENT,
    PLAYBACK, FILTER_OPTIONS, NETWORK_SETTINGS,
}

data class ProviderDescriptor(
    val id: ProviderId,
    val displayName: String,
    val capabilities: Set<ProviderCapability>,
    val supportedTypes: Set<ContentType> = ContentType.entries.toSet(),
) {
    init {
        require(displayName.isNotBlank()) { "Provider display name must not be blank." }
        require(supportedTypes.isNotEmpty()) { "A provider must support at least one content type." }
    }

    fun supports(type: ContentType): Boolean = type in supportedTypes
}

interface Provider { val descriptor: ProviderDescriptor }

data class PageRequest(
    val limit: Int = 20,
    val cursor: String? = null,
    val type: ContentType? = null,
    val filters: CatalogFilter = CatalogFilter(),
) {
    init {
        require(limit in 1..100) { "Page limit must be between 1 and 100." }
        require(cursor == null || cursor.isNotBlank()) { "Page cursor must not be blank." }
    }
}

data class Page<out T>(val items: List<T>, val nextCursor: String? = null)
interface CatalogProvider : Provider { suspend fun catalog(request: PageRequest = PageRequest()): Page<WorkSummary> }
interface SearchProvider : Provider { suspend fun search(query: String, request: PageRequest = PageRequest()): Page<WorkSummary> }
interface WorkDetailProvider : Provider { suspend fun workDetail(contentId: ContentId): WorkDetail? }
interface ContentStructureProvider : Provider { suspend fun contentStructure(contentId: ContentId): ContentStructure? }

/** Optional capability implemented only by anime sources with a verified playback resolver. */
interface PlaybackProvider : Provider {
    suspend fun resolvePlayback(request: PlaybackRequest): PlaybackSource
}

class ProviderException(
    val reason: Reason,
    message: String,
    cause: Throwable? = null,
    val allowEndpointFailover: Boolean = true,
) : Exception(message, cause) {
    enum class Reason { NOT_FOUND, INVALID_DATA, UNSUPPORTED_CAPABILITY, UNAVAILABLE, RATE_LIMITED, UNAUTHORIZED, FORBIDDEN }
}

class ProviderRegistry(providers: Iterable<Provider>) {
    private val providersById = providers.associateBy { it.descriptor.id }

    init {
        require(providersById.size == providers.toList().size) { "Provider IDs must be unique." }
    }

    fun get(providerId: ProviderId): Provider = providersById[providerId]
        ?: throw ProviderException(ProviderException.Reason.NOT_FOUND, "Provider is not registered: ${providerId.value}")

    fun descriptors(): List<ProviderDescriptor> = providersById.values.map { it.descriptor }.sortedBy { it.id.value }
}
