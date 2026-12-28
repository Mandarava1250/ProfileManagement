package com.example.personalassistant.feature.task.data.repository

import androidx.room.withTransaction
import com.example.personalassistant.core.utils.LikeEscape
import com.example.personalassistant.core.database.AppDatabase
import com.example.personalassistant.core.di.DefaultDispatcher
import com.example.personalassistant.core.di.IoDispatcher
import com.example.personalassistant.feature.task.data.local.DailyCompletionRow
import com.example.personalassistant.feature.task.data.local.TaskDao
import com.example.personalassistant.feature.task.data.local.TaskEntity
import com.example.personalassistant.feature.task.data.local.TaskListEntity
import com.example.personalassistant.feature.task.data.local.TaskTagDao
import com.example.personalassistant.feature.task.data.mapper.toDomain
import com.example.personalassistant.feature.task.data.mapper.toEntity
import com.example.personalassistant.feature.task.domain.model.FilterExpression
import com.example.personalassistant.feature.task.domain.model.RepeatRule
import com.example.personalassistant.feature.task.domain.model.RepeatType
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskFilter
import com.example.personalassistant.feature.task.domain.model.TaskSort
import com.example.personalassistant.feature.task.domain.model.TaskWithSubTasks
import com.example.personalassistant.feature.task.domain.model.toComparator
import com.example.personalassistant.feature.task.domain.model.toExpression
import com.example.personalassistant.feature.task.domain.model.matches
import com.example.personalassistant.feature.task.domain.reminder.ReminderScheduler
import com.example.personalassistant.feature.task.domain.repository.TaskRepository
import com.example.personalassistant.feature.task.domain.usecase.ObserveTasksByQuadrantUseCase
import com.example.personalassistant.feature.task.domain.usecase.GenerateNextOccurrenceUseCase
import com.example.personalassistant.feature.task.domain.usecase.effectiveReminderRules
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * 任务仓库实现
 *
 * - 所有 IO 通过 [dispatcher]（IoDispatcher）执行
 * - upsertTask 走 withTransaction 保证原子性
 * - 子项按 FK SET NULL 行为：删除任务时子项自动转为顶层
 * - filter / sort 在内存层应用（Phase 4a）；未来可下沉到 DAO `@RawQuery`
 *
 * Phase 6c：
 * - 新增 [observeTasks] 的 [FilterExpression] 重载，支持 [FilterExpression.ByTag] + And/Or/Not 组合
 * - 旧 [observeTasks] ([TaskFilter], sort) 入口委托给新路径（通过 [TaskFilter.toExpression]）
 * - tag 筛选走内存过滤：从 [TaskTagDao.observeAllTaskTagPairs] 拉所有关联，构 tagId→taskIds 索引
 *
 * ## Phase 16
 *
 * `sub_tasks` 表已并入 `tasks`，所以这个仓库现在同时承担「任务」与「清单项」两种角色的读写 ——
 * 它们本来就是同一个模型。原先挂在 `subTaskDao` 上的子项 CRUD 全部改走 [dao]，
 * 「独立清单项」= 顶层任务（`parentTaskId IS NULL`）。
 */
@Singleton
/**
 * Phase 22.2：搜索结果里多个标签名的分隔符。
 *
 * 必须与 DAO 里 `GROUP_CONCAT(tg.displayName, ' / ')` 的分隔符一致 —— 否则切不开。
 */
private const val TAG_NAME_SEPARATOR = " / "

