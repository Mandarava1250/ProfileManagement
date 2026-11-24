package com.example.personalassistant.feature.calendar.domain.usecase.fake

import com.example.personalassistant.feature.timetable.data.local.CourseDao
import com.example.personalassistant.feature.timetable.data.local.CourseEntity
import com.example.personalassistant.feature.timetable.data.local.CourseSessionEntity
import com.example.personalassistant.feature.timetable.data.local.CourseWithSessionRow
import com.example.personalassistant.feature.timetable.data.local.SemesterDao
import com.example.personalassistant.feature.timetable.data.local.SemesterEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Phase 8 Sub-step 9 Step 4：测试用 FakeCourseDao
 *
 * 只 stub 了 [findConflicts]，其他方法返回占位 / 抛错。
 *
 * 设计取舍：手写 fake 而不是引入 mockk（项目目前未依赖），
 * fake 接收 [CourseEntity] 列表作为种子数据，findConflicts 按 DAO 的语义过滤。
 *
 * ## Phase 30：课时表也进 fake 了
 *
 * 真 DAO 的 `findConflicts` 改成按**课时**判定
 * （`LEFT JOIN course_sessions` + `COALESCE` 回落主时段镜像），
 * fake 如果还只按镜像判定，就会和真库行为不一致 ——
 * 「周一 + 周三」两个课时的课，周三那节在真库算冲突、在 fake 不算。
 *
 * 所以 fake 里加了一份 `courseId → 课时列表` 的内存表（[seedSessions]）：
 * - **有课时** → 按课时判定（与真库 JOIN 出来的行一致）
 * - **没有课时** → 回落主时段镜像（与真库 `COALESCE` 的回落一致）
 */
class FakeCourseDao : CourseDao {
    private val store = mutableMapOf<Long, CourseEntity>()

    /** courseId → 该门课的课时（真库里是 `course_sessions` 表） */
    private val sessions = mutableMapOf<Long, List<CourseSessionEntity>>()

    fun seed(vararg entities: CourseEntity) {
        entities.forEach { store[it.id] = it }
    }

    fun seed(entities: List<CourseEntity>) {
        entities.forEach { store[it.id] = it }
    }

    /**
     * 播种某门课的课时（真库 = 往 `course_sessions` 插几行）
     *
     * 不播种 → 该门课按**主时段镜像**参与判定（对应 SQL 里的 `COALESCE` 回落）。
     */
    fun seedSessions(courseId: Long, vararg rows: CourseSessionEntity) {
        sessions[courseId] = rows.toList()
    }

    fun seedSessions(courseId: Long, rows: List<CourseSessionEntity>) {
        sessions[courseId] = rows
    }

    /**
     * 这门课参与冲突判定的时段窗口
     *
     * - 有课时 → 用课时（真库 JOIN `course_sessions` 的行）
     * - 没有课时 → 用主时段镜像（真库 `COALESCE(s.xxx, c.xxx)` 的回落分支）
     */
    private fun CourseEntity.conflictWindows(): List<Triple<Int, Int, Int>> {
        val rows = sessions[id].orEmpty()
        return if (rows.isEmpty()) {
            listOf(Triple(dayOfWeek, startTime, endTime))
        } else {
            rows.map { Triple(it.dayOfWeek, it.startTime, it.endTime) }
        }
    }

    /**
     * Phase 30：按**课时**判定冲突（与真库的新 SQL 同口径）
     *
     * 真库 SQL：`LEFT JOIN course_sessions` + `COALESCE` 回落镜像 + `DISTINCT c.*`。
     * fake 这边：任一时段窗口命中即算冲突，且一门课只返回一次（filter 的天然语义）。
     */
    override suspend fun findConflicts(
        semester: String,
        dayOfWeek: Int,
        startTime: Int,
        endTime: Int,
        excludeId: Long,
    ): List<CourseEntity> = store.values.filter { c ->
        c.semester == semester &&
            c.id != excludeId &&
            c.conflictWindows().any { (windowDow, windowStart, windowEnd) ->
                windowDow == dayOfWeek && windowStart < endTime && windowEnd > startTime
            }
    }

