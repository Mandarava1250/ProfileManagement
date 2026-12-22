package com.example.personalassistant.feature.task.domain.repository

import kotlinx.coroutines.flow.Flow

/** 任务提醒的跨会话偏好：最近使用过的提前分钟数。 */
interface ReminderPreferencesRepository {
    fun observeRecentOffsets(): Flow<List<Int>>

    suspend fun recordRecentOffset(minutes: Int)
}