class TaskRepositoryImpl @Inject constructor(
    private val dao: TaskDao,
    private val taskTagDao: TaskTagDao,
    private val database: AppDatabase,
    @IoDispatcher private val dispatcher: CoroutineDispatcher,
    @DefaultDispatcher private val computationDispatcher: CoroutineDispatcher,
    // Phase 34：重复任务完成后自动生成下一次实例
    private val generateNextOccurrence: GenerateNextOccurrenceUseCase,
    // 完成后取消该任务的提醒（含持续提醒链与已展示通知）
    private val reminderScheduler: ReminderScheduler,
) : TaskRepository {

    // ===== 观察流 =====

    override fun observeActive(): Flow<List<Task>> =
        dao.observeActive().map { list -> list.map { it.toDomain() } }

    override fun observeCompleted(): Flow<List<Task>> =
        dao.observeCompleted().map { list -> list.map { it.toDomain() } }

    /**
     * Phase 6b：详情页 task 实时刷新用
     */
    override fun observeTaskById(id: Long): Flow<Task?> =
        dao.observeById(id).map { it?.toDomain() }

    /**
     * Phase 16：顶层任务流。
     *
     * 原语义是「独立清单项」（`sub_tasks` 里 `parentTaskId IS NULL` 的行）。
     * 合并后它们就是 `tasks` 表里 `parentTaskId IS NULL` 的行 —— 也就是 [TaskDao.observeAll]。
     */
    override fun observeStandaloneChecklist(): Flow<List<Task>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    /**
     * 已经在任务里用过的分类名 —— 新建任务页的分类候选靠它把用户自建的分类捞回来。
     */
    override fun observeDistinctCategories(): Flow<List<String>> =
        dao.observeDistinctCategories()

    /**
     * Phase 6b：观察任务下的子项（详情页 SubTaskSection 用）
     */
    override fun observeSubTasks(parentId: Long): Flow<List<Task>> =
        dao.observeSubTasks(parentId).map { list -> list.map { it.toDomain() } }

    /**
     * 旧路径：接 [TaskFilter] 的入口（向后兼容）。
     *
     * 内部直接委托给 [observeTasks] ([FilterExpression], sort) 重载。
     */
    override fun observeTasks(
        filter: TaskFilter,
        sort: TaskSort,
    ): Flow<List<Task>> = observeTasks(filter.toExpression(), sort)

    /**
     * 新路径：接 [FilterExpression] 的入口。
     *
     * 实现要点：
     * 1. 决定源流：filter 不含 ByTag 时走 [TaskDao.observeAll]（拿全量任务，内存层 filter）
     *    - Phase 4a 优化策略：若 filter 是 ActiveOnly / CompletedOnly，走对应索引流
     * 2. 内存层评估 [FilterExpression] 树（递归 matches）
     * 3. sort 一律内存层做
     *
     * Phase 6c：ByTag 路径需要 [TaskTagDao.observeAllTaskTagPairs] 提供的关联索引，
     * 通过 [combine] 拉到内存里建 tagId → Set<taskId> 映射。
     */
    override fun observeTasks(
        filter: FilterExpression,
        sort: TaskSort,
    ): Flow<List<Task>> {
        val todayEnd = ObserveTasksByQuadrantUseCase.todayEndMillis()
        // 含 ByTag 时拉关联表，构索引
        val sourceFlow: Flow<List<Task>> = when (filter) {
            FilterExpression.ActiveOnly -> dao.observeActive().map { it.map { e -> e.toDomain() } }
            FilterExpression.CompletedOnly -> dao.observeCompleted().map { it.map { e -> e.toDomain() } }
            else -> dao.observeAll().map { it.map { e -> e.toDomain() } }
        }
        return combine(sourceFlow, taskTagDao.observeAllTaskTagPairs()) { tasks, pairs ->
            val tagIndex: Map<Long, Set<Long>> = pairs.groupBy(
                keySelector = { it.tagId },
                valueTransform = { it.taskId }
            ).mapValues { it.value.toSet() }
            tasks.asSequence()
                .filter { task -> filter.matches(task, todayEnd, tagIndex) }
                .toList()
                .sortedWith(sort.toComparator())
        }
            // 性能优化：上面这坨「建 tag 索引 + 全量过滤 + 全量排序」是 O(n log n) 的重活，
            // 原来跑在收集者的上下文里（UI 侧 = 主线程）→ 任务一多就会掉帧。
            // flowOn 把整条上游（含 combine 的 transform）挪到计算调度器，
            // Room 自己的查询仍走 Room 内部 executor，不受影响；产出的数据逐字相同。
            .flowOn(computationDispatcher)
    }

    // ===== 单点查询 =====

    override suspend fun getTaskWithSubTasks(id: Long): TaskWithSubTasks? =
        withContext(dispatcher) {
            val task = dao.getById(id)?.toDomain() ?: return@withContext null
            val subTasks = dao.getSubTasks(id).map { it.toDomain() }
            TaskWithSubTasks(task, subTasks)
        }

    /**
     * Phase 22.7：所有带提醒的未完成任务（含子任务）。
     *
     * 用 `dao.getAllTasks()`（不带 `parentTaskId IS NULL`）—— 子任务也能单独设提醒。
     */
    override suspend fun getTasksWithReminders(): List<Task> = withContext(dispatcher) {
        dao.getAllTasks()
            .asSequence()
            .map { it.toDomain() }
            .filter { !it.isCompleted && it.effectiveReminderRules().isNotEmpty() }
            .toList()
    }

    /**
     * Phase 22.6：区间内按天的「计划数 / 完成数」。
     */
    override suspend fun getDailyCompletion(startMs: Long, endMs: Long): List<DailyCompletionRow> =
        withContext(dispatcher) { dao.getDailyCompletion(startMs, endMs) }

    /**
     * Phase 22.6：区间内按天的「计划数 / 完成数」（连续完成天数用宽窗口）。
     */
    override suspend fun getDailyCompletionUntil(startMs: Long, endMs: Long): List<DailyCompletionRow> =
        withContext(dispatcher) { dao.getDailyCompletionUntil(startMs, endMs) }

    // ===== 写操作 =====

    /**
     * 写入任务及其子项。
     *
     * Phase 16：子项不再是独立的 `SubTaskEntity`，而是同一张 `tasks` 表里的行，
     * 用 `parentTaskId` 指向父任务。
     *
     * ## Phase 31：顺序调整 + REPLACE → @Upsert
     *
     * 修复前的顺序是「插父行 → 删旧子项 → 插新子项」，而 `dao.insert` 当时是 REPLACE：
     * REPLACE 会先 DELETE 父行 → `parentTaskId` 外键 `ON DELETE SET NULL` →
     * 子任务全部被提升为顶层 → 紧接着的 `deleteSubTasksByParent(taskId)` 已经找不到它们 →
     * **二级子任务永久脱离任务树**。
     *
     * 现在：
     * 1. `dao.insert` 走 `@Upsert`（UPDATE-then-INSERT，不删行）
     * 2. **先**删旧子项（此时它们还挂着 parentTaskId，删得掉）
     * 3. **再**插新子项
     */
    override suspend fun upsertTask(task: Task, subTasks: List<Task>): Long =
        withContext(dispatcher) {
            database.withTransaction {
                // Phase 34：写入前先确认目标清单在（见 [ensureTaskListExists] 的说明）
                ensureTaskListExists(task.listId)
                val taskEntity = task.toEntity()
                // `@Upsert` 在「走 UPDATE 分支」时返回值不保证是真实 rowId，
                // 已有任务（id > 0）的 rowId 就是它自己的 id。
                val insertedId = dao.insert(taskEntity)
                val taskId = if (taskEntity.id > 0L) taskEntity.id else insertedId

                // 整体替换子项（子项 id 不保留；MVP 阶段可接受的简化）
                // ⚠️ 必须在上方的 upsert **之后**、且 upsert 不删行 —— 否则子项已被
                // FK SET NULL 提升为顶层，这里就删不掉了。
                dao.deleteSubTasksByParent(taskId)
                subTasks.forEach { sub ->
                    // ⚠️ id 重置成 0 —— 让 Room 自增。
                    //
                    // 编辑页给新建的步骤发的是**临时负 id**（Phase 34，为了在 UI 上
                    // 能区分「第一步 / 第二步」），那个 id 只在内存里有效，不能落库。
                    // 反正子项每次保存都是整体替换（见上面那句 KDoc），id 本来就不保留。
                    dao.insert(sub.copy(parentTaskId = taskId, id = 0L).toEntity())
                }
                taskId
            }
        }

    override suspend fun deleteTask(task: Task) = withContext(dispatcher) {
        dao.delete(task.toEntity())
        // 子项由 FK SET NULL 自动转为顶层（设计意图：不删清单内容）
        // 任务↔标签关联由 FK CASCADE 自动清掉
    }

    /**
     * Phase 34：勾选完成时，重复任务**自动生成下一次实例**。
     *
     * ## 为什么要有这条
     *
     * [com.example.personalassistant.feature.task.domain.usecase.GenerateNextOccurrenceUseCase]
     * 早就写好了，但全项目**没有任何调用点** —— 重复任务勾完就彻底结束了，
     * 下一次得手动重设一遍。TODO List / 滴答 都是「完成后自动滚到下一次」。
     *
     * ## 触发条件
     *
     * 只有「**被勾成完成**」才触发（`completed == true`）。
     * 取消完成不生成 —— 否则用户来回勾两次就会多出一条。
     *
     * ## 新实例继承什么
     *
     * 标题 / 描述 / 分类 / 清单 / 优先级 / 提醒时刻模式 / 重复规则 / 节假日策略 /
     * 完成状态（新的当然是未完成）。
     *
     * ⚠️ **提醒时刻模式**：提醒是「截止前 N 分钟」还是「固定时刻」？
     * 现有模型只存绝对时间戳，所以这里按「与原任务的**时刻**对齐」处理 ——
     * 用户写「每天 9 点」，下一次也该是 9 点，而不是「截止时刻减 N 分钟」那种漂移。
     */
    override suspend fun toggleTaskComplete(id: Long, completed: Boolean) =
        withContext(dispatcher) {
            dao.setCompleted(id, completed, System.currentTimeMillis())
            if (!completed) return@withContext
            reminderScheduler.cancel(id)

            val source = dao.getById(id)?.toDomain() ?: return@withContext
            val rule = RepeatRule.fromRepeatType(
                source.repeatType,
                customDays = RepeatRule.parseDaysString(source.repeatDays),
                interval = source.repeatInterval,
            )
            if (rule.frequency == RepeatType.NONE) return@withContext
            if (source.repeatRemainingCount != null && source.repeatRemainingCount <= 0) return@withContext
            if (source.repeatRemainingCount == null && source.repeatGeneratedCount >= 999) return@withContext

            val nextDate = generateNextOccurrence(source, rule) ?: return@withContext
            val zone = ZoneId.systemDefault()
            // 时刻对齐：下一次与原任务同一时刻（不是「减 N 分钟」那种漂移）
            val sourceTime = source.dueDate?.let {
                Instant.ofEpochMilli(it).atZone(zone).toLocalTime()
            } ?: LocalTime.of(9, 0)
            val nextDue = nextDate.atTime(sourceTime).atZone(zone).toInstant().toEpochMilli()

            // 提醒：固定时间按相对原截止时间的偏移平移，相对模式保留提前分钟数。
            val reminderOffset = source.reminderTime?.let { reminder ->
                source.dueDate?.let { due -> reminder - due }
            }
            val nextReminder = if (source.reminderOffsetMinutes == null) reminderOffset?.let { nextDue + it } else null

            val sourceStart = source.startAt
            val sourceEnd = source.endAt
            val nextStart = sourceStart?.let { shiftByCalendarDays(it, source.dueDate, nextDue, zone) }
            val nextEnd = if (sourceStart != null && sourceEnd != null && nextStart != null) {
                nextStart + (sourceEnd - sourceStart)
            } else null

            // Phase 34：新实例沿用原任务的清单 —— 写之前确认那行还在
            ensureTaskListExists(source.listId)

            val next = source.copy(
                id = 0L,
                dueDate = nextDue,
                reminderTime = nextReminder,
                reminderOffsetMinutes = source.reminderOffsetMinutes,
                startAt = nextStart,
                endAt = nextEnd,
                hasCustomEndTime = source.hasCustomEndTime,
                repeatAnchorDate = source.repeatAnchorDate ?: source.dueDate?.let {
                    Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toString()
                },
            repeatRemainingCount = source.repeatRemainingCount?.let { (it - 1).coerceAtLeast(0) },
                repeatGeneratedCount = source.repeatGeneratedCount + 1,
                isCompleted = false,
                completedAt = null,
                // 新的实例不该继承「置顶」与「手动排序」
                isPinned = false,
                manualOrder = null,
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
            )
            dao.insert(next.toEntity())
        }

    private fun shiftByCalendarDays(value: Long, oldDue: Long?, newDue: Long, zone: ZoneId): Long {
        val oldDate = oldDue?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            ?: Instant.ofEpochMilli(value).atZone(zone).toLocalDate()
        val newDate = Instant.ofEpochMilli(newDue).atZone(zone).toLocalDate()
        val days = java.time.temporal.ChronoUnit.DAYS.between(oldDate, newDate)
        return Instant.ofEpochMilli(value).atZone(zone).plusDays(days).toInstant().toEpochMilli()
    }

    /**
     * Phase 16：子项与任务是同一张表，所以完成状态走同一个 [TaskDao.setCompleted]。
     */
    override suspend fun toggleSubTaskComplete(id: Long, completed: Boolean) =
        withContext(dispatcher) {
            dao.setCompleted(id, completed, System.currentTimeMillis())
        }

    /**
     * Phase 15/16：新增顶层项，manualOrder **追加到末尾**（max + 1）。
     *
     * 旧实现 order 恒为 0 → 所有独立清单项的 order 都是 0，
     * 新加的项会跟老项挤在一起（排序只能靠 createdAt 兜底，列表看着乱）。
     * 现在跟 [addSubTaskToTask] 同款做法：取当前最大 order + 1。
     */
    override suspend fun addStandaloneSubTask(title: String): Long =
        withContext(dispatcher) {
            val maxOrder = dao.getMaxTopLevelOrder() ?: -1L
            // `TaskEntity.listId` 默认是 1（收集箱）—— 写之前确认它在
            ensureTaskListExists(TaskListEntity.INBOX_ID)
            dao.insert(
                TaskEntity(
                    parentTaskId = null,
                    title = title,
                    manualOrder = maxOrder + 1,
                )
            )
        }

    /**
     * Phase 6b：在指定任务下新增一个子项，manualOrder 自动追加到末尾
     *
     * - 调用方（UseCase）保证 title 已 trim 非空
     * - parentId 对应 task 不存在时由 FK 报错（应不会发生，详情页 init 时已加载）
     */
    override suspend fun addSubTaskToTask(parentId: Long, title: String): Long =
        withContext(dispatcher) {
            val maxOrder = dao.getMaxSubTaskOrder(parentId) ?: -1L
            ensureTaskListExists(TaskListEntity.INBOX_ID)
            dao.insert(
                TaskEntity(
                    parentTaskId = parentId,
                    title = title,
                    manualOrder = maxOrder + 1,
                )
            )
        }

    override suspend fun deleteSubTask(subTask: Task) = withContext(dispatcher) {
        dao.delete(subTask.toEntity())
    }

    /**
     * Phase 34：写任务前确认目标清单存在，缺了就补上内置收集箱。
     *
     * ## 为什么需要这道护栏
     *
     * `tasks.listId` 有外键指向 `task_lists.id`（CASCADE），而它的**默认值是 1** ——
     * 也就是内置收集箱。而收集箱那一行**只在建库时**被种下：
     *
     * - 升级路径：`Migration_14_15` 种（老用户走这条）
     * - 全新安装路径：**以前没人种** —— `DatabaseCallback.onCreate` 种了默认账户、
     *   记账分类、日历分类，唯独漏了清单表；而全新安装时迁移**根本不执行**
     *   （数据库直接建到当前版本）→ `task_lists` 是空的
     *   → 第一次加任务就撞外键：`FOREIGN KEY constraint failed (code 787)`。
     *
     * 现在 `DatabaseCallback.onCreate` 补上了种数据的活儿，这道护栏是**第二道**：
     * 覆盖「从老备份恢复（那份备份里没有 task_lists）」以及任何其它漏种的情况。
     *
     * ## 为什么只补收集箱
     *
     * 用户自建的清单不存在 = 真 bug（引用了被删掉的清单 id），
     * 那种情况**不该**在这里凭空造一个出来 —— 那是掩盖问题，不是修问题。
     */
    private suspend fun ensureTaskListExists(listId: Long) {
        if (database.taskListDao().getById(listId) != null) return
        if (listId != TaskListEntity.INBOX_ID) return
        database.taskListDao().insert(
            TaskListEntity(
                id = TaskListEntity.INBOX_ID,
                nameNormalized = "inbox",
                displayName = "收集箱",
                colorHex = 4294931508L,
                iconKey = "",
                sortOrder = 0,
                isSystem = true,
                isArchived = false,
                createdAt = 0L,
            )
        )
    }

    /**
     * Phase 6a：批量重排任务 manualOrder（拖拽结束时一次性提交）。
     *
     * - [orderedIds] 的顺序即落库后的 manualOrder 升序
     * - 整体在一个事务里执行，要么全部成功要么全部回滚
     * - 不在列表里的任务 manualOrder 保持不变（兜底按 id 升序）
     */
    override suspend fun reorderTasks(orderedIds: List<Long>) = withContext(dispatcher) {
        database.withTransaction {
            val now = System.currentTimeMillis()
            orderedIds.forEachIndexed { index, id ->
                dao.updateManualOrder(id = id, order = index.toLong(), now = now)
            }
        }
    }

    /**
     * Phase 24：置顶 / 取消置顶。
     *
     * 只写这一列还不够 —— DAO 与 [TaskSort] 的排序里都得有 `isPinned`，
     * 否则置顶了界面也不会动。
     */
    override suspend fun setPinned(id: Long, pinned: Boolean) = withContext(dispatcher) {
        dao.setPinned(id = id, pinned = pinned, now = System.currentTimeMillis())
    }

    // ===== Phase 8 Sub-step 3 全局搜索 =====

    /**
     * Phase 22.2：搜索命中来源。
     *
     * DAO 的搜索投影带两个「命中来源」字段：
     * - `matchedTagNames`：靠标签名命中的那些标签
     * - `matchedListName`：靠清单名命中的那个清单
     *
     * 两者填进 domain [Task] 的展示字段（[Task.listName] / [Task.tagNames]），
     * 全局搜索拿它显示「标签：Work」「清单：Work」。
     */
    override fun searchTasks(keyword: String): Flow<List<Task>> =
        dao.searchTasks(LikeEscape.contains(keyword)).map { rows ->
            rows.map { row ->
                val task = row.task.toDomain()
                task.copy(
                    listName = row.matchedListName,
                    tagNames = row.matchedTagNames
                        ?.split(TAG_NAME_SEPARATOR)
                        ?.filter { it.isNotBlank() }
                        .orEmpty(),
                )
            }
        }

    /**
     * Phase 34：按最近更新排序的搜索（「搜索全部任务」页用）。
     *
     * 与 [searchTasks] 同一套投影与转义，只是排序不同（`updatedAt DESC`）。
     */
    override fun searchTasksByRecency(keyword: String): Flow<List<Task>> =
        dao.searchTasksByRecency(LikeEscape.contains(keyword)).map { rows ->
            rows.map { row ->
                val task = row.task.toDomain()
                task.copy(
                    listName = row.matchedListName,
                    tagNames = row.matchedTagNames
                        ?.split(TAG_NAME_SEPARATOR)
                        ?.filter { it.isNotBlank() }
                        .orEmpty(),
                )
            }
        }

    // ===== filter 辅助 =====
    // Phase 6c：[FilterExpression] 的评估函数（matches / 等））
    // 已上提到 domain/model/FilterExpression.kt（internal 扩展函数），
    // 这里仅保留类型 import，复用同一份实现以保持 Repository 与测试用同一份逻辑。
}
