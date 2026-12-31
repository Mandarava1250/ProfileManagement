package com.example.personalassistant.feature.timetable.data.repository

import androidx.room.withTransaction
import com.example.personalassistant.core.utils.LikeEscape
import com.example.personalassistant.core.database.AppDatabase
import com.example.personalassistant.core.di.DefaultDispatcher
import com.example.personalassistant.core.di.IoDispatcher
import com.example.personalassistant.feature.timetable.data.local.CourseDao
import com.example.personalassistant.feature.timetable.data.local.CourseSessionDao
import com.example.personalassistant.feature.timetable.data.local.CourseSessionExceptionDao
import com.example.personalassistant.feature.timetable.data.local.SemesterDao
import com.example.personalassistant.feature.timetable.data.mapper.toDomain
import com.example.personalassistant.feature.timetable.data.mapper.toDomainWithSessions
import com.example.personalassistant.feature.timetable.data.mapper.toEntity
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.model.Semester
import com.example.personalassistant.feature.timetable.domain.repository.TimetableRepository
import com.example.personalassistant.feature.timetable.domain.util.SessionConflictMatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 课表仓储实现
 *
 *  - CourseDao.findConflicts 接受非空 semester 与 excludeId
 *  - 切换学期必须事务：清空 isCurrent + 置目标
 *  - upsertCourse 复用 CourseDao.insert（OnConflictStrategy.REPLACE）天然支持新增/更新
 *  - semester 为 null 时，跨学期按 dayOfWeek + 时间区间查冲突（取一次 Flow 首值）
 *
 * ## Phase 28：课时（sessions）
 *
 * 「一门课多课时」的数据落在两张表上（`courses` + `course_sessions`），
 * 所以读路径要做**合并**、写路径要做**事务**：
 * - 读：合并时用 [toDomainWithSessions]，它在「没有课时记录」时会用主时段镜像兜底出单课时
 * - 写：[upsertCourseWithSessions] 在一个事务里完成「upsert 课程 + 换掉课时 + 同步三列镜像」
 */
