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
     * - 小数输入（`89.5`）按数值解析后**截断**为 89
     * - 非数字字符直接丢掉（数字键盘也挡不住粘贴）
     * - 最多 3 位（百分制分数用不了更多）
     * - 夹到 [MIN_SCORE_RANGE]
     *
     * ## 为什么小数要先按数值解析
     *
     * 旧实现是「过滤掉所有非数字字符」：`"89.5"` → `"895"` → 夹到上限 → **100**。
     * 用户写的是 89.5 分，系统悄悄记成 100 分 —— 静默改写用户输入，
     * 而且 100 分在百分制里是满分，直接影响绩点。
     *
     * 所以先试「整个串是不是一个合法数字」：是就按数值截断；
     * 不是（粘贴进来的杂字符）才退回「过滤数字」的兜底。
     *
     * @return 合法下限；输入为空（用户正在清空）时返回 null
     */
    fun parseMinScore(text: String): Int? {
        val trimmed = text.trim()
        val numeric = trimmed.toDoubleOrNull()
        if (numeric != null) {
            if (!numeric.isFinite()) return null
            return numeric.toInt().coerceIn(MIN_SCORE_RANGE)
        }
        // 兜底：粘贴进来的杂字符（如 "9a0"）沿用「过滤数字」的行为
        val digits = trimmed.filter { it.isDigit() }.take(3)
        if (digits.isEmpty()) return null
        return digits.toIntOrNull()?.coerceIn(MIN_SCORE_RANGE)
    }

    /**
     * 解析「绩点」输入
     *
     * 绩点必须 ≥ 0（负绩点没有意义）。
     *
     * ## 为什么必须显式挡 `isFinite()`
     *
     * Kotlin 的 `toDoubleOrNull()` **接受** `"NaN"` / `"Infinity"` / `"-Infinity"`
     * 并返回对应的浮点值（而不是 null）—— 它底层是 `Double.parseDouble`。
     * 于是 `"Infinity".toDoubleOrNull()` 得到 `Infinity`，
     * 而 `Infinity >= 0.0` 成立 → 一个无限大的绩点会被**放行**，
     * 落进 GPA 计算后污染整个学期的平均绩点。
     *
     * @return 合法绩点；输入为空、无法解析、为负、或非有限值时返回 null
     */
    fun parseGradePoint(text: String): Double? =
        text.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }

    /** 带学校上限的解析，避免把 9.0 写进 4.0 制规则时触发构造器异常。 */
    fun parseGradePoint(text: String, scaleMax: Double): Double? =
        parseGradePoint(text)?.takeIf { it <= scaleMax }

    /**
     * 解析「最高绩点」输入
     *
     * 必须 > 0 —— [GpaRule] 的 `require(scaleMax > 0.0)` 挡的就是 0 和负数。
     * 同 [parseGradePoint]：`Infinity` 必须在这里挡掉。
     *
     * @return 合法最高绩点；输入为空、无法解析、≤ 0 或非有限值时返回 null
     */
    fun parseScaleMax(text: String): Double? =
        text.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }

    /**
     * 解析「最低绩点」输入
     *
     * 必须落在 [0, scaleMax] —— [GpaRule] 的 `require(scaleMin in 0.0..scaleMax)` 挡的就是它。
     * 同 [parseGradePoint]：`Infinity` 必须在这里挡掉（`coerceIn` 对 Infinity 不报错，
     * 会把它夹到 scaleMax，看起来"正常"—— 但输入本身是非法的）。
     *
     * @param scaleMax 当前最高绩点（上限）
     * @return 合法最低绩点；输入为空、无法解析或非有限值时返回 null
     */
    fun parseScaleMin(text: String, scaleMax: Double): Double? =
        text.toDoubleOrNull()?.takeIf { it.isFinite() }?.coerceIn(0.0, scaleMax)
}
