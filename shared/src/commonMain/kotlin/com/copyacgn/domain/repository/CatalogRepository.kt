package com.copyacgn.domain.repository

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.Page
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.ProviderFilterOptions

interface CatalogRepository {
    suspend fun catalog(providerId: ProviderId, request: PageRequest = PageRequest()): Page<WorkSummary>
    suspend fun search(providerId: ProviderId, query: String, request: PageRequest = PageRequest()): Page<WorkSummary>
    suspend fun workDetail(providerId: ProviderId, contentId: ContentId): WorkDetail
    suspend fun contentStructure(providerId: ProviderId, contentId: ContentId): ContentStructure

    /** Providers without dynamic filters return null; the UI then hides filter controls. */
    suspend fun filterOptions(providerId: ProviderId, contentType: ContentType): ProviderFilterOptions? = null
}
