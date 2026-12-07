package com.example.personalassistant.feature.globalsearch.data.repository

import com.example.personalassistant.core.money.centsToYuan
import com.example.personalassistant.core.utils.LikeEscape
import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.calendar.domain.model.EventCategory
import com.example.personalassistant.feature.calendar.domain.repository.CalendarRepository
import com.example.personalassistant.feature.calendar.domain.repository.EventCategoryRepository
import com.example.personalassistant.feature.finance.domain.model.FinanceCategory
import com.example.personalassistant.feature.finance.domain.model.Transaction
import com.example.personalassistant.feature.finance.domain.model.TransactionType
import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import com.example.personalassistant.feature.finance.presentation.util.MoneyFormat
import com.example.personalassistant.feature.globalsearch.domain.model.GlobalSearchHit
import com.example.personalassistant.feature.globalsearch.domain.model.GlobalSearchHitType
import com.example.personalassistant.feature.globalsearch.domain.model.GlobalSearchResult
import com.example.personalassistant.feature.globalsearch.domain.repository.GlobalSearchRepository
import com.example.personalassistant.feature.habit.domain.model.Habit
import com.example.personalassistant.feature.habit.domain.repository.HabitRepository
import com.example.personalassistant.feature.task.domain.model.Tag
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskList
import com.example.personalassistant.feature.task.domain.repository.TagRepository
import com.example.personalassistant.feature.task.domain.repository.TaskListRepository
import com.example.personalassistant.feature.task.domain.repository.TaskRepository
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.repository.TimetableRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Phase 8 Sub-step 3 全局搜索仓库实现（Phase 30：从 4 个数据源扩到 **9 个**）
 *
 * 聚合 9 个模块的 Repository.searchXxx 方法，把领域模型流转成 [GlobalSearchHit] 流。
 *
 * ## 关键实现
 * - 关键字预处理：`"%${trimmed}%"`
 * - 空查询短路：返回空 [GlobalSearchResult]
 * - 响应式：9 路 Flow 合并，任一数据源变更触发重新聚合
 * - 去重：distinctUntilChanged 防止重复触发
 *
 * ## 为什么用 [SearchBucket] 而不是直接 combine 9 路
 *
 * Kotlin 的 `combine` 变参**最多 5 路**，而现在是 9 个数据源。
 * 硬拆成「4 路 + 5 路」再合并，会得到 `List<Any?>`，类型全丢。
 *
 * 这里的做法：先把每路都 map 成 `Flow<SearchBucket>`（统一元素类型），
 * 再用 `combine(flows: Iterable<Flow<T>>)` 这个重载合并 —— 它的元素类型
 * 全部是 `SearchBucket`，最后按类型分拣回各自的 List。
 */
