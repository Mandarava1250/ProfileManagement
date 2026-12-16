package com.example.personalassistant.feature.calendar.presentation.components

import androidx.compose.ui.graphics.Color
import com.example.personalassistant.feature.task.domain.model.Task

/**
 * 日程块（带时段的任务）在日历时间轴上的颜色。
 *
 * ## 为什么任务也要分类色（Phase 33）
 *
 * 「新建事件」合并进「新建任务」之后，日程就是**带时段的任务**了。
 * 日历里事件块用的是事件分类色（[com.example.personalassistant.feature.calendar.domain.model.EventCategory].color），
 * 任务块如果还是统一的主题色，同一条时间轴上两种块看起来像两回事。
 *
 * 这里按**任务分类**上色 —— 跟清单页里的分类竖条共用同一份色板
 * （[com.example.personalassistant.feature.task.presentation.util.LocalTaskCategories]）。
 * 分类名查不到（分类被删了 / 老数据没登记）就退回主题色。
 *
 * ## ⚠️ 为什么这里是**纯函数**而不是 @Composable
 *
 * 调用方 [buildTimelineBlocks] / [buildWeekBlocks] 都是**脱离 Compose 的纯函数**
 * （这样「任务该落在几点」这种事不用开界面就能测）。把分类色做成 @Composable
 * 会逼这两个纯函数也变成 Composable —— 纯度就没了。
 *
 * 所以色板由调用方**在 Composable 里解析好**再传进来：
 * [categoryColors] 是「分类名 → ARGB」的一张表。
 */
internal fun taskScheduleColor(
    task: Task,
    fallback: Color,
    categoryColors: Map<String, Long> = emptyMap(),
): Color {
    val category = task.category ?: return fallback
    // Phase 34：colorHex 是 ARGB Long，Compose 的 Color 有 Long 重载，直接喂即可
    val argb = categoryColors[category] ?: return fallback
    return Color(argb)
}

/**
 * 分类名 → ARGB 色值 的表（由 Composable 侧解析好传进来）。
 *
 * 查不到的分类名不在表里 → 调用方退回主题色。
 */
internal typealias CategoryColorMap = Map<String, Long>
