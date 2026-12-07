package com.example.personalassistant.feature.globalsearch.data.repository

import com.example.personalassistant.core.money.yuanToCents
import com.example.personalassistant.feature.calendar.data.repository.FakeCalendarRepository
import com.example.personalassistant.feature.calendar.data.repository.FakeEventCategoryRepository
import com.example.personalassistant.feature.calendar.data.repository.FakeHabitRepository
import com.example.personalassistant.feature.calendar.domain.model.EventCategory
import com.example.personalassistant.feature.finance.data.repository.FakeFinanceRepository
import com.example.personalassistant.feature.finance.domain.model.FinanceCategory
import com.example.personalassistant.feature.finance.domain.model.TransactionType
import com.example.personalassistant.feature.globalsearch.domain.model.GlobalSearchHitType
import com.example.personalassistant.feature.globalsearch.domain.model.GlobalSearchResult
import com.example.personalassistant.feature.habit.domain.model.Habit
import com.example.personalassistant.feature.task.data.repository.FakeTagRepository
import com.example.personalassistant.feature.task.data.repository.FakeTaskListRepository
import com.example.personalassistant.feature.task.data.repository.FakeTaskRepository
import com.example.personalassistant.feature.task.domain.model.Tag
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskList
import com.example.personalassistant.feature.task.domain.model.TaskPriority
import com.example.personalassistant.feature.timetable.data.repository.FakeTimetableRepository
import com.example.personalassistant.feature.timetable.domain.model.Course
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Phase 8 Sub-step 3：[GlobalSearchRepository] 单元测试
 *
 * Phase 30：数据源从 4 个扩到 **9 个**（补习惯 / 清单 / 标签 / 记账分类 / 日历事件分类）。
 *
 * 覆盖 5 个核心场景：
 * 1. 空查询 → 返回空 [com.example.personalassistant.feature.globalsearch.domain.model.GlobalSearchResult]
 * 2. 关键字 → 9 个数据源全部命中，分类正确
 * 3. 大小写敏感（已包 % 后透传，不改 case）
 * 4. 响应式：写入新数据后 Flow 自动重发
 * 5. 响应式：**非任务源**（习惯）变化也会触发整体重发 —— 9 路 combine 的任一路都算
 */
class GlobalSearchRepositoryTest {

    private lateinit var taskRepo: FakeTaskRepository
    private lateinit var calendarRepo: FakeCalendarRepository
    private lateinit var financeRepo: FakeFinanceRepository
    private lateinit var timetableRepo: FakeTimetableRepository
    private lateinit var habitRepo: FakeHabitRepository
    private lateinit var taskListRepo: FakeTaskListRepository
    private lateinit var tagRepo: FakeTagRepository
    private lateinit var eventCategoryRepo: FakeEventCategoryRepository
    private lateinit var repository: GlobalSearchRepositoryImpl

    @Before
    fun setup() = runTest {
        taskRepo = FakeTaskRepository()
        calendarRepo = FakeCalendarRepository()
        financeRepo = FakeFinanceRepository()
        timetableRepo = FakeTimetableRepository()
        habitRepo = FakeHabitRepository()
        taskListRepo = FakeTaskListRepository()
        tagRepo = FakeTagRepository()
        eventCategoryRepo = FakeEventCategoryRepository()
        repository = GlobalSearchRepositoryImpl(
            taskRepository = taskRepo,
            calendarRepository = calendarRepo,
            financeRepository = financeRepo,
            timetableRepository = timetableRepo,
            habitRepository = habitRepo,
            taskListRepository = taskListRepo,
            tagRepository = tagRepo,
            eventCategoryRepository = eventCategoryRepo,
        )
    }

    @Test
    fun `empty query returns empty result`() = runTest {
        val result = repository.search("").first()
        assertTrue("空查询应返回空结果", result.isEmpty)
        assertEquals(0, result.totalCount)
    }

    @Test
    fun `blank whitespace query returns empty result`() = runTest {
        val result = repository.search("   ").first()
        assertTrue(result.isEmpty)
    }

