package com.example.personalassistant.feature.task.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * 任务 DAO
 *
 * ## Phase 16：`sub_tasks` 已并入 `tasks`
 *
 * 原来这张 DAO 覆盖 `tasks` + `sub_tasks` 两张表。Phase 16 把两套模型合成一套后，
 * **只剩 `tasks` 一张表**，层级靠 `parentTaskId` 自引用表达：
 *
 * - 顶层任务：`parentTaskId IS NULL`（含原「独立清单项」）
 * - 子任务：`parentTaskId = 某父任务 id`（含原「嵌套子清单」）
 *
 * 所以原来那批 `sub_tasks` 查询全部改成 `tasks` 上的 `parentTaskId` 查询，
 * 排序权重从 `sub_tasks.order` 换成 `tasks.manualOrder`。
 */
@Dao
interface TaskDao {

    // ===== Task CRUD =====

    /**
     * Phase 31：**REPLACE → `@Upsert`**
     *
     * 以前是 `@Insert(onConflict = REPLACE)`。REPLACE 语义 = 「先 DELETE 冲突行、再 INSERT」，
     * 删掉的是**父任务行** → `tasks.parentTaskId` 自引用外键是 `ON DELETE SET NULL`
     * → **子任务被提升为顶层，脱离任务树**。
     *
     * 而且此时 [com.example.personalassistant.feature.task.data.repository.TaskRepositoryImpl.upsertTask]
     * 里的 `deleteSubTasksByParent(taskId)` 才轮到自己执行 —— 但子任务已经不是它的孩子了，
     * 删不掉 → **二级子任务永久脱离树**。
     *
     * `@Upsert` 走 UPDATE-then-INSERT，不删行 → 子任务的 `parentTaskId` 不被动。
     */
    @Upsert
    suspend fun insert(task: TaskEntity): Long

    @Update
    suspend fun update(task: TaskEntity)

    @Delete
    suspend fun delete(task: TaskEntity)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun getById(id: Long): TaskEntity?

    @Query("SELECT * FROM tasks WHERE id = :id")
    fun observeById(id: Long): Flow<TaskEntity?>

    /**
     * 全部**顶层**任务（`parentTaskId IS NULL`）。
     *
     * ⚠️ Phase 16：必须带 `parentTaskId IS NULL` —— 合并后子任务也在 `tasks` 表里，
     * 不加这个条件会把子项当顶层项显示出来。
     */
    @Query(
        "SELECT * FROM tasks WHERE parentTaskId IS NULL " +
            // Phase 24：置顶的排最前（isPinned DESC = 1 在前）
            "ORDER BY isPinned DESC, isCompleted ASC, dueDate ASC, priority DESC, createdAt DESC",
    )
    fun observeAll(): Flow<List<TaskEntity>>

    @Query(
        "SELECT * FROM tasks WHERE parentTaskId IS NULL AND isCompleted = 0 " +
            // Phase 24：置顶的排最前
            "ORDER BY isPinned DESC, priority DESC, dueDate ASC",
    )
    fun observeActive(): Flow<List<TaskEntity>>

    @Query(
        "SELECT * FROM tasks WHERE parentTaskId IS NULL AND isCompleted = 1 " +
            // Phase 24：置顶的排最前
            "ORDER BY isPinned DESC, dueDate DESC",
    )
    fun observeCompleted(): Flow<List<TaskEntity>>

    @Query(
        "SELECT * FROM tasks WHERE parentTaskId IS NULL " +
            "AND dueDate BETWEEN :start AND :end AND isCompleted = 0 " +
            "ORDER BY priority DESC, dueDate ASC",
    )
    fun observeBetween(start: Long, end: Long): Flow<List<TaskEntity>>

    /**
     * Phase 14：区间内的全部任务，**含已完成**。
     *
     * 日历里勾完的任务要继续留着 —— 除非用户手动删除。
     *
     * 区间是**闭区间** `[start, end]`。要表达「某一天」时调用方得传
     * `end = 当天结束 - 1ms`，否则次日 00:00 的任务会被相邻两天同时收录
     * （同一条任务在周视图里横跨两列）。
     */
    @Query(
        "SELECT * FROM tasks WHERE parentTaskId IS NULL " +
            "AND dueDate BETWEEN :start AND :end ORDER BY priority DESC, dueDate ASC",
    )
    fun observeBetweenIncludingCompleted(start: Long, end: Long): Flow<List<TaskEntity>>

