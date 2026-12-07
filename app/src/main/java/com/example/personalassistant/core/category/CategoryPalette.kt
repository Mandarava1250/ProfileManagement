package com.example.personalassistant.core.category

/**
 * 分类颜色的**唯一一份**定义（Phase 32 C2）
 *
 * ## 为什么要收到 core
 *
 * App 里有两套分类 UI（记账的取色器、日历的分类弹窗），两套分类种子数据（记账内置分类、
 * 日历内置分类）。改颜色的时候要同时改好几处，漏一处就出现「同一个色在两个地方不一样」。
 *
 * 现在把色值集中到这里，谁要用都从这里取 —— 要么是**预设**（用户能选的），
 * 要么是**内置分类的指定色**（每个分类固定一个）。
 *
 * ## 两套色板的来历不一样，不要混
 *
 * - [EVENT_PRESET] 是 **Material 600 色阶**（深一档）：日历的 UI 预设和日历内置分类
 *   原本就是同一套 8 个颜色，所以它们共用这一份。
 * - [FINANCE_PRESET] 是 **Material 300 色阶**（浅一档）：记账取色器的 8 个预设。
 *   记账内置分类用的是另外指定的颜色（暖橙红 / 蓝 / 粉 …），不是这套预设 ——
 *   内置分类的色是「这个分类长什么样」，预设的色是「用户能挑什么」，两回事。
 */
object CategoryPalette {

    // ===== 日历分类色（Material 600 色阶）=====

    /** 蓝 —— 日历「工作」 */
    val EVENT_BLUE = 0xFF1976D2.toInt()

    /** 绿 —— 日历「学习」 */
    val EVENT_GREEN = 0xFF388E3C.toInt()

    /** 粉 —— 日历「生活」 */
    val EVENT_PINK = 0xFFE91E63.toInt()

    /** 红 —— 日历「健康」 */
    val EVENT_RED = 0xFFE53935.toInt()

    /** 青 —— 日历「财务」 */
    val EVENT_TEAL = 0xFF00897B.toInt()

    /** 紫 —— 日历「社交」 */
    val EVENT_PURPLE = 0xFF8E24AA.toInt()

    /** 橙 —— 日历「生日」 */
    val EVENT_ORANGE = 0xFFFF6F00.toInt()

    /** 主色 —— 日历「其他」（与 Event 默认色一致） */
    val EVENT_PRIMARY = 0xFF6750A4.toInt()

    /** 日历分类的 8 色预设（UI 取色器与内置分类共用这一份） */
    val EVENT_PRESET: List<Int> = listOf(
        EVENT_BLUE,
        EVENT_GREEN,
        EVENT_PINK,
        EVENT_RED,
        EVENT_TEAL,
        EVENT_PURPLE,
        EVENT_ORANGE,
        EVENT_PRIMARY,
    )

    // ===== 记账分类色（Material 300 色阶）=====

    /** 记账取色器的 8 色预设：红 / 紫 / 蓝紫 / 蓝 / 青 / 绿 / 黄 / 橙 */
    val FINANCE_PRESET: List<Int> = listOf(
        0xFFE57373.toInt(), // 红
        0xFFBA68C8.toInt(), // 紫
        0xFF7986CB.toInt(), // 蓝紫
        0xFF4FC3F7.toInt(), // 蓝
        0xFF4DB6AC.toInt(), // 青
        0xFF81C784.toInt(), // 绿
        0xFFFFD54F.toInt(), // 黄
        0xFFFF8A65.toInt(), // 橙
    )
}
