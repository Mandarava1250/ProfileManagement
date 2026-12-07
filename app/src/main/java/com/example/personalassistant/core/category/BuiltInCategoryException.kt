package com.example.personalassistant.core.category

/**
 * 内置分类不可删除
 *
 * ## 为什么要在**数据层**挡
 *
 * 「内置分类（`isDefault = true`）不可删除，仅可改名」这条规则，以前**只活在 UI 层**
 * —— 分类管理页对内置分类不显示删除按钮。
 *
 * 但 UI 不是防线：任何绕过界面的调用（备份导入、将来的自动化、别的入口）都能删掉它，
 * 而内置分类只在「首次建库」与「新建账户」时 seed —— **删掉就没有任何路径会把它补回来**，
 * 用户只能手工新建一个同名分类（图标、颜色、`isDefault` 全都不等价）。
 *
 * 所以数据层要有一道兜底。跟分类合并的 `SOURCE_IS_DEFAULT` 是**同一件事**
 * （内置分类不可被移除），只是入口不同 —— 说法保持一致，别让两处各讲一套。
 *
 * ## 为什么在 core（Phase 32 C2）
 *
 * 三套分类都有「内置分类不可删除」这条规则，这一条规则不该散在三个 feature 里各写一遍。
 * 放在 `core/category/`，谁要拦就用同一个异常，语义一致。
 *
 * @param categoryId 被拒绝删除的分类 id
 * @param categoryName 分类名（用于 UI 提示）
 */
class BuiltInCategoryException(
    val categoryId: Long,
    val categoryName: String,
) : IllegalStateException("内置分类「$categoryName」不可删除")