    /**
     * Phase 8 Sub-step 3：全局搜索 — 在 tasks 表 title / description / category 任一字段 LIKE 匹配。
     *
     * - :keyword 为原始关键字，调用方负责 prepend/append `%`
     * - 大小写敏感（与 FinanceDao.searchTransactions 一致）
     * - 排序：priority DESC, dueDate ASC NULLS LAST, updatedAt DESC
     *
     * ## Phase 22.2：命中来源扩到标签名 / 清单名
     *
     * 用户搜「Work」时，想要的是**打了 Work 标签**或**在 Work 清单里**的清单项，
     * 哪怕清单项本身标题里没有「Work」两个字。
     *
     * 用 `EXISTS` 子查询而不是 JOIN：
     * - JOIN 会让一个任务命中多个标签时**重复出现**（还得 DISTINCT 兜）
     * - EXISTS 只回答「有没有」，语义正好
     *
     * ## Phase 31：搜索**不再**过滤子任务
     *
     * 以前这里带 `t.parentTaskId IS NULL`，子任务搜不到 ——
     * 用户明明在父任务下写了「买牛奶」，搜「买牛奶」却什么都搜不出来。
     *
     * ⚠️ 别把 Phase 16 的 `parentTaskId IS NULL` 抄回来：
     * 那条约束是给**列表**用的（[observeAll] / [observeActive] —— 子项不该作为顶层项显示），
     * 跟搜索是两回事。搜索是「用户主动找东西」，**子任务也该搜得到**。
     *
     * 上层（[com.example.personalassistant.feature.task.data.repository.TaskRepositoryImpl.searchTasks]
     * → 全局搜索）也**不过滤**子任务 —— 全局搜索是跨模块的「找东西」入口，
     * 子任务出现在结果里正是这次改动的目的。点进去按 id 打开详情即可。
     */
    @Query(
        """
        SELECT t.*,
          (SELECT GROUP_CONCAT(tg.displayName, ' / ')
             FROM task_tag_cross_ref ref
             INNER JOIN tags tg ON tg.id = ref.tagId
             WHERE ref.taskId = t.id AND tg.displayName LIKE :keyword ESCAPE '\') AS matchedTagNames,
          (SELECT tl.displayName FROM task_lists tl
             WHERE tl.id = t.listId AND tl.displayName LIKE :keyword ESCAPE '\') AS matchedListName
        FROM tasks t
        WHERE (t.title LIKE :keyword ESCAPE '\'
            OR t.description LIKE :keyword ESCAPE '\'
            OR t.category LIKE :keyword ESCAPE '\'
            OR EXISTS (
              SELECT 1 FROM task_tag_cross_ref ref
              INNER JOIN tags tg ON tg.id = ref.tagId
              WHERE ref.taskId = t.id
                AND tg.displayName LIKE :keyword ESCAPE '\'
            )
            OR EXISTS (
              SELECT 1 FROM task_lists tl
              WHERE tl.id = t.listId
                AND tl.displayName LIKE :keyword ESCAPE '\'
            ))
        ORDER BY t.priority DESC, t.dueDate IS NULL, t.dueDate ASC, t.updatedAt DESC
        """
    )
    fun searchTasks(keyword: String): Flow<List<TaskSearchRow>>

    /**
     * Phase 34：按**最近更新**排序的任务搜索（「搜索全部任务」页用）。
     *
     * ## 与 [searchTasks] 的区别
     *
     * 只有排序不同：[searchTasks] 是 `priority DESC, dueDate ASC, updatedAt DESC`
     * （优先级高的排前面），而这一条是**纯粹按更新时间倒序**。
     *
     * 需求是「搜索所有任务并通过从最新到最久排序」—— 搜索场景里用户找的是
     * 「我刚弄过的那条」，所以按 `updatedAt DESC` 排最贴手。
     *
     * ⚠️ 命中条件与投影**整段照抄** [searchTasks] ——
     * 特别是那两个 `matchedTagNames` / `matchedListName` 子查询：
     * 少了它们，搜「Work」命中的任务就说不清「为什么命中」，界面上会一头雾水。
     *
     * ⚠️ :keyword 同样要由调用方包好 `%...%` 并转义（[com.example.personalassistant.core.utils.LikeEscape.contains]）。
     */
    @Query(
        """
        SELECT t.*,
          (SELECT GROUP_CONCAT(tg.displayName, ' / ')
             FROM task_tag_cross_ref ref
             INNER JOIN tags tg ON tg.id = ref.tagId
             WHERE ref.taskId = t.id AND tg.displayName LIKE :keyword ESCAPE '\') AS matchedTagNames,
          (SELECT tl.displayName FROM task_lists tl
             WHERE tl.id = t.listId AND tl.displayName LIKE :keyword ESCAPE '\') AS matchedListName
        FROM tasks t
        WHERE (t.title LIKE :keyword ESCAPE '\'
            OR t.description LIKE :keyword ESCAPE '\'
            OR t.category LIKE :keyword ESCAPE '\'
            OR EXISTS (
              SELECT 1 FROM task_tag_cross_ref ref
              INNER JOIN tags tg ON tg.id = ref.tagId
              WHERE ref.taskId = t.id
                AND tg.displayName LIKE :keyword ESCAPE '\'
            )
            OR EXISTS (
              SELECT 1 FROM task_lists tl
              WHERE tl.id = t.listId
                AND tl.displayName LIKE :keyword ESCAPE '\'
            ))
        ORDER BY t.updatedAt DESC
        """
    )
    fun searchTasksByRecency(keyword: String): Flow<List<TaskSearchRow>>

