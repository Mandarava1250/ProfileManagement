package com.example.personalassistant.feature.timetable.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Course.appliesToWeek 与 Course.effectiveSessions 的纯逻辑测试
 *
 * ## 为什么这里**没有** conflictsWith 的用例
 *
 * `Course.conflictsWith` 已删除（Phase 31 死代码清理）。
 *
 * 原因：它**生产无调用方**，而且与真正的判定处
 * [com.example.personalassistant.feature.timetable.domain.util.SessionConflictMatcher]
 * 有两处分叉：
 * - 多一条「学期不同 → 不算冲突」（matcher 没有这条）
 * - 没有「具体周次收窄」（matcher 传了 weekNumber 时会再收一道）
 *
 * 留着它等于给下一个人留一颗「改 matcher 时忘了改这里」的雷 ——
 * 两份判定迟早会对不上，而用户看到的冲突提示是「时有时无」。
 * 冲突判定的唯一真源现在是 [SessionConflictMatcher]（用例见 `SessionConflictMatcherTest`）。
 */
class CourseTest {

    private fun course(
        id: Long = 1L,
        name: String = "高数",
        dayOfWeek: Int = 1,
        startTime: Int = 8 * 60,
        endTime: Int = 9 * 60 + 45,
        semester: String? = "2024-2025-1",
        weeks: String? = null,
        teacher: String = "",
        location: String = "",
        sessions: List<CourseSession> = emptyList(),
    ) = Course(
        id = id,
        name = name,
        teacher = teacher,
        location = location,
        dayOfWeek = dayOfWeek,
        startTime = startTime,
        endTime = endTime,
        color = 0xFFE57373.toInt(),
        semester = semester,
        weeks = weeks,
        sessions = sessions,
    )

    private fun session(
        dayOfWeek: Int = 1,
        startTime: Int = 8 * 60,
        endTime: Int = 9 * 60 + 45,
        sortOrder: Int = 0,
    ) = CourseSession(
        dayOfWeek = dayOfWeek,
        startTime = startTime,
        endTime = endTime,
        sortOrder = sortOrder,
    )

    // ===== appliesToWeek =====

    @Test
    fun `appliesToWeek returns true when weeks is null`() {
        val c = course(weeks = null)
        assertTrue(c.appliesToWeek(1))
        assertTrue(c.appliesToWeek(10))
    }

    @Test
    fun `appliesToWeek returns true when weeks is empty`() {
        val c = course(weeks = "")
        assertTrue(c.appliesToWeek(5))
    }

    @Test
    fun `appliesToWeek handles single range 1-16`() {
        val c = course(weeks = "1-16")
        assertTrue(c.appliesToWeek(1))
        assertTrue(c.appliesToWeek(8))
        assertTrue(c.appliesToWeek(16))
        assertFalse(c.appliesToWeek(17))
        assertFalse(c.appliesToWeek(0))
    }

    @Test
    fun `appliesToWeek handles discrete list 1,3,5`() {
        val c = course(weeks = "1,3,5")
        assertTrue(c.appliesToWeek(1))
        assertTrue(c.appliesToWeek(3))
        assertTrue(c.appliesToWeek(5))
        assertFalse(c.appliesToWeek(2))
        assertFalse(c.appliesToWeek(4))
    }

    @Test
    fun `appliesToWeek handles mixed 1-8,10-16`() {
        val c = course(weeks = "1-8,10-16")
        assertTrue(c.appliesToWeek(1))
        assertTrue(c.appliesToWeek(8))
        assertTrue(c.appliesToWeek(10))
        assertTrue(c.appliesToWeek(16))
        assertFalse(c.appliesToWeek(9))
        assertFalse(c.appliesToWeek(17))
    }

    @Test
    fun `appliesToWeek ignores whitespace`() {
        val c = course(weeks = " 1 - 8 , 10 - 16 ")
        assertTrue(c.appliesToWeek(5))
        assertTrue(c.appliesToWeek(12))
        assertFalse(c.appliesToWeek(9))
    }

    @Test
    fun `appliesToWeek invalid tokens return false`() {
        val c = course(weeks = "abc,1-8")
        assertTrue(c.appliesToWeek(5))
        assertFalse(c.appliesToWeek(20))
    }

    /**
     * 规则串里写 `"0"` → 不算第 0 周上这门课。
     *
     * 以前 `WeeksRule.appliesToWeek` 不过滤 ≤ 0 的单周 token，
     * 而 `decode` / `segmentsOf` 过滤 —— 于是「显示」与「判冲突」两套结论。
     */
    @Test
    fun `appliesToWeek 单周 token 为 0 时不算命中`() {
        val c = course(weeks = "0")
        assertFalse(c.appliesToWeek(0))
        assertFalse(c.appliesToWeek(1))
    }

    // ===== Phase 28：多课时语义 =====

    @Test
    fun `effectiveSessions falls back to mirror when there are no sessions`() {
        val c = course(dayOfWeek = 3, startTime = 480, endTime = 540)
        assertEquals(1, c.effectiveSessions.size)
        val s = c.effectiveSessions[0]
        assertEquals(3, s.dayOfWeek)
        assertEquals(480, s.startTime)
        assertEquals(540, s.endTime)
        assertEquals(1L, s.courseId)
    }

    @Test
    fun `effectiveSessions returns the real sessions when present`() {
        val c = course(
            sessions = listOf(
                session(dayOfWeek = 1, startTime = 480, endTime = 540, sortOrder = 0),
                session(dayOfWeek = 3, startTime = 540, endTime = 600, sortOrder = 1),
            ),
        )
        assertEquals(2, c.effectiveSessions.size)
        assertEquals(1, c.effectiveSessions[0].dayOfWeek)
        assertEquals(3, c.effectiveSessions[1].dayOfWeek)
    }

    // ===== Phase 28 P10：兜底课时的教师 / 地点 =====

    @Test
    fun `effectiveSessions 兜底出来的课时带上课程级的教师与地点`() {
        val c = course(teacher = "李老师", location = "教三 201")
        val s = c.effectiveSessions[0]
        assertEquals("兜底课时的教师应跟课程级一致", "李老师", s.teacher)
        assertEquals("兜底课时的地点应跟课程级一致", "教三 201", s.location)
    }
}
