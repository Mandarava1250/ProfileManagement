package com.example.personalassistant.feature.finance.presentation.add

import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.core.money.centsToYuan
import com.example.personalassistant.core.money.yuanToCents
import com.example.personalassistant.core.storage.AttachmentStore
import com.example.personalassistant.core.utils.AmountParser
import com.example.personalassistant.feature.finance.domain.model.FinanceCategory
import com.example.personalassistant.feature.finance.domain.model.Transaction
import com.example.personalassistant.feature.finance.domain.model.TransactionType
import com.example.personalassistant.feature.finance.domain.usecase.AddTransactionUseCase
import com.example.personalassistant.feature.finance.domain.usecase.DeleteTransactionUseCase
import com.example.personalassistant.feature.finance.domain.usecase.DeleteTransferUseCase
import com.example.personalassistant.feature.finance.domain.usecase.ObserveCategoriesUseCase
import com.example.personalassistant.feature.finance.domain.usecase.UpdateTransactionUseCase
import com.example.personalassistant.feature.finance.domain.usecase.UpsertCategoryUseCase
import com.example.personalassistant.feature.finance.presentation.util.FinanceDateUtils
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Phase 7b + Phase 2：新增/编辑流水 Sheet 的 ViewModel
 *
 * ## 7b
 * - 复用 AddTransactionSheet 做新增和编辑（editingTransaction != null 时为编辑模式）
 * - 编辑模式 save() 走 [UpdateTransactionUseCase]，保证旧 pool 回滚 + 新 pool 应用同事务
 * - 编辑模式可"删除"（DeleteTransactionUseCase）
 *
 * ## Phase 2：附件上传
 * - [AttachmentSection] 用 PhotoPicker 让用户最多选 [MAX_ATTACHMENTS] 张图
 * - onPickedAttachments 把 Picker 返回的原始 Uri 追加到 state.attachmentUris（未压缩）
 * - save() 时调 [AttachmentStore.saveAll] 压缩到 1080p JPEG → 返回 file:// URI 列表
 * - 多个 file:// URI 用 [URI_DELIMITER]（逗号）拼接写入 TransactionEntity.attachmentUri
 * - file:// URI 本身不含逗号，所以安全
 *
 * ## 取舍：未提交的附件
 * - 用户选了图但最后没保存 → 压缩后的图片文件会留在 filesDir/attachments/
 * - 这是已知小内存泄漏，Phase 3+ 优化（重置时比对增量 URI 删除）
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AddTransactionViewModel @Inject constructor(
    private val observeCategories: ObserveCategoriesUseCase,
    private val addTransaction: AddTransactionUseCase,
    private val updateTransaction: UpdateTransactionUseCase,
    private val deleteTransaction: DeleteTransactionUseCase,
    private val deleteTransfer: DeleteTransferUseCase,
    private val attachmentStore: AttachmentStore,
    private val upsertCategory: UpsertCategoryUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** 分类列表：跟随 state.type 变化，自动按当前类型过滤 */
    val categories: StateFlow<List<FinanceCategory>> = _state
        .map { it.type }
        .distinctUntilChanged()
        .flatMapLatest { type -> observeCategories.byType(type) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    /** 支出/收入两组分类名，供「新建分类」对话框做重名校验。 */
    val existingCategoryNames: StateFlow<Map<TransactionType, Set<String>>> = observeCategories.all()
        .map { list ->
            mapOf(
                TransactionType.EXPENSE to list.filter { it.type == TransactionType.EXPENSE }
                    .map { it.name }.toSet(),
                TransactionType.INCOME to list.filter { it.type == TransactionType.INCOME }
                    .map { it.name }.toSet(),
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyMap(),
        )

    /** 用户切换 支出/收入 类型 */
    fun setType(type: TransactionType) {
        _state.update {
            it.copy(type = type, categoryId = null)
        }
    }

    fun setCategory(categoryId: Long) {
        _state.update { it.copy(categoryId = categoryId) }
    }

    /** 在记一笔面板内直接新建分类，并自动切到该分类对应的收支类型。 */
    fun addCategory(name: String, type: TransactionType, iconName: String, color: Int) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _state.update { it.copy(error = "分类名称不能为空") }
            return
        }
        viewModelScope.launch {
            try {
                val id = upsertCategory(
                    FinanceCategory(
                        name = trimmed,
                        type = type,
                        iconName = iconName,
                        color = color,
                    ),
                )
                _state.update { it.copy(type = type, categoryId = id, error = null) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _state.update { it.copy(error = t.message ?: "新建分类失败") }
            }
        }
    }

    /**
     * 更新金额输入。
     *
     * ## 为什么不再「解析失败就归 0」
     *
     * 旧实现是 `amountText.toDoubleOrNull() ?: 0.0`：
     * 用户输入 `"abc"`（或者中文输入法蹦出来的候选词），金额**悄悄变成 0**，
     * 界面上显示「0.00」—— 用户以为记了一笔 0 元，
     * 其实他只是打错了一个字，而这件事永远不会有人告诉他。
     *
     * 现在：解析不出来就**保留上一次的合法值**，
     * 输入框照常显示用户打的字（不卡输入），真正的拦截放在 [save] ——
     * 那里用**原始文本**重新校验一次，并给可见的错误文案。
     */
    fun setAmount(amountText: String) {
        _state.update { current ->
            val trimmed = amountText.trim()
            val parsed = when {
                // 清空输入框 = 还没填金额
                trimmed.isEmpty() -> 0.0
                else -> AmountParser.parse(amountText, allowNegative = true) ?: current.amount
            }
            current.copy(amountText = amountText, amount = parsed)
        }
    }

    fun setNote(note: String) {
        _state.update { it.copy(note = note) }
    }

    fun setDate(dateMillis: Long) {
        _state.update { it.copy(date = FinanceDateUtils.startOfDayMillis(dateMillis)) }
    }

    /**
     * Picker 返回的原始 Uri：追加到 state.attachmentUris（还没压缩落盘）
     * - 重复 Uri 去重（按 toString）
     * - 超过 [MAX_ATTACHMENTS] 则截断
     */
    fun onPickedAttachments(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _state.update { current ->
            val merged = (current.attachmentUris + uris).distinctBy { it.toString() }
            current.copy(attachmentUris = merged.take(MAX_ATTACHMENTS))
        }
    }

    /** 按索引删除附件（仅从 state 移除，磁盘文件保留至下次清理） */
    fun onRemoveAttachment(index: Int) {
        _state.update { current ->
            if (index !in current.attachmentUris.indices) current
            else current.copy(
                attachmentUris = current.attachmentUris.toMutableList().apply { removeAt(index) }
            )
        }
    }

    fun save(onDone: () -> Unit) {
        if (_state.value.isSubmitting) return
        // 每次提交先清掉上一轮的错误，否则错文会一直在屏上挂着
        _state.value = _state.value.copy(error = null)
        val s = _state.value
        val catId = s.categoryId ?: return
        // 金额必须用**原始文本**重新校验 —— s.amount 在输入非法时保留的是上一次的合法值，
        // 直接拿它存库会把用户刚打的 "abc" 当成旧金额记进去。
        val amount = AmountParser.parse(s.amountText, allowNegative = true)
        if (amount == null || amount <= 0.0) {
            _state.value = _state.value.copy(error = "金额格式不对，请输入有效数字")
            return
        }
        _state.value = _state.value.copy(isSubmitting = true)
        viewModelScope.launch {
            try {
                // 先压缩附件（如果有）→ 得到 file:// URI 列表
                val savedUriStrings = attachmentStore.saveAll(s.attachmentUris)
                val attachmentField = savedUriStrings
                    .joinToString(URI_DELIMITER)
                    .takeIf { it.isNotEmpty() }

                val editing = s.editingTransaction
                if (editing != null) {
                    // 编辑模式：走 update（事务：退旧 pool + 应用新 pool）
                    updateTransaction(
                        id = editing.id,
                        type = s.type,
                        amount = yuanToCents(amount),
                        categoryId = catId,
                        note = s.note.takeIf { it.isNotBlank() },
                        date = s.date,
                        attachmentUri = attachmentField,
                    )
                } else {
                    // 新增模式：走 add（事务：写入 tx + 应用 pool）
                    addTransaction(
                        type = s.type,
                        amount = yuanToCents(amount),
                        categoryId = catId,
                        note = s.note.takeIf { it.isNotBlank() },
                        date = s.date,
                        attachmentUri = attachmentField,
                    )
                }
            } catch (ce: CancellationException) {
                // 取消不是业务失败：复位提交态后原样抛出，避免吞掉协程取消语义
                _state.value = _state.value.copy(isSubmitting = false)
                throw ce
            } catch (t: Throwable) {
                // 不接住就是「点了保存没反应」；转账的业务拦截全走这里
                _state.value = _state.value.copy(
                    isSubmitting = false,
                    error = t.message ?: "保存失败",
                )
                return@launch
            }
            reset()
            onDone()
        }
    }

    fun deleteCurrent(onDone: () -> Unit) {
        val tx = _state.value.editingTransaction ?: return
        if (_state.value.isSubmitting) return
        _state.value = _state.value.copy(error = null, isSubmitting = true)
        viewModelScope.launch {
            try {
                // Phase 5 分流：转账必须成对删（走普通删会撞 Repository 的守卫）。
                // 不分开的话：Repository 里的 require 抛异常 → 被 runCatching 吃掉
                // → 用户点删除什么都没发生，也不报错 —— 静默失败比崩溃更难发现。
                if (tx.type.isTransfer) {
                    val n = deleteTransfer(tx.id)
                    if (n == 0) {
                        throw IllegalStateException("没找到这笔转账")
                    }
                } else {
                    deleteTransaction(tx.id)
                }
            } catch (ce: CancellationException) {
                _state.value = _state.value.copy(isSubmitting = false)
                throw ce
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    isSubmitting = false,
                    error = t.message ?: "删除失败",
                )
                return@launch
            }
            reset()
            onDone()
        }
    }

    fun reset() {
        _state.value = UiState()
    }

    fun loadForEdit(transaction: Transaction) {
        // 解析多 URI（逗号分隔，单张也走 split → listOf(uri)）
        val attachmentUris = transaction.attachmentUri
            ?.split(URI_DELIMITER)
            ?.filter { it.isNotBlank() }
            ?.map { it.toUri() }
            ?: emptyList()
        _state.value = UiState(
            type = transaction.type,
            categoryId = transaction.categoryId,
            amount = centsToYuan(transaction.amount),
            amountText = centsToYuan(transaction.amount).toString(),
            note = transaction.note.orEmpty(),
            date = FinanceDateUtils.startOfDayMillis(transaction.date),
            editingTransaction = transaction,
            attachmentUris = attachmentUris,
        )
    }

    data class UiState(
        val type: TransactionType = TransactionType.EXPENSE,
        val categoryId: Long? = null,
        val amount: Double = 0.0,
        val amountText: String = "",
        val note: String = "",
        val date: Long = FinanceDateUtils.todayStartMillis(),
        val editingTransaction: Transaction? = null,
        /** 待提交的原始 URI（PhotoPicker 返回的 content:// URI，未压缩） */
        val attachmentUris: List<Uri> = emptyList(),
        /** 保存 / 删除请求进行中：用于禁用底部按钮并防重复提交 */
        val isSubmitting: Boolean = false,
        /**
         * Phase 5：写失败的原因（可直接显示给用户）。
         *
         * 为什么现在才加：save/delete 一直用 `runCatching` 但只接 `onSuccess`，
         * 失败时**什么都不发生也不报错**。收支流水很少失败所以没人发现；
         * 转账有一堆业务拦截（余额不足 / 目标已删 / 缺转账分类），不接住就全成静默失败。
         */
        val error: String? = null,
    ) {
        /** 编辑模式 = editingTransaction != null */
        val isEditing: Boolean get() = editingTransaction != null

        /**
         * 编辑中的是转账：不得提交修改。
         *
         * Repository 与 DAO 两层都会拒编辑转账（会留下半对），UI 必须先把这条路堵上：
         * 否则用户改了金额点保存，只得到一个错误文案，却不知道根本改不了。
         */
        val isEditingTransfer: Boolean
            get() = editingTransaction?.type?.isTransfer == true

        /**
         * 能不能保存。
         *
         * 基于**原始文本**判定（与 [save] 同一套解析）——
         * `amount` 在输入非法时保留的是上一次的合法值，
         * 拿它判定会让「输入框里写着 abc、金额还是 50」的状态显示成可保存。
         */
        val canSave: Boolean get() =
            AmountParser.parse(amountText, allowNegative = true)?.let { it > 0.0 } == true &&
                categoryId != null && !isEditingTransfer
    }

    companion object {
        const val MAX_ATTACHMENTS = 3
        private const val URI_DELIMITER = ","
    }
}
