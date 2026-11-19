package com.example.personalassistant.core.academic

import kotlinx.coroutines.flow.Flow

/**
 * 当前账户的 GPA 规则提供者
 *
 * ## 为什么是接口 + core 定义
 *
 * GPA 规则存放在「我」档案里（`student_profile.gpaRuleJson`），但**课表也要用它**：
 * 课程编辑页录入绩点时，得知道用户学校的绩点上限是多少（4.0 / 4.3 / 5.0），
 * 否则 5.0 制的学校录 4.5 绩点会被判成越界、直接丢掉。
 *
 * 规则模型住在 [GpaRule]（core），而**数据来源**在 `feature/me` ——
 * 如果让 `feature/timetable` 直接依赖 `feature/me` 的仓库，就成了
 * me → timetable（`CalculateGpaUseCase` 用 `Course`）与 timetable → me 的环。
 *
 * 所以：接口定在 core，实现留在 me，依赖方向永远是 feature → core。
 *
 * ## 使用方式
 * ```kotlin
 * class CourseEditViewModel @Inject constructor(
 *     private val gpaRuleProvider: GpaRuleProvider,
 * ) : ViewModel() {
 *     val ruleFlow: Flow<GpaRule> = gpaRuleProvider.observeCurrentGpaRule()
 * }
 * ```
 */
interface GpaRuleProvider {

    /**
     * 当前账户的 GPA 规则流
     *
     * 拿不到档案（首次使用还没建过「我」档案）时回落到 [GpaRule.DEFAULT]（4.0 制），
     * **不抛异常** —— 规则缺失不该让课程编辑页打不开。
     */
    fun observeCurrentGpaRule(): Flow<GpaRule>
}