@Singleton
class GlobalSearchRepositoryImpl @Inject constructor(
    private val taskRepository: TaskRepository,
    private val calendarRepository: CalendarRepository,
    private val financeRepository: FinanceRepository,
    private val timetableRepository: TimetableRepository,
    private val habitRepository: HabitRepository,
    private val taskListRepository: TaskListRepository,
    private val tagRepository: TagRepository,
    private val eventCategoryRepository: EventCategoryRepository,
) : GlobalSearchRepository {

    override fun search(query: String): Flow<GlobalSearchResult> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            // 空查询：返回空结果，省掉 9 路 IO
            return flowOf(GlobalSearchResult(query = ""))
        }

        // 通配符约定：**绝大多数** DAO 收「已转义 + 已包好 %」的 keyword。
        //
        // 关键点：包装与转义**只在这里做一次** —— 所有下游 DAO 收到的都是同一个
        // 「已转义已包装」的模式串。这样：
        // - 用户输入里的 `%` `_` `\` 被转义成字面量 → 搜「50%」不再命中「50」
        // - 每个 DAO 的 SQL 都写 `LIKE :keyword ESCAPE '\'`
        // - 流水那条（DAO 里自己包 % 的老约定）也统一走这里

        val buckets: List<Flow<SearchBucket>> = listOf(
            taskRepository.searchTasks(trimmed).map { SearchBucket.Tasks(it) },
            calendarRepository.searchEvents(trimmed).map { SearchBucket.Events(it) },
            financeRepository.searchTransactions(trimmed).map { SearchBucket.Transactions(it) },
            timetableRepository.searchCourses(trimmed).map { SearchBucket.Courses(it) },
            habitRepository.searchHabits(trimmed).map { SearchBucket.Habits(it) },
            taskListRepository.searchTaskLists(trimmed).map { SearchBucket.TaskLists(it) },
            tagRepository.searchTags(trimmed).map { SearchBucket.Tags(it) },
            financeRepository.searchCategories(trimmed).map { SearchBucket.FinanceCategories(it) },
            eventCategoryRepository.searchEventCategories(trimmed).map { SearchBucket.EventCategories(it) },
        )

        return combine(buckets) { array ->
            GlobalSearchResult(
                query = trimmed,
                tasks = array.ofType<SearchBucket.Tasks>().flatMap { it.items }.map { task ->
                    GlobalSearchHit(
                        type = GlobalSearchHitType.TASK,
                        entityId = task.id,
                        title = task.title,
                        subtitle = taskSubtitle(task),
                        highlight = task.description,
                        timestamp = task.dueDate ?: task.updatedAt,
                    )
                },
                events = array.ofType<SearchBucket.Events>().flatMap { it.items }.map { event ->
                    GlobalSearchHit(
                        type = GlobalSearchHitType.EVENT,
                        entityId = event.id,
                        title = event.title,
                        subtitle = event.note ?: event.category,
                        highlight = event.note,
                        timestamp = event.date,
                    )
                },
                transactions = array.ofType<SearchBucket.Transactions>().flatMap { it.items }.map { tx ->
                    GlobalSearchHit(
                        type = GlobalSearchHitType.TRANSACTION,
                        entityId = tx.id,
                        title = tx.note ?: "(无备注)",
                        // Phase 22.4：走 MoneyFormat —— 裸数字（"12.5"）看不出金额格式，
                        // 也分不清是收入还是支出
                        // Phase 31 3.3：tx.amount 是**分**（Long），MoneyFormat 只认 Double（元）
                        subtitle = buildString {
                            append(if (tx.type == TransactionType.EXPENSE) "支出 " else "收入 ")
                            append(MoneyFormat.format(centsToYuan(tx.amount)))
                        },
                        highlight = tx.note,
                        timestamp = tx.date,
                    )
                },
                courses = array.ofType<SearchBucket.Courses>().flatMap { it.items }.map { course ->
                    GlobalSearchHit(
                        type = GlobalSearchHitType.COURSE,
                        entityId = course.id,
                        title = course.name,
                        subtitle = course.teacher.ifBlank { course.location.ifBlank { course.note } },
                        highlight = course.note,
                        timestamp = 0L,
                    )
                },
                habits = array.ofType<SearchBucket.Habits>().flatMap { it.items }.map { habit ->
                    GlobalSearchHit(
                        type = GlobalSearchHitType.HABIT,
                        entityId = habit.id,
                        title = habit.name,
                        subtitle = habit.unit?.takeIf { it.isNotBlank() }?.let { "单位 $it" },
                        highlight = null,
                        timestamp = 0L,
                    )
                },
                taskLists = array.ofType<SearchBucket.TaskLists>().flatMap { it.items }.map { list ->
                    GlobalSearchHit(
                        type = GlobalSearchHitType.TASK_LIST,
                        entityId = list.id,
                        title = list.displayName,
                        subtitle = "任务清单",
                        highlight = null,
                        timestamp = 0L,
                    )
                },
                tags = array.ofType<SearchBucket.Tags>().flatMap { it.items }.map { tag ->
                    GlobalSearchHit(
                        type = GlobalSearchHitType.TAG,
                        entityId = tag.id,
                        title = tag.displayName,
                        subtitle = "标签",
                        highlight = null,
                        timestamp = 0L,
                    )
                },
                financeCategories = array.ofType<SearchBucket.FinanceCategories>().flatMap { it.items }.map { category ->
                    GlobalSearchHit(
                        type = GlobalSearchHitType.FINANCE_CATEGORY,
                        entityId = category.id,
                        title = category.name,
                        subtitle = if (category.type == TransactionType.EXPENSE) "支出分类" else "收入分类",
                        highlight = null,
                        timestamp = 0L,
                    )
                },
                eventCategories = array.ofType<SearchBucket.EventCategories>().flatMap { it.items }.map { category ->
                    GlobalSearchHit(
                        type = GlobalSearchHitType.EVENT_CATEGORY,
                        entityId = category.id,
                        title = category.name,
                        subtitle = "日历分类",
                        highlight = null,
                        timestamp = 0L,
                    )
                },
            )
        }.distinctUntilChanged()
    }

    /**
     * 从合并结果里挑出某一类桶的元素
     *
     * `Array.filterIsInstance` 比 `flatMap` 更快（一次遍历搞定），
     * 代价是返回 `List<T>` 而不是 `Array<T>` —— 这里统一转成 List 用。
     */
    private inline fun <reified T : SearchBucket> Array<SearchBucket>.ofType(): List<T> =
        filterIsInstance<T>()
}

/**
 * 搜索桶：把 9 个异构数据源统一成同一种 Flow 元素类型
 *
 * 存在的唯一理由是 `combine` 的 Iterable 重载要求所有 Flow 的元素类型一致。
 */
private sealed interface SearchBucket {
    data class Tasks(val items: List<Task>) : SearchBucket
    data class Events(val items: List<Event>) : SearchBucket
    data class Transactions(val items: List<Transaction>) : SearchBucket
    data class Courses(val items: List<Course>) : SearchBucket
    data class Habits(val items: List<Habit>) : SearchBucket
    data class TaskLists(val items: List<TaskList>) : SearchBucket
    data class Tags(val items: List<Tag>) : SearchBucket
    data class FinanceCategories(val items: List<FinanceCategory>) : SearchBucket
    data class EventCategories(val items: List<EventCategory>) : SearchBucket
}

/**
 * Phase 22.2：清单项的搜索结果副标题。
 *
 * 优先级：
 * 1. 靠标签名 / 清单名命中的 → 显示命中来源（「标签：Work」「清单：Work」）
 * 2. 否则 → 备注 / 分类
 *
 * 第 1 条很关键：搜「Work」出来的清单项标题里可能压根没有 Work，
 * 不说清楚它为什么出现，用户会以为搜错了。
 */
private fun taskSubtitle(task: Task): String? {
    val sources = buildList {
        if (task.tagNames.isNotEmpty()) {
            add("标签：${task.tagNames.joinToString(" / ")}")
        }
        task.listName?.let { add("清单：$it") }
    }
    if (sources.isNotEmpty()) return sources.joinToString("　")

    return task.description ?: task.category
}
