package com.example.personalassistant.core.utils

/**
 * SQL `LIKE` 模式串的**转义与匹配**（纯函数，无 IO、无 Android 依赖）
 *
 * ## 为什么需要它
 *
 * SQLite 的 `LIKE` 里 `%` 和 `_` 是**通配符**：
 * - `%` 匹配任意长度的任意串
 * - `_` 匹配任意**一个**字符
 *
 * 而全搜索是用户直接输入的。于是：
 *
 * | 用户输入 | 实际匹配到 | 用户预期 |
 * |---|---|---|
 * | `50%` | 所有含 `50` 的记录 | 含字面量 `50%` 的记录 |
 * | `a_b` | `axb` / `abb` / `a1b` … | 含字面量 `a_b` 的记录 |
 *
 * 结果是**静默的错误结果**：用户搜「50% 折扣」，看到一堆不含折扣的记录，
 * 而且完全想不通为什么。
 *
 * ## 解法
 *
 * 1. 用户输入里的 `\` `%` `_` 全部转义（`\` 自身也要转义）；
 * 2. SQL 侧写 `LIKE :keyword ESCAPE '\'` —— SQLite **没有**默认转义字符，
 *    不显式指定 `ESCAPE`，转义了也没用；
 * 3. 包装成「包含」模式时，前后加的 `%` 是**模式的一部分**，不转义。
 *
 * ## 口径约定（Phase 31 · 2.2）
 *
 * **DAO 一律收「已转义 + 已包装」的 keyword。**
 * 「包装 + 转义」这一步统一在 Repository 层用 [contains] 完成，
 * 所以 Domain 接口的 keyword 参数一律是**裸的用户输入**。
 *
 * @see contains 包装成「包含」模式（转义 + 两侧加 %）
 * @see escape 只转义，不包装
 * @see matches 按 LIKE 的 ESCAPE 语义匹配（给测试 Fake 用）
 */
object LikeEscape {

    /**
     * ESCAPE 字符。
     *
     * 必须是**单个字符**，且在 SQL 里要写成 `ESCAPE '\'`。
     *
     * 用反斜杠而不是别的字符，是因为 SQLite 字符串字面量本身不处理反斜杠转义
     * （`'\''` 里没有「反斜杠转义单引号」这回事），所以 `'\'` 是合法的。
     */
    const val ESCAPE_CHAR = '\\'

    /**
     * 转义 LIKE 模式里的通配符。
     *
     * - `\` → `\\`
     * - `%` → `\%`
     * - `_` → `\_`
     *
     * 其余字符原样保留。
     */
    fun escape(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for (c in s) {
            if (c == '\\' || c == '%' || c == '_') {
                sb.append(ESCAPE_CHAR)
            }
            sb.append(c)
        }
        return sb.toString()
    }

    /**
     * 转义并包装成「包含」模式。
     *
     * `contains("50%")` → `%50\%%`
     *
     * 两侧的 `%` 是**模式的一部分**（表示任意前缀 / 任意后缀），
     * 它们自己**不转义** —— 被转义了就变成「必须出现字面量 %」。
     */
    fun contains(s: String): String = "%" + escape(s) + "%"

    /**
     * 按 SQLite `LIKE ... ESCAPE '\'` 的语义，判断 [value] 是否匹配 [pattern]。
     *
     * 规则：
     * - `\%` / `\_` / `\\` → 字面量的 `%` / `_` / `\`
     * - `%` → 任意长度（**含换行**，与 SQLite 一致）
     * - `_` → 任意一个字符
     * - 其它字符 → 字面量（按正则元字符转义）
     *
     * ## 这个函数给谁用
     *
     * 给**测试 Fake** 用。Fake 以前是「剥掉两端的 `%` 再做普通子串匹配」——
     * 那种实现**天然测不出**通配符误命中（用户搜 `50%`，
     * Fake 会拿 `50%` 去 `contains` 匹配，于是恰好「对」了）。
     *
     * 现在 Fake 与真 SQL 共用这一份语义，JVM 层才能真正验证
     * 「搜 `50%` 不命中『50』」这条验收标准。
     */
    fun matches(pattern: String, value: String, ignoreCase: Boolean = false): Boolean {
        val regex = StringBuilder()
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            when {
                c == '\\' && i + 1 < pattern.length -> {
                    // 转义序列：下一个字符按字面量处理
                    regex.append(Regex.escape(pattern[i + 1].toString()))
                    i += 2
                }
                c == '%' -> {
                    regex.append(".*")
                    i++
                }
                c == '_' -> {
                    regex.append('.')
                    i++
                }
                else -> {
                    regex.append(Regex.escape(c.toString()))
                    i++
                }
            }
        }
        // DOT_MATCHES_ALL：SQLite 的 % 能匹配换行，正则默认不行
        val options = if (ignoreCase) {
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        } else {
            setOf(RegexOption.DOT_MATCHES_ALL)
        }
        return Regex(regex.toString(), options).matches(value)
    }
}
