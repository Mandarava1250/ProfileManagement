package com.example.personalassistant.core.backup.snapshot

import androidx.room.withTransaction
import com.example.personalassistant.core.backup.diff.CurrentDbSnapshot
import com.example.personalassistant.core.database.AppDatabase
import com.example.personalassistant.core.holiday.data.HolidayDao
import com.example.personalassistant.feature.calendar.data.local.EventDao
import com.example.personalassistant.feature.finance.data.local.FinanceDao
import com.example.personalassistant.feature.profile.data.local.UserProfileDao
import com.example.personalassistant.feature.task.data.local.TagDao
import com.example.personalassistant.feature.task.data.local.TaskDao
import com.example.personalassistant.feature.task.data.local.TaskTagDao
import com.example.personalassistant.feature.timetable.data.local.CourseDao
import com.example.personalassistant.feature.timetable.data.local.SemesterDao
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Phase 8 Sub-step 4'（plan 8f'）：当前数据库全表快照 provider
 *
 * 一次性从所有 DAO 拉数据并打包成 [CurrentDbSnapshot] 给 [BackupDiffCalculator]。
 *
 * ## 为什么单文件 vs 在 BackupDiffCalculator 里注入全部 DAO
 * - 让 calculator 是**纯函数**（无 IO、无 DI）→ 易测、不需要 Robolectric
 * - 单测可以直接 `CurrentDbSnapshot(...)` 构造假数据，不依赖 Room
 * - 让 snapshot 收集保持单一职责：DAO 调用都在这里，便于审计
 *
 * ## 写入顺序对应 [BackupManifest.DEFAULT_TABLES]
 * 字段填充顺序：user_profiles → semesters → courses → course_sessions → course_records → tags
 * → task_lists → tasks → task_tag_cross_ref → events → event_categories → categories
 * → monthly_budgets → daily_pools → transactions → holidays → student_profile → habits
 * → habit_checkins → coin_pools → coin_pool_settlements。
 *
 * 注意：24 张表全部一次性读，不挑顺序（与导入写入顺序无关 —— 读阶段是只读快照，
 * 计算差异是纯内存操作；写入器才是 [BackupManifest.DEFAULT_TABLES] 顺序敏感）。
 *
 * Phase 16：新增 task_lists / event_categories / student_profile 三张表；
 * 删除 sub_tasks（子任务已并入 tasks）。三个新 DAO 一律从 [AppDatabase] 取
 * （TaskListDao 没有 Hilt provider，EventCategoryDao / StudentProfileDao 也没在本类注入，
 * 统一走 database.xxxDao()，避免与 DI 图重复绑定）。
 *
 * Phase 23：新增 habits / habit_checkins 两张表，同样走 database.xxxDao()。
 * 批次 C/D：新增 coin_pools / coin_pool_settlements 两张表，走 financeDao（与记账 4 表同一个 DAO）；
 * Phase 28 P2：新增 course_sessions，走 database.courseSessionDao()。
 * Phase 30：新增 course_records，走 database.courseRecordDao()。
 */
