package com.example.personalassistant.feature.timetable.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.personalassistant.core.database.AppDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 30 P6.3：course DAO 的 **instrumented 真跑**回归（补 P1 遗留 R6 的另一半）。
 *
 * ## 这个文件验证什么
 *
 * [CourseDao.observeBySessionDay] 以前只有 `WHERE s.dayOfWeek = :dayOfWeek`，
 * **没有学期过滤** —— 用户有多个学期时，「周三第 3 节有哪些课」会把**所有学期**
 * 周三第 3 节的课都查出来（上学期的课、下学期的课混在一起）。
 *
 * 这里在**真实 SQLite** 上验证修好之后的语义：
 *
 * 1. **两个学期各有周三第 3 节的课 → 只查到当前学期的**（本文件的主用例）
 * 2. `semester = null` → 不过滤（全部学期都返回）
 * 3. 没归学期（`courses.semester IS NULL`）的课，在给了学期时**不出现**
 * 4. 星期过滤**仍然生效**（加学期过滤时不能把 `dayOfWeek` 那条条件弄丢）
 *
 * ## 为什么必须 instrumented
 *
 * 这是**真 SQL** 的行为 —— JVM 单测模拟不了「`NULL = 'xxx'` 求值为 NULL」
 * 这类 SQLite 语义。Fake 只能模拟「Repository 该返回什么」。
 * （同款理由见 [com.example.personalassistant.feature.finance.data.local.FinanceDaoTest]。）
 *
 * ## 跑法
 *
 * 需要连接的设备或模拟器（`adb devices` 非空）：
 * ```
 * ./gradlew :app:connectedDebugAndroidTest \
 *   -Pandroid.testInstrumentationRunnerArguments.class=\
 *   com.example.personalassistant.feature.timetable.data.local.CourseDaoTest
 * ```
 *
 * ## 风格守则（与本仓库 androidTest 约定一致）
 *
 * - 方法名一律 camelCase：DEX 035（minSdk 26）不允许方法名含空格
 * - runBlocking { } 末尾若返回非 Unit，**显式 : Unit** 兑住推断
 */
