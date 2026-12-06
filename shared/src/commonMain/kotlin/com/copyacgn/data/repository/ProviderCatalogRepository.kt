package com.copyacgn.data.repository

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkSummary
import com.copyacgn.domain.provider.CatalogProvider
import com.copyacgn.domain.provider.ContentStructureProvider
import com.copyacgn.domain.provider.FilterOptionsProvider
import com.copyacgn.domain.provider.Page
import com.copyacgn.domain.provider.PageRequest
import com.copyacgn.domain.provider.Provider
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderException
import com.copyacgn.domain.provider.ProviderFilterOptions
import com.copyacgn.domain.provider.ProviderRegistry
import com.copyacgn.domain.provider.SearchProvider
import com.copyacgn.domain.provider.WorkDetailProvider
import com.copyacgn.domain.repository.CatalogRepository

class ProviderCatalogRepository(private val registry: ProviderRegistry) : CatalogRepository {
    override suspend fun catalog(providerId: ProviderId, request: PageRequest): Page<WorkSummary> =
        requireProvider<CatalogProvider>(providerId, ProviderCapability.CATALOG).catalog(request)

    override suspend fun search(providerId: ProviderId, query: String, request: PageRequest): Page<WorkSummary> =
        requireProvider<SearchProvider>(providerId, ProviderCapability.SEARCH).search(query, request)

    override suspend fun workDetail(providerId: ProviderId, contentId: ContentId): WorkDetail =
        requireProvider<WorkDetailProvider>(providerId, ProviderCapability.WORK_DETAIL).workDetail(contentId)
            ?: throw notFound(contentId)

    override suspend fun contentStructure(providerId: ProviderId, contentId: ContentId): ContentStructure =
        requireProvider<ContentStructureProvider>(providerId, ProviderCapability.CONTENT_STRUCTURE)
            .contentStructure(contentId) ?: throw notFound(contentId)

    override suspend fun filterOptions(providerId: ProviderId, contentType: ContentType): ProviderFilterOptions? {
        val provider = registry.get(providerId)
        if (ProviderCapability.FILTER_OPTIONS !in provider.descriptor.capabilities || provider !is FilterOptionsProvider) return null
        if (!provider.descriptor.supports(contentType)) return null
        return provider.filterOptions(contentType)
    }

    private inline fun <reified T : Provider> requireProvider(providerId: ProviderId, capability: ProviderCapability): T {
        val provider = registry.get(providerId)
        if (capability !in provider.descriptor.capabilities || provider !is T) {
            throw ProviderException(ProviderException.Reason.UNSUPPORTED_CAPABILITY, "Provider ${providerId.value} does not support $capability.")
        }
        return provider
    }

    private fun notFound(contentId: ContentId) = ProviderException(
        ProviderException.Reason.NOT_FOUND, "Work was not found: ${contentId.value}",
    )
}
