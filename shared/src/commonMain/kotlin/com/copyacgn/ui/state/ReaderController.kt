package com.copyacgn.ui.state

import com.copyacgn.domain.model.ChapterId
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.MangaChapterContent
import com.copyacgn.domain.model.NovelVolumeContent
import com.copyacgn.domain.model.ProgressPayload
import com.copyacgn.domain.model.ProviderId
import com.copyacgn.domain.model.ReaderPreferences
import com.copyacgn.domain.model.ReadingProgress
import com.copyacgn.domain.model.VolumeId
import com.copyacgn.domain.repository.ProgressRepository
import com.copyacgn.domain.repository.ReaderPreferencesRepository
import com.copyacgn.domain.repository.ReadingContentRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

data class ReaderSessionState(
    val requestedSectionId: String? = null,
    val isLoading: Boolean = true,
    val mangaChapter: MangaChapterContent? = null,
    val novelVolume: NovelVolumeContent? = null,
    val progress: ReadingProgress? = null,
    val errorMessage: String? = null,
    val progressSaveError: String? = null,
)

/** One route-scoped reader session. It captures the selected provider to avoid source drift mid-read. */
class ReaderController(
    parentScope: CoroutineScope,
    private val providerId: ProviderId,
    private val contentId: ContentId,
    private val contentRepository: ReadingContentRepository,
    private val progressRepository: ProgressRepository,
    private val preferencesRepository: ReaderPreferencesRepository,
) {
    private val persistenceScope = parentScope
    private val sessionJob = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + sessionJob)
    private val mutableState = MutableStateFlow(ReaderSessionState())
    val state: StateFlow<ReaderSessionState> = mutableState.asStateFlow()
    val preferences: StateFlow<ReaderPreferences> = preferencesRepository.preferences

    private var requestGeneration = 0L
    private var lastProgressTimestamp = 0L
    private val progressTimestampMutex = Mutex()
    private var loadJob: Job? = null

    fun openMangaChapter(chapterId: String) {
        val id = ChapterId(chapterId)
        val generation = ++requestGeneration
        loadJob?.cancel()
        loadJob = scope.launch {
            mutableState.update {
                it.copy(
                    requestedSectionId = id.value,
                    isLoading = true,
                    mangaChapter = null,
                    novelVolume = null,
                    errorMessage = null,
                    progressSaveError = null,
                )
            }
            try {
                val content = contentRepository.mangaChapter(providerId, contentId, id)
                val progress = progressRepository.get(contentId)
                if (generation == requestGeneration) {
                    mutableState.value = ReaderSessionState(
                        requestedSectionId = id.value,
                        isLoading = false,
                        mangaChapter = content,
                        progress = progress,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (generation == requestGeneration) {
                    mutableState.update {
                        it.copy(
                            requestedSectionId = id.value,
                            isLoading = false,
                            errorMessage = error.message?.takeIf(String::isNotBlank) ?: "漫画章节加载失败",
                        )
                    }
                }
            }
        }
    }

    fun openNovelVolume(volumeId: String) {
        val id = VolumeId(volumeId)
        val generation = ++requestGeneration
        loadJob?.cancel()
        loadJob = scope.launch {
            mutableState.update {
                it.copy(
                    requestedSectionId = id.value,
                    isLoading = true,
                    mangaChapter = null,
                    novelVolume = null,
                    errorMessage = null,
                    progressSaveError = null,
                )
            }
            try {
                val content = contentRepository.novelVolume(providerId, contentId, id)
                val progress = progressRepository.get(contentId)
                if (generation == requestGeneration) {
                    mutableState.value = ReaderSessionState(
                        requestedSectionId = id.value,
                        isLoading = false,
                        novelVolume = content,
                        progress = progress,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (generation == requestGeneration) {
                    mutableState.update {
                        it.copy(
                            requestedSectionId = id.value,
                            isLoading = false,
                            errorMessage = error.message?.takeIf(String::isNotBlank) ?: "轻小说卷加载失败",
                        )
                    }
                }
            }
        }
    }

    fun saveProgress(payload: ProgressPayload) {
        // Validate against the section that is active at call time. Chapter/volume navigation may
        // begin immediately afterwards, but must not invalidate this final position snapshot.
        val activeState = mutableState.value
        val belongsToActiveSection = when (payload) {
            is ProgressPayload.Manga -> activeState.mangaChapter?.chapterId == payload.chapterId
            is ProgressPayload.Novel -> activeState.novelVolume?.volumeId?.let { activeVolumeId ->
                payload.volumeId == activeVolumeId ||
                    (payload.volumeId == null && payload.chapterId.value == "volume-${activeVolumeId.value}")
            } == true
            is ProgressPayload.Anime -> false
        }
        if (!belongsToActiveSection) return

        // Persistence belongs to the application scope so route disposal cannot cancel a write
        // that was already requested by the reader UI.
        persistenceScope.launch {
            try {
                val progress = ReadingProgress(
                    contentId = contentId,
                    updatedAtEpochMs = nextProgressTimestamp(),
                    payload = payload,
                )
                val accepted = progressRepository.save(progress)
                val stored = if (accepted) progress else progressRepository.get(contentId)
                mutableState.update { it.copy(progress = stored, progressSaveError = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                mutableState.update {
                    it.copy(progressSaveError = error.message?.takeIf(String::isNotBlank) ?: "阅读进度保存失败")
                }
            }
        }
    }

    fun updatePreferences(transform: (ReaderPreferences) -> ReaderPreferences) {
        persistenceScope.launch {
            runCatching { preferencesRepository.update(transform) }
                .onFailure { error ->
                    mutableState.update {
                        it.copy(progressSaveError = error.message?.takeIf(String::isNotBlank) ?: "阅读设置保存失败")
                    }
                }
        }
    }

    fun close() {
        requestGeneration++
        loadJob?.cancel()
        scope.cancel()
    }

    @OptIn(ExperimentalTime::class)
    private suspend fun nextProgressTimestamp(): Long = progressTimestampMutex.withLock {
        maxOf(Clock.System.now().toEpochMilliseconds(), lastProgressTimestamp + 1L)
            .also { lastProgressTimestamp = it }
    }
}
