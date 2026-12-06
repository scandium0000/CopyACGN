package com.copyacgn.data.provider

import com.copyacgn.domain.model.Chapter
import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ContentStructure
import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.Episode
import com.copyacgn.domain.model.EpisodeId
import com.copyacgn.domain.model.Season
import com.copyacgn.domain.model.SeasonId
import com.copyacgn.domain.model.Volume
import com.copyacgn.domain.model.VolumeId
import com.copyacgn.domain.model.WorkDetail
import com.copyacgn.domain.model.WorkStatus
import com.copyacgn.domain.model.WorkSummary

/** Deterministic offline data used by development builds and contract tests. */
object MockCatalogFixture {
    val manga = WorkDetail(
        summary = WorkSummary(
            id = ContentId("work-manga-star-library"),
            type = ContentType.MANGA,
            title = "Star Library",
            authors = listOf("CopyACGN Fixtures"),
            coverUrl = "https://fixtures.invalid/covers/star-library.png",
        ),
        description = "A manga fixture used to verify catalog, detail, and chapter navigation.",
        tags = listOf("Fantasy", "School"),
        status = WorkStatus.ONGOING,
        structure = ContentStructure.Manga(
            chapters = listOf(
                Chapter(ChapterId("manga-chapter-1"), "The First Star", number = 1),
                Chapter(ChapterId("manga-chapter-2"), "A Book Without Words", number = 2),
                Chapter(ChapterId("manga-chapter-3"), "The Night Visitor", number = 3),
            ),
        ),
    )

    val lightNovel = WorkDetail(
        summary = WorkSummary(
            id = ContentId("work-novel-moonlit-index"),
            type = ContentType.LIGHT_NOVEL,
            title = "Moonlit Index",
            authors = listOf("CopyACGN Fixtures"),
            coverUrl = "https://fixtures.invalid/covers/moonlit-index.png",
        ),
        description = "A light-novel fixture with stable volume, chapter, and content anchors.",
        tags = listOf("Mystery", "Fantasy"),
        status = WorkStatus.ONGOING,
        structure = ContentStructure.LightNovel(
            volumes = listOf(Volume(VolumeId("novel-volume-1"), "Volume One", number = 1)),
            chapters = listOf(
                Chapter(
                    ChapterId("novel-chapter-1"),
                    "Prologue",
                    volumeId = VolumeId("novel-volume-1"),
                    number = 0,
                ),
                Chapter(
                    ChapterId("novel-chapter-2"),
                    "The Missing Page",
                    volumeId = VolumeId("novel-volume-1"),
                    number = 1,
                ),
            ),
        ),
    )

    val anime = WorkDetail(
        summary = WorkSummary(
            id = ContentId("work-anime-sky-atlas"),
            type = ContentType.ANIME,
            title = "Sky Atlas",
            authors = listOf("CopyACGN Fixtures"),
            coverUrl = "https://fixtures.invalid/covers/sky-atlas.png",
        ),
        description = "An anime fixture demonstrating that catalog access does not imply playback.",
        tags = listOf("Adventure", "Science Fiction"),
        status = WorkStatus.COMPLETED,
        structure = ContentStructure.Anime(
            seasons = listOf(Season(SeasonId("anime-season-1"), "Season One", number = 1)),
            episodes = listOf(
                Episode(
                    EpisodeId("anime-episode-1"),
                    SeasonId("anime-season-1"),
                    "Departure",
                    number = 1,
                    durationMs = 1_440_000,
                ),
                Episode(
                    EpisodeId("anime-episode-2"),
                    SeasonId("anime-season-1"),
                    "Above the Clouds",
                    number = 2,
                    durationMs = 1_440_000,
                ),
            ),
        ),
    )

    val works: List<WorkDetail> = listOf(manga, lightNovel, anime)
}
