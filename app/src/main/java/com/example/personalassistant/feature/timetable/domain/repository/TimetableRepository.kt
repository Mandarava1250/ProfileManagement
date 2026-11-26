package com.example.personalassistant.feature.timetable.domain.repository

import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.model.Semester
import kotlinx.coroutines.flow.Flow

/**
 * 课表仓储接口
 *
 * - 所有返回 Flow 的方法响应数据库变更
 * - 所有写入方法为 suspend，事务边界由实现层负责
 */
interface TimetableRepository {

    // ===== Course =====

    /** 获取某学期全部课程（响应式）*/
    fun observeCoursesBySemester(semester: String): Flow<List<Course>>

    /**
     * Phase 12：观察全部学期所有课程（用于「我」页 GPA 计算）。
     * 不带学期过滤。
     */
    fun observeAllCourses(): Flow<List<Course>>

    /** 获取某学期某天的课程（响应式）*/
    fun observeCoursesByDay(semester: String, dayOfWeek: Int): Flow<List<Course>>

    /** 按 id 查询 */
    suspend fun getCourseById(id: Long): Course?

    /** 检测冲突（返回与给定时间段重叠的课程；excludeId 通常是被编辑课程自身的 id）*/
    suspend fun findConflicts(
        semester: String?,
        dayOfWeek: Int,
        startTime: Int,
        endTime: Int,
        excludeId: Long = -1L,
    ): List<Course>

    /** 新增或更新课程；返回新 id 或已存在 id */
    suspend fun upsertCourse(course: Course): Long

    // ===== Phase 28：一门课多课时 =====

    /**
     * 观察课程（含**全部课时**）
     *
     * @param semester 学期名；**null = 全部学期**（与「未归学期的课撞所有学期」的口径一致）
     *
     * 返回的每个 [Course] 的 [Course.sessions] 至少有一个元素 ——
     * 课程在课时表里没有记录时，用 `courses` 表的三列镜像兜底出一个单课时。
     */
    fun observeCoursesWithSessions(semester: String?): Flow<List<Course>>

    /** 按 id 取单门课（含全部课时）；课程不存在返回 null */
    suspend fun getCourseWithSessions(courseId: Long): Course?

    /**
     * 整门课一次性保存（**事务**）
     *
     * 事务内做四件事：
     * 1. upsert `courses` 行 → 拿到 courseId
     * 2. 删掉这门课原有的全部课时
     * 3. 插入新的全部课时
     * 4. 回写 `courses` 表的三列镜像 = 第一个课时的 dayOfWeek / startTime / endTime
     *
     * @return 课程 id
     */
    suspend fun upsertCourseWithSessions(course: Course): Long

    /**
     * 找出与给定课时冲突的其它课程（逐课时检测）
     *
     * @param semester 学期名；**null = 跨全部学期**
     *   （未归学期的课，撞了任何学期的课都要报 —— 这是既有 [findConflicts] 的口径，不能丢）
     * @param session 要检测的课时
     * @param excludeCourseId 要排除的课程 id（通常是被编辑的课程自己）
     * @param sessionWeeks 我方这一节的**周次规则**（已含「课时自己的 weeks 优先、否则回落课程级」的解析）。
     *   null / 空串 = 全学期。用来判定「周次有没有公共部分」——
     *   「1-8 周」和「9-16 周」一次都不会同时上 → 不算冲突。
     * @param weekNumber **收窄到哪一周**；null = 「任意一周撞上都算」（= 规则级相交）。
     *
     *   ⚠️ 保存课程时一般传 null —— 一门课整个学期生效，
     *   按单周收窄会漏掉别的周次的冲突（漏报比误报危险得多）。
     *   只有确实只关心单周的调用方才传具体周号。
     *
     * ⚠️ 排除整门课意味着「同一门课的两个课时互相重叠」**查不出来** ——
     * 那类冲突要在 [com.example.personalassistant.feature.timetable.domain.usecase.UpsertCourseUseCase]
     * 里单独检查。
     *
     * ## 判定口径在哪
     *
     * 统一走 [com.example.personalassistant.feature.timetable.domain.util.SessionConflictMatcher] ——
     * Repository 与 UseCase 共用同一份判定，不会出现「这边说撞、那边说没撞」。
     */
    suspend fun findSessionConflicts(
        semester: String?,
        session: CourseSession,
        excludeCourseId: Long,
        sessionWeeks: String? = null,
        weekNumber: Int? = null,
    ): List<Course>

    /** 删除课程 */
    suspend fun deleteCourse(id: Long)

    /** 切换学期（事务：清空所有 isCurrent，置目标为 true）*/
    suspend fun switchSemester(name: String)

    // ===== Semester =====

    /** 观察全部学期 */
    fun observeAllSemesters(): Flow<List<Semester>>

    /** 观察当前学期 */
    fun observeCurrentSemester(): Flow<Semester?>

    /** 按名称取学期 */
    suspend fun getSemesterByName(name: String): Semester?

    /** 新增或更新学期 */
    suspend fun upsertSemester(semester: Semester)

    /**
     * 把 Course.semester 列中所有 `oldName` 引用替换为 `newName`。
     * 配合 [UpdateSemesterUseCase] 用于"重命名学期"时保持引用一致。
     */
    suspend fun renameSemesterReferences(oldName: String, newName: String)

    /** 删除学期 */
    suspend fun deleteSemester(name: String)

    // ===== Phase 8 Sub-step 3 全局搜索 =====

    /**
     * 关键字搜索课程（在 name / teacher / location / note 任一字段 LIKE 匹配）。
     *
     * - [keyword] 接收**已包好 `%...%` 通配符**的字符串
     * - 区分大小写
     */
    fun searchCourses(keyword: String): Flow<List<Course>>

    // ===== Phase 30 P6：课时例外（调课 / 请假） =====

    /**
     * 观察全部课时例外
     *
     * 例外是「某门课在某一天的偏离」—— 停课 / 改期。
     * 课表本身是每周重复的规则，例外**不改规则**，只覆盖那一天。
     */
    fun observeCourseSessionExceptions(): Flow<List<CourseSessionException>>

    /**
     * 观察某段日期区间内的例外（**左闭右开**）
     *
     * 提醒调度要靠它把排提醒的窗口从「今天起 4 周」扩到「覆盖全部例外」——
     * 调课到第 5 周之后，那天的课也得响。
     */
    fun observeCourseSessionExceptionsInRange(
        fromMillis: Long,
        toMillis: Long,
    ): Flow<List<CourseSessionException>>

    /** 观察某门课的全部例外 */
    fun observeCourseSessionExceptionsByCourse(courseId: Long): Flow<List<CourseSessionException>>

    /**
     * 记一条例外
     *
     * 同一门课同一天**只保留一条**（数据库唯一索引 + REPLACE）——
     * 再记一次调课会替换掉原来那条，而不是留下两条互相打架的记录。
     *
     * @return 行 id（替换时是**新** id —— 旧 id 会失效）
     */
    suspend fun upsertCourseSessionException(exception: CourseSessionException): Long

    /** 撤销一条例外（撤调课 / 取消请假） */
    suspend fun deleteCourseSessionException(id: Long)
}