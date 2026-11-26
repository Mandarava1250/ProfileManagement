package com.example.personalassistant.navigation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 32：通知深链路由白名单（[DeepLinkRoutes.isKnownRoute]）单测（纯 JVM）
 *
 * ## 为什么是独立文件
 *
 * 白名单之前是 [AppNavHost] 里的 `private fun isKnownDeepLinkRoute` —— `private`
 * 意味着 JVM 单测**测不到**，只能手抄一份副本进测试，而那份副本很快就漂移了
 * （多了 `isBlank` 短路、少了 `me/gpa-rule`）。
 * 现在白名单是顶层函数，这里直接断言**同一份实现**。
 *
 * ## 守住的三条
 *
 * 1. 已注册的 [Screen] 路由（含带 id 的）都被接受；
 * 2. **id 非法**（非数字 / ≤ 0 / 空 / 多余的 `/`）一律拒绝；
 * 3. 未注册 / 空白路由一律拒绝。
 */
class DeepLinkRoutesTest {

    // ===== 合法路由 =====

    @Test
    fun `精确路由被接受`() {
        val allowed = listOf(
            Screen.Timetable.route,
            Screen.Tasks.route,
            Screen.Finance.route,
            Screen.CalendarDay.route,
            Screen.CalendarWeek.route,
            Screen.CalendarMonth.route,
            Screen.Me.route,
            Screen.Settings.route,
            Screen.GlobalSearch.route,
            Screen.BackupPreview.route,
            Screen.EditGpaRule.route,
        )
        allowed.forEach { route ->
            assertTrue("合法精确路由应被接受：$route", DeepLinkRoutes.isKnownRoute(route))
        }
    }

    @Test
    fun `带 id 的路由被接受`() {
        assertTrue(DeepLinkRoutes.isKnownRoute("timetable/edit/1"))
        assertTrue(DeepLinkRoutes.isKnownRoute("tasks/edit/2"))
        assertTrue(DeepLinkRoutes.isKnownRoute("tasks/detail/3"))
        assertTrue(DeepLinkRoutes.isKnownRoute("calendar/edit/4"))
    }

    @Test
    fun `带 id 的路由接受大 id`() {
        assertTrue(DeepLinkRoutes.isKnownRoute("tasks/detail/9223372036854775807"))
    }

    @Test
    fun `带 id 的路由由 Screen build 生成的形态被接受`() {
        assertTrue(DeepLinkRoutes.isKnownRoute(Screen.DetailTask.build(42L)))
        assertTrue(DeepLinkRoutes.isKnownRoute(Screen.EditTask.build(42L)))
        assertTrue(DeepLinkRoutes.isKnownRoute(Screen.EditEvent.build(42L)))
        assertTrue(DeepLinkRoutes.isKnownRoute(Screen.EditCourse.build(42L)))
    }

    // ===== 非法 id =====

    @Test
    fun `id 不是数字时被拒绝`() {
        assertFalse(DeepLinkRoutes.isKnownRoute("tasks/detail/abc"))
        assertFalse(DeepLinkRoutes.isKnownRoute("tasks/edit/xyz"))
        assertFalse(DeepLinkRoutes.isKnownRoute("calendar/edit/1a"))
        assertFalse(DeepLinkRoutes.isKnownRoute("timetable/edit/"))
    }

    @Test
    fun `id 小于等于 0 时被拒绝`() {
        assertFalse("id=0 非法", DeepLinkRoutes.isKnownRoute("tasks/detail/0"))
        assertFalse("id=-1 非法", DeepLinkRoutes.isKnownRoute("tasks/detail/-1"))
        assertFalse("id=-1 非法", DeepLinkRoutes.isKnownRoute("calendar/edit/-1"))
    }

    @Test
    fun `id 为空时被拒绝`() {
        assertFalse(DeepLinkRoutes.isKnownRoute("tasks/detail/"))
        assertFalse(DeepLinkRoutes.isKnownRoute("tasks/edit/"))
        assertFalse(DeepLinkRoutes.isKnownRoute("calendar/edit/"))
    }

    @Test
    fun `id 段有多余斜杠时被拒绝`() {
        assertFalse(DeepLinkRoutes.isKnownRoute("tasks/detail/1/extra"))
        assertFalse(DeepLinkRoutes.isKnownRoute("tasks/edit/1/2"))
        assertFalse(DeepLinkRoutes.isKnownRoute("calendar/edit/1/extra"))
        assertFalse(DeepLinkRoutes.isKnownRoute("timetable/edit/1/2"))
    }

    @Test
    fun `Screen build 产生的 -1 占位 route 被拒绝`() {
        // build(null) → "tasks/detail/-1"，这是**非法主键**，白名单必须拒绝
        assertFalse(DeepLinkRoutes.isKnownRoute(Screen.DetailTask.build(null)))
        assertFalse(DeepLinkRoutes.isKnownRoute(Screen.EditTask.build(null)))
        assertFalse(DeepLinkRoutes.isKnownRoute(Screen.EditEvent.build(null)))
        assertFalse(DeepLinkRoutes.isKnownRoute(Screen.EditCourse.build(null)))
    }

    // ===== 未注册 / 空白 =====

    @Test
    fun `未注册的路由被拒绝`() {
        val rejected = listOf(
            "admin/dashboard",
            "settings/foo/bar",
            "timetable/records/1",
            "finance/category",
            "finance/budget",
            "timetable/settings",
            "timetable/import",
            "me/appearance",
            "habits",
            "tasks/detail",
            "calendar/edit",
        )
        rejected.forEach { route ->
            assertFalse("未注册的路由应被拒绝：$route", DeepLinkRoutes.isKnownRoute(route))
        }
    }

    @Test
    fun `空白路由被拒绝`() {
        assertFalse(DeepLinkRoutes.isKnownRoute(""))
        assertFalse(DeepLinkRoutes.isKnownRoute("   "))
        assertFalse(DeepLinkRoutes.isKnownRoute("\t"))
    }

    @Test
    fun `带 id 的前缀但不是 id 路由时被拒绝`() {
        // "tasks/detail" 少了斜杠 → 不是合法 route
        assertFalse(DeepLinkRoutes.isKnownRoute("tasks/detail"))
        assertFalse(DeepLinkRoutes.isKnownRoute("tasks/edit"))
        assertFalse(DeepLinkRoutes.isKnownRoute("calendar/edit"))
        assertFalse(DeepLinkRoutes.isKnownRoute("timetable/edit"))
    }
}
