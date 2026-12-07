package com.copyacgn.data.provider.copymanga

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A selectable HTTPS origin in one CopyManga endpoint family. */
data class CopyMangaMirrorOption(
    val id: String,
    val label: String,
    val baseUrl: String,
)

/**
 * The default mirror inventory is split by protocol family. MAPI is used for
 * manga-oriented requests; API is used for novels and as the manga fallback.
 *
 * These are configuration candidates, not an uptime or rights guarantee.
 */
object CopyMangaMirrorCatalog {
    val mapiMirrors: List<CopyMangaMirrorOption> = listOf(
        CopyMangaMirrorOption("mapi-hotmangasd", "hotmangasd.com", "https://mapi.hotmangasd.com"),
        CopyMangaMirrorOption("mapi-fgjfghkkcenter", "fgjfghkkcenter.club", "https://mapi.fgjfghkkcenter.club"),
        CopyMangaMirrorOption("mapi-hotmangasf", "hotmangasf.com", "https://mapi.hotmangasf.com"),
        CopyMangaMirrorOption("mapi-fgjfghkk", "fgjfghkk.club", "https://mapi.fgjfghkk.club"),
        CopyMangaMirrorOption("mapi-elfgjfghkk", "elfgjfghkk.club", "https://mapi.elfgjfghkk.club"),
        CopyMangaMirrorOption("mapi-hotmangasg", "hotmangasg.com", "https://mapi.hotmangasg.com"),
    )

    val apiMirrors: List<CopyMangaMirrorOption> = listOf(
        CopyMangaMirrorOption("api-copy202601", "copy202601.com", "https://api.copy202601.com"),
        CopyMangaMirrorOption("api-copy2000", "copy2000.online", "https://api.copy2000.online"),
        CopyMangaMirrorOption("api-2026copy", "2026copy.com", "https://api.2026copy.com"),
        CopyMangaMirrorOption("api-mangacopy", "mangacopy.com", "https://api.mangacopy.com"),
        CopyMangaMirrorOption("api-copy-manga", "copy-manga.com", "https://api.copy-manga.com"),
    )

    const val DEFAULT_MAPI_MIRROR_ID = "mapi-hotmangasd"
    const val DEFAULT_API_MIRROR_ID = "api-copy202601"

    fun isValid(selection: CopyMangaMirrorSelection): Boolean =
        mapiMirrors.any { it.id == selection.mapiMirrorId } &&
            apiMirrors.any { it.id == selection.apiMirrorId }
}

/** The active first-choice node for each independent endpoint family. */
data class CopyMangaMirrorSelection(
    val mapiMirrorId: String = CopyMangaMirrorCatalog.DEFAULT_MAPI_MIRROR_ID,
    val apiMirrorId: String = CopyMangaMirrorCatalog.DEFAULT_API_MIRROR_ID,
)

/**
 * First-stage in-memory settings store. Persistence is intentionally deferred
 * until the project's shared settings persistence layer is introduced.
 */
class CopyMangaMirrorSettingsStore(
    initial: CopyMangaMirrorSelection = CopyMangaMirrorSelection(),
) {
    private val mutableState = MutableStateFlow(validate(initial))
    val state: StateFlow<CopyMangaMirrorSelection> = mutableState.asStateFlow()

    fun selectMangaMirror(mirrorId: String) {
        require(CopyMangaMirrorCatalog.mapiMirrors.any { it.id == mirrorId }) {
            "Unknown CopyManga MAPI mirror: $mirrorId"
        }
        mutableState.value = mutableState.value.copy(mapiMirrorId = mirrorId)
    }

    fun selectApiMirror(mirrorId: String) {
        require(CopyMangaMirrorCatalog.apiMirrors.any { it.id == mirrorId }) {
            "Unknown CopyManga API mirror: $mirrorId"
        }
        mutableState.value = mutableState.value.copy(apiMirrorId = mirrorId)
    }

    private fun validate(selection: CopyMangaMirrorSelection): CopyMangaMirrorSelection {
        require(CopyMangaMirrorCatalog.isValid(selection)) {
            "CopyManga mirror selection must reference registered MAPI and API endpoints."
        }
        return selection
    }
}
