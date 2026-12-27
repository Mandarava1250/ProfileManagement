package com.example.personalassistant.feature.finance.presentation.budget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.core.utils.AmountParseResult
import com.example.personalassistant.core.money.centsToYuan
import com.example.personalassistant.core.money.yuanToCents
import com.example.personalassistant.core.utils.AmountParser
import com.example.personalassistant.feature.finance.domain.BillingCycle
import com.example.personalassistant.feature.finance.domain.MonthCutoffPolicy
import com.example.personalassistant.feature.finance.domain.model.MonthlyBudget
import com.example.personalassistant.feature.finance.domain.model.TodayRemainingMode
import com.example.personalassistant.feature.finance.domain.repository.CategoryBudgetSettings
import com.example.personalassistant.feature.finance.domain.repository.FinanceDisplayRepository
import com.example.personalassistant.feature.finance.domain.usecase.ObserveAllBudgetsUseCase
import com.example.personalassistant.feature.finance.domain.usecase.ObserveCategoryBudgetProgressUseCase
import com.example.personalassistant.feature.finance.domain.usecase.CopyPrevMonthCategoryBudgetsUseCase
import com.example.personalassistant.feature.finance.domain.usecase.SetCategoryBudgetUseCase
import com.example.personalassistant.feature.finance.presentation.util.MoneyFormat
import com.example.personalassistant.feature.finance.domain.usecase.SetMonthlyBudgetUseCase
import com.example.personalassistant.feature.finance.presentation.util.Feedback
import com.example.personalassistant.feature.settings.FinanceCutoffSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

/**
 * C 重构阶段 2/4/10：月度预算 Sheet 的 ViewModel
 *
 * B 修复：
 * - `save()` 解析失败时给 `Feedback.Warning`，不再 silently return
 * - `warningThreshold` 空字符串 ⇒ 传 null 给 use case（语义：未设置警告）
 * - `Feedback` 类型替代原始 String?
 *
 * D-β 内部组织：
 * - 公开方法保留旧签名（test 不破）
 * - 每个 `setX` 方法改为薄壳，内部调 `process(Intent.Xxx)`
 * - private sealed interface Intent + private fun process(intent: Intent)
 *
 * C：当前选中 [yearMonth] 是 StateFlow；[persistedBudget] 用 [observeAllBudgets] + combine
 * 过滤出该月预算（**不扩 Repository**）。
 *
 * ## Phase 30 记账改造：分类预算 + 总开关
 *
 * - [categoryBudgetEnabled] 是**总开关**，**默认关**（见 [CategoryBudgetSettings]）。
 * - 开关关时：[categoryBudgetRows] 是**空列表**（分类预算 UI 不出现），
 *   且总额度的保存路径与本功能上线前**逐字一致** ——
 *   库里即使残留了分类预算行，也不参与任何计算。
 * - 开关开时：每一行支出分类都能单独填额度，保存时**一并写入**。
 */
