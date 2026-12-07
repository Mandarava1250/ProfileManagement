package com.example.personalassistant.feature.finance.presentation.category

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.core.category.DuplicateCategoryNameException
import com.example.personalassistant.feature.finance.domain.model.FinanceCategory
import com.example.personalassistant.feature.finance.domain.model.TransactionType
import com.example.personalassistant.core.category.BuiltInCategoryException
import com.example.personalassistant.feature.finance.domain.repository.CategoryInUseException
import com.example.personalassistant.feature.finance.domain.repository.CategoryMergeNotAllowedException
import com.example.personalassistant.feature.finance.domain.usecase.DeleteCategoryUseCase
import com.example.personalassistant.feature.finance.domain.usecase.MergeCategoryUseCase
import com.example.personalassistant.feature.finance.domain.usecase.ObserveCategoriesUseCase
import com.example.personalassistant.feature.finance.domain.usecase.ReorderCategoriesUseCase
import com.example.personalassistant.feature.finance.domain.usecase.UpsertCategoryUseCase
import com.example.personalassistant.feature.finance.presentation.util.Feedback
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * C 重构阶段 5/11：分类管理 ViewModel
 *
 * A 增量：
 * - [rename] 改名
 * - [changeColor] 改颜色
 * - [addCategory] 现在接收 iconName / color（不再写死）
 *
 * D-β：所有公开方法最终都进入 [process] reducer；公开签名保留，旧测试不破。
 *
 * Phase 30 记账改造新增：
 * - [mergeCategory] 分类合并（把源分类的流水与预算并进目标分类）
 * - [reorderCategories] 组内拖拽排序落库
 *
 * Feedback：原 `MutableStateFlow<String?>` 改为 `MutableStateFlow<Feedback?>`，
 * 三档语义见 [com.example.personalassistant.feature.finance.presentation.util.Feedback]。
 */
