package com.example.personalassistant.feature.task.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.personalassistant.feature.task.domain.repository.ReminderPreferencesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReminderPreferencesRepositoryImpl @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : ReminderPreferencesRepository {

    override fun observeRecentOffsets(): Flow<List<Int>> = dataStore.data.map { prefs ->
        prefs[KEY_RECENT_OFFSETS].orEmpty()
            .split(',')
            .mapNotNull(String::toIntOrNull)
            .filter { it in 0..MAX_OFFSET_MINUTES }
            .distinct()
            .take(MAX_RECENT)
    }

    override suspend fun recordRecentOffset(minutes: Int) {
        if (minutes !in 0..MAX_OFFSET_MINUTES) return
        dataStore.edit { prefs ->
            val current = prefs[KEY_RECENT_OFFSETS].orEmpty()
                .split(',')
                .mapNotNull(String::toIntOrNull)
                .filter { it in 0..MAX_OFFSET_MINUTES }
            prefs[KEY_RECENT_OFFSETS] = mergeRecentOffsets(current, minutes).joinToString(",")
        }
    }

    internal companion object {
        val KEY_RECENT_OFFSETS = stringPreferencesKey("task_recent_reminder_offsets")
        const val MAX_RECENT = 3
        const val MAX_OFFSET_MINUTES = 525_600

        fun mergeRecentOffsets(current: List<Int>, minutes: Int): List<Int> =
            (listOf(minutes) + current).distinct().take(MAX_RECENT)
    }
}
