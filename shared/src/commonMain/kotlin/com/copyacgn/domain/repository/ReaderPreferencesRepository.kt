package com.copyacgn.domain.repository

import com.copyacgn.domain.model.ReaderPreferences
import kotlinx.coroutines.flow.StateFlow

interface ReaderPreferencesRepository {
    val preferences: StateFlow<ReaderPreferences>

    suspend fun update(transform: (ReaderPreferences) -> ReaderPreferences)
}