@HiltViewModel
class CategoryManagementViewModel @Inject constructor(
    observeCategories: ObserveCategoriesUseCase,
    private val upsertCategory: UpsertCategoryUseCase,
    private val deleteCategory: DeleteCategoryUseCase,
    // 下面两个 UseCase 带 `UseCase` 后缀：公开方法名（mergeCategory / reorderCategories）
    // 与字段同名会让人分不清「这是字段还是方法」，后缀是本文件里最省事的消歧方式。
    private val mergeCategoryUseCase: MergeCategoryUseCase,
    private val reorderCategoriesUseCase: ReorderCategoriesUseCase,
) : ViewModel() {

    /** 全部分类 */
    val categories: StateFlow<List<FinanceCategory>> = observeCategories.all()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    /** 用户最近一次操作的反馈 */
    private val _feedback = MutableStateFlow<Feedback?>(null)
    val feedback: StateFlow<Feedback?> = _feedback.asStateFlow()

    fun clearFeedback() {
        _feedback.value = null
    }

    /** C-A：新增分类时由 UI 传入选好的图标与颜色 */
    fun addCategory(name: String, type: TransactionType, iconName: String, color: Int) {
        process(Intent.AddCategory(name, type, iconName, color))
    }

    /** 兼容老签名：缺省图标 / 颜色（UI 尚未接 ColorPickerSheet 的中间过渡版本用） */
    @Suppress("unused")
    fun addCategory(name: String, type: TransactionType) {
        addCategory(name, type, iconName = "Category", color = 0xFF6750A4.toInt())
    }

    fun deleteCategory(category: FinanceCategory) {
        process(Intent.DeleteCategory(category))
    }

    fun setIcon(category: FinanceCategory, iconName: String) {
        process(Intent.SetIcon(category, iconName))
    }

    /** C-A：重命名 */
    fun rename(category: FinanceCategory, newName: String) {
        process(Intent.Rename(category, newName))
    }

    /** C-A：改颜色 */
    fun changeColor(category: FinanceCategory, color: Int) {
        process(Intent.ChangeColor(category, color))
    }

    /**
     * Phase 30 记账改造：把 [source] 分类合并进 [target] 分类。
     *
     * @param renameTargetToSource 是否把目标分类改名成源的名字（默认 false = 保持目标名）
     */
    fun mergeCategory(source: FinanceCategory, target: FinanceCategory, renameTargetToSource: Boolean = false) {
        process(Intent.MergeCategory(source, target, renameTargetToSource))
    }

    /**
     * Phase 30 记账改造：**组内**拖拽排序落库。
     *
     * @param orderedIds 该分组内**完整**的分类 id 顺序（新的顺序）
     */
    fun reorderCategories(type: TransactionType, orderedIds: List<Long>) {
        process(Intent.ReorderCategories(type, orderedIds))
    }

    // ============ 内部 reducer ============

    private fun process(intent: Intent) {
        when (intent) {
            is Intent.AddCategory -> viewModelScope.launch {
                runCatching {
                    upsertCategory(
                        FinanceCategory(
                            id = 0L,
                            name = intent.name.trim(),
                            type = intent.type,
                            iconName = intent.iconName,
                            color = intent.color,
                            isDefault = false,
                            sortOrder = 99,
                        )
                    )
                }.onSuccess { _feedback.value = Feedback.Success("已添加分类：${intent.name}") }
                    .onFailure { e ->
                        // Phase 32 C4：重名是**用户的输入问题**，不是系统故障 ——
                        // 单独给一句「已存在同名分类：X」，别包在「添加失败：」里
                        //（那样用户看到的是「添加失败：已存在同名分类：餐饮」，读着别扭）。
                        _feedback.value = if (e is DuplicateCategoryNameException) {
                            Feedback.Warning(e.message ?: "已存在同名分类")
                        } else {
                            Feedback.Error("添加失败：${e.message ?: "未知错误"}", cause = e)
                        }
                    }
            }

            is Intent.DeleteCategory -> viewModelScope.launch {
                deleteCategory(intent.category.id)
                    .onSuccess { _feedback.value = Feedback.Success("已删除：${intent.category.name}") }
                    .onFailure { e ->
                            _feedback.value = when (e) {
                                is CategoryInUseException -> Feedback.Warning(
                                    message = "${intent.category.name} 还有 ${e.transactionCount} 笔交易，无法删除",
                                    cause = e,
                                )
                                // Phase 30：内置分类不可删除（数据层兜底，UI 层本来就不给删按钮）
                                is BuiltInCategoryException -> Feedback.Warning(
                                    message = "${e.categoryName} 是内置分类，无法删除",
                                    cause = e,
                                )
                                else -> Feedback.Error(
                                    message = "删除失败：${e.message ?: "未知错误"}",
                                    cause = e,
                                )
                            }
                        }
            }

            is Intent.SetIcon -> viewModelScope.launch {
                runCatching {
                    upsertCategory(intent.category.copy(iconName = intent.iconName))
                }.onSuccess { _feedback.value = Feedback.Success("已更新图标：${intent.category.name}") }
                    .onFailure { _feedback.value = Feedback.Error("更新图标失败：${it.message ?: "未知错误"}", cause = it) }
            }

            is Intent.Rename -> viewModelScope.launch {
                val trimmed = intent.newName.trim()
                if (trimmed.isEmpty()) {
                    _feedback.value = Feedback.Warning("分类名不能为空")
                    return@launch
                }
                runCatching {
                    upsertCategory(intent.category.copy(name = trimmed))
                }.onSuccess { _feedback.value = Feedback.Success("已重命名为：$trimmed") }
                    .onFailure { _feedback.value = Feedback.Error("重命名失败：${it.message ?: "未知错误"}", cause = it) }
            }

            is Intent.ChangeColor -> viewModelScope.launch {
                runCatching {
                    upsertCategory(intent.category.copy(color = intent.color))
                }.onSuccess { _feedback.value = Feedback.Success("已更新颜色：${intent.category.name}") }
                    .onFailure { _feedback.value = Feedback.Error("更新颜色失败：${it.message ?: "未知错误"}", cause = it) }
            }

            is Intent.MergeCategory -> viewModelScope.launch {
                mergeCategoryUseCase(
                    sourceId = intent.source.id,
                    targetId = intent.target.id,
                    renameTargetToSource = intent.renameTargetToSource,
                ).onSuccess {
                        _feedback.value = Feedback.Success(
                            "已把「${intent.source.name}」合并进「${intent.target.name}」",
                        )
                    }
                    .onFailure { e ->
                        _feedback.value = when (e) {
                            // 业务规则拒绝 → Warning（用户换个选法就行），不是 Error
                            is CategoryMergeNotAllowedException -> Feedback.Warning(
                                message = mergeRejectionMessage(e, intent.source),
                                cause = e,
                            )
                            else -> Feedback.Error(
                                message = "合并失败：${e.message ?: "未知错误"}",
                                cause = e,
                            )
                        }
                    }
            }

            is Intent.ReorderCategories -> viewModelScope.launch {
                reorderCategoriesUseCase(intent.type, intent.orderedIds)
                    .onSuccess { _feedback.value = Feedback.Success("分类顺序已更新") }
                    .onFailure {
                        _feedback.value = Feedback.Error(
                            message = "排序保存失败：${it.message ?: "未知错误"}",
                            cause = it,
                        )
                    }
            }
        }
    }

    /**
     * 合并被拒绝时的用户提示（按拒绝原因给不同的处置建议）。
     *
     * 为什么不直接用异常里的 message：那些 message 是给日志看的，
     * 这里要回答用户的下一步动作（「换个目标」/「新建一个分类」/「切换账户」）。
     */
    private fun mergeRejectionMessage(
        e: CategoryMergeNotAllowedException,
        source: FinanceCategory,
    ): String = when (e.reason) {
        CategoryMergeNotAllowedException.Reason.SAME_CATEGORY ->
            "不能把分类合并到它自己"
        CategoryMergeNotAllowedException.Reason.SOURCE_NOT_FOUND ->
            "源分类已经不存在了"
        CategoryMergeNotAllowedException.Reason.TARGET_NOT_FOUND ->
            "目标分类已经不存在了"
        CategoryMergeNotAllowedException.Reason.DIFFERENT_ACCOUNT ->
            "只能合并同一个账户里的分类"
        CategoryMergeNotAllowedException.Reason.TYPE_MISMATCH ->
            "支出分类不能与收入分类合并"
        CategoryMergeNotAllowedException.Reason.SOURCE_IS_DEFAULT ->
            "内置分类「${source.name}」不能被合并掉，请新建一个自定义分类再合并"
    }

    /** D-β：所有用户意图的统一入口 */
    private sealed interface Intent {
        data class AddCategory(
            val name: String,
            val type: TransactionType,
            val iconName: String,
            val color: Int,
        ) : Intent
        data class DeleteCategory(val category: FinanceCategory) : Intent
        data class SetIcon(val category: FinanceCategory, val iconName: String) : Intent
        data class Rename(val category: FinanceCategory, val newName: String) : Intent
        data class ChangeColor(val category: FinanceCategory, val color: Int) : Intent
        data class MergeCategory(
            val source: FinanceCategory,
            val target: FinanceCategory,
            val renameTargetToSource: Boolean,
        ) : Intent
        data class ReorderCategories(
            val type: TransactionType,
            val orderedIds: List<Long>,
        ) : Intent
    }
}
