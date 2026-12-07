package com.copyacgn.ui.state

import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.LibraryEntry
import com.copyacgn.domain.model.ReadingProgress
import com.copyacgn.domain.model.WorkSummary

internal data class LibraryItem(
    val entry: LibraryEntry,
    val work: WorkSummary,
    val progress: ReadingProgress?,
)

/**
 * Resolves shelf cards without depending on the first page of the active catalog.
 * A saved summary is authoritative; the catalog is only a fallback for older entries.
 */
internal fun resolveLibraryItems(
    library: List<LibraryEntry>,
    catalog: List<WorkSummary>,
    progress: Map<ContentId, ReadingProgress>,
    selectedType: ContentType?,
): List<LibraryItem> {
    val catalogById = catalog.associateBy { it.id }

    return library
        .sortedWith(
            compareByDescending<LibraryEntry> { it.pinned }
                .thenByDescending { it.addedAtEpochMs }
                .thenBy { it.contentId.value },
        )
        .mapNotNull { entry ->
            val work = entry.summary ?: catalogById[entry.contentId]
                ?: return@mapNotNull null

            if (selectedType != null && work.type != selectedType) {
                return@mapNotNull null
            }

            LibraryItem(
                entry = entry,
                work = work,
                progress = progress[entry.contentId],
            )
        }
}
