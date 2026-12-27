package com.example.personalassistant.feature.calendar.data.repository

import com.example.personalassistant.core.utils.LikeEscape
import com.example.personalassistant.feature.calendar.domain.model.DayDetail
import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.calendar.domain.model.MonthSummary
import com.example.personalassistant.feature.calendar.domain.recurrence.RecurrenceRule
import com.example.personalassistant.feature.calendar.domain.repository.CalendarRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * Phase 7c：单元测试用的内存版 [CalendarRepository]（含 Sub-step 2 联动方法的占位实现）
 *
 * ## 设计动机
 * - UseCase 测试要快、要不依赖 Room
 * - 用 MutableStateFlow 模拟 Room 的响应式行为
 * - **联动方法**（observeDayDetail / observeMonthSummary）提供最简单的占位实现：
 *   返回空 DayDetail / 空 Map，让 UseCase 测试关注事件流本身的语义
 *
 * ## 约定
 * - 所有 suspend 写操作同步更新内存 + 触发 flow 重新发射
 * - id 自增（nextId 从 1 开始）
 */
class FakeCalendarRepository : CalendarRepository {

    private val eventsState = MutableStateFlow<List<Event>>(emptyList())
    private var nextId = 1L

    /** 调试用：观察 addEvent 次数 */
    var addCount: Int = 0
        private set
    var deleteCount: Int = 0
        private set
    var updateCount: Int = 0
        private set

    // ===== 单日 / 区间查询 =====

    override fun observeEventsByDate(date: Long): Flow<List<Event>> =
        eventsState.map { list -> list.filter { it.date == date } }

    override fun observeEventsByMonthRange(monthStart: Long, monthEnd: Long): Flow<List<Event>> =
        eventsState.map { list -> list.filter { it.date in monthStart until monthEnd } }

    override fun observeUpcoming(today: Long, futureEnd: Long): Flow<List<Event>> =
        eventsState.map { list -> list.filter { it.date in today until futureEnd } }

    override fun observeEventById(id: Long): Flow<Event?> =
        eventsState.map { list -> list.firstOrNull { it.id == id } }

    override suspend fun getEventById(id: Long): Event? =
        eventsState.value.firstOrNull { it.id == id }

    // Phase 31：重建事件提醒（见 RebuildEventRemindersUseCase）
    //
    // 与真 DAO 同口径：只取「设了提醒」且「带时刻」的事件。
    override suspend fun getEventsWithReminders(): List<Event> =
        eventsState.value.filter { it.reminder != null && it.startTime != null }

    // ===== 增删改 =====

    override suspend fun addEvent(event: Event): Long {
        val id = nextId++
        addCount++
        eventsState.value = eventsState.value + event.copy(
            id = id,
            createdAt = event.createdAt,
            updatedAt = System.currentTimeMillis(),
        )
        return id
    }

    override suspend fun updateEvent(event: Event) {
        if (event.id <= 0L) return
        updateCount++
        eventsState.value = eventsState.value.map {
            if (it.id == event.id) event.copy(updatedAt = System.currentTimeMillis()) else it
        }
    }

    override suspend fun deleteEvent(id: Long) {
        deleteCount++
        eventsState.value = eventsState.value.filter { it.id != id }
    }

    override suspend fun deleteEventsBefore(date: Long) {
        eventsState.value = eventsState.value.filter { it.date >= date }
    }

    // ===== Phase 30 P6.4：课程 → 日历事件 =====

    override suspend fun addEvents(events: List<Event>): List<Long> {
        val ids = events.map { event ->
            val id = nextId++
            addCount++
            eventsState.value = eventsState.value + event.copy(
                id = id,
                updatedAt = System.currentTimeMillis(),
            )
            id
        }
        return ids
    }

    override suspend fun findEventsByCourse(courseId: Long): List<Event> =
        eventsState.value.filter { it.linkedCourseId == courseId }

