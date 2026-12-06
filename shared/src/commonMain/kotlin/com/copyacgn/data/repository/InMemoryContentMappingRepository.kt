package com.copyacgn.data.repository

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ExternalContentKey
import com.copyacgn.domain.model.ExternalIdMapping
import com.copyacgn.domain.repository.ContentMappingRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class InMemoryContentMappingRepository : ContentMappingRepository {
    private val mutex = Mutex()
    private val mappings = mutableMapOf<ExternalContentKey, ExternalIdMapping>()

    override suspend fun findContentId(externalKey: ExternalContentKey): ContentId? =
        mutex.withLock { mappings[externalKey]?.contentId }

    override suspend fun findMappings(contentId: ContentId): List<ExternalIdMapping> =
        mutex.withLock {
            mappings.values
                .filter { it.contentId == contentId }
                .sortedWith(
                    compareByDescending<ExternalIdMapping> { it.isPrimary }
                        .thenBy { it.externalKey.providerId.value }
                        .thenBy { it.externalKey.externalId.value },
                )
        }

    override suspend fun link(mapping: ExternalIdMapping) {
        mutex.withLock {
            val existing = mappings[mapping.externalKey]
            require(existing == null || existing.contentId == mapping.contentId) {
                "An external content key cannot be linked to multiple internal IDs."
            }
            if (mapping.isPrimary) {
                val demoted = mappings.values
                    .filter { it.contentId == mapping.contentId && it.externalKey != mapping.externalKey }
                    .map { it.copy(isPrimary = false) }
                demoted.forEach { mappings[it.externalKey] = it }
            }
            mappings[mapping.externalKey] = mapping
        }
    }

    override suspend fun resolveOrCreate(
        externalKey: ExternalContentKey,
        contentIdFactory: () -> ContentId,
    ): ContentId = mutex.withLock {
        mappings[externalKey]?.contentId?.let { return@withLock it }
        val contentId = contentIdFactory()
        mappings[externalKey] = ExternalIdMapping(contentId, externalKey, isPrimary = true)
        contentId
    }
}
