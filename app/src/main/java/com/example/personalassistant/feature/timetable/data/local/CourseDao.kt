package com.example.personalassistant.feature.timetable.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * 课程 DAO
 */
@Dao
interface CourseDao {

    // ===== 课程 CRUD =====

    /**
     * Phase 31：**REPLACE → `@Upsert`**
     *
     * 以前是 `@Insert(onConflict = REPLACE)`。SQLite 的 REPLACE 语义是
     * 「先 DELETE 冲突行、再 INSERT 新行」—— 删掉的是 `courses` 里的**父行**，
     * 而 `course_records.courseId` 的外键是 `ON DELETE CASCADE` →
     * **这门课的全部成绩记录被级联物理删除**，用户毫无提示，且绩点不落库
     * （实时换算），删掉即不可恢复。
     *
     * `@Upsert` 走「UPDATE-then-INSERT」：命中主键就 UPDATE，不删行，
     * **不触发 FK 级联**。id = 0 视为新行，走 INSERT。
     */
    @Upsert
    suspend fun insert(course: CourseEntity): Long

    /**
     * 批量插入（REPLACE）。
     *
     * ⚠️ 刻意**保留 REPLACE**：备份导入路径依赖「先 `clearAll()` 再全量插」的语义，
     * 那里要的就是「有冲突就以备份为准整行覆盖」。常规编辑路径**不要**用本方法，
     * 用单条的 [insert]。
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(courses: List<CourseEntity>)

    @Update
    suspend fun update(course: CourseEntity)

    @Delete
    suspend fun delete(course: CourseEntity)

    @Query("DELETE FROM courses WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM courses WHERE id = :id")
    suspend fun getById(id: Long): CourseEntity?

    @Query("SELECT * FROM courses WHERE semester = :semester ORDER BY dayOfWeek, startTime")
    fun observeBySemester(semester: String): Flow<List<CourseEntity>>

    /**
     * Phase 12：观察全部学期所有课程（用于「我」页 GPA 计算）。
     * 不带学期过滤，等价于全局扫表；GPA 计算只在「我」Tab 用一次，可接受。
     */
    @Query("SELECT * FROM courses")
    fun observeAll(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE semester = :semester AND dayOfWeek = :dayOfWeek ORDER BY startTime")
    fun observeBySemesterAndDay(semester: String, dayOfWeek: Int): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE semester = :semester ORDER BY dayOfWeek, startTime")
    suspend fun getBySemester(semester: String): List<CourseEntity>

    @Query("SELECT * FROM courses WHERE dayOfWeek = :dayOfWeek ORDER BY startTime")
    fun observeByDayOfWeek(dayOfWeek: Int): Flow<List<CourseEntity>>

    // ===== Phase 28 P6：按天查课（JOIN 课时表）=====

    /**
     * 按天查课（含课时）—— JOIN `course_sessions`
     *
     * ## 为什么必须 JOIN
     *
     * `courses.dayOfWeek` 只是**主时段镜像**（= 第一个课时的星期几）。
     * 一门课「周一 + 周三」两个课时时，按主时段查只能查到周一 ——
     * **周三的日历上看不到这门课**（漏课）。
     *
     * ## 返回什么
     *
     * 一行 = 一门课的一个课时（同一门课在这一天有几个课时就几行）。
     * 课程本体在 [CourseWithSessionRow.course]，课时信息在 `session*` 字段。
     *
     * ⚠️ 这里查不到「没有课时记录的老课程」—— 那种课由
     * [observeByDayOfWeek]（主时段镜像）兜底，两边合并才是完整的当天课程。
     *
     * ## Phase 30 P6.3：加学期过滤（修 P1 遗留 R6）
     *
     * 改之前只有 `WHERE s.dayOfWeek = :dayOfWeek` —— **没有任何学期条件**。
     * 用户有多个学期时，「周三第 3 节有哪些课」会把**所有学期**周三第 3 节的课
     * 全查出来：上学期的课、下学期的课混在一起。
     *
     * ## 学期语义（为什么是「严格相等」而不是「OR IS NULL」）
     *
     * - **[semester] 为 null → 不过滤**（全部学期都返回）。
     *   跟 `CalendarRepositoryImpl.isInCurrentSemester` 的
     *   `currentSemesterName == null ||` 分支一致 —— 没有当前学期时，
     *   本来就没有学期维度，不该凭空过滤掉一部分课。
     * - **[semester] 不为 null → `c.semester = :semester` 严格相等**。
     *   于是**课程自己没归学期**（`c.semester IS NULL`）的课**不会**出现。
     *   这跟日历页的既有口径**逐字一致**（`isInCurrentSemester` 同款），理由也相同：
     *   这类数据只可能来自「删掉了学期行」（外键 `ON DELETE SET NULL`）或旧备份导入 ——
     *   它本来就「不属于任何学期」，算进当前学期反而会造出
     *   「上学期删了但课还赖在日历上」的幽灵课程。
     *
     * ⚠️ 刻意**不用** `OR c.semester IS NULL`：那会让本方法与日历页
     * （[observeBySessionDays] + 内存层 `isInCurrentSemester`）口径分叉 ——
     * 两个「语义相同」的方法给出不同结果，比都不加过滤更难排查。
     *
     * @param semester 学期名；null = 不过滤（返回全部学期）
     * @param dayOfWeek 1=周一 … 7=周日
     */
    @Query(
        """
        SELECT c.id, c.name, c.teacher, c.location, c.dayOfWeek, c.startTime, c.endTime,
               c.color, c.semester, c.weeks, c.reminderMinutes, c.note, c.credit, c.gradePoint,
               c.createdAt, c.updatedAt,
               s.id AS sessionId,
               s.dayOfWeek AS sessionDayOfWeek,
               s.startTime AS sessionStartTime,
               s.endTime AS sessionEndTime,
               s.sortOrder AS sessionSortOrder,
               s.teacher AS sessionTeacher,
               s.location AS sessionLocation,
               s.weeks AS sessionWeeks
        FROM courses c
        INNER JOIN course_sessions s ON s.courseId = c.id
        WHERE s.dayOfWeek = :dayOfWeek
          AND (:semester IS NULL OR c.semester = :semester)
        ORDER BY s.startTime, c.id, s.sortOrder, s.id
        """
    )
    fun observeBySessionDay(semester: String?, dayOfWeek: Int): Flow<List<CourseWithSessionRow>>

    /**
     * 一次拿多个 dayOfWeek 的「课程 × 课时」（月汇总用）
     *
     * 语义同 [observeBySessionDay]，只是把「某一天」换成「这若干天」。
     *
     * ⚠️ 本方法**没有**学期参数 —— 它的调用方（日历页）走的是
     * 「拉全量 → 内存层用 `isInCurrentSemester` 过滤」这条路，
     * 因为镜像兜底那条查询（`observeByDayOfWeekIn`）没有学期参数。
     * 学期口径与 [observeBySessionDay] 一致，只是落点不同（内存层 vs SQL 层）。
     */
    @Query(
        """
        SELECT c.id, c.name, c.teacher, c.location, c.dayOfWeek, c.startTime, c.endTime,
               c.color, c.semester, c.weeks, c.reminderMinutes, c.note, c.credit, c.gradePoint,
               c.createdAt, c.updatedAt,
               s.id AS sessionId,
               s.dayOfWeek AS sessionDayOfWeek,
               s.startTime AS sessionStartTime,
               s.endTime AS sessionEndTime,
               s.sortOrder AS sessionSortOrder,
               s.teacher AS sessionTeacher,
               s.location AS sessionLocation,
               s.weeks AS sessionWeeks
        FROM courses c
        INNER JOIN course_sessions s ON s.courseId = c.id
        WHERE s.dayOfWeek IN (:days)
        ORDER BY s.dayOfWeek, s.startTime, c.id, s.sortOrder, s.id
        """
    )
    fun observeBySessionDays(days: List<Int>): Flow<List<CourseWithSessionRow>>

    /**
     * 检测同一学期、同一星期的时间冲突
     * 返回与给定时间段重叠的课程
     *
     * ## Phase 28 P6：改成按**课时**判定
     *
     * Phase 28 之前 `courses` 表一行 = 一个上课时段（星期几 + 起止时间都在这一行里），
     * 直接查那三列就够了。
     * 之后一门课 = 课程本体 + N 个课时（`course_sessions` 表），
     * `courses.dayOfWeek / startTime / endTime` 退化成**第一个课时的冗余镜像**，
     * 真实排课在 `course_sessions` 里。
     *
     * 继续按镜像查的后果：一门课「周一 + 周三」两个课时时，
     * **周三那节撞了也检测不到** —— 事件冲突检测
     * （`DetectEventLiveConflictsUseCase` / `DetectEventSavedConflictsUseCase`）
     * 和课程冲突检测（`TimetableRepositoryImpl.findConflicts`）全部漏判。
     *
     * ## 为什么是 LEFT JOIN + COALESCE
     *
     * - `LEFT JOIN course_sessions`：把课时表 JOIN 进来，才能按**课时**判定。
     *   用 LEFT 而不是 INNER，是为了**没有课时记录的老课程**
     *   （Phase 28 之前建的 / 旧备份导入的）不被整门丢掉 —— 它们课时表里没有行，
     *   INNER JOIN 会直接消失。
     * - `COALESCE(s.xxx, c.xxx)`：JOIN 不到课时时（`s.xxx` 为 NULL）回落到**主时段镜像**，
     *   老课程仍按它唯一的那一个时段参与判定 —— 与 Phase 28 改造前**逐字一致**。
     *
     * ## 为什么是 DISTINCT
     *
     * 一门课有多个课时时，JOIN 会出多行；只要**任意一个**课时撞上就整门命中。
     * `DISTINCT c.*` 把这几行合并成一行 —— 返回类型是 `List<CourseEntity>`，
     * 一门课只能出现一次（调用方拿它去数冲突门数，重复计数就是错的）。
     *
     * ## 返回的仍然是「课程本体」
     *
     * 命中的是哪一个课时不会体现在返回值里（类型不变，调用方不用改）。
     * 需要知道具体撞的是哪个课时的场景，由调用方按
     * `Course.sessions` 自己判定 —— `CourseEntity.toDomain()` 不带课时，
     * 课程级 `weeks` 过滤仍走 `Course.appliesToWeek`。
     */
    @Query(
        """
        SELECT DISTINCT c.* FROM courses c
        LEFT JOIN course_sessions s ON s.courseId = c.id
        WHERE c.semester = :semester
          AND c.id != :excludeId
          AND COALESCE(s.dayOfWeek, c.dayOfWeek) = :dayOfWeek
          AND COALESCE(s.startTime, c.startTime) < :endTime
          AND COALESCE(s.endTime, c.endTime) > :startTime
        """
    )
    suspend fun findConflicts(
        semester: String,
        dayOfWeek: Int,
        startTime: Int,
        endTime: Int,
        excludeId: Long = -1L
    ): List<CourseEntity>

    @Query("SELECT COUNT(*) FROM courses WHERE semester = :semester")
    suspend fun countBySemester(semester: String): Int

    /**
     * Phase 8 Sub-step 3：全局搜索 — 在 courses 表 name / teacher / location / note 任一字段 LIKE 匹配。
     *
     * - :keyword 为已包好 `%...%` 的字符串
     * - 大小写敏感
     * - 排序：dayOfWeek ASC, startTime ASC
     */
    @Query(
        """
        SELECT * FROM courses
        WHERE name LIKE :keyword ESCAPE '\'
           OR teacher LIKE :keyword ESCAPE '\'
           OR location LIKE :keyword ESCAPE '\'
           OR note LIKE :keyword ESCAPE '\'
        ORDER BY dayOfWeek ASC, startTime ASC
        """
    )
    fun searchCourses(keyword: String): Flow<List<CourseEntity>>

    // ===== Phase 8 Sub-step 4：备份导出快照 =====

    @Query("SELECT * FROM courses")
    suspend fun getAllCourses(): List<CourseEntity>

    /**
     * 一次拿多个 dayOfWeek 的课程（性能优化）。
     *
     * 月汇总原本要对 1..7 各 observe 一次（共 7 条独立 Room 查询），
     * 这里改成单条 `IN` 查询 —— 查询次数 7 → 1，结果等价。
     *
     * ⚠️ 排序与 [observeByDayOfWeek] 保持一致：两者都不加 ORDER BY，
     * 走 SQLite 自然序（rowid），所以同一个 dayOfWeek 内部的相对顺序前后完全相同。
     */
    @Query("SELECT * FROM courses WHERE dayOfWeek IN (:days)")
    fun observeByDayOfWeekIn(days: List<Int>): Flow<List<CourseEntity>>

    /**
     * 清空课程表（备份导入用；等价于「读回全表再逐行删」，但只有 1 次 IO）。
     */
    @Query("DELETE FROM courses")
    suspend fun clearAll(): Int

    /**
     * 把 semester 列中等于 [oldName] 的引用替换为 [newName]。
     * 用 @Query 直接做批量更新，避免一条条 update 的 N 次事务。
     */
    @Query("UPDATE courses SET semester = :newName WHERE semester = :oldName")
    suspend fun renameSemesterReferences(oldName: String, newName: String)
}

/**
 * 学期 DAO
 */
@Dao
interface SemesterDao {

