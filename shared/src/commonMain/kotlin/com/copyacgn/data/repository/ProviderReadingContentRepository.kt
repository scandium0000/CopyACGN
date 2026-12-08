package com.copyacgn.data.repository

import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.MangaChapterContent
import com.copyacgn.domain.model.NovelVolumeContent
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.VolumeId
import com.copyacgn.domain.provider.MangaContentProvider
import com.copyacgn.domain.provider.NovelContentProvider
import com.copyacgn.domain.provider.Provider
import com.copyacgn.domain.provider.ProviderCapability
import com.copyacgn.domain.provider.ProviderException
import com.copyacgn.domain.provider.ProviderRegistry
import com.copyacgn.domain.repository.ReadingContentRepository

class ProviderReadingContentRepository(
    private val registry: ProviderRegistry,
) : ReadingContentRepository {
    override suspend fun mangaChapter(
        providerId: ProviderId,
        contentId: ContentId,
        chapterId: ChapterId,
    ): MangaChapterContent = requireProvider<MangaContentProvider>(providerId, ProviderCapability.MANGA_PAGES)
        .mangaChapterContent(contentId, chapterId)
        ?: throw notFound("manga chapter", chapterId.value)

    override suspend fun novelVolume(
        providerId: ProviderId,
        contentId: ContentId,
        volumeId: VolumeId,
    ): NovelVolumeContent = requireProvider<NovelContentProvider>(providerId, ProviderCapability.NOVEL_CONTENT)
        .novelVolumeContent(contentId, volumeId)
        ?: throw notFound("novel volume", volumeId.value)

    private inline fun <reified T : Provider> requireProvider(
        providerId: ProviderId,
        capability: ProviderCapability,
    ): T {
        val provider = registry.get(providerId)
        if (capability !in provider.descriptor.capabilities || provider !is T) {
            throw ProviderException(
                ProviderException.Reason.UNSUPPORTED_CAPABILITY,
                "Provider ${providerId.value} does not support $capability.",
            )
        }
        return provider
    }

    private fun notFound(kind: String, id: String) = ProviderException(
        ProviderException.Reason.NOT_FOUND,
        "Readable $kind was not found: $id",
    )
}
