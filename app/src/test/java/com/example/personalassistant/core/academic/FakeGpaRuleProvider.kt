package com.example.personalassistant.core.academic

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * 测试用的 GPA 规则提供者
 *
 * 固定返回一条规则（默认 4.0 制）—— 单测要的是「规则确定」，不是「规则会变」。
 */
class FakeGpaRuleProvider(
    private val rule: GpaRule = GpaRule.DEFAULT,
) : GpaRuleProvider {

    override fun observeCurrentGpaRule(): Flow<GpaRule> = flowOf(rule)
}