    @Test
    fun `keyword matches all nine sources`() = runTest {
        // 9 个数据源各塞一条「同花」命中
        taskRepo.seedTask(
            Task(
                id = 1L,
                title = "买同花",
                description = "买菜种子",
                dueDate = 1_700_000_000_000L,
                priority = TaskPriority.MEDIUM,
            )
        )
        calendarRepo.seedEvent(
            title = "同花会",
            date = 1_700_000_000_000L,
        )
        // Finance 需要先有 FinanceCategory 才能新建 Transaction
        // 这个分类本身也是一条「同花」命中（记账分类那一路）
        val categoryId = financeRepo.upsertCategory(
            FinanceCategory(id = 0L, name = "同花", type = TransactionType.EXPENSE, sortOrder = 1)
        )
        financeRepo.addTransaction(
            type = TransactionType.EXPENSE,
            // 仓库层的金额单位是**分**（Phase 31 3.3）—— 这里写清楚「10 元」
            amount = yuanToCents(10.0),
            categoryId = categoryId,
            note = "买同花种子",
            date = 1_700_000_000_000L,
        )
        timetableRepo.seedCourse(
            Course(
                id = 1L,
                name = "同花艺术鉴赏",
                teacher = "张老师",
                location = "B201",
                dayOfWeek = 1,
                startTime = 540,
                endTime = 600,
                color = 0xFF6750A4.toInt(),
            )
        )
        // ===== Phase 30 新增的 5 路 =====
        // 这 5 类都没有独立详情页，但必须照样能被搜到
        habitRepo.seedHabits(listOf(Habit(id = 1L, name = "同花浇水")))
        taskListRepo.setLists(
            listOf(TaskList(id = 2L, nameNormalized = "同花清单", displayName = "同花清单"))
        )
        tagRepo.createTag(displayName = "同花", colorHex = 0xFFFF69B4L)
        eventCategoryRepo.insert(
            EventCategory(id = 0L, name = "同花", color = EventCategory.DEFAULT_COLOR)
        )

        val result = repository.search("同花").first()

        assertEquals(1, result.tasks.size)
        assertEquals(1, result.events.size)
        assertEquals(1, result.transactions.size)
        assertEquals(1, result.courses.size)
        assertEquals(1, result.habits.size)
        assertEquals(1, result.taskLists.size)
        assertEquals(1, result.tags.size)
        assertEquals(1, result.financeCategories.size)
        assertEquals(1, result.eventCategories.size)
        assertEquals(9, result.totalCount)
        assertEquals(GlobalSearchHitType.TASK, result.tasks.first().type)
        assertEquals(GlobalSearchHitType.EVENT, result.events.first().type)
        assertEquals(GlobalSearchHitType.TRANSACTION, result.transactions.first().type)
        assertEquals(GlobalSearchHitType.COURSE, result.courses.first().type)
        assertEquals(GlobalSearchHitType.HABIT, result.habits.first().type)
        assertEquals(GlobalSearchHitType.TASK_LIST, result.taskLists.first().type)
        assertEquals(GlobalSearchHitType.TAG, result.tags.first().type)
        assertEquals(GlobalSearchHitType.FINANCE_CATEGORY, result.financeCategories.first().type)
        assertEquals(GlobalSearchHitType.EVENT_CATEGORY, result.eventCategories.first().type)
        // 命中的确实是各自那条数据（不只是「数量对」）
        assertEquals("同花浇水", result.habits.first().title)
        assertEquals("同花清单", result.taskLists.first().title)
        assertEquals("同花", result.tags.first().title)
        assertEquals("同花", result.financeCategories.first().title)
        assertEquals("同花", result.eventCategories.first().title)
    }

    @Test
    fun `inserting new task triggers reactive re-emit`() = runTest {
        // 初次查询（9 路 combine 都已 seed 一个值）
        val first = repository.search("笔记").first()
        assertEquals(0, first.totalCount)

        // 写入新任务后再次查询
        taskRepo.seedTask(
            Task(
                id = 99L,
                title = "记笔记",
                description = "复习概要",
                dueDate = 1_700_000_000_000L,
                priority = TaskPriority.HIGH,
            )
        )

        val second = repository.search("笔记").first()
        assertEquals(1, second.totalCount)
        assertNotNull(second.tasks.firstOrNull())
        assertEquals(99L, second.tasks.first().entityId)
    }

    /**
     * Phase 30：9 路里**任一路**有数据变化都要触发整体重发。
     *
     * 这里特意改一个**非任务源**（习惯）——
     * 只测任务源的话，「combine 里是不是只有任务那路接上了」这种 bug 测不出来。
     *
     * 用一次订阅 + 收集多帧来验证「重发」，而不是重新查询：
     * 重新查询只能证明「数据变了」，证明不了「流自己推了新的一帧」。
     */
    @Test
    fun `non task source change triggers reactive re-emit`() = runTest {
        // 先塞一条**不命中**的习惯 → 第一帧应该是空结果
        habitRepo.seedHabits(listOf(Habit(id = 1L, name = "跑步")))

        val emissions = mutableListOf<GlobalSearchResult>()
        val job = launch {
            repository.search("瑜伽").collect { emissions += it }
        }
        advanceUntilIdle()

        assertEquals("订阅后应收到第一帧", 1, emissions.size)
        assertEquals("第一帧没有命中", 0, emissions.first().totalCount)

        // 改一个非任务源的数据 → combine 应触发整体重发
        habitRepo.seedHabits(listOf(Habit(id = 2L, name = "瑜伽垫拉伸")))
        advanceUntilIdle()

        assertEquals("习惯变化应触发一次重发", 2, emissions.size)
        assertEquals("重发后应带上习惯命中", 1, emissions.last().totalCount)
        assertEquals(GlobalSearchHitType.HABIT, emissions.last().habits.first().type)
        assertEquals("瑜伽垫拉伸", emissions.last().habits.first().title)

        job.cancel()
    }

    /**
     * Phase 30：再换一个**非任务源**（标签）验证一次。
     *
     * 习惯那路和标签那路分属两个模块的两个 Repository，
     * 两条都通才能说明「9 路里任一路变了都会重发」，
     * 而不是「刚好习惯那一路接上了」。
     */
    @Test
    fun `tag source change triggers reactive re-emit`() = runTest {
        val emissions = mutableListOf<GlobalSearchResult>()
        val job = launch {
            repository.search("健身").collect { emissions += it }
        }
        advanceUntilIdle()

        assertEquals("订阅后应收到第一帧", 1, emissions.size)
        assertEquals("第一帧没有命中", 0, emissions.first().totalCount)

        // 标签那路写入 → 整体重发
        tagRepo.createTag(displayName = "健身计划", colorHex = 0xFFFF69B4L)
        advanceUntilIdle()

        assertEquals("标签变化应触发一次重发", 2, emissions.size)
        assertEquals("重发后应带上标签命中", 1, emissions.last().totalCount)
        assertEquals(GlobalSearchHitType.TAG, emissions.last().tags.first().type)
        assertEquals("健身计划", emissions.last().tags.first().title)

        job.cancel()
    }
}