@Singleton
open class BackupCurrentSnapshotProvider @Inject constructor(
    private val database: AppDatabase,
    private val userProfileDao: UserProfileDao,
    private val semesterDao: SemesterDao,
    private val courseDao: CourseDao,
    private val tagDao: TagDao,
    private val taskDao: TaskDao,
    private val taskTagDao: TaskTagDao,
    private val eventDao: EventDao,
    private val financeDao: FinanceDao,
    private val holidayDao: HolidayDao,
) : BackupSnapshotProvider {

    /**
     * 拉取当前数据库全部 24 张表的全量快照。
     *
     * 必须在 IO 线程调用（包含 21 次 DB 读）；调用方负责选择协程上下文。
     *
     * Phase 9 A2：[BackupSnapshotProvider] 接口契约：`suspend fun snapshot(): CurrentDbSnapshot`。
     *
     * 实现标记 `override` —— 此处原本是 `open suspend fun snapshot()`（Phase 8 T3 改的），
     * 现在变接口方法；语义不变（仍是 suspend + IO）。
     *
     * ## ⚠️ Phase 31：整个快照跑在**一个事务**里
     *
     * 以前是 24 次彼此独立的查询 —— 两次查询之间完全可能有并发写入：
     * 用户在预览「恢复备份」的同时记了一笔账，那笔账就会落在
     * 「课程表查完之后、成绩表查之前」，于是快照**自相矛盾**：
     *
     * - `courses` 有 3 条、`course_records` 只有 2 条（第 3 条成绩是刚写进去的）
     * - `transactions` 里有这笔、`daily_pools` 里没有对应的池子
     *
     * 后果是**预览与实际导入对不上**：预览说「将覆盖 12 行」，导入时却覆盖了 13 行
     * （或者反过来）。用户看到的数字不可信，于是他不敢点确认。
     *
     * 修法：把 24 次查询包进**同一个事务**（[withTransaction]）。
     * 事务期间别的写事务拿不到写锁 → 24 次查询看到的是**同一个**一致性快照。
     *
     * （导出侧的 [com.example.personalassistant.core.backup.serializer.BackupSerializer]
     * 早就是这么做的 —— 导出与预览必须是同一个口径。）
     *
     * ## ⚠️ Phase 31：读失败必须**抛出**，不能当「这张表是空的」
     *
     * 以前每个查询都包着 `runCatching { … }.getOrDefault(emptyList())`，
     * KDoc 写的是「保证 VM 不会因为单个 DAO 异常就整体崩」。
     *
     * 但这个「兜底」兜错了方向：**读失败**（DB 出错、SQL 异常、磁盘满）
     * 被当成了「**这张表本来就是空的**」。于是差异计算器看到
     * 「备份里有 500 行，库里 0 行」→ 判定「这 500 行要删掉」→
     * 导入时 `clearTable` **真的把那批数据删光**。
     *
     * 「防崩溃」的代价是「删数据」—— 不划算。
     * 正确做法是让整个快照失败，用户看到「读取失败，请重试」，
     * **数据一根汗毛都不会少**。
     */
    override suspend fun snapshot(): CurrentDbSnapshot = withContext(Dispatchers.IO) {
        database.withTransaction {
            CurrentDbSnapshot(
                userProfiles = userProfileDao.getAll(),
                semesters = semesterDao.getAll(),
                courses = courseDao.getAllCourses(),
                // Phase 28 P2：课时表（courses 的子表）
                courseSessions = database.courseSessionDao().getAll(),
                // Phase 30：成绩记录（courses 的子表）
                courseRecords = database.courseRecordDao().getAll(),
                // Phase 30 P6：课时例外（courses 的子表；调课 / 请假）
                courseSessionExceptions = database.courseSessionExceptionDao().getAll(),
                tags = tagDao.getAllTags(),
                taskLists = database.taskListDao().getAllTaskLists(),
                // Phase 34：任务分类表（分类的名字 + 颜色）
                taskCategories = database.taskCategoryDao().getAll(),
                tasks = taskDao.getAllTasks(),
                taskTagCrossRefs = taskTagDao.getAllCrossRefs(),
                events = eventDao.getAllEvents(),
                eventCategories = database.eventCategoryDao().getAll(),
                categories = financeDao.getAllCategories(),
                // Phase 30 记账改造：分类预算（categories 的子表）
                categoryBudgets = database.categoryBudgetDao().getAllCategoryBudgets(),
                // Phase 30 记账改造：固定支出（categories 的子表）
                recurringExpenses = financeDao.getAllRecurringExpenses(),
                monthlyBudgets = financeDao.getAllMonthlyBudgets(),
                dailyPools = financeDao.getAllDailyPools(),
                transactions = financeDao.getAllTransactions(),
                holidays = holidayDao.getAll(),
                studentProfile = database.studentProfileDao().getAllStudentProfiles(),
                // Phase 23：习惯本体 —— habit_checkins 的父表
                habits = database.habitDao().getAll(),
                // Phase 23：习惯打卡记录
                habitCheckIns = database.habitCheckInDao().getAll(),
                // 批次 C：零钱池
                coinPools = financeDao.getAllCoinPools(),
                // 批次 D：零钱池日切结算流水
                coinPoolSettlements = financeDao.getAllCoinPoolSettlements(),
            )
        }
    }

    @Suppress("unused")
    private val dbRef: AppDatabase get() = database
}
