package com.example.personalassistant.core.academic

/**
 * GPA 规则编辑页的**输入守卫**（纯函数，无 IO、无 Android 依赖）
 *
 * ## 为什么需要它
 *
 * [GradeMapping] / [GpaRule] 的 `init` 里有几道 `require` 守卫：
 * `minScore ∈ 0..100`、`gradePoint ≥ 0`、`scaleMax > 0`、`scaleMin ∈ [0, scaleMax]`。
 *
 * 它们是**对的** —— 拦住非法规则入库，比事后在别处炸掉强得多。
 *
 * 但它们抛的是 `IllegalArgumentException`。而 data class 的 `copy()` 会重跑 `init`，
 * 所以只要 UI 把用户的原始输入直接丢给 `copy()`，非法值就会从 Compose 的
 * `onValueChange` 回调里抛出去 —— 那不是「输入无效」，那是**直接崩 App**。
 *
 * 真机崩溃实录（2026-11-21）：
 * ```
 * java.lang.IllegalArgumentException: minScore 必须在 0..100，实际 600
 *   at GradeMapping.<init>(GpaRule.kt:22)
 *   at GradeMapping.copy(Unknown Source:2)
 *   at GpaRuleEditScreen.kt:134
 * ```
 * —— 用户在「≥分数」输入框里打了 600。
 *
 * 所以分工是：
 * - **领域层**：`require` 继续守数据合法性（最后一道闸，不动）
 * - **UI 层**：本文件负责**永远不把非法值递下去**
 *
 * 顺带修掉两个体验问题：
 * - 输入框以前删不掉最后一位（空串 → `toIntOrNull()` 为 null → 不写回 → 受控值不变）
 * - 粘贴进来的非数字字符会让整次输入被丢弃
 */
object GpaRuleInputGuard {

    /** 百分制分数段的合法区间 */
    val MIN_SCORE_RANGE = 0..100

    /**
     * 解析「≥分数」输入
     *
     * - 非数字字符直接丢掉（数字键盘也挡不住粘贴）
     * - 最多 3 位（百分制分数用不了更多）
     * - 夹到 [MIN_SCORE_RANGE]
     *
     * @return 合法下限；输入为空（用户正在清空）时返回 null
     */
    fun parseMinScore(text: String): Int? {
        val digits = text.filter { it.isDigit() }.take(3)
        if (digits.isEmpty()) return null
        return digits.toIntOrNull()?.coerceIn(MIN_SCORE_RANGE)
    }

    /**
     * 解析「绩点」输入
     *
     * 绩点必须 ≥ 0（负绩点没有意义）。
     *
     * @return 合法绩点；输入为空、无法解析、或为负时返回 null
     */
    fun parseGradePoint(text: String): Double? =
        text.toDoubleOrNull()?.takeIf { it >= 0.0 }

    /**
     * 解析「最高绩点」输入
     *
     * 必须 > 0 —— [GpaRule] 的 `require(scaleMax > 0.0)` 挡的就是 0 和负数。
     *
     * @return 合法最高绩点；输入为空、无法解析、或 ≤ 0 时返回 null
     */
    fun parseScaleMax(text: String): Double? =
        text.toDoubleOrNull()?.takeIf { it > 0.0 }

    /**
     * 解析「最低绩点」输入
     *
     * 必须落在 [0, scaleMax] —— [GpaRule] 的 `require(scaleMin in 0.0..scaleMax)` 挡的就是它。
     *
     * @param scaleMax 当前最高绩点（上限）
     * @return 合法最低绩点；输入为空或无法解析时返回 null
     */
    fun parseScaleMin(text: String, scaleMax: Double): Double? =
        text.toDoubleOrNull()?.coerceIn(0.0, scaleMax)
}
