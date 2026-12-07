package com.copyacgn.data.provider.anime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The active anime metadata provider. This is separate from CopyManga's MAPI/API mirror choice. */
data class AnimeSourceSelection(
    val sourceId: String = AnimeSourceCatalog.DEFAULT_SOURCE_ID,
)

/** In-memory source selector; only adapters registered by the app can be selected. */
class AnimeSourceSettingsStore(
    availableSourceIds: Set<String>,
    initial: AnimeSourceSelection = AnimeSourceSelection(),
) {
    val availableSourceIds: Set<String> = availableSourceIds.toSet()
    private val mutableState = MutableStateFlow(validate(initial))
    val state: StateFlow<AnimeSourceSelection> = mutableState.asStateFlow()

    init {
        require(this.availableSourceIds.isNotEmpty()) { "At least one anime source must be available." }
        require(AnimeSourceCatalog.DEFAULT_SOURCE_ID in this.availableSourceIds) {
            "The default anime source must be registered."
        }
    }

    fun selectSource(sourceId: String) {
        require(sourceId in availableSourceIds) { "Anime source is not registered: $sourceId" }
        mutableState.value = AnimeSourceSelection(sourceId)
    }

    private fun validate(selection: AnimeSourceSelection): AnimeSourceSelection {
        require(selection.sourceId in availableSourceIds) {
            "Anime source selection must reference a registered adapter."
        }
        return selection
    }
}
