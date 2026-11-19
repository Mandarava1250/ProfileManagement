package com.example.personalassistant.feature.finance.domain.repository

import kotlinx.coroutines.flow.Flow

/**
 * 分类预算**总开关**（Phase 30 记账改造 · 分类预算）
 *
 * ## 为什么开关默认**关**
 *
 * 用户诉求原文是「预算分类开关，默认关」。默认关的理由：
 *
 * 1. **老用户的账本不该被新功能改变**。分类预算是**新增**能力，
 *    默认打开会让第一次进预算弹窗的人凭空多出一堆「餐饮 0 元」的空行 ——
 *    看起来像 bug，不像功能。
 * 2. **分类预算是另一套口径**。总额度是「这个月总共能花多少」，
 *    分类额度是「餐饮最多花多少」。两套口径同时出现，用户需要时间理解；
 *    让用户自己决定什么时候打开，是更诚实的做法。
 * 3. **关着也完全不影响总预算**。开关关时：分类预算 UI 不出现、
 *    总额度的行为与本功能上线前**逐字一致**、库里即使残留了分类预算行
 *    也不参与任何计算 —— 所以默认关是**零风险**的。
 *
 * ## 为什么抽成接口而不是直接用具体类
 *
 * 与 [com.example.personalassistant.feature.settings.FinanceCutoffSettings] 同款理由：
 * 直接依赖 [com.example.personalassistant.feature.settings.SettingsRepository]（具体类）
 * 会让 ViewModel 的单测挂在 DataStore 的真实 IO 上，`runTest` 的虚拟时间推不动它。
 * 抽成接口后，生产环境用 DataStore 实现，单测里用内存 fake，零 IO、行为确定。
 */
interface CategoryBudgetSettings {

    /**
     * 分类预算是否启用
     *
     * **默认 false（关）** —— DataStore 里没有这一项时读到 false。
     * 新装用户 / 清过数据后一律是关的。
     */
    val categoryBudgetEnabled: Flow<Boolean>

    /**
     * 打开 / 关闭分类预算
     *
     * 关闭**不会**删除已保存的分类预算行 —— 只是不再显示、不再参与计算。
     * 用户重新打开时，之前的额度还在（这比「关掉就清空」更符合直觉：
     * 开关是「要不要用这个功能」，不是「删数据」）。
     */
    suspend fun setCategoryBudgetEnabled(enabled: Boolean)
}