@RunWith(AndroidJUnit4::class)
class CourseDaoTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private val dao: CourseDao get() = db.courseDao()
    private val sessionDao: CourseSessionDao get() = db.courseSessionDao()
    private val semesterDao: SemesterDao get() = db.semesterDao()

    @Before
    fun setUp(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        // courses.semester 有外键指向 semesters(name)，必须先有学期行
        semesterDao.insert(
            SemesterEntity(
                name = OLD_SEMESTER,
                startDate = 0L,
                endDate = 100L,
                isCurrent = false,
            ),
        )
        semesterDao.insert(
            SemesterEntity(
                name = NEW_SEMESTER,
                startDate = 200L,
                endDate = 300L,
                isCurrent = true,
            ),
        )
        // runBlocking 的最后一个表达式是 insert()（返回 Long）—— 显式 Unit 兑住推断
        Unit
    }

    @After
    fun tearDown(): Unit = db.close()

    // ===== 主用例：两个学期各有周三第 3 节的课 =====

    @Test
    fun onlyCoursesOfTheGivenSemesterAreReturned(): Unit = runBlocking {
        // 上学期一门「周三第 3 节」的课
        val oldCourseId = insertCourseWithWednesdaySession("上学期的高数", OLD_SEMESTER)
        // 这学期一门「周三第 3 节」的课
        val newCourseId = insertCourseWithWednesdaySession("这学期的体育", NEW_SEMESTER)

        val rows = dao.observeBySessionDay(NEW_SEMESTER, WEDNESDAY).first()

        assertEquals("只能查到当前学期的课，实际查到 ${rows.map { it.course.name }}", 1, rows.size)
        assertEquals("这学期的体育", rows.single().course.name)
        assertEquals(newCourseId, rows.single().course.id)
        // 上学期的课不能混进来
        assertTrue(
            "上学期的课不该出现在当前学期里",
            rows.none { it.course.id == oldCourseId },
        )
    }

    @Test
    fun otherSemestersCoursesAreNotReturned(): Unit = runBlocking {
        insertCourseWithWednesdaySession("上学期的高数", OLD_SEMESTER)
        insertCourseWithWednesdaySession("这学期的体育", NEW_SEMESTER)

        val rows = dao.observeBySessionDay(OLD_SEMESTER, WEDNESDAY).first()

        assertEquals("换成查上学期，就该只看到上学期的课", 1, rows.size)
        assertEquals("上学期的高数", rows.single().course.name)
    }

    // ===== semester = null → 不过滤 =====

    @Test
    fun nullSemesterReturnsAllSemesters(): Unit = runBlocking {
        insertCourseWithWednesdaySession("上学期的高数", OLD_SEMESTER)
        insertCourseWithWednesdaySession("这学期的体育", NEW_SEMESTER)

        // 没有当前学期时不过滤 —— 跟 CalendarRepositoryImpl.isInCurrentSemester
        // 的「currentSemesterName == null → 不过滤」同款口径
        val rows = dao.observeBySessionDay(null, WEDNESDAY).first()

        assertEquals("没有学期时不该过滤掉任何一门", 2, rows.size)
    }

    // ===== 没归学期的课 =====

    @Test
    fun coursesWithoutSemesterAreExcludedWhenSemesterIsGiven(): Unit = runBlocking {
        // semester = null 的课：只可能来自「删掉了学期行」或旧备份导入
        insertCourseWithWednesdaySession("没归学期的课", null)

        val withSemester = dao.observeBySessionDay(NEW_SEMESTER, WEDNESDAY).first()
        assertEquals("没归学期的课不该混进某个学期", 0, withSemester.size)

        // 但没有学期参数时它仍然会出现（跟 isInCurrentSemester 同款）
        val withoutSemester = dao.observeBySessionDay(null, WEDNESDAY).first()
        assertEquals("没归学期过滤时它该出现", 1, withoutSemester.size)
    }

    // ===== 星期过滤仍然生效 =====

    @Test
    fun otherDaysAreStillFilteredOut(): Unit = runBlocking {
        // 这学期一门「周一」的课
        val mondayCourseId = dao.insert(course("这学期的周一课", NEW_SEMESTER, MONDAY))
        sessionDao.insert(
            CourseSessionEntity(
                courseId = mondayCourseId,
                sortOrder = 0,
                dayOfWeek = MONDAY,
                startTime = 480,
                endTime = 525,
            ),
        )

        val rows = dao.observeBySessionDay(NEW_SEMESTER, WEDNESDAY).first()

        assertEquals("星期过滤不能因为加了学期过滤就失效", 0, rows.size)
    }

    // ===== helpers =====

    /** 插一门课 + 一个「周三」的课时，返回课程 id */
    private suspend fun insertCourseWithWednesdaySession(
        name: String,
        semester: String?,
    ): Long {
        val courseId = dao.insert(course(name, semester, WEDNESDAY))
        sessionDao.insert(
            CourseSessionEntity(
                courseId = courseId,
                sortOrder = 0,
                dayOfWeek = WEDNESDAY,
                startTime = 480,
                endTime = 525,
            ),
        )
        return courseId
    }

    private fun course(name: String, semester: String?, dayOfWeek: Int) = CourseEntity(
        name = name,
        teacher = "李老师",
        location = "教三 201",
        dayOfWeek = dayOfWeek,
        startTime = 480,
        endTime = 525,
        color = 0xFF6750A4.toInt(),
        semester = semester,
    )

    private companion object {
        const val OLD_SEMESTER = "2025-2026-1"
        const val NEW_SEMESTER = "2025-2026-2"

        const val MONDAY = 1
        const val WEDNESDAY = 3
    }
}
