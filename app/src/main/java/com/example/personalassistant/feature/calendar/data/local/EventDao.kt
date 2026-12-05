package com.example.personalassistant.feature.calendar.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface EventDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: EventEntity): Long

    /**
     * 批量插入（**一个事务**）
     *
     * Room 的 list 版 `@Insert` 本身就是一次事务 —— 一学期 100-200 个事件
     * 一次写完，中途失败整批回滚，不会留下「写了一半」的日历。
     *
     * @return 新行 id（与入参同序）
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(events: List<EventEntity>): List<Long>

    @Update
    suspend fun update(event: EventEntity)

    @Delete
    suspend fun delete(event: EventEntity)

    @Query("DELETE FROM events WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM events WHERE id = :id")
    suspend fun getById(id: Long): EventEntity?

    @Query("SELECT * FROM events WHERE id = :id")
    fun observeById(id: Long): Flow<EventEntity?>

    /** 单日事件 */
    @Query("SELECT * FROM events WHERE date = :date ORDER BY isAllDay DESC, startTime ASC")
    fun observeByDate(date: Long): Flow<List<EventEntity>>

    /**
     * Phase 31：锚点**不晚于** [before] 的**重复事件**
     *
     * 查询层要用它把重复事件展开成「虚拟 occurrence」：
     * 锚点在上个月、但今天正好该发生的重复事件，在 `events` 表里
     * 根本查不到（它的 date 还是上个月）—— 只能靠规则展开。
     *
     * ## ⚠️ 为什么是 `<=` 而不是 `<`
     *
     * 「锚点正好是这一天」的重复事件，它**自己就是那天的 occurrence**。
     * 用 `<` 的话它既不在这一路的集合里、又被日视图按「重复事件不直接进结果」滤掉 ——
     * 两边都没有 → 今天的第一次 occurrence 凭空消失。
     * 改成 `<=` 让它进这一路，由展开器统一处理：
     * 规则命中那天就产出一次 occurrence、不命中（BYDAY 不含锚点那天）就不产出。
     */
    @Query("SELECT * FROM events WHERE rrule IS NOT NULL AND date <= :before ORDER BY date ASC")
    fun observeRecurringBefore(before: Long): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE date = :date ORDER BY isAllDay DESC, startTime ASC")
    suspend fun getByDate(date: Long): List<EventEntity>

    /**
     * Phase 20.7：与 `[dayStart, dayEnd)` 有交集的**带时刻**事件
     *
     * 跨午夜的事件（23:00 → 次日 01:00）的 [date] 字段是第一天，
     * 它的尾巴落在第二天 —— 只按 date 查，第二天就看不到它了。
     * 所以补一条「按时间区间查」的：startTime < dayEnd AND endTime > dayStart。
     *
     * 全天事件（startTime / endTime 为 null）不在这里 —— 它们按 date 归属。
     */
    @Query(
        "SELECT * FROM events WHERE startTime IS NOT NULL AND endTime IS NOT NULL " +
            "AND startTime < :dayEnd AND endTime > :dayStart " +
            "ORDER BY isAllDay DESC, startTime ASC"
    )
    fun observeOverlapping(dayStart: Long, dayEnd: Long): Flow<List<EventEntity>>

    /** 月视图：查询 [monthStart, monthEnd) 范围内的事件 */
    @Query("SELECT * FROM events WHERE date >= :monthStart AND date < :monthEnd ORDER BY date ASC, startTime ASC")
    fun observeMonthRange(monthStart: Long, monthEnd: Long): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE date >= :monthStart AND date < :monthEnd ORDER BY date ASC, startTime ASC")
    suspend fun getMonthRange(monthStart: Long, monthEnd: Long): List<EventEntity>

    /** 未来 N 天事件（首页"接下来"列表用）*/
    @Query("SELECT * FROM events WHERE date >= :today AND date < :futureEnd ORDER BY date ASC, startTime ASC")
    fun observeUpcoming(today: Long, futureEnd: Long): Flow<List<EventEntity>>

    /**
     * Phase 31：所有**设了提醒**且**带时刻**的事件（重建事件提醒闹钟用）
     *
     * 全天事件（startTime 为 null）不排闹钟 —— 它没有「提前 N 分钟」的语义。
     *
     * 这里只做「有哪些」的筛选，**不筛时间**：
     * 提醒时刻是 `startTime - reminder 分钟`，在 UseCase 里算更直白
     * （跟 [com.example.personalassistant.feature.task.domain.usecase.RebuildTaskRemindersUseCase] 同款做法）。
     */
    @Query(
        "SELECT * FROM events WHERE reminder IS NOT NULL AND startTime IS NOT NULL " +
            "ORDER BY startTime ASC"
    )
    suspend fun getEventsWithReminders(): List<EventEntity>

    @Query("DELETE FROM events WHERE date < :date")
    suspend fun deleteBefore(date: Long)

    /**
     * Phase 8 Sub-step 3：全局搜索 — 在 events 表 title / note / category 任一字段 LIKE 匹配。
     *
     * - :keyword 为已包好 `%...%` 的字符串
     * - 大小写敏感
     * - 排序：date ASC, startTime ASC
     */
    @Query(
        """
        SELECT * FROM events
        WHERE title LIKE :keyword ESCAPE '\'
           OR note LIKE :keyword ESCAPE '\'
           OR category LIKE :keyword ESCAPE '\'
        ORDER BY date ASC, startTime ASC
        """
    )
    fun searchEvents(keyword: String): Flow<List<EventEntity>>

    // ===== Phase 8 Sub-step 4：备份导出快照 =====

    @Query("SELECT * FROM events ORDER BY date ASC, startTime ASC")
    suspend fun getAllEvents(): List<EventEntity>

    // ===== Phase 8 Sub-step 9：按分类查询 =====

    /** 按 categoryId 观察事件列表 */
    @Query("SELECT * FROM events WHERE categoryId = :categoryId ORDER BY date ASC, startTime ASC")
    fun observeByCategory(categoryId: Long): Flow<List<EventEntity>>

    /** 按 categoryId 一次性查询 */
    @Query("SELECT * FROM events WHERE categoryId = :categoryId ORDER BY date ASC, startTime ASC")
    suspend fun getByCategory(categoryId: Long): List<EventEntity>

    // ==================== 备份导入批量操作 ====================

    /**
     * 清空事件表（备份导入用；等价于「读回全表再逐行删」，但只有 1 次 IO）。
     */
    @Query("DELETE FROM events")
    suspend fun clearAll(): Int

    // ===== Phase 30 P6.4：课程 → 日历事件 =====

    /**
     * 某门课生成的全部事件（幂等检查用）
     *
     * 走 `(linkedCourseId, linkedCourseDate)` 复合索引 —— 幂等键就是这两列。
     *
     * ⚠️ 用户手建的事件 `linkedCourseId` 是 null，**不在结果里** ——
     * 「覆盖生成」不该把用户自己建的事件删掉。
     */
    @Query("SELECT * FROM events WHERE linkedCourseId = :courseId ORDER BY date ASC, startTime ASC")
    suspend fun getByLinkedCourse(courseId: Long): List<EventEntity>

    /**
     * 删掉某门课生成的全部事件（覆盖模式用）
     *
     * @return 实际删掉的行数
     */
    @Query("DELETE FROM events WHERE linkedCourseId = :courseId")
    suspend fun deleteByLinkedCourse(courseId: Long): Int
}