    @Query(
        """
        UPDATE tasks
        SET isCompleted = :completed,
            completedAt = CASE WHEN :completed THEN :now ELSE NULL END,
            updatedAt = :now
        WHERE id = :id
        """
    )
    suspend fun setCompleted(id: Long, completed: Boolean, now: Long = System.currentTimeMillis())

    // ===== Phase 6a：拖拽手动排序 =====

    /**
     * 更新单条任务的 manualOrder（拖拽过程中单条更新场景）
     */
    @Query("UPDATE tasks SET manualOrder = :order, updatedAt = :now WHERE id = :id")
    suspend fun updateManualOrder(id: Long, order: Long, now: Long = System.currentTimeMillis())

    // ===== Phase 24：置顶 =====

    /**
     * 置顶 / 取消置顶。
     *
     * `isPinned` 这列从 v15 就在了，但一直没接上层 ——
     * Phase 24 把它接上，同时给排序加了 `isPinned DESC`（否则写进去也没人看得到）。
     */
    @Query("UPDATE tasks SET isPinned = :pinned, updatedAt = :now WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean, now: Long = System.currentTimeMillis())

    // ===== 子任务（Phase 16：与任务同表，靠 parentTaskId 表达层级） =====

    /**
     * Phase 16：观察**全部**任务（含子任务）。
     *
     * 清单页组树用：顶层任务（`parentTaskId IS NULL`）+ 它们的子任务（`parentTaskId = 父 id`）
     * 拼成一棵树，所以得一次把父子都拿全 —— 分两次查是 N+1。
     *
     * ⚠️ 与 [observeAll] 的区别：那个只要顶层（`parentTaskId IS NULL`），这个要全部。
     */
    @Query("SELECT * FROM tasks ORDER BY isPinned DESC, manualOrder, createdAt")
    fun observeAllIncludingChildren(): Flow<List<TaskEntity>>

    /**
     * Phase 6b：观察某个任务下的子清单（parentTaskId = taskId）实时刷新。
     */
    @Query("SELECT * FROM tasks WHERE parentTaskId = :parentId ORDER BY manualOrder, createdAt")
    fun observeSubTasks(parentId: Long): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE parentTaskId = :parentId ORDER BY manualOrder, createdAt")
    suspend fun getSubTasks(parentId: Long): List<TaskEntity>

    /**
     * Phase 6b：返回任务下当前最大 manualOrder（null = 无子项）。
     *
     * 用于新增子项时自动追加到末尾，避免显示错乱。
     */
    @Query("SELECT MAX(manualOrder) FROM tasks WHERE parentTaskId = :parentId")
    suspend fun getMaxSubTaskOrder(parentId: Long): Long?

    @Query("DELETE FROM tasks WHERE parentTaskId = :parentId")
    suspend fun deleteSubTasksByParent(parentId: Long)

    /**
     * Phase 16：顶层任务的当前最大 manualOrder（null = 一个都没有）。
     *
     * 用于新增任务时**追加到末尾**（max + 1）。
     */
    @Query("SELECT MAX(manualOrder) FROM tasks WHERE parentTaskId IS NULL")
    suspend fun getMaxTopLevelOrder(): Long?

    /** Phase 15：按分类筛顶层任务。 */
    @Query(
        "SELECT * FROM tasks WHERE parentTaskId IS NULL AND category = :category " +
            "ORDER BY manualOrder, createdAt",
    )
    fun observeTopLevelByCategory(category: String): Flow<List<TaskEntity>>

    /** Phase 15：按优先级筛顶层任务（priority 存 TaskPriority.dbValue）。 */
    @Query(
        "SELECT * FROM tasks WHERE parentTaskId IS NULL AND priority = :priority " +
            "ORDER BY manualOrder, createdAt",
    )
    fun observeTopLevelByPriority(priority: Int): Flow<List<TaskEntity>>

    // ===== Phase 8 Sub-step 4：备份导出快照 =====

    /** 某清单下的全部任务 id（删清单前先把任务挪走用） */
    @Query("SELECT id FROM tasks WHERE listId = :listId")
    suspend fun getTaskIdsByList(listId: Long): List<Long>

    /** 把任务移到另一个清单（Phase 17：清单之间挪任务） */
    @Query("UPDATE tasks SET listId = :toListId, updatedAt = :now WHERE id = :taskId")
    suspend fun updateListId(taskId: Long, toListId: Long, now: Long = System.currentTimeMillis())

    /** 批量把任务移到另一个清单（Phase 17：删清单时「任务移到收集箱」） */
    @Query("UPDATE tasks SET listId = :toListId, updatedAt = :now WHERE id IN (:taskIds)")
    suspend fun updateListIds(taskIds: List<Long>, toListId: Long, now: Long = System.currentTimeMillis()): Int

    @Query("SELECT * FROM tasks")
    suspend fun getAllTasks(): List<TaskEntity>

    /**
     * 已经在任务里用过的分类名（去重、非空）。
     *
     * 任务分类是自由文本（`tasks.category`），用户可以自建 ——
     * 新建任务页要把「用过的分类」并进候选列表，
     * 否则用户每建一个任务都得重新手打一遍分类名。
     */
    @Query("SELECT DISTINCT category FROM tasks WHERE category IS NOT NULL AND TRIM(category) != ''")
    fun observeDistinctCategories(): Flow<List<String>>

    // ==================== 备份导入批量操作 ====================
    //
    // 导入备份时整表清空 + 整表灌入，原来走的是「读回全表 → 逐行删 / 逐行插」，
    // N 行就是 N 次 IO 往返。这里的批量接口把它压成 1 次。
    //
    // ⚠️ 冲突策略必须与对应的单条方法**逐字一致**（REPLACE ↔ REPLACE）。

    /** 批量插入任务（REPLACE，与 [insert] 一致）。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTasks(tasks: List<TaskEntity>): List<Long>

    /** 清空任务表（备份导入用）。 */
    @Query("DELETE FROM tasks")
    suspend fun clearTasks(): Int

    // ===== 统计查询 =====

    /** 今日完成率：[0.0, 1.0] */
    @Query(
        """
        SELECT
          CAST(SUM(CASE WHEN isCompleted = 1 THEN 1 ELSE 0 END) AS REAL) / COUNT(*)
        FROM tasks
        WHERE parentTaskId IS NULL AND createdAt >= :todayStart
        """
    )
    suspend fun getTodayCompletionRate(todayStart: Long): Double?

    @Query("SELECT COUNT(*) FROM tasks WHERE parentTaskId IS NULL AND isCompleted = 0")
    fun observeActiveCount(): Flow<Int>

    /**
     * Phase 22.6：按天统计「计划数 / 完成数」。
     *
     * - 以 `dueDate` 为准（截止在周几就算周几的计划）
     * - 只算顶层任务（`parentTaskId IS NULL`）—— 子项是任务的一部分，不是独立计划
     * - SQLite 的 `date(x/1000, 'unixepoch', 'localtime')` 按本地时区取日期
     *
     * @param startMs 起始时间戳（含）
     * @param endMs 结束时间戳（含）
     */
    @Query(
        """
        SELECT
          CAST(strftime('%s', date(dueDate / 1000, 'unixepoch', 'localtime')) AS INTEGER) * 1000 AS dayStart,
          COUNT(*) AS planned,
          SUM(CASE WHEN isCompleted = 1 THEN 1 ELSE 0 END) AS completed
        FROM tasks
        WHERE parentTaskId IS NULL
          AND dueDate IS NOT NULL
          AND dueDate BETWEEN :startMs AND :endMs
        GROUP BY dayStart
        ORDER BY dayStart ASC
        """
    )
    suspend fun getDailyCompletion(startMs: Long, endMs: Long): List<DailyCompletionRow>

    /**
     * Phase 22.6：区间内的每日统计（连续完成天数用）。
     *
     * 「连续完成天数」要跨更长的时间窗看（比如最近 365 天），
     * 所以区间下界由调用方给 —— 不能把**所有**历史任务都拉出来（数据量大时慢）。
     */
    @Query(
        """
        SELECT
          CAST(strftime('%s', date(dueDate / 1000, 'unixepoch', 'localtime')) AS INTEGER) * 1000 AS dayStart,
          COUNT(*) AS planned,
          SUM(CASE WHEN isCompleted = 1 THEN 1 ELSE 0 END) AS completed
        FROM tasks
        WHERE parentTaskId IS NULL
          AND dueDate IS NOT NULL
          AND dueDate BETWEEN :startMs AND :endMs
        GROUP BY dayStart
        ORDER BY dayStart ASC
        """
    )
    suspend fun getDailyCompletionUntil(startMs: Long, endMs: Long): List<DailyCompletionRow>

    /**
     * 删除任务。子任务由 FK SET NULL 自动提升为顶层（不删除子项内容）。
     */
    @Transaction
    suspend fun deleteTaskWithChildren(task: TaskEntity) {
        delete(task)
    }
}