    // ===== 占位实现（未在 UseCase 测试中使用） =====

    override suspend fun insert(course: CourseEntity): Long {
        store[course.id] = course
        return course.id
    }

    override suspend fun insertAll(courses: List<CourseEntity>) {
        courses.forEach { store[it.id] = it }
    }

    override suspend fun update(course: CourseEntity) {
        store[course.id] = course
    }

    override suspend fun delete(course: CourseEntity) {
        store.remove(course.id)
        sessions.remove(course.id)
    }

    override suspend fun deleteById(id: Long) {
        store.remove(id)
        sessions.remove(id)
    }

    override suspend fun getById(id: Long): CourseEntity? = store[id]

    override fun observeBySemester(semester: String): Flow<List<CourseEntity>> =
        flowOf(store.values.filter { it.semester == semester })

    /**
     * Phase 12：观察全部课程
     */
    override fun observeAll(): Flow<List<CourseEntity>> = flowOf(store.values.toList())

    override fun observeBySemesterAndDay(semester: String, dayOfWeek: Int): Flow<List<CourseEntity>> =
        flowOf(store.values.filter { it.semester == semester && it.dayOfWeek == dayOfWeek })

    override suspend fun getBySemester(semester: String): List<CourseEntity> =
        store.values.filter { it.semester == semester }

    override fun observeByDayOfWeek(dayOfWeek: Int): Flow<List<CourseEntity>> =
        flowOf(store.values.filter { it.dayOfWeek == dayOfWeek })

    /**
     * Phase 28 P6：按天查课（JOIN 课时表）
     *
     * Phase 30：
     * - 有播种课时（[seedSessions]）→ 用真课时出多行（真库 JOIN `course_sessions` 的行）
     * - 没播种的（老课程）→ 用**主时段镜像**顶一个课时，
     *   语义上等价于「这门课只有主时段那一个课时」，
     *   也跟真库 `COALESCE(s.xxx, c.xxx)` 的回落分支一致。
     */
    override fun observeBySessionDay(semester: String?, dayOfWeek: Int): Flow<List<CourseWithSessionRow>> =
        flowOf(
            store.values.flatMap { it.sessionRows() }
                .filter { it.sessionDayOfWeek == dayOfWeek }
                // Phase 30 P6.3：学期过滤（跟真库 SQL 同款口径）
                // - semester == null → 不过滤
                // - semester != null → 严格相等（没归学期的课不出现）
                .filter { semester == null || it.course.semester == semester },
        )

    /** Phase 28 P6：一次拿多天（语义同 [observeBySessionDay]） */
    override fun observeBySessionDays(days: List<Int>): Flow<List<CourseWithSessionRow>> =
        flowOf(store.values.flatMap { it.sessionRows() }.filter { it.sessionDayOfWeek in days })

    /**
     * 这门课的「课程 × 课时」行
     *
     * - 有播种课时 → 每个课时一行（对应真库 JOIN 出来的行）
     * - 没有课时 → 用主时段镜像顶一行（老数据兜底）
     */
    private fun CourseEntity.sessionRows(): List<CourseWithSessionRow> {
        val rows = sessions[id].orEmpty()
        if (rows.isEmpty()) return listOf(toSessionRow())
        return rows.map { row ->
            CourseWithSessionRow(
                course = this,
                sessionId = row.id,
                sessionDayOfWeek = row.dayOfWeek,
                sessionStartTime = row.startTime,
                sessionEndTime = row.endTime,
                sessionSortOrder = row.sortOrder,
                // Phase 28 P10：课时自己的教师 / 地点（空串 = 沿用课程级，这里原样透传）
                sessionTeacher = row.teacher,
                sessionLocation = row.location,
                // Phase 29：课时自己的周次（null = 沿用课程级，这里原样透传）
                sessionWeeks = row.weeks,
            )
        }
    }