@HiltViewModel
class BudgetViewModel @Inject constructor(
    observeAllBudgets: ObserveAllBudgetsUseCase,
    private val setMonthlyBudget: SetMonthlyBudgetUseCase,
    private val settingsRepository: FinanceCutoffSettings,
    // 批次 C：「今日剩余」显示口径
    private val financeDisplayRepository: FinanceDisplayRepository,
    // Phase 30 记账改造：分类预算
    private val observeCategoryBudgetProgress: ObserveCategoryBudgetProgressUseCase,
    private val setCategoryBudget: SetCategoryBudgetUseCase,
    private val categoryBudgetSettings: CategoryBudgetSettings,
    // Phase 32 G6：把上月的分类额度复制到本月
    private val copyPrevMonthCategoryBudget: CopyPrevMonthCategoryBudgetsUseCase,
) : ViewModel() {

    /** 时区（账期按本地时区切；集中一处，避免各处各自 ZoneId.systemDefault()） */
    private val zone: ZoneId = ZoneId.systemDefault()

    // ============ C：当前选中的月份 ============

    /**
     * 用户**手动**选中的月份；null = 跟随当前账期。
     *
     * ## 批次 C：为什么要拆成两态（修帮凶 1）
     *
     * 原来 `_yearMonth` 的初值是 `FinanceDateUtils.currentYearMonth()` —— **自然月**。
     * 而 `FinanceRepositoryImpl.setMonthlyBudget` 比的是 `BillingCycle.yearMonthOf(...)` —— **账期月**。
     * 月截止日设为 15 号时，10 月 10 日仍属于「2026-09」这个账期段：
     * 自然月 = "2026-10"，账期月 = "2026-09" → 两边对不上 →
     * 用户在弹窗里保存的是「2026-10」，而 `setMonthlyBudget` 判定 `yearMonth != currentCycleYm`
     * → **连 `refreshDailyPool` 都不调** → 改了预算界面纹丝不动。
     *
     * 所以：默认展示的必须是**账期月**，而且用户手动选过之后要记住他的选择
     * （不能每次策略变化都把用户拉回当前月）。
     */
    private val _manualYearMonth = MutableStateFlow<String?>(null)

    // ============ 月截止日 ============

    /**
     * 已保存的截止日策略（截止日 + 生效 ym）
     *
     * 单独一条流，不塞进 [editing] —— 截止日是**全局设置**（所有月份、所有账户共用），
     * 不是某个月预算的属性。
     */
    val cutoffPolicy: StateFlow<MonthCutoffPolicy> = combine(
        settingsRepository.financeMonthCutoffDay,
        settingsRepository.financeMonthCutoffFallbackDay,
        settingsRepository.financeMonthCutoffEffectiveFrom,
    ) { day, fallbackDay, effectiveFrom ->
        MonthCutoffPolicy(cutoffDay = day, fallbackDay = fallbackDay, effectiveFromYm = effectiveFrom)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MonthCutoffPolicy(),
    )

    /**
     * 当前展示的月份：手动选择优先，否则跟随当前账期。
     *
     * 对外仍然是 `StateFlow<String>`，调用方（BudgetSheet / persistedBudget）不用改。
     *
     * ⚠️ 声明必须在 [cutoffPolicy] **之后** —— 它要 combine 那条流，
     * 写在前面就变成「先用后声明」，Kotlin 编译期直接报
     * `Variable 'cutoffPolicy' must be initialized`。
     */
    val yearMonth: StateFlow<String> = combine(
        _manualYearMonth,
        cutoffPolicy,
    ) { manual, policy ->
        manual ?: BillingCycle.yearMonthOf(LocalDate.now(zone), policy, zone)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BillingCycle.yearMonthOf(LocalDate.now(zone), MonthCutoffPolicy(), zone),
    )

    /** 切月份查看历史预算：来源是所有 budget 里筛当前选中的那条 */
    val persistedBudget: StateFlow<MonthlyBudget?> = combine(
        observeAllBudgets(),
        yearMonth,
    ) { all, ym -> all.find { it.yearMonth == ym } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )

    /** C：把当前选中月从全部 budgets 里抽出，供 YearMonthPickerSheet 渲染可选列表 */
    val allBudgetYearMonths: StateFlow<List<String>> = observeAllBudgets()
        .let { src ->
            kotlinx.coroutines.flow.flow {
                    emit(emptyList<String>())
                    src.collect { emit(it.map { b -> b.yearMonth }) }
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ============ Phase 30 记账改造：分类预算 ============

    /**
     * 分类预算**总开关**（默认**关**）
     *
     * 初值 false = 与 DataStore 里没有这一项时读到的值一致 ——
     * 也就是说「还没读过偏好」和「读到了默认关」在 UI 上表现一致，
     * 不会出现「先闪一下分类预算 UI 再消失」。
     */
    val categoryBudgetEnabled: StateFlow<Boolean> = categoryBudgetSettings.categoryBudgetEnabled
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = false,
        )

    /**
     * 分类预算**草稿**：categoryId → 输入框文本
     *
     * `null`（key 不存在）= 用户**没动过**这一行 → 界面显示已存的值；
     * `""` = 用户把输入框清空了 → 界面显示空白，保存时 = 清除该分类的预算。
     */
    private val _categoryBudgetDrafts = MutableStateFlow<Map<Long, String>>(emptyMap())

    /**
     * 分类预算行（开关关时是**空列表**）
     *
     * 每一行 = 一个**支出**分类（收入/转账分类不给设预算 —— 那不叫「花」）。
     *
     * ## Phase 32 G1：行**直接**来自进度用例的输出
     *
     * 用例已经输出「当月全量支出分类 + 真实已花 + 可选额度」，
     * 所以这里**不再**另外拉一份全量分类去 map —— 那次 map 的匹配不上就是
     * 「已花 0 元」（用户看到的失真账）。要显示哪些分类，由用例说了算。
     */
    val categoryBudgetRows: StateFlow<List<CategoryBudgetRow>> = combine(
        categoryBudgetEnabled,
        yearMonth.flatMapLatest { ym -> observeCategoryBudgetProgress(ym) },
        _categoryBudgetDrafts,
    ) { enabled, progress, drafts ->
        if (!enabled) return@combine emptyList()
        progress.map { p ->
            CategoryBudgetRow(
                categoryId = p.categoryId,
                categoryName = p.categoryName,
                // 草稿优先（用户正在改的值）；没动过 → 显示已存的额度；没设额度 → 空
                amountText = drafts[p.categoryId]
                    ?: p.budgetAmount?.let { formatAmount(centsToYuan(it)) }.orEmpty(),
                // 已花是**真实值**（分 → 元）
                spentAmount = centsToYuan(p.spentAmount),
                // null = 没设额度（不是 0 元）
                budgetAmount = p.budgetAmount?.let { centsToYuan(it) },
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    // ============ 草稿 / 反馈 ============

    /** 用户当前正在编辑的表单状态 */
    private val _editing = MutableStateFlow(UiState.empty())
    val editing: StateFlow<UiState> = _editing.asStateFlow()

    /** 用户最近一次操作的反馈（Success / Warning / Error） */
    private val _feedback = MutableStateFlow<Feedback?>(null)
    val feedback: StateFlow<Feedback?> = _feedback.asStateFlow()

    fun clearFeedback() {
        _feedback.value = null
    }

    /**
     * 分类额度合计与月度总额度的对比（Phase 32 G4）
     *
     * ## 为什么要提醒
     *
     * 分类额度与月度总额度是**并列**的两份额度（调用手册里的「分类额度不要求等于总额度」），
     * 但它们若加起来超过了总额度，用户会形成「我给各分类都分了钱，总额度却只有这么多」的误解 ——
     * 页面上得看出来。
     *
     * 只**提醒**不**拦截**：用户可能就是想看哪个分类超了、准备压缩其他的预算。
     *
     * 口径：用户正在输入的草稿优先（“拖动后的值”），会计入合计。
     */
    val categoryBudgetWarning: StateFlow<String?> = combine(categoryBudgetRows, editing) { rows, ed ->
        val totalCents = rows.sumOf { row ->
            val text = row.amountText.trim()
            if (text.isEmpty()) {
                0L
            } else {
                AmountParser.parse(text, allowNegative = false)?.let { yuanToCents(it) } ?: 0L
            }
        }
        val monthlyCents = AmountParser.parse(ed.totalAmountText, allowNegative = false)
            ?.let { yuanToCents(it) } ?: 0L
        if (totalCents > 0L && monthlyCents > 0L && totalCents > monthlyCents) {
            "分类额度合计 ${MoneyFormat.formatPlain(centsToYuan(totalCents))} 已超过本月可用金额 ${MoneyFormat.formatPlain(centsToYuan(monthlyCents))}"
        } else {
            null
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )


    // ============ 公开方法（旧签名 + 新增 C 方法） ============

    fun loadFromPersisted(budget: MonthlyBudget?) {
        process(Intent.LoadFromPersisted(budget))
    }

    fun setAmount(text: String) {
        process(Intent.SetAmount(text))
    }

    fun setAutoRefresh(value: Boolean) {
        process(Intent.SetAutoRefresh(value))
    }

    fun setCarryOverEnabled(value: Boolean) {
        process(Intent.SetCarryOverEnabled(value))
    }

    /** 7b：用户输入警告阈值（剩余金额低于此值时变色提示） */
    fun setWarningThreshold(text: String) {
        process(Intent.SetWarningThreshold(text))
    }

    /**
     * Phase 13：月截止日的读写已搬到 `MonthCutoffViewModel`（设置页的「记账」分组）。
     *
     * 这里只保留 [cutoffPolicy] 的**读** —— 预算弹窗要显示当前账期区间。
     */
    fun save(onDone: () -> Unit) {
        process(Intent.Save(onDone))
    }

    /** C：直接跳到任意 yyyy-MM（手动选择，之后就一直跟着这个月） */
    fun setYearMonth(ym: String) {
        _manualYearMonth.value = ym
        // 换月 = 换一批分类预算，草稿也要跟着换（否则会把上个月的草稿写到这月）
        _categoryBudgetDrafts.value = emptyMap()
    }

    /** C：上个月（YearMonth.plusMonths(-1)），格式 yyyy-MM */
    fun goPrevMonth() {
        setYearMonth(YearMonth.parse(yearMonth.value).minusMonths(1).toString())
    }

    /** C：下个月 */
    fun goNextMonth() {
        setYearMonth(YearMonth.parse(yearMonth.value).plusMonths(1).toString())
    }

    /**
     * 把上个月的分类额度沿用到本月（Phase 32 G6）
     *
     * 只**补本月没有的**：本月已设过额度的分类不动——
     * 那是用户刚输的，覆盖掉就丢了他的输入。
     *
     * 显式按钮而非自动：用户可能就想每个月重新规划。
     */
    fun copyPrevMonthCategoryBudgets() {
        viewModelScope.launch {
            val ym = yearMonth.value
            runCatching { copyPrevMonthCategoryBudget(ym) }
                .onSuccess { copied ->
                    _feedback.value = if (copied > 0) {
                        Feedback.Success("已沿用上个月的 $copied 项分类额度")
                    } else {
                        Feedback.Warning("上个月没有可沿用的分类额度")
                    }
                }
                .onFailure { e ->
                    _feedback.value = Feedback.Error(
                        message = "沿用失败：${e.message ?: "未知错误"}",
                        cause = e,
                    )
                }
        }
    }

    // ============ Phase 30 记账改造：分类预算的公开方法 ============

    /**
     * 打开 / 关闭分类预算总开关
     *
     * 关闭**不会**删除已存的分类预算行 —— 只是不再显示、不再参与计算。
     * 用户重新打开时额度还在（开关是「要不要用这个功能」，不是「删数据」）。
     */
    fun setCategoryBudgetEnabled(enabled: Boolean) {
        viewModelScope.launch {
            runCatching {
                categoryBudgetSettings.setCategoryBudgetEnabled(enabled)
            }.onFailure { e ->
                _feedback.value = Feedback.Error(
                    message = "保存开关失败：${e.message ?: "未知错误"}",
                    cause = e,
                )
            }
        }
    }

    /** 用户修改某个分类的额度输入框（草稿） */
    fun setCategoryBudgetAmount(categoryId: Long, text: String) {
        _categoryBudgetDrafts.update { it + (categoryId to text) }
    }

    // ============ 批次 C：「今日剩余」显示口径 ============

    /**
     * 「今日剩余」的显示口径
     *
     * 批次 C：预算弹窗里要能改这个口径，所以 VM 得能读 + 写。
     * 复用同一个 [FinanceDisplayRepository]（DataStore），记账页那张卡读的是同一个值。
     */
    val todayRemainingMode: StateFlow<TodayRemainingMode> =
        financeDisplayRepository.observeTodayRemainingMode()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = TodayRemainingMode.DEFAULT,
            )

    /** 切换「今日剩余」的显示口径 */
    fun setTodayRemainingMode(mode: TodayRemainingMode) {
        viewModelScope.launch {
            runCatching {
                financeDisplayRepository.setTodayRemainingMode(mode)
            }.onFailure {
                _feedback.value = Feedback.Error(
                    message = "保存口径失败：${it.message ?: "未知错误"}",
                    cause = it,
                )
            }
        }
    }

    // ============ 内部 reducer ============

    /**
     * D-β：所有公开方法最终都进入本入口。
     * 故意 `private`：reducer 是 VM 内部实现细节；测试通过公开 `setX` / `save` 验证行为，
     * 想直接对 reducer 跑用例就把 Intent 标 internal（暂不需要）。
     */
    private fun process(intent: Intent) {
        when (intent) {
            is Intent.LoadFromPersisted -> _editing.value = if (intent.budget != null) {
                UiState(
                    totalAmountText = centsToYuan(intent.budget.totalAmount).toString().trimEnd('0').trimEnd('.'),
                    isAutoRefresh = intent.budget.isAutoRefresh,
                    carryOverEnabled = intent.budget.carryOverEnabled,
                    warningThresholdText = formatThreshold(centsToYuan(intent.budget.warningThreshold)),
                )
            } else {
                UiState.empty()
            }

            is Intent.SetAmount -> _editing.value = _editing.value.copy(totalAmountText = intent.text)
            is Intent.SetAutoRefresh -> _editing.value = _editing.value.copy(isAutoRefresh = intent.value)
            is Intent.SetCarryOverEnabled -> _editing.value = _editing.value.copy(carryOverEnabled = intent.value)
            is Intent.SetWarningThreshold -> _editing.value = _editing.value.copy(warningThresholdText = intent.text)

            is Intent.Save -> {
                val s = _editing.value
                // 统一走 AmountParser：挡 NaN / Infinity / 超上限 / 负数，
                // 失败时给**可见文案**（旧实现只判 null，负数总额度能一路落库）
                val amount = when (val r = AmountParser.parseWithMessage(s.totalAmountText)) {
                    is AmountParseResult.Ok -> r.value
                    is AmountParseResult.Invalid -> {
                        _feedback.value = Feedback.Warning(r.message)
                        return
                    }
                }
                // B 修复：空字符串 / 解析失败 ⇒ null（语义：未设置警告阈值）
                // 阈值是比例不是金额，所以只挡非有限值，不套金额上限
                val threshold = s.warningThresholdText.trim()
                    .takeIf { it.isNotEmpty() }
                    ?.toDoubleOrNull()
                    ?.takeIf { it.isFinite() }
                // C：save 透传当前选中的 yearMonth，而不是固定的当月
                val ym = yearMonth.value
                viewModelScope.launch {
                    // ① 分类预算先存（Phase 30）
                    //
                    // 失败**不牵连总额度**：分类预算是新功能，总额度是老功能，
                    // 老功能不能因为新功能出错就一起存不进去。
                    val categoryError = if (categoryBudgetEnabled.value) {
                        saveCategoryBudgets(ym)
                    } else {
                        null
                    }
                    // ② 总额度
                    runCatching {
                        setMonthlyBudget(
                            yearMonth = ym,
                            totalAmount = yuanToCents(amount),
                            isAutoRefresh = s.isAutoRefresh,
                            carryOverEnabled = s.carryOverEnabled,
                            warningThreshold = threshold?.let { yuanToCents(it) },
                        )
                    }.onSuccess {
                        _feedback.value = if (categoryError != null) {
                            Feedback.Warning("总额度已保存，但分类预算没保存成功：$categoryError")
                        } else {
                            Feedback.Success("预算已保存")
                        }
                        intent.onDone()
                    }.onFailure { e ->
                        _feedback.value = Feedback.Error(
                            message = "保存失败：${e.message ?: "未知错误"}",
                            cause = e,
                        )
                    }
                }
            }
        }
    }

    /**
     * 保存所有分类预算草稿
     *
     * @return null = 全部成功；非 null = 失败原因（给用户看的文案）
     */
    private suspend fun saveCategoryBudgets(ym: String): String? {
        val drafts = _categoryBudgetDrafts.value
        if (drafts.isEmpty()) return null
        for ((categoryId, text) in drafts) {
            val trimmed = text.trim()
            // 空 = 用户把这一行清空了 = 不设这个分类的预算（清掉那一行）
            val amount = if (trimmed.isEmpty()) {
                0.0
            } else {
                // allowNegative = true：负数要单独给「分类预算不能是负数」这句文案，
                // 不能和「不是有效数字」混在一起。Infinity / NaN 在这里被挡掉。
                AmountParser.parse(trimmed, allowNegative = true)
                    ?: return "「$text」不是有效数字"
            }
            if (amount < 0.0) return "分类预算不能是负数"
            try {
                setCategoryBudget(categoryId, ym, yuanToCents(amount))
            } catch (e: Exception) {
                return "写入失败：${e.message ?: "未知错误"}"
            }
        }
        _categoryBudgetDrafts.value = emptyMap()
        return null
    }

    /** D-β：所有用户意图的统一入口（private sealed，VM 外不可见） */
    private sealed interface Intent {
        data class LoadFromPersisted(val budget: MonthlyBudget?) : Intent
        data class SetAmount(val text: String) : Intent
        data class SetAutoRefresh(val value: Boolean) : Intent
        data class SetCarryOverEnabled(val value: Boolean) : Intent
        data class SetWarningThreshold(val text: String) : Intent
        data class Save(val onDone: () -> Unit) : Intent
    }

    data class UiState(
        val totalAmountText: String,
        val isAutoRefresh: Boolean,
        val carryOverEnabled: Boolean,
        val warningThresholdText: String = "",
    ) {
        companion object {
            fun empty() = UiState(
                totalAmountText = "",
                isAutoRefresh = true,
                carryOverEnabled = true,
                warningThresholdText = "",
            )
        }

        /**
         * 能不能保存。
         *
         * 与 [Intent.Save] 的校验**必须用同一套判定** ——
         * 以前这里判了负数、save 里没判，于是按钮能点、负数额度真的落库。
         */
        val canSave: Boolean get() = AmountParser.parse(totalAmountText) != null
    }

    /**
     * 分类预算的一行（Phase 30 记账改造）
     *
     * @param amountText 输入框里的文本（草稿优先，没动过则显示已存的值）
     * @param spentAmount 该分类本月已花（**只算支出**）
     * @param budgetAmount 已存的预算额度；null = 还没设过
     */
    data class CategoryBudgetRow(
        val categoryId: Long,
        val categoryName: String,
        val amountText: String,
        val spentAmount: Double,
        val budgetAmount: Double?,
    ) {
        /** 预算进度（已花 / 预算）；没设预算时为 null */
        val ratio: Double?
            get() = budgetAmount?.takeIf { it > 0.0 }?.let { spentAmount / it }

        /** 是否超支（只有设了预算才谈得上超支） */
        val isOverBudget: Boolean
            get() = budgetAmount != null && spentAmount > budgetAmount
    }
}

/**
 * 持久化时若 threshold = 0，输入框显示空字符串（避免显示"0.00"）。
 * 注意：threshold 仍是非空 Double（领域模型保持稳定），只是"未设置"在 UI / use case 层用 null 表达。
 */
private fun formatThreshold(value: Double): String =
    if (value <= 0.0) "" else value.toString().trimEnd('0').trimEnd('.')

/**
 * 金额 → 输入框文本（500.0 → "500"，0.5 → "0.5"）
 *
 * 与 [formatThreshold] 同一套处理：先去掉小数部分的 0，再去掉结尾的 '.'。
 */
private fun formatAmount(value: Double): String =
    value.toString().trimEnd('0').trimEnd('.')
