package com.example.personalassistant.feature.me.data.repository

import com.example.personalassistant.core.academic.GpaRule
import com.example.personalassistant.core.academic.GpaRuleProvider
import com.example.personalassistant.feature.me.domain.repository.StudentProfileRepository
import com.example.personalassistant.feature.profile.data.CurrentAccountRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * GPA 规则的读取实现（数据源在「我」档案里）
 *
 * 切账户后规则流自动重发 —— 跟记账域的 `accountIdFlow.flatMapLatest { ... }` 同一个套路。
 */
@Singleton
class StudentProfileGpaRuleProvider @Inject constructor(
    private val profileRepository: StudentProfileRepository,
    private val currentAccountRepository: CurrentAccountRepository,
) : GpaRuleProvider {

    override fun observeCurrentGpaRule(): Flow<GpaRule> =
        currentAccountRepository.currentAccountIdFlow()
            .flatMapLatest { accountId ->
                profileRepository.observeProfile(accountId)
                    .map { profile -> profile?.gpaRule ?: GpaRule.DEFAULT }
            }
}
