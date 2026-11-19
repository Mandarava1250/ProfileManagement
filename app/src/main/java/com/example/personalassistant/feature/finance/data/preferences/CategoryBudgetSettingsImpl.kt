package com.example.personalassistant.feature.finance.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.example.personalassistant.feature.finance.domain.repository.CategoryBudgetSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [CategoryBudgetSettings] 的 DataStore 实现
 *
 * 与其它 feature 共用同一个 `DataStore<Preferences>` 实例
 * （由 `core/di/CoreModule.providePreferencesDataStore` 提供，文件名 "settings"），
 * key 加 `finance_` 前缀避免撞车 —— 命名规范与 `finance_today_remaining_mode` 一致。
 *
 * ## 默认值 = 关
 *
 * `prefs[KEY] ?: DEFAULT_ENABLED`，而 [DEFAULT_ENABLED] = false。
 * DataStore 里**没有**这一项时读到的就是 false ——
 * 新装用户、清过数据后升级的用户，分类预算一律是关的。
 *
 * 写成「读不到就 false」而不是「读不到就 true」，
 * 是因为漏写一项时的安全方向是**保守**：宁可功能不出现，也不要突然改变用户的账本。
 */
@Singleton
class CategoryBudgetSettingsImpl @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : CategoryBudgetSettings {

    override val categoryBudgetEnabled: Flow<Boolean> =
        dataStore.data.map { prefs -> prefs[KEY_CATEGORY_BUDGET_ENABLED] ?: DEFAULT_ENABLED }

    override suspend fun setCategoryBudgetEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_CATEGORY_BUDGET_ENABLED] = enabled
        }
    }

    companion object {
        /**
         * `finance_category_budget_enabled` key：分类预算总开关
         *
         * 命名规范：`<feature>_<snake_case>`，与 `finance_today_remaining_mode` 一致。
         */
        internal val KEY_CATEGORY_BUDGET_ENABLED =
            booleanPreferencesKey("finance_category_budget_enabled")

        /** 默认**关** —— 见类注释 */
        const val DEFAULT_ENABLED: Boolean = false
    }
}