    /** 把课程行包装成「课程 × 课时」行（课时 = 主时段镜像；老数据兜底用） */
    private fun CourseEntity.toSessionRow(): CourseWithSessionRow = CourseWithSessionRow(
        course = this,
        sessionId = 0L,
        sessionDayOfWeek = dayOfWeek,
        sessionStartTime = startTime,
        sessionEndTime = endTime,
        sessionSortOrder = 0,
        // Phase 28 P10：课时自己的教师 / 地点（这里跟课程级一致）
        sessionTeacher = teacher,
        sessionLocation = location,
        // Phase 29：课时自己的周次（null = 沿用课程级）
        sessionWeeks = null,
    )

    /** 性能优化：一次拿多个 dayOfWeek 的课程（与真 DAO 的 IN 查询语义一致）。 */
    override fun observeByDayOfWeekIn(days: List<Int>): Flow<List<CourseEntity>> =
        flowOf(store.values.filter { it.dayOfWeek in days })

    override suspend fun countBySemester(semester: String): Int =
        store.values.count { it.semester == semester }

    override fun searchCourses(keyword: String): Flow<List<CourseEntity>> = flowOf(emptyList())

    override suspend fun getAllCourses(): List<CourseEntity> = store.values.toList()

    /**
     * 性能优化（v14）：CourseDao 新增的整表清空（备份导入用）。
     *
     * Phase 30：课时表一起清（真库 `course_sessions` 是 `courses` 的子表，
     * 删课连带删课时；整表清空同理，不能留孤儿行）。
     */
    override suspend fun clearAll(): Int {
        val size = store.size
        store.clear()
        sessions.clear()
        return size
    }

    /**
     * Phase 8 Sub-step 4 备用：批量重命名学期引用
     */
    override suspend fun renameSemesterReferences(oldName: String, newName: String) {
        store.replaceAll { _, v -> if (v.semester == oldName) v.copy(semester = newName) else v }
    }
}

/**
 * Phase 8 Sub-step 9 Step 4：测试用 FakeSemesterDao
 *
 * 只 stub 了 [getCurrent]，其他方法返回占位 / 抛错。
 */
class FakeSemesterDao(
    private val current: SemesterEntity? = null,
) : SemesterDao {
    private val store = mutableMapOf<String, SemesterEntity>().apply {
        current?.let { put(it.name, it) }
    }

    override suspend fun getCurrent(): SemesterEntity? = current

    // ===== 占位实现 =====

    override suspend fun insert(semester: SemesterEntity): Long {
        store[semester.name] = semester
        return semester.name.hashCode().toLong()
    }

    /**
     * 性能优化（v14）：SemesterDao 新增的批量插入接口（备份导入用）。
     */
    override suspend fun insertAll(semesters: List<SemesterEntity>): List<Long> {
        semesters.forEach { store[it.name] = it }
        return semesters.map { it.name.hashCode().toLong() }
    }

    /** 性能优化（v14）：整表清空（备份导入用）。 */
    override suspend fun clearAll(): Int {
        val size = store.size
        store.clear()
        return size
    }

    override suspend fun update(semester: SemesterEntity) {
        store[semester.name] = semester
    }

    override suspend fun delete(semester: SemesterEntity) {
        store.remove(semester.name)
    }

    override fun observeAll(): Flow<List<SemesterEntity>> = flowOf(store.values.toList())

    override suspend fun getAll(): List<SemesterEntity> = store.values.toList()

    override suspend fun getByName(name: String): SemesterEntity? = store[name]

    override fun observeCurrent(): Flow<SemesterEntity?> = flowOf(current)

    override suspend fun deleteById(id: Long) {
        store.values.removeAll { it.name.hashCode().toLong() == id }
    }

    override suspend fun clearCurrent() {
        store.replaceAll { _, v -> v.copy(isCurrent = false) }
    }

    override suspend fun setCurrent(name: String) {
        store.replaceAll { _, v -> v.copy(isCurrent = v.name == name) }
    }
}