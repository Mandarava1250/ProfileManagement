package com.example.personalassistant.feature.finance.presentation

import com.example.personalassistant.core.money.centsToYuan
import com.example.personalassistant.core.money.yuanToCents

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.core.share.CsvExportPayload
import com.example.personalassistant.core.share.CsvFileWriter
import com.example.personalassistant.feature.finance.domain.BillingCycle
import com.example.personalassistant.feature.finance.domain.MonthCutoffPolicy
import com.example.personalassistant.feature.finance.domain.model.FinanceCategory
import com.example.personalassistant.feature.finance.domain.model.CoinPool
import com.example.personalassistant.feature.finance.domain.model.DailyPool
import com.example.personalassistant.feature.finance.domain.model.MonthlyBudget
import com.example.personalassistant.feature.finance.domain.model.MonthlyReport
import com.example.personalassistant.feature.finance.domain.model.TodayRemainingMode
import com.example.personalassistant.feature.finance.domain.model.TodayRemainingResult
import com.example.personalassistant.feature.finance.domain.model.Transaction
import com.example.personalassistant.feature.finance.domain.model.AccountBalance
import com.example.personalassistant.feature.finance.domain.model.AccountBudgetSummary
import com.example.personalassistant.feature.finance.domain.model.BudgetSummaryTotals
import com.example.personalassistant.feature.finance.domain.repository.FinanceDisplayRepository
import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import com.example.personalassistant.feature.finance.domain.repository.TransferNotAllowedException
import com.example.personalassistant.feature.finance.domain.usecase.ExportTransactionsUseCase
import com.example.personalassistant.feature.finance.domain.usecase.GetMonthlyReportUseCase
import com.example.personalassistant.feature.finance.domain.usecase.ImportTransactionsUseCase
import com.example.personalassistant.feature.finance.domain.usecase.ObserveAccountBalancesUseCase
import com.example.personalassistant.feature.finance.domain.usecase.ObserveCategoriesUseCase
import com.example.personalassistant.feature.finance.domain.usecase.ObserveCoinPoolUseCase
import com.example.personalassistant.feature.finance.domain.usecase.ObserveMonthlyBudgetUseCase
import com.example.personalassistant.feature.finance.domain.usecase.ObserveTodayPoolUseCase
import com.example.personalassistant.feature.finance.domain.usecase.RefreshDailyPoolUseCase
import com.example.personalassistant.feature.finance.domain.usecase.SearchTransactionsUseCase
import com.example.personalassistant.feature.finance.domain.usecase.TransferUseCase
import com.example.personalassistant.feature.finance.domain.util.TodayRemainingCalculator
import com.example.personalassistant.feature.profile.data.CurrentAccountRepository
import com.example.personalassistant.feature.profile.data.local.AccountIds
import com.example.personalassistant.feature.settings.FinanceCutoffSettings
import com.example.personalassistant.feature.finance.presentation.util.FinanceDateUtils
import com.example.personalassistant.feature.finance.presentation.util.MoneyFormat
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import javax.inject.Inject

/**
 * Phase 7b：Finance 主页 ViewModel
 *
 * 7a → 7b 增量：
 * - 新增 searchKeyword StateFlow + 300ms debounce 的 searchResults Flow
 * - 6 个 Flow combine：dailyPool / budget / categories / monthReport / transactions（全部 OR 搜索结果）
 * - 关键字为空时 transactions = 全量；非空时 = SearchTransactionsUseCase 输出
 * - 透传 FinanceUiState.searchKeyword 给 UI 渲染 SearchBar
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class FinanceViewModel @Inject constructor(
    private val observeTodayPool: ObserveTodayPoolUseCase,
    private val observeMonthlyBudget: ObserveMonthlyBudgetUseCase,
    observeCategories: ObserveCategoriesUseCase,
    repository: FinanceRepository,
    private val getMonthlyReport: GetMonthlyReportUseCase,
    private val searchTransactions: SearchTransactionsUseCase,
    private val exportTransactionsUseCase: ExportTransactionsUseCase,
    // Phase 30 P8：分享账本 —— CSV 字符串落盘成文件
    private val csvFileWriter: CsvFileWriter,
    private val importTransactionsUseCase: ImportTransactionsUseCase,
    private val refreshDailyPoolUseCase: RefreshDailyPoolUseCase,
    // ===== 批次 C =====
    private val financeDisplayRepository: FinanceDisplayRepository,
    private val observeCoinPool: ObserveCoinPoolUseCase,
    // ===== Phase 5 =====
    observeAccountBalances: ObserveAccountBalancesUseCase,
    private val transfer: TransferUseCase,
    private val currentAccountRepository: CurrentAccountRepository,
    private val settingsRepository: FinanceCutoffSettings,
) : ViewModel() {

    /** 7b：导入导出反馈（Snackbar 显示） */
    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    fun clearFeedback() {
        _feedback.value = null
    }

    /**
     * 当前显示的**账期月**（yyyy-MM）—— 按账期口径推导，不是自然月。
     *
     * ## 为什么不能直接用自然月
     *
     * 用户把月截止日改成 20 号之后，账期是「11-20 ~ 12-19」这样的滚动段。
     * 12 月 3 日的自然月是 `2026-12`，但它落在 **11 账期**里 ——
     * `YearMonth.now()` 给的标签和账期区间对不上。
     *
     * 而月报查询（[GetMonthlyReportUseCase]）内部是用 cutoffPolicy 展开**账期区间**的，
     * 这里却传自然月过去 → 查出来的数字是 11 账期的，标题写的是 12 月。
     *
     * 口径统一到 [BillingCycle.yearMonthOf]（账期推导的单一真源）。
     */
    private val yearMonth: Flow<String> = combine(
        settingsRepository.financeMonthCutoffDay,
        settingsRepository.financeMonthCutoffFallbackDay,
        settingsRepository.financeMonthCutoffEffectiveFrom,
    ) { day, fallbackDay, effectiveFrom ->
        val policy = MonthCutoffPolicy(
            cutoffDay = day,
            fallbackDay = fallbackDay,
            effectiveFromYm = effectiveFrom,
        )
        BillingCycle.yearMonthOf(
            java.time.LocalDate.now(java.time.ZoneId.systemDefault()),
            policy,
        )
    }

    /** 用户搜索关键字（UI 直接 bind） */
    private val _searchKeyword = MutableStateFlow("")
    val searchKeyword: StateFlow<String> = _searchKeyword.asStateFlow()

    /** debounce 后的搜索关键字（用于触发查询，避免每帧查库） */
    private val debouncedKeyword = _searchKeyword
        .debounce(300)
        .distinctUntilChanged()

    /** 搜索结果：关键字空 → observeAllTransactions；非空 → SearchTransactionsUseCase */
    private val transactionsFlow = debouncedKeyword
        .flatMapLatest { keyword ->
            if (keyword.isBlank()) repository.observeAllTransactions()
            else searchTransactions(keyword)
        }

    private val dailyPoolFlow = observeTodayPool()
    private val budgetFlow = observeMonthlyBudget()
    private val categoriesFlow = observeCategories.all()
    private val monthReportFlow = yearMonth.flatMapLatest { getMonthlyReport(it) }

    // ===== Phase 5：跨账户汇总与余额 =====
    // 故意不挤进下面的 uiState：那个 combine 已经占满 5 个 flow 上限（Kotlin 泛型重载只到 5），
    // 把汇总弄进去要么改造成 list+mapAt 写法（会掉类型安全），要么拆碎现有状态。
    // 汇总只在「跨账户总览」卡片里用，单独一条 StateFlow 成本最低。

    /** 全账户当月预算行（逐账户），按账户 id 升序 */
    val accountBudgetSummaries: StateFlow<List<AccountBudgetSummary>> =
        repository.observeAccountBudgetSummaries().stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    /**
     * 记账账期的月截止日策略（全局设置）
     *
     * 同样不挤进 uiState（理由见上：combine 已占满 5 个 flow 上限）。
     * 只用于给月报卡片算账期区间副标题，不参与统计口径（口径在 UseCase / Repository 层）。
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

    /** 跨账户合计（由 [accountBudgetSummaries] 折叠而来，不另开一条查库流） */
    val budgetTotals: StateFlow<BudgetSummaryTotals> = accountBudgetSummaries
        .map(BudgetSummaryTotals::from)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = BudgetSummaryTotals.from(emptyList()),
        )

    /** 全账户余额（含期初，拼装在 ObserveAccountBalancesUseCase） */
    val accountBalances: StateFlow<List<AccountBalance>> =
        observeAccountBalances().stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    /**
     * 当前账户 id（转账面板靠它把转出方从「目标账户」列表里排掉）。
     *
     * 用 [SharingStarted.Eagerly] 而不是 WhileSubscribed：它是个本地默认值永远能立刻给值，
     * 而 WhileSubscribed 下面板刚展开的那一帧会是空的，用户会瞥到「当前账户自己」出现在选项里。
     */
    val currentAccountId: StateFlow<Long> = currentAccountRepository.currentAccountIdFlow()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = AccountIds.DEFAULT_ACCOUNT_ID,
        )

    /**
     * Phase 5：发起一笔转账。
     *
     * 金额解析失败在本地就拦（不进 Repository）：那属于「输入格式问题」，
     * 与 Repository 负责的「业务规则不允许」是两类错误，混在一起文案会很含。[TransferNotAllowedException]
     * 则把原因直接当提示文案显示（余额不足 / 目标不存在 / 缺转账分类等）。
     *
     * 反馈走现有的 [feedback] Snackbar，不另建一条提示通道。
     */
    fun transferTo(toAccountId: Long, amountText: String, note: String, onDone: () -> Unit) {
        val amount = amountText.trim().toDoubleOrNull()
        if (amount == null || amount <= 0.0) {
            _feedback.value = "请输入大于 0 的金额"
            return
        }
        viewModelScope.launch {
            runCatching {
                transfer(
                    toAccountId = toAccountId,
                    // ===== Phase 31 3.3：转账金额入参是**分**（Long）=====
                    // 输入框给的是「元」（Double），领域层要「分」→ 在边界换算。
                    // 漏掉这层会让 12.34 元变成 12 分（差 100 倍）。
                    amount = yuanToCents(amount),
                    note = note,
                    date = System.currentTimeMillis(),
                )
            }.onSuccess {
                _feedback.value = "已转出 ${MoneyFormat.format(amount)}"
                onDone()
            }.onFailure { throwable ->
                // 业务拒绝直接显原因；其它异常加前缀，避免把堆栈级信息当成用户错误
                _feedback.value = if (throwable is TransferNotAllowedException) {
                    throwable.message ?: "转账未执行"
                } else {
                    "转账失败：${throwable.message ?: "未知错误"}"
                }
            }
        }
    }

    /**
     * 注：Kotlin Flow.combine 最多支持 5 个 flow，searchKeyword 单独暴露。
     * UI 层同时 collectAsStateWithLifecycle(这两个。
     */
    val uiState: StateFlow<FinanceUiState> = combine(
        dailyPoolFlow,
        budgetFlow,
        categoriesFlow,
        transactionsFlow,
        monthReportFlow,
    ) { pool, budget, categories, transactions, report ->
        FinanceUiState(
            isLoading = false,
            dailyPool = pool,
            monthBudget = budget,
            monthExpense = report?.totalExpense?.let { centsToYuan(it) },
            categories = categories,
            transactions = transactions,
            monthReport = report,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = FinanceUiState(isLoading = true),
    )

    fun setSearchKeyword(keyword: String) {
        _searchKeyword.value = keyword
    }

    // ==================== Phase 26：首页四标签 ====================
    // 见下方 `selectedTab`。

    /**
     * 首页当前标签（流水 / 报表 / 零钱池 / 预算）。
     *
     * 走**独立** StateFlow，理由跟 `todayRemainingMode` 一样：
     * `uiState` 那条 combine 已经占满 5 个 flow 的上限，再塞一个就得改写成
     * list + mapAt（丢类型安全），或者拆碎现有状态。标签本身是纯 UI 状态，
     * 也不需要跟着数据库变化重算，单独一条成本最低。
     */
    private val _selectedTab = MutableStateFlow(FinanceTab.LEDGER)
    val selectedTab: StateFlow<FinanceTab> = _selectedTab.asStateFlow()

    fun selectTab(tab: FinanceTab) {
        _selectedTab.value = tab
    }

    // ==================== 批次 C：「今日剩余」口径与派生值 ====================

    /**
     * 「今日剩余」的显示口径（FIXED / AUTO）
     *
     * 走**独立** StateFlow 而不是塞进 `uiState`：后者已占满 5 流上限（见上）。
     */
    val todayRemainingMode: StateFlow<TodayRemainingMode> =
        financeDisplayRepository.observeTodayRemainingMode()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = TodayRemainingMode.DEFAULT,
            )

    /**
     * 今日剩余（**纯计算**，不落库）
     *
     * - FIXED → 本月可用余额 − 本月已支出
     * - AUTO  → 上者 ÷ 账期剩余天数（含今天）
     *
     * null = 未设预算（UI 显示「未设置预算」）。
     *
     * ⚠️ 这里刻意**不**读 `daily_pools.remainingAmount`：
     * 那是「当天发下来的日额度」的快照，改预算后它不会立刻变
     * （那正是批次 C 要修的 bug），而派生的「今日剩余」必须跟着预算实时走。
     *
     * 跨零点会自动重算：`uiState` 依赖的 `dailyPoolFlow` 在零点会发新值
     * （见 `FinanceRepositoryImpl.observeTodayPool` 的跨零点处理），
     * 于是这条 combine 会被重新触发，`LocalDate.now()` 也就跟着刷新了。
     */
    val todayRemainingResult: StateFlow<TodayRemainingResult> = combine(
        todayRemainingMode,
        uiState,
        cutoffPolicy,
    ) { mode, state, policy ->
        val days = BillingCycle.remainingDays(LocalDate.now(), policy)
        // ===== Phase 31 3.3：喂给计算器的两个金额都要是**分**（Long）=====
        // [TodayRemainingCalculator] 的入参与返回值都是整数分（见它的 KDoc）。
        // - 预算：[MonthlyBudget.totalAmount] 本来就是分 → **不要**再转
        // - 已支出：[FinanceUiState.monthExpense] 是 UI 状态的「元」（Double）→ 要转成分
        // 以前这里把预算 `centsToYuan` 成了元、又直接把「元」的支出传进分口径的计算器，
        // 两边单位不一致 → 「今日剩余」差 100 倍。
        val total = state.monthBudget?.totalAmount
        val expense = state.monthExpense?.let { yuanToCents(it) }
        TodayRemainingResult(
            mode = mode,
            amount = TodayRemainingCalculator.compute(mode, total, expense, days),
            monthRemaining = TodayRemainingCalculator.monthRemaining(total, expense),
            remainingDays = days,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TodayRemainingResult(),
    )

    /**
     * 零钱池余额（每个账户一行；null = 该账户还没建过零钱池）
     *
     * 独立 StateFlow 的理由同 `todayRemainingResult`（`uiState` 已满 5 流）。
     */
    val coinPool: StateFlow<CoinPool?> =
        observeCoinPool()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = null,
            )

    /** 切换「今日剩余」的显示口径 */
    fun setTodayRemainingMode(mode: TodayRemainingMode) {
        viewModelScope.launch {
            runCatching {
                financeDisplayRepository.setTodayRemainingMode(mode)
            }.onFailure {
                _feedback.value = "切换口径失败：${it.message ?: "未知错误"}"
            }
        }
    }

    /** 用户点"刷新"按钮（兜底：手动触发） */
    fun refreshDailyPool() {
        viewModelScope.launch {
            refreshDailyPoolUseCase.force()
        }
    }

    /**
     * 7b：导出全部流水为 CSV 文件（SAF 让用户自己选保存位置）
     *
     * ## 为什么要改成真的落盘
     *
     * 改造前这个函数算完 CSV 就**丢掉**了，只弹一句「已导出 N 行（N 字节）」——
     * 用户手里什么都没有，那个「导出」是个假动作。
     *
     * 现在：VM 负责**把 CSV 写成文件**（[CsvFileWriter]），UI 负责
     * **弹 SAF 让用户选位置**、把文件字节搬过去。
     *
     * ## 为什么给 UI 的是「文件」而不是「CSV 字符串」
     *
     * 因为 BOM 只能在写文件那一步加（见 [CsvFileWriter]）。
     * 给字符串会让 UI 自己拼 BOM —— 于是全项目出现**两套加 BOM 的地方**，
     * 迟早有一处漏掉，而漏掉的症状是「Excel 打开中文乱码」，不报错，很难查。
     *
     * @see com.example.personalassistant.core.share.CsvExportPayload
     */
    private val _csvExport = MutableStateFlow<CsvExportPayload?>(null)
    val csvExport: StateFlow<CsvExportPayload?> = _csvExport.asStateFlow()

    fun exportTransactions() {
        viewModelScope.launch {
            runCatching {
                val csv = exportTransactionsUseCase()
                val rowCount = csv.lines().size - 1 // minus header
                val file = csvFileWriter.write(csv, LEDGER_FILE_BASE_NAME)
                CsvExportPayload(file = file, rowCount = rowCount)
            }.onSuccess { payload ->
                // ⚠️ 这里只发「文件准备好了」，**不**发反馈 ——
                // 「已导出 N 行到 xxx」要等用户真的在 SAF 里选好位置、
                // 文件真的写进去之后才知道，那时由 UI 侧报。
                _csvExport.value = payload
            }.onFailure {
                _feedback.value = "导出失败：${it.message ?: "未知错误"}"
            }
        }
    }

    /** 导出文件已被 UI 消费（清空信号，避免重建时重弹 SAF） */
    fun clearCsvExport() {
        _csvExport.value = null
    }

    /**
     * 7b：从 CSV 文本批量导入。
     * 入口：UI 层把用户输入 / 选中的 CSV 内容喂进来。
     */
    fun importTransactions(csvText: String) {
        viewModelScope.launch {
            runCatching {
                importTransactionsUseCase(csvText)
            }.onSuccess { summary ->
                val msg = buildString {
                    append("导入成功 ${summary.imported} 条")
                    if (summary.skipped.isNotEmpty()) {
                        append("，跳过 ${summary.skipped.size} 条")
                    }
                }
                _feedback.value = msg
            }.onFailure {
                _feedback.value = "导入失败：${it.message ?: "未知错误"}"
            }
        }
    }

    // ==================== Phase 30 P8：分享账本 ====================

    /**
     * 待分享的账本 CSV 文件（一次性信号）
     *
     * 走**独立** StateFlow —— 理由同 FinanceViewModel 里其它独立流：
     * `uiState` 那条 combine 已经有 5 流上限，再塞会炸；
     * 而「待分享的文件」是用户点一下才产出的一次性结果，
     * 根本不该跟着数据库变化重算。
     *
     * UI 侧消费完要调 [clearShareFile] —— 否则重建时会重新弹一次分享面板。
     */
    private val _shareFile = MutableStateFlow<File?>(null)
    val shareFile: StateFlow<File?> = _shareFile.asStateFlow()

    /**
     * 分享账本（当前账户的全部流水 → CSV 文件）
     *
     * 复用 [ExportTransactionsUseCase] 产出的 CSV 字符串（不重复实现导出逻辑），
     * 只是把它写成了 `cacheDir/share/` 下的文件，好交给 FileProvider 递出去。
     *
     * ⚠️ 与上面的 [exportTransactions] 是**两条独立的路**：
     * - 「导出 CSV」= 既有行为，只弹一行统计（保留不动）
     * - 「分享账本」= 新增，真的产出一个能发给别人的文件
     */
    fun shareTransactions() {
        viewModelScope.launch {
            runCatching {
                val csv = exportTransactionsUseCase()
                csvFileWriter.write(csv, LEDGER_FILE_BASE_NAME)
            }.onSuccess { file ->
                _shareFile.value = file
            }.onFailure {
                _feedback.value = "分享失败：${it.message ?: "未知错误"}"
            }
        }
    }

    /** 分享文件已被 UI 消费（清空信号，避免重建时重放） */
    fun clearShareFile() {
        _shareFile.value = null
    }

    /**
     * 待复制到剪贴板的账本 CSV（一次性信号）
     *
     * ⚠️ 复制的是**不带 BOM 的 CSV 字符串**（[ExportTransactionsUseCase] 的原始产出）。
     * BOM 是给「文件」用的（让 Excel 认出 UTF-8），粘到记事本 / 聊天框里
     * 只会变成一个看不见的乱码字符 —— 剪贴板这层**不能**有 BOM。
     */
    private val _clipboardCsv = MutableStateFlow<String?>(null)
    val clipboardCsv: StateFlow<String?> = _clipboardCsv.asStateFlow()

    /**
     * 把当前账户的全部流水复制到剪贴板（CSV 文本）
     *
     * 跟 [shareTransactions] 的区别：
     * - 分享 → 产出**文件**（带 BOM），给别的 App 打开
     * - 复制 → 产出**纯文本**（无 BOM），直接粘贴
     */
    fun copyTransactionsToClipboard() {
        viewModelScope.launch {
            runCatching { exportTransactionsUseCase() }
                .onSuccess { csv -> _clipboardCsv.value = csv }
                .onFailure {
                    _feedback.value = "复制失败：${it.message ?: "未知错误"}"
                }
        }
    }

    /** 剪贴板内容已被 UI 消费（清空信号，避免重建时重放） */
    fun clearClipboardCsv() {
        _clipboardCsv.value = null
    }

    /**
     * UI 层发起分享失败时回传错误（走 Snackbar 那条通道）
     *
     * @param message 失败原因
     */
    fun reportShareFailure(message: String) {
        _feedback.value = message
    }

    companion object {
        /** 分享出去的账本文件名主体（最终文件名形如「账本_2026-11-24.csv」） */
        const val LEDGER_FILE_BASE_NAME = "账本"
    }
}
