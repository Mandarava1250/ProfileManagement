package com.example.personalassistant.feature.finance.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.example.personalassistant.feature.finance.domain.repository.CategoryBudgetSettings
import com.example.personalassistant.feature.profile.data.CurrentAccountRepository
import com.example.personalassistant.feature.profile.data.local.UserProfileDao
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [CategoryBudgetSettings] 的 **Room** 实现（Phase 32 B1：从 DataStore 迁过来）
 *
 * ## 为什么从 DataStore 挪到 Room
 *
 * DataStore 的内容**不进备份**。分类预算的总开关原来住在那里，
 * 于是用户换了手机、或者从备份恢复之后，这个开关会静默回到默认值（关），
 * 得重新去设置里打开一次 —— 而同一份备份里的分类、流水、预算额度全都在。
 * 就它不跟，看着就不对劲。
 *
 * 挪进 Room（`user_profiles.categoryBudgetEnabled` 一列）之后，它跟着数据库一起备份、一起恢复。
 *
 * ## ⚠️ 旧值的**一次性接管**
 *
 * 迁移 SQL 搬不了 DataStore 里的值（SQLite 看不到 DataStore 的文件），
 * 所以第一次读到的时候做一次「接管」：把 DataStore 里的旧值写进 Room，然后**清掉** DataStore 那一项。
 * 清掉是关键 —— 不清的话，以后每次启动都会把旧值再盖回去，
 * 把用户在新版本里改过的设置冲掉。
 *
 * ## 默认值 = 关
 *
 * Room 里读不到这一行（比如账户刚建、还没 seed）时返回 false。
 * 写成「读不到就 false」而不是「读不到就 true」，
 * 是因为漏写一项时的安全方向是**保守**：宁可功能不出现，也不要突然改变用户的账本。
 */
@Singleton
class CategoryBudgetSettingsImpl @Inject constructor(
    private val userProfileDao: UserProfileDao,
    private val currentAccountRepository: CurrentAccountRepository,
    /** 只用于**一次性**接管旧值，接管完就不再碰它。 */
    private val dataStore: DataStore<Preferences>,
) : CategoryBudgetSettings {

    /** 防止接管逻辑跑第二次（Flow 每次重新订阅都会再触发 onStart）。 */
    private val legacyTakenOver = AtomicBoolean(false)

    @OptIn(ExperimentalCoroutinesApi::class)
    override val categoryBudgetEnabled: Flow<Boolean> =
        currentAccountRepository.currentAccountIdFlow()
            .flatMapLatest { accountId ->
                userProfileDao.observeById(accountId)
                    .map { it?.categoryBudgetEnabled ?: DEFAULT_ENABLED }
            }
            .onStart { takeOverLegacyDataStoreValue() }

    override suspend fun setCategoryBudgetEnabled(enabled: Boolean) {
        val accountId = currentAccountRepository.currentAccountIdFlow().first()
        userProfileDao.updateCategoryBudgetEnabled(accountId, enabled)
    }

    /**
     * 一次性把 DataStore 里的旧值搬进 Room，然后清掉 DataStore 那一项。
     *
     * 「清掉」是关键：不清的话，以后每次启动都会把旧值再盖回去，
     * 把用户在新版本里改过的设置冲掉。
     */
    private suspend fun takeOverLegacyDataStoreValue() {
        if (!legacyTakenOver.compareAndSet(false, true)) return
        val legacy = dataStore.data.first()[KEY_CATEGORY_BUDGET_ENABLED] ?: return
        val accountId = currentAccountRepository.currentAccountIdFlow().first()
        userProfileDao.updateCategoryBudgetEnabled(accountId, legacy)
        dataStore.edit { prefs -> prefs.remove(KEY_CATEGORY_BUDGET_ENABLED) }
    }

    companion object {
        /**
         * `finance_category_budget_enabled` key：分类预算总开关（**旧**的 DataStore key）
         *
         * 只在一次性接管时用；接管完这一项就从 DataStore 里删掉了。
         */
        internal val KEY_CATEGORY_BUDGET_ENABLED =
            booleanPreferencesKey("finance_category_budget_enabled")

        /** 默认**关** —— 见类注释 */
        const val DEFAULT_ENABLED: Boolean = false
    }
}
