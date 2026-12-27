package com.example.personalassistant.feature.calendar.domain.usecase

import com.example.personalassistant.feature.calendar.domain.repository.CalendarRepository
import com.example.personalassistant.feature.task.domain.model.Task
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/** 周视图顶部「无日期任务」的数据入口。 */
class ObserveUndatedTasksUseCase @Inject constructor(
    private val repository: CalendarRepository,
) {
    operator fun invoke(): Flow<List<Task>> = repository.observeUndatedTasks()
}
