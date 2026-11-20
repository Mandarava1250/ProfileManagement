package com.example.personalassistant.feature.finance.presentation.category

import kotlin.math.abs

/**
 * Phase 30 记账改造：分类拖拽排序的**纯函数**部分。
 *
 * ## 为什么抽成纯函数
 *
 * 「什么时候算越过了一行」这条规则很容易在重构里被改坏
 * （老实现就因为把「项自身高度的一半」当成视口坐标而退化过 ——
 * 见 [com.example.personalassistant.feature.task.presentation.list.ReorderHitResolver]
 * 的类注释）。抽成纯函数之后可以用 JVM 单测把规则钉死。
 */
internal object CategoryReorder {

    /**
     * 位移是否已经越过目标行：**拖过半行就换位**。
     *
     * @param dragOffsetY 累计 Y 位移（像素，向下为正、向上为负）
     * @param targetHeight 目标行的高度（像素）
     */
    fun shouldSwap(dragOffsetY: Float, targetHeight: Int): Boolean =
        targetHeight > 0 && abs(dragOffsetY) > targetHeight / 2f
}

/**
 * 交换列表里两个 id 的位置。
 *
 * 拖拽换位时用它而不是「remove + insert」：分类分组在扁平列表里是**连续**的，
 * 所以组内相邻的两个分类在扁平列表里也是相邻的 —— 直接对调位置即可，
 * 不会把别的分组卷进来。
 *
 * 找不到其中一个 id 时原样返回（调用方拿不到高度时会走到这个分支）。
 */
internal fun List<Long>.swapPositions(a: Long, b: Long): List<Long> {
    val i = indexOf(a)
    val j = indexOf(b)
    if (i < 0 || j < 0) return this
    val out = toMutableList()
    out[i] = b
    out[j] = a
    return out
}
