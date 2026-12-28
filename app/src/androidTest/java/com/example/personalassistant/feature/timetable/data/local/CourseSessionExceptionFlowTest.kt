package com.example.personalassistant.feature.timetable.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.core.database.AppDatabase
import com.example.personalassistant.feature.timetable.data.repository.TimetableRepositoryImpl
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionExceptionType
import com.example.personalassistant.feature.timetable.domain.util.CourseDaySessions
import com.example.personalassistant.feature.timetable.domain.usecase.RecordCourseSessionExceptionUseCase
import com.example.personalassistant.feature.timetable.domain.usecase.RemoveCourseSessionExceptionUseCase
import com.example.personalassistant.feature.timetable.presentation.CourseSlotStatus
import com.example.personalassistant.feature.timetable.presentation.toCourseSlots
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

/**
 * Phase 31 3.1：停课 / 改期的**端到端**闭环（instrumented 真跑）
 *
 * ## 这个文件验证什么
 *
 * 一条停课记录从「用户点菜单」到「课表变灰、日历少一节课、撤销后恢复」的**全链路**：
 *
 * 1. **写入前归一化**：传进去的是**带时刻**的毫秒 → 落库的必须是本地零点
 * 2. **课表渲染灰条**：`toCourseSlots` 画出 `SUSPENDED` 的块（不是把它抹掉）
 * 3. **日历跳过该课次**：`CourseDaySessions.resolve` 那天返回空
 * 4. **撤销后恢复**：删掉例外 → 那天的课回到正常规则
 *
 * ## 为什么必须 instrumented
 *
 * 1、4 两步要过**真 SQLite**：`REPLACE` 语义 + `(courseId, date)` 唯一索引 +
 * 外键 CASCADE，Fake 模拟不了。
 * （同款理由见 [CourseDaoTest]。）
 *
 * ## 跑法
 *
 * 需要连接的设备或模拟器（`adb devices` 非空）：
 * ```
 * ./gradlew :app:connectedDebugAndroidTest \
 *   -Pandroid.testInstrumentationRunnerArguments.class=\
 *   com.example.personalassistant.feature.timetable.data.local.CourseSessionExceptionFlowTest
 * ```
 *
 * ## 风格守则（与本仓库 androidTest 约定一致）
 *
 * - 方法名一律 camelCase：DEX 035（minSdk 26）不允许方法名含空格
 * - runBlocking { } 末尾若返回非 Unit，**显式 : Unit** 兑住推断
 */
