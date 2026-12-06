package com.copyacgn.domain.repository

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ExternalContentKey
import com.copyacgn.domain.model.ExternalIdMapping

interface ContentMappingRepository {
    suspend fun findContentId(externalKey: ExternalContentKey): ContentId?

    suspend fun findMappings(contentId: ContentId): List<ExternalIdMapping>

    suspend fun link(mapping: ExternalIdMapping)

    suspend fun resolveOrCreate(
        externalKey: ExternalContentKey,
        contentIdFactory: () -> ContentId,
    ): ContentId
}
