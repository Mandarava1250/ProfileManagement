package com.example.personalassistant.feature.finance.presentation.recurring

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.feature.finance.domain.model.FinanceCategory
import com.example.personalassistant.feature.finance.domain.model.RecurringExpense
import com.example.personalassistant.feature.finance.domain.model.RecurringExpensePreview
import com.example.personalassistant.feature.finance.domain.model.TransactionType
import com.example.personalassistant.feature.finance.domain.usecase.DeleteRecurringExpenseUseCase
import com.example.personalassistant.feature.finance.domain.usecase.ObserveCategoriesUseCase
import com.example.personalassistant.feature.finance.domain.usecase.ObserveRecurringExpensesUseCase
import com.example.personalassistant.feature.finance.domain.usecase.PreviewRecurringExpensesUseCase
import com.example.personalassistant.feature.finance.domain.usecase.SetRecurringExpenseEnabledUseCase
import com.example.personalassistant.feature.finance.domain.usecase.UpsertRecurringExpenseUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Phase 30 记账改造：固定支出管理页的 ViewModel
 *
 * 只做三件事：把数据流摊平给 UI、把用户操作转给 UseCase、把校验错误回传给 UI。
 * 业务规则（金额必须为正、几号必须在 1-31…）都在 UseCase 层，这里不重复判断。
 */
@HiltViewModel
class RecurringExpenseViewModel @Inject constructor(
    observeRecurringExpenses: ObserveRecurringExpensesUseCase,
    previewRecurringExpenses: PreviewRecurringExpensesUseCase,
    observeCategories: ObserveCategoriesUseCase,
    private val upsertRecurringExpense: UpsertRecurringExpenseUseCase,
    private val deleteRecurringExpense: DeleteRecurringExpenseUseCase,
    private val setRecurringExpenseEnabled: SetRecurringExpenseEnabledUseCase,
) : ViewModel() {

    /** 当前账户的固定支出列表 */
    val expenses: StateFlow<List<RecurringExpense>> = observeRecurringExpenses()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 「下次自动生成」预览（停用的不进预览） */
    val previews: StateFlow<List<RecurringExpensePreview>> = previewRecurringExpenses()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 支出分类（固定支出一定是支出） */
    val categories: StateFlow<List<FinanceCategory>> = observeCategories.byType(TransactionType.EXPENSE)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 校验失败时的提示（null = 没有提示） */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** 新增 / 修改 */
    fun save(expense: RecurringExpense) {
        viewModelScope.launch {
            runCatching { upsertRecurringExpense(expense) }
                .onFailure { _message.value = it.message }
        }
    }

    /** 删除（已生成的流水不动） */
    fun delete(id: Long) {
        viewModelScope.launch {
            runCatching { deleteRecurringExpense(id) }
                .onFailure { _message.value = it.message }
        }
    }

    /** 启停 */
    fun setEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch {
            runCatching { setRecurringExpenseEnabled(id, enabled) }
                .onFailure { _message.value = it.message }
        }
    }

    /** 提示被消费掉后清空 */
    fun clearMessage() {
        _message.value = null
    }
}