@RunWith(AndroidJUnit4::class)
class CourseSessionExceptionFlowTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase

    private val zone: ZoneId = ZoneId.systemDefault()

    /** 学期开始日 = 2026-11-02（周一）→ 第 1 周 = 11/02(周一) ~ 11/08(周日) */
    private val semesterStart: LocalDate = LocalDate.of(2026, 11, 2)
    private val wednesday: LocalDate = LocalDate.of(2026, 11, 4)

    private companion object {
        const val SEMESTER = "2026秋"
    }

    private lateinit var repository: TimetableRepositoryImpl
    private lateinit var recordUseCase: RecordCourseSessionExceptionUseCase
    private lateinit var removeUseCase: RemoveCourseSessionExceptionUseCase

    @Before
    fun setUp(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = TimetableRepositoryImpl(
            appDatabase = db,
            courseDao = db.courseDao(),
            courseSessionDao = db.courseSessionDao(),
            courseSessionExceptionDao = db.courseSessionExceptionDao(),
            semesterDao = db.semesterDao(),
            // Phase 32：TimetableRepositoryImpl 后来加了 ioDispatcher，这个 androidTest
            // 没跟着改 —— 结果是**整个 androidTest 源码集**编译不过，
            // 新加的 instrumented 测试全被它挡住。这里补上。
            ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
            computationDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
        )
        recordUseCase = RecordCourseSessionExceptionUseCase(repository)
        removeUseCase = RemoveCourseSessionExceptionUseCase(repository)
        // courses.semester 有外键指向 semesters(name) —— 先有学期行
        db.semesterDao().insert(
            SemesterEntity(
                name = SEMESTER,
                startDate = SemesterDateResolver.toStartOfDayMillis(semesterStart),
                endDate = SemesterDateResolver.toStartOfDayMillis(semesterStart.plusDays(120)),
                isCurrent = true,
            ),
        )
        Unit
    }

    @After
    fun tearDown() {
        db.close()
    }

    /** 某天的某个时刻的毫秒时间戳（**带时刻** —— 正是要防的那种输入） */
    private fun millisAt(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    /** 一门「周三 10:00」的高数课 */
    private suspend fun seedWednesdayCourse(): Long =
        repository.upsertCourseWithSessions(
            Course(
                name = "高等数学",
                dayOfWeek = 3,
                startTime = 10 * 60,
                endTime = 10 * 60 + 45,
                color = 0,
                semester = SEMESTER,
                sessions = listOf(
                    CourseSession(
                        courseId = 0L,
                        dayOfWeek = 3,
                        startTime = 10 * 60,
                        endTime = 10 * 60 + 45,
                        sortOrder = 0,
                    ),
                ),
            ),
        )

    private suspend fun currentCourse(): Course =
        repository.observeCoursesWithSessions(SEMESTER).first().single()

    // ===== 1. 写入前归一化 =====

    @Test
    fun writtenDateIsNormalizedToLocalStartOfDay(): Unit = runBlocking {
        val courseId = seedWednesdayCourse()

        recordUseCase(
            courseId = courseId,
            date = millisAt(wednesday, 15, 30),
            type = CourseSessionExceptionType.SUSPENDED,
        )

        val stored = repository.observeCourseSessionExceptions().first().single()
        assertEquals(
            "落库的 date 必须是本地当天 00:00（否则判定层永远匹配不上）",
            SemesterDateResolver.toStartOfDayMillis(wednesday),
            stored.date,
        )
    }

    // ===== 2. 课表渲染灰条 =====

    @Test
    fun suspendedSessionStillRendersAsGreySlotOnTimetable(): Unit = runBlocking {
        val courseId = seedWednesdayCourse()
        recordUseCase(
            courseId = courseId,
            date = millisAt(wednesday, 15, 30),
            type = CourseSessionExceptionType.SUSPENDED,
        )

        val exceptions = repository.observeCourseSessionExceptions().first()
        val slots = listOf(currentCourse()).toCourseSlots(
            weekNumber = 1,
            semesterStartDate = semesterStart,
            exceptions = exceptions,
        )

        val wednesdaySlot = slots.single { it.session.dayOfWeek == 3 }
        assertEquals(
            "停课的那天要画出灰条（而不是把课抹掉）",
            CourseSlotStatus.SUSPENDED,
            wednesdaySlot.status,
        )
        // 时段保持原样 —— 用户要看得见「周三这节被停了」
        assertEquals(10 * 60, wednesdaySlot.session.startTime)
    }

    // ===== 3. 日历跳过该课次 =====

    @Test
    fun suspendedSessionIsSkippedOnThatDay(): Unit = runBlocking {
        val courseId = seedWednesdayCourse()
        recordUseCase(
            courseId = courseId,
            date = millisAt(wednesday, 15, 30),
            type = CourseSessionExceptionType.SUSPENDED,
        )

        val exceptions = repository.observeCourseSessionExceptions().first()
        val resolved = CourseDaySessions.resolve(
            course = currentCourse(),
            date = wednesday,
            weekNumber = 1,
            exceptions = exceptions,
            semesterStartDate = semesterStart,
        )

        assertTrue(
            "停课那天不该有任何课次（日历上那天就是没安排）",
            resolved.isEmpty(),
        )
    }

    // ===== 4. 撤销后恢复 =====

    @Test
    fun removingExceptionRestoresTheSession(): Unit = runBlocking {
        val courseId = seedWednesdayCourse()
        recordUseCase(
            courseId = courseId,
            date = millisAt(wednesday, 15, 30),
            type = CourseSessionExceptionType.SUSPENDED,
        )

        val stored = repository.observeCourseSessionExceptions().first().single()
        assertEquals(1, stored.id)

        removeUseCase(stored.id)

        val afterRemoval = repository.observeCourseSessionExceptions().first()
        assertTrue("例外应该被删掉了", afterRemoval.isEmpty())

        val resolved = CourseDaySessions.resolve(
            course = currentCourse(),
            date = wednesday,
            weekNumber = 1,
            exceptions = afterRemoval,
            semesterStartDate = semesterStart,
        )
        assertEquals(
            "撤销后那天的课回到正常规则",
            1,
            resolved.size,
        )
        assertEquals(10 * 60, resolved.single().startTime)
    }

    // ===== 5. 同一门课同一天再记一次 = 替换（不是新增两条）=====

    @Test
    fun recordingAgainOnTheSameDayReplacesInsteadOfDuplicating(): Unit = runBlocking {
        val courseId = seedWednesdayCourse()

        recordUseCase(
            courseId = courseId,
            date = millisAt(wednesday, 15, 30),
            type = CourseSessionExceptionType.SUSPENDED,
        )
        recordUseCase(
            courseId = courseId,
            date = millisAt(wednesday, 9, 0),
            type = CourseSessionExceptionType.MOVED,
            movedToDate = millisAt(wednesday.plusDays(1), 9, 0),
        )

        val stored = repository.observeCourseSessionExceptions().first()
        assertEquals("同一门课同一天只应有一条例外", 1, stored.size)
        assertEquals(CourseSessionExceptionType.MOVED, stored.single().type)
        Unit
    }
}
