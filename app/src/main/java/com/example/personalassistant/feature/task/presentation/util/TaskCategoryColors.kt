package com.example.personalassistant.feature.task.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.example.personalassistant.feature.task.domain.model.TaskCategory

/**
 * Phase 34：**全部分类**的 CompositionLocal。
 *
 * ## 为什么需要它
 *
 * 分类从「4 个写死预设」变成「`task_categories` 表里的 N 个」之后，
 * 有五处 UI 需要知道「有哪些分类 / 某个分类什么颜色」：
 *
 * | 位置 | 用途 |
 * |---|---|
 * | [com.example.personalassistant.feature.task.presentation.components.TaskFilterSheet] | 任务页的分类筛选 chip |
 * | [com.example.personalassistant.feature.task.presentation.ChecklistFilterSheet] | 清单页的分类筛选 chip |
 * | [com.example.personalassistant.feature.task.presentation.ChecklistItemEditSheet] | 清单项编辑的分类选择 chip |
 * | [com.example.personalassistant.feature.task.presentation.components.ChecklistItem] | 分类竖条的颜色 |
 * | [com.example.personalassistant.feature.calendar.presentation.components.TaskScheduleColor] | 日历里任务块的颜色 |
 *
 * 这五处散在三个 feature 里，每一个都去注入 Repository 的话，
 * 签名会变得很长，而且分类一变就得各自重新取一遍。
 *
 * ## 为什么用 CompositionLocal 而不是传参
 *
 * 与 [com.example.personalassistant.core.ui.theme.LocalAppColors] / `LocalAppSurfaces`
 * 同一套思路：**全局可读、就近提供**。AppNavHost 那一层订阅一次分类流，
 * 往下所有页面都能读到；分类改了自动重组，不用谁去手动传。
 *
 * ## 兜底
 *
 * 没提供时（单元测试 / Compose Preview / 尚未注入）→ 返回空列表，
 * 由 [taskCategories] 回落成 [TaskCategory.PRESETS]（4 个内置分类）。
 * 这样这些组件在**没有数据库**的环境里也能画出一份合理的界面。
 */
val LocalTaskCategories = staticCompositionLocalOf<List<TaskCategory>> { emptyList() }

/**
 * 当前生效的分类列表。
 *
 * 没注入时回落成内置预设 —— 见 [LocalTaskCategories] 的说明。
 */
@Composable
fun taskCategories(): List<TaskCategory> {
    val categories = LocalTaskCategories.current
    return if (categories.isEmpty()) TaskCategory.PRESETS else categories
}

/**
 * 按**分类名**查颜色（ARGB Long）。查不到 → null。
 *
 * `tasks.category` 那一列存的是分类**名字**而不是 id（见 [TaskCategory] 的 KDoc），
 * 所以颜色也只能按名字反查。
 */
@Composable
fun taskCategoryColor(categoryName: String): Long? =
    taskCategories().firstOrNull { it.name == categoryName }?.colorHex

/**
 * 分类名到 ARGB 色值 的映射（Composable 侧用）。
 *
 * ## 为什么单独有这个
 *
 * 日历那两个「块」构造器（`buildTimelineBlocks` / `buildWeekBlocks`）是**纯函数** ——
 * 「任务该落在几点」这种事不用开界面就能测。把分类色做成 @Composable 会逼它们
 * 也变成 Composable，纯度就没了。
 *
 * 所以这里在 Composable 里把色板解析好，再作为一张普通 Map 传进去。
 *
 * @return 分类名 -> ARGB；查不到的分类名不在表里（调用方退回主题色）
 */
@Composable
fun rememberTaskCategoryColors(): Map<String, Long> {
    val categories = taskCategories()
    return remember(categories) {
        categories.associate { it.name to it.colorHex }
    }
}
