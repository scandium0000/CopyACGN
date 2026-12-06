package com.copyacgn.domain.model

import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable

@Serializable
@JvmInline
value class ContentId(val value: String) {
    init {
        require(value.isNotBlank()) { "Content ID must not be blank." }
    }
}

@Serializable
@JvmInline
value class ProviderId(val value: String) {
    init {
        require(value.isNotBlank()) { "Provider ID must not be blank." }
    }
}

@Serializable
@JvmInline
value class ExternalContentId(val value: String) {
    init {
        require(value.isNotBlank()) { "External content ID must not be blank." }
    }
}

@Serializable
data class ExternalContentKey(
    val providerId: ProviderId,
    val externalId: ExternalContentId,
    val contentType: ContentType,
)

@Serializable
data class ExternalIdMapping(
    val contentId: ContentId,
    val externalKey: ExternalContentKey,
    val isPrimary: Boolean = false,
)