    /**
     * Phase 31：**REPLACE → `@Upsert`**
     *
     * 以前是 `@Insert(onConflict = REPLACE)`。REPLACE 撞上 `name` 唯一索引时
     * 会「先 DELETE 旧行、再 INSERT」→ `courses.semester`（外键 `ON DELETE SET NULL`）
     * 被置空 → **该学期所有课程从课表上消失**。
     *
     * `@Upsert` 按**主键**走 UPDATE-then-INSERT，不删行 → 课程引用安然无恙。
     *
     * ⚠️ 注意：`@Upsert` 认的是主键 id，不是 `name` 唯一索引。
     * 所以调用方必须**先把 name 对应的现有行查出来、带上它的 id**，
     * 否则 id=0 会被当成新行走 INSERT → 撞 `name` 唯一索引。
     * 这条约束由 [com.example.personalassistant.feature.timetable.domain.usecase.CreateSemesterUseCase]
     * 与 [com.example.personalassistant.feature.timetable.domain.usecase.UpdateSemesterUseCase]
     * 负责（它们都会先 `getSemesterByName` 拿到已有行）。
     */
    @Upsert
    suspend fun insert(semester: SemesterEntity): Long

    /**
     * 批量插入学期（REPLACE，与 [insert] 一致）。
     *
     * ⚠️ 刻意**保留 REPLACE**：备份导入路径依赖「先 `clearAll()` 再全量插」的语义。
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(semesters: List<SemesterEntity>): List<Long>

    /**
     * 清空学期表（备份导入用；等价于「读回全表再逐行删」，但只有 1 次 IO）。
     */
    @Query("DELETE FROM semesters")
    suspend fun clearAll(): Int

