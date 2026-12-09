package com.copyacgn.data

import com.copyacgn.data.repository.SettingsReaderPreferencesRepository
import com.copyacgn.domain.model.MangaReadMode
import com.copyacgn.domain.model.NovelReadMode
import com.copyacgn.domain.model.ReaderPalette
import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest

class ReaderPreferencesRepositoryTest {
    @Test
    fun settingsSurviveRepositoryRecreation() = runTest {
        val settings = MapSettings(mutableMapOf())
        val first = SettingsReaderPreferencesRepository(settings)

        first.update {
            it.copy(
                mangaReadMode = MangaReadMode.PAGE_RIGHT_TO_LEFT,
                novelReadMode = NovelReadMode.SCROLL,
                novelFontSizeSp = 23f,
                novelLineHeightMultiplier = 1.9f,
                palette = ReaderPalette.WARM,
                useSerifFont = true,
                convertTraditionalToSimplified = true,
            )
        }

        val restored = SettingsReaderPreferencesRepository(settings).preferences.value
        assertEquals(MangaReadMode.PAGE_RIGHT_TO_LEFT, restored.mangaReadMode)
        assertEquals(NovelReadMode.SCROLL, restored.novelReadMode)
        assertEquals(23f, restored.novelFontSizeSp)
        assertEquals(1.9f, restored.novelLineHeightMultiplier)
        assertEquals(ReaderPalette.WARM, restored.palette)
        assertEquals(true, restored.useSerifFont)
        assertEquals(true, restored.convertTraditionalToSimplified)
    }

    @Test
    fun invalidTypographyCannotBeConstructed() {
        assertFailsWith<IllegalArgumentException> {
            com.copyacgn.domain.model.ReaderPreferences(novelFontSizeSp = 80f)
        }
        assertFailsWith<IllegalArgumentException> {
            com.copyacgn.domain.model.ReaderPreferences(novelLineHeightMultiplier = 0.5f)
        }
    }

    @Test
    fun globalTraditionalToSimplifiedIsEnabledByDefaultForFreshInstall() = runTest {
        val repository = SettingsReaderPreferencesRepository(MapSettings(mutableMapOf()))
        assertEquals(true, repository.preferences.value.convertTraditionalToSimplified)
    }

    @Test
    fun existingInstallIsMigratedToEnabledOnceAndCanLaterOptOut() = runTest {
        val settings = MapSettings(mutableMapOf())
        settings.putString(
            "copyacgn.reader.preferences.v1",
            """{"convertTraditionalToSimplified":false}""",
        )

        val upgraded = SettingsReaderPreferencesRepository(settings)
        assertEquals(true, upgraded.preferences.value.convertTraditionalToSimplified)

        upgraded.update { it.copy(convertTraditionalToSimplified = false) }
        val restored = SettingsReaderPreferencesRepository(settings)
        assertEquals(false, restored.preferences.value.convertTraditionalToSimplified)
    }

}
