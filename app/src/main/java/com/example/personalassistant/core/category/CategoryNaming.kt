package com.example.personalassistant.core.category

/**
 * 分类命名的**公共规则**（Phase 32 C3）
 *
 * ## 为什么要抽到 core
 *
 * App 里有两套能建分类的功能：记账的分类（[com.example.personalassistant.feature.finance.domain.model.FinanceCategory]）
 * 和日历的分类（`EventCategory`）。它们的领域模型不同、表不同、Repository 不同，
 * 但「分类叫什么名字」的规则**本来就该是同一套**：
 *
 * - 名字不能是空 / 纯空白
 * - 同一个分组里不能有重名
 *
 * 之前两边的规则各写各的，结果是：**日历有重名校验，记账没有** ——
 * 用户在记账里能建出两个都叫「餐饮」的分类，界面上一片「餐饮」分不清谁是谁。
 *
 * 现在规则收敛到这里，谁要用都调同一份，口径不会再漂。
 *
 * ## 「同一分组」的含义
 *
 * 记账的分类分**支出组**和**收入组**，界面上也是分开显示的 ——
 * 支出有个「餐饮」、收入也有个「餐饮」，互不干扰，是正常用法。
 * 所以判重**按组判**，不是全局判。
 * 日历只有一类分类，等价于「全局唯一」，两边的语义因此一致。
 */
object CategoryNaming {

    /**
     * 规范化并校验分类名。
     *
     * @param raw 用户输入的原始名字
     * @return 去掉首尾空白后的名字
     * @throws IllegalArgumentException 名字为空或纯空白时抛出
     */
    fun requireValidName(raw: String): String {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "分类名不能为空" }
        return trimmed
    }

    /**
     * 重名校验。
     *
     * @param name 规范化后的名字
     * @param existingId 同名分类的 id；null = 没有同名分类
     * @param selfId 当前正在保存的分类 id（新建时是 0）
     * @throws DuplicateCategoryNameException 同名且不是自己时抛出
     */
    fun requireUniqueName(name: String, existingId: Long?, selfId: Long) {
        if (existingId != null && existingId != selfId) {
            throw DuplicateCategoryNameException(name)
        }
    }

    /**
     * UI 层的**本地校验**：在用户点「保存」之前就告诉他这个名字行不行。
     *
     * ## 为什么要有这一份
     *
     * 领域层抛异常是**最后一道防线**（提交之后才发现），但用户已经输了半天字了。
     * 日历那边一直有「输入时就红字提示」，记账这边却只有提交后才报错 ——
     * 两边的分类管理 UI 行为不一致，用起来像两个产品。
     *
     * 这一份就是给 UI 用的：**返回错误文案**而不是抛异常，
     * 因为 UI 要把文案贴在输入框下面，而不是弹一个全局错误。
     *
     * 规则与领域层完全一致（判重按组、trim 后比较），所以 UI 放行的名字
     * 领域层一定会收下，不会出现「界面说没问题、提交却说不行」。
     *
     * @param raw 用户输入的原始名字
     * @param existingNames **同一组**里已有的名字（已 trim）
     * @param selfName 当前正在编辑的那个分类的名字；null = 新建
     * @return 错误文案；null = 通过
     */
    fun validateName(
        raw: String,
        existingNames: Set<String>,
        selfName: String? = null,
    ): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "分类名不能为空"
        val self = selfName?.trim()
        // existingNames 也 trim 一遍：库里可能有历史脏数据（老版本建分类时没 trim），
        // 界面上看着一样的两个名字，不该一个能存一个不能。
        // 排除自己时也比 trim 过的值 —— 否则「自己的旧名带空白」会把自己当成冲突。
        val conflict = existingNames.any { it.trim() == trimmed && it.trim() != self }
        if (conflict) {
            return "已存在同名分类：$trimmed"
        }
        return null
    }
}

/**
 * 分类重名（同一个分组内已有同名分类）
 *
 * 继承 [IllegalArgumentException]：日历那边原来就抛这个，
 * 换成子类后既统一了类型，又不会破坏调用方既有的 `catch (e: IllegalArgumentException)`。
 */
class DuplicateCategoryNameException(
    val categoryName: String,
) : IllegalArgumentException("已存在同名分类：$categoryName")