@Singleton
class TimetableRepositoryImpl @Inject constructor(
    private val appDatabase: AppDatabase,
    private val courseDao: CourseDao,
    private val courseSessionDao: CourseSessionDao,
    private val courseSessionExceptionDao: CourseSessionExceptionDao,
    private val semesterDao: SemesterDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    @DefaultDispatcher private val computationDispatcher: CoroutineDispatcher,
) : TimetableRepository {

    override fun observeCoursesBySemester(semester: String): Flow<List<Course>> =
        courseDao.observeBySemester(semester).map { list -> list.map { it.toDomain() } }

    override fun observeAllCourses(): Flow<List<Course>> =
        courseDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeCoursesByDay(semester: String, dayOfWeek: Int): Flow<List<Course>> =
        courseDao.observeBySemesterAndDay(semester, dayOfWeek).map { list -> list.map { it.toDomain() } }

    override suspend fun getCourseById(id: Long): Course? = withContext(ioDispatcher) {
        courseDao.getById(id)?.toDomain()
    }

    override suspend fun findConflicts(
        semester: String?,
        dayOfWeek: Int,
        startTime: Int,
        endTime: Int,
        excludeId: Long,
    ): List<Course> = withContext(ioDispatcher) {
        if (semester == null) {
            // 跨学期：取所有同 dayOfWeek 的课程，再按时间区间手工过滤
            courseDao.observeByDayOfWeek(dayOfWeek).first()
                .filter { it.startTime < endTime && it.endTime > startTime && it.id != excludeId }
        } else {
            courseDao.findConflicts(
                semester = semester,
                dayOfWeek = dayOfWeek,
                startTime = startTime,
                endTime = endTime,
                excludeId = excludeId,
            )
        }.map { it.toDomain() }
    }

    override suspend fun upsertCourse(course: Course): Long = withContext(ioDispatcher) {
        courseDao.insert(course.toEntity())
    }

    // ===== Phase 28：一门课多课时 =====

    /**
     * 观察课程（含全部课时）
     *
     * ## 为什么用 combine(课程流, 全量课时流) 而不是 flatMapLatest(按 id 查课时)
     *
     * 课表里的课程数量是几十级别，一次把课时全量拿回来在内存里按 courseId 分组，
     * 比「先查课程 → 再按 id 查课时 → 再合并」少一次往返，
     * 而且 flow 链只有两层（不会越串越深）。
     *
     * @param semester null = 全部学期
     */
    override fun observeCoursesWithSessions(semester: String?): Flow<List<Course>> {
        val courseFlow = if (semester == null) {
            courseDao.observeAll()
        } else {
            courseDao.observeBySemester(semester)
        }
        return combine(courseFlow, courseSessionDao.observeAll()) { courseEntities, sessionEntities ->
            val sessionsByCourse = sessionEntities.groupBy { it.courseId }
            courseEntities.map { entity ->
                entity.toDomainWithSessions(sessionsByCourse[entity.id].orEmpty())
            }
        }.flowOn(computationDispatcher)
    }

    override suspend fun getCourseWithSessions(courseId: Long): Course? = withContext(ioDispatcher) {
        val entity = courseDao.getById(courseId) ?: return@withContext null
        entity.toDomainWithSessions(courseSessionDao.getByCourseId(courseId))
    }

    /**
     * 整门课一次性保存（事务）
     *
     * 事务内：upsert 课程 → 删旧课时 → 插新课时 → 同步三列镜像。
     * 中间态对外不可见（要么全成功，要么全回滚）。
     */
    override suspend fun upsertCourseWithSessions(course: Course): Long = withContext(ioDispatcher) {
        appDatabase.withTransaction {
            // 按 sortOrder 排序后**重新编号**（0,1,2…）：
            // - 保证 `(courseId, sortOrder)` 唯一索引不炸（调用方传重复 sortOrder 也不会崩）
            // - 保留调用方的相对顺序（sortOrder 的本意就是「课程内的显示顺序」）
            val sessions = course.sessions.sortedBy { it.sortOrder }
            val first = sessions.firstOrNull()

            // 三列镜像 = 第一个课时；没有课时时保持课程自身的值（= 语义上「只有主时段」）
            val entity = course.toEntity().copy(
                dayOfWeek = first?.dayOfWeek ?: course.dayOfWeek,
                startTime = first?.startTime ?: course.startTime,
                endTime = first?.endTime ?: course.endTime,
            )
            // Phase 31：`@Upsert` 的返回值在「走 UPDATE 分支」时不保证是真实 rowId
            // （Room 生成代码可能返回 -1）。这里**不依赖**它的返回值：
            // 已有课程（id > 0）的 rowId 就是它自己的 id；只有新插入才用返回值。
            val insertedId = courseDao.insert(entity)
            val courseId = if (entity.id > 0L) entity.id else insertedId

            courseSessionDao.deleteByCourseId(courseId)
            if (sessions.isNotEmpty()) {
                courseSessionDao.insertAll(
                    sessions.mapIndexed { index, session ->
                        session.toEntity().copy(
                            id = 0L,
                            courseId = courseId,
                            sortOrder = index,
                        )
                    },
                )
            }
            courseId
        }
    }

    /**
     * 找出与给定课时冲突的其它课程
     *
     * ## ⚠️ semester == null 的语义
     *
     * `semester == null` 表示「这节课没归学期」→ **撞了任何学期的课都要报**。
     * 所以这里走 `courseDao.getAllCourses()`（全表）而不是
     * `WHERE semester = :semester` —— 后者在 semester 为 null 时匹配不到任何行，
     * 冲突检测会**静默失效**（这正是既有 `findConflicts` 用「取一次 Flow 首值 + 内存过滤」
     * 而不是 SQL 的原因，见上方同类实现）。
     *
     * ## Phase 31 2.5：两处口径修正
     *
     * 1. **兜底要在比较之前生效** —— 候选课程没有课时记录时用主时段镜像兜底出一个课时再比。
     *    改之前比的是 `theirSessions`（原始行），老课程那里是**空列表**，
     *    `any {}` 对空集合恒为 false → **老课程永远检测不到冲突**。
     *    现在比的是 [Course.effectiveSessions]（已含兜底）。
     * 2. **周次也要相交** —— 判定统一交给
     *    [com.example.personalassistant.feature.timetable.domain.util.SessionConflictMatcher]，
     *    它同时管「时间重叠」「周次相交」「具体周次收窄」三件事。
     */
    override suspend fun findSessionConflicts(
        semester: String?,
        session: CourseSession,
        excludeCourseId: Long,
        sessionWeeks: String?,
        weekNumber: Int?,
    ): List<Course> = withContext(ioDispatcher) {
        val candidates = if (semester == null) {
            courseDao.getAllCourses()
        } else {
            courseDao.getBySemester(semester)
        }.filter { it.id != excludeCourseId }

        val sessionsByCourse = courseSessionDao.getAll().groupBy { it.courseId }
        candidates.mapNotNull { entity ->
            // ⚠️ 兜底在这里生效：toDomainWithSessions 会把「没有课时记录」的老数据
            // 用主时段镜像补出一个课时 —— 不补的话老课程永远撞不上任何人。
            val theirCourse = entity.toDomainWithSessions(sessionsByCourse[entity.id].orEmpty())
            val match = SessionConflictMatcher.findMatch(
                session = session,
                sessionWeeks = sessionWeeks,
                theirCourse = theirCourse,
                weekNumber = weekNumber,
            )
            if (match != null) theirCourse else null
        }
    }

    override suspend fun deleteCourse(id: Long) = withContext(ioDispatcher) {
        courseDao.deleteById(id)
    }

    override suspend fun switchSemester(name: String) = withContext(ioDispatcher) {
        appDatabase.withTransaction {
            semesterDao.clearCurrent()
            semesterDao.setCurrent(name)
        }
    }

    override fun observeAllSemesters(): Flow<List<Semester>> =
        semesterDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeCurrentSemester(): Flow<Semester?> =
        semesterDao.observeCurrent().map { it?.toDomain() }

    override suspend fun getSemesterByName(name: String): Semester? = withContext(ioDispatcher) {
        semesterDao.getByName(name)?.toDomain()
    }

    /**
     * Phase 31：学期落库 —— 「有 id 走 UPDATE，无 id 走 INSERT」
     *
     * 以前这里只有一句 `semesterDao.insert(semester.toEntity())`（REPLACE）。
     * 因为领域模型当时**没有 id 字段**，`toEntity()` 产出的 id 恒为 0 →
     * REPLACE 撞 `name` 唯一索引 → 先删旧行 → `courses.semester` 被 SET NULL →
     * 该学期所有课程从课表上消失。
     *
     * 现在领域模型带 id 了（[Semester.id]），这条路径分两种：
     * - `id > 0` → 已有行 → `@Upsert` 走 UPDATE，**不删行**，课程引用安然无恙
     * - `id == 0` → 新学期 → INSERT
     *
     * ⚠️ 但「重命名」有个陷阱：新名字对应的行 id 与旧行 id 不同，
     * 而 `semesters.name` 上有唯一索引 —— 直接 UPDATE name 会撞唯一约束。
     * 所以重命名必须**先 UPDATE 旧行**（保住 id），让 `courses.semester` 的
     * `onUpdate = CASCADE` 自动跟着改，而不是插一条新行。
     */
    override suspend fun upsertSemester(semester: Semester): Unit = withContext(ioDispatcher) {
        val entity = semester.toEntity()
        if (entity.id > 0L) {
            // 已有行：走 UPDATE（@Upsert 命中主键）。name 若与别的行冲突，
            // SQLite 会抛 SQLiteConstraintException —— 这正是我们要的行为
            // （明确报错，而不是静默覆盖别人的行）。
            semesterDao.insert(entity)
        } else {
            // 新学期：库里若已有同名行，先取它的 id 复用（避免撞唯一索引）
            val existing = semesterDao.getByName(entity.name)
            semesterDao.insert(entity.copy(id = existing?.id ?: 0L))
        }
    }

    override suspend fun renameSemesterReferences(oldName: String, newName: String): Unit = withContext(ioDispatcher) {
        if (oldName == newName) return@withContext
        courseDao.renameSemesterReferences(oldName = oldName, newName = newName)
    }

    override suspend fun deleteSemester(name: String) = withContext(ioDispatcher) {
        semesterDao.getByName(name)?.let { entity ->
            semesterDao.delete(entity)
        }
        Unit
    }

    // ===== Phase 8 Sub-step 3 全局搜索 =====

    override fun searchCourses(keyword: String): Flow<List<Course>> =
        courseDao.searchCourses(LikeEscape.contains(keyword)).map { list -> list.map { it.toDomain() } }

    // ===== Phase 30 P6：课时例外（调课 / 请假） =====

    override fun observeCourseSessionExceptions(): Flow<List<CourseSessionException>> =
        courseSessionExceptionDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeCourseSessionExceptionsInRange(
        fromMillis: Long,
        toMillis: Long,
    ): Flow<List<CourseSessionException>> =
        courseSessionExceptionDao.observeInRange(fromMillis, toMillis)
            .map { list -> list.map { it.toDomain() } }

    override fun observeCourseSessionExceptionsByCourse(
        courseId: Long,
    ): Flow<List<CourseSessionException>> =
        courseSessionExceptionDao.observeByCourse(courseId).map { list -> list.map { it.toDomain() } }

    /**
     * 记一条例外
     *
     * DAO 层用 `OnConflictStrategy.REPLACE` + `(courseId, date)` 唯一索引兜住：
     * 同一门课同一天再记一次，会**替换**原来那条（行 id 会变）。
     */
    override suspend fun upsertCourseSessionException(exception: CourseSessionException): Long =
        withContext(ioDispatcher) {
            courseSessionExceptionDao.insert(exception.toEntity())
        }

    override suspend fun deleteCourseSessionException(id: Long) = withContext(ioDispatcher) {
        courseSessionExceptionDao.deleteById(id)
    }
}
