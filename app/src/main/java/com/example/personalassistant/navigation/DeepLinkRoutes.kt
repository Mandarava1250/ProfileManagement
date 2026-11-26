package com.example.personalassistant.navigation

/**
 * 通知深链的路由白名单（plan 8final §2.1 v2）
 *
 * ## 为什么独立成文件
 *
 * 之前这段逻辑是 [AppNavHost] 里的 `private fun isKnownDeepLinkRoute`：
 * - `private` → JVM 单测**测不到**，只能靠手抄一份副本进测试（副本很快就漂移了）；
 * - 副本和真实现已经不一致（副本多了 `isBlank` 短路、少了 `me/gpa-rule`）。
 *
 * 现在放到顶层 [DeepLinkRoutes]，测试直接断言**同一份实现**，不会再漂移。
 *
 * ## 校验强度
 *
 * 之前只用 `route.startsWith("tasks/detail/")` 这种**前缀字面量**匹配：
 * `tasks/detail/abc`、`tasks/detail/-1`、`tasks/detail/`（空 id）、
 * `tasks/detail/1/extra` 都会被放行 → 带着非法参数进 `navController.navigate`。
 *
 * 现在带 id 的路由按结构拆解：
 * 1. 前缀必须命中（前缀从 [Screen] 的路由模板里切出来，模板改名不会漂移）；
 * 2. id 段必须**恰好一段**（不能有多余的 `/`）；
 * 3. id 段必须是数字且 **> 0**。
 */
object DeepLinkRoutes {

    /**
     * 无参数的精确路由。
     *
     * 全部取自 [Screen]，所以 [Screen] 改了 route 字符串这里自动跟着变。
     */
    private val EXACT_ROUTES: Set<String> = setOf(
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

    /**
     * 带 id 的路由模板（形如 `tasks/detail/{taskId}`）。
     *
     * 前缀 = 模板里 `{` 之前的那一段 —— 用 `substringBefore('{')` 而不是
     * `removeSuffix("{xxx}")`，这样占位符改名（`{taskId}` → `{id}`）不会让校验失效。
     */
    private val ID_ROUTE_TEMPLATES: List<String> = listOf(
        Screen.EditCourse.route,
        Screen.EditTask.route,
        Screen.DetailTask.route,
        Screen.EditEvent.route,
    )

    /**
     * 这个 route 是不是允许被通知深链使用的目标。
     *
     * @param route 完整 route（参数已替换，例如 `tasks/detail/42`）
     * @return true = 允许跳转；false = 非法 / 未知
     */
    fun isKnownRoute(route: String): Boolean {
        if (route.isBlank()) return false
        if (route in EXACT_ROUTES) return true
        return ID_ROUTE_TEMPLATES.any { template ->
            val prefix = template.substringBefore('{')
            route.startsWith(prefix) && hasValidIdSegment(route.removePrefix(prefix))
        }
    }

    /**
     * id 段是否合法：非空、不含多余的 `/`、是数字且 > 0。
     */
    private fun hasValidIdSegment(idSegment: String): Boolean {
        if (idSegment.isEmpty()) return false
        // `tasks/detail/1/extra` → id 段是 `1/extra`，含多余的 `/` → 拒
        if (idSegment.contains('/')) return false
        val id = idSegment.toLongOrNull() ?: return false
        // `tasks/detail/0` / `tasks/detail/-1` → 非法主键 → 拒
        return id > 0L
    }
}