    @Update
    suspend fun update(semester: SemesterEntity)

    @Delete
    suspend fun delete(semester: SemesterEntity)

    @Query("SELECT * FROM semesters ORDER BY startDate DESC")
    fun observeAll(): Flow<List<SemesterEntity>>

    @Query("SELECT * FROM semesters ORDER BY startDate DESC")
    suspend fun getAll(): List<SemesterEntity>

    @Query("SELECT * FROM semesters WHERE name = :name")
    suspend fun getByName(name: String): SemesterEntity?

    @Query("SELECT * FROM semesters WHERE isCurrent = 1 LIMIT 1")
    suspend fun getCurrent(): SemesterEntity?

    @Query("SELECT * FROM semesters WHERE isCurrent = 1 LIMIT 1")
    fun observeCurrent(): Flow<SemesterEntity?>

    // ===== Phase 8 Sub-step 4：按 id 删除（导入时清理旧数据）=====

    @Query("DELETE FROM semesters WHERE id = :id")
    suspend fun deleteById(id: Long)

    /**
     * 切换当前学期：在事务内先把所有 isCurrent 设为 false，再把目标设为 true
     */
    @Query("UPDATE semesters SET isCurrent = 0")
    suspend fun clearCurrent()

    @Query("UPDATE semesters SET isCurrent = 1 WHERE name = :name")
    suspend fun setCurrent(name: String)
}