    override suspend fun deleteEventsByCourse(courseId: Long): Int {
        val before = eventsState.value.size
        eventsState.value = eventsState.value.filter { it.linkedCourseId != courseId }
        return before - eventsState.value.size
    }

    override suspend fun replaceEventsByCourse(
        courseId: Long,
        events: List<Event>,
    ): List<Long> {
        eventsState.value = eventsState.value.filter { it.linkedCourseId != courseId }
        return addEvents(events)
    }

    // ===== 联动聚合（Sub-step 2） — 占位实现 =====

    /**
     * Phase 8 Sub-step 9 Step 4.2：测试用 —— 让 [observeDayDetail] 返回指定 weekNumber。
     *
     * - null = 默认占位（不返回 weekNumber）
     * - 1..N = 让 DayDetail.weekNumber = N，触发 VM 的 saved conflicts 计算路径
     */
    var weekNumberForTest: Int? = null

    override fun observeDayDetail(date: Long): Flow<DayDetail> =
        eventsState.map { _ ->
            DayDetail(
                date = date,
                dayOfWeek = 1,
                events = eventsState.value.filter { it.date == date },
                tasks = emptyList(),
                courses = emptyList(),
                weekNumber = weekNumberForTest,
            )
        }

    override fun observeUndatedTasks(): Flow<List<com.example.personalassistant.feature.task.domain.model.Task>> =
        eventsState.map { emptyList() }

    override fun observeMonthSummary(monthStart: Long, monthEnd: Long, today: Long): Flow<MonthSummary> =
        eventsState.map { _ -> emptyMap() }

    // ===== Phase 8 Sub-step 3 全局搜索 =====

    /**
     * Phase 8 Sub-step 3：测试用搜索实现。
     *
     * - :keyword 形如 `%xxx%`，去掉首尾 `%` 后在 title / note / category 三字段子串匹配
     * - 区分大小写
     */
    override fun searchEvents(keyword: String): Flow<List<Event>> =
        eventsState.map { list ->
            val needle = LikeEscape.contains(keyword)
            list.filter { event ->
                LikeEscape.matches(needle, event.title) ||
                    (LikeEscape.matches(needle, event.note ?: "") == true) ||
                    (LikeEscape.matches(needle, event.category ?: "") == true)
            }
        }

    // ===== Phase 20.1：清单项时间段 =====

    /**
     * 测试用：记录最后一次写入的时间段
     */
    var lastTaskTimeRange: Triple<Long, Long?, Long?>? = null
        private set

    override suspend fun setTaskTimeRange(taskId: Long, startAt: Long?, endAt: Long?) {
        lastTaskTimeRange = Triple(taskId, startAt, endAt)
    }

    // ===== 测试辅助 helpers =====

    /** 直接注入一条带 id 的事件（跳过自增），便于测试 */
    suspend fun seedEvent(
        title: String = "测试事件",
        date: Long,
        isAllDay: Boolean = false,
        startTime: Long? = null,
        endTime: Long? = null,
        id: Long = 0L,
        /**
         * 锚点日期（Phase 31）。
         *
         * null = 与 [date] 相同（非重复事件）；
         * 传一个不同的值 = 模拟「重复事件的某一次 occurrence」（date 是 occurrence 日期，
         * anchorDate 是原事件的锚点）。
         */
        anchorDate: Long? = null,
        /** 重复规则（Phase 31） */
        recurrence: RecurrenceRule? = null,
    ): Long {
        val resolvedId = if (id > 0L) {
            id
        } else {
            nextId++
        }
        eventsState.value = eventsState.value + Event(
            id = resolvedId,
            title = title,
            date = date,
            isAllDay = isAllDay,
            startTime = startTime,
            endTime = endTime,
            anchorDate = anchorDate ?: date,
            recurrence = recurrence,
        )
        return resolvedId
    }

    /** 清空所有事件 */
    fun clear() {
        eventsState.value = emptyList()
    }
}
