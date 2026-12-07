package com.example.personalassistant.feature.finance.domain.repository

import com.example.personalassistant.feature.finance.domain.model.FinanceCategory
import com.example.personalassistant.feature.finance.domain.model.CategoryBudget
import com.example.personalassistant.feature.finance.domain.model.CoinPool
import com.example.personalassistant.feature.finance.domain.model.CoinPoolSettlement
import com.example.personalassistant.feature.finance.domain.model.DailyPool
import com.example.personalassistant.feature.finance.domain.model.AccountBalanceSum
import com.example.personalassistant.feature.finance.domain.model.AccountBudgetSummary
import com.example.personalassistant.feature.finance.domain.model.MonthlyBudget
import com.example.personalassistant.feature.finance.domain.model.RecurringExpense
import com.example.personalassistant.feature.finance.domain.model.Transaction
import com.example.personalassistant.feature.finance.domain.model.TransactionType
import com.example.personalassistant.feature.finance.domain.model.GlobalMonthlySums
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/**
 * Phase 7a：记账模块领域仓库接口
 *
 * 由 Data 层的 FinanceRepositoryImpl 实现。
 *
 * ## 接口语义
 * - **读流**：observeXxx 返回 Flow，UI 层直接 collect
 * - **写操作**：suspend，由 UseCase 层调用
 *
 * ## 零钱池一致性约定
 * - addTransaction / deleteTransaction 内部走 FinanceDao 的事务方法
 *   保证 transactions + daily_pools 的原子写入/回滚
 * - refreshDailyPool 是「创建/刷新当日 zero money pool」的核心入口
 *   由 WorkManager DailyPoolRefreshWorker 和冷启动 Application.onCreate 调用
 *
 * ## Phase 5：为什么本接口**新增**了方法（而 Phase 3 刻意一个都没改）
 * Phase 3 不改签名，是因为账户只是「读视角切换」——语义不变，实现内部带上 accountId 就够。
 * 转账不一样，它是**新的业务动作**（同时写两个账户）且汇总是**新的读需求**（跨全部账户），
 * 藏进现有方法只会让签名变成带隐藏参数的怪东西。所以这里显式加方法，
 * 代价是 [com.example.personalassistant.feature.finance.data.repository.FakeFinanceRepository]
 * 要同步实现（编译会立刻提醒，不会漏）。
 */
interface FinanceRepository {

    // ===== 流水 =====

    /**
     * 新增一条流水（支出/收入二选一）。
     *
     * - 内部走 [com.example.personalassistant.feature.finance.data.local.FinanceDao.recordExpense]
     *   或 recordIncome，在同一事务中写入 transactions + 更新 daily_pools。
     * - 返回新生成的 transaction.id。
     */
    suspend fun addTransaction(
        type: TransactionType,
        amount: Long,
        categoryId: Long,
        note: String?,
        date: Long,
        attachmentUri: String? = null,
        /**
         * Phase 21：来源清单项 id（从清单一键记账时写入）。
         *
         * 默认 null = 手动记的流水（绝大多数）。非 null 时记账页能顺着它跳回清单项。
         */
        linkedTaskId: Long? = null,
    ): Long

    // ===== Phase 5：跨账户转账 =====

    /**
     * 从**当前账户**向 [toAccountId] 转 [amount] 元，同一事务写两条配对流水。
     *
     * 故意不提供「指定 from 账户」的重载：转账的转出方永远是当前账户，
     * 这是 UI 语义（「我在看 A 账本，从 A 转出去」），也是防止
     * 「在 A 的页面上把钱从 B 转走」这类越权路径的最简单办法。
     *
     * 抛出 [TransferNotAllowedException] 的情况（全部前置校验，不写任何数据）：
     * - 金额 <= 0
     * - 目标账户不存在 / 目标就是当前账户
     * - 当前账户余额不足（**允许负余额的账户除外** —— 见 [allowNegativeBalance]）
     *
     * @param allowNegativeBalance 信用卡/负债类账户本来就可以负，硬拦会让功能不可用。
     *   默认 false（余额不足即拒绝）；UI 暂不暴露该开关，预留给账户设置。
     * @return 转出侧流水 id
     */
    suspend fun transfer(
        toAccountId: Long,
        amount: Long,
        note: String?,
        date: Long,
        allowNegativeBalance: Boolean = false,
    ): Long

    /**
     * 删除一笔转账（同事务删两条配对流水）。
     *
     * 与 [deleteTransaction] 的区别：后者只删自己一行且会去回滚零钱池，
     * 用在转账上会留下**半对转账**（对方白得钱）并白跑一次 pool 更新。
     * 所以转账必须走本方法，[deleteTransaction] 遇到转账行会拒绝（见其实现注释）。
     *
     * @return 实际删除的行数（0 = 未找到；正常为 2）
     */
    suspend fun deleteTransfer(id: Long): Int

    // ===== Phase 5：跨账户汇总（**故意不带当前账户过滤**）=====

    /**
     * 全部账户的当月预算行（按账户逐行列出）。
     *
     * ⚠️ 与其余 observe* 方法的根本区别：它**不** flatMapLatest 到当前账户，
     * 因为它要的就是所有账户。新增此类方法时必须想清楚属于哪一边。
     */
    fun observeAccountBudgetSummaries(): Flow<List<AccountBudgetSummary>>

    /** 全部账户的余额分量（不含期初，期初由 UseCase 与账户表拼接） */
    fun observeBalanceSums(): Flow<List<AccountBalanceSum>>

    /** 全账户合并的当月总额（合计卡） */
    fun observeGlobalMonthlySums(): Flow<GlobalMonthlySums?>

    /**
     * 删除流水（同时回滚零钱池）。
     * - id 不存在时静默 no-op（不抛异常）
     *
     * ⚠️ Phase 5：传入转账流水会抛 [TransferNotAllowedException]。
     * 转账必须成对删（见 [deleteTransfer]），单删一半是静默错账；
     * 与其静默做错的事，不如明确拒绝。
     */
    suspend fun deleteTransaction(id: Long)

    /**
     * 编辑流水（原子：退旧 pool + 应用新 pool，同事务）。
     *
     * 涟宝解读：任何编辑都走"退旧 + 插新"路径，DAO 内部保证原子性。
     * - id 不存在时静默 no-op
     * - createdAt / source 保留原值
     * - attachmentUri：调用方需显式传入（null 表示清空现有附件）；不传则默认 null
     */
    suspend fun updateTransaction(
        id: Long,
        type: TransactionType,
        amount: Long,
        categoryId: Long,
        note: String?,
        date: Long,
        attachmentUri: String? = null,
    )

    /** 全部流水，按 date DESC, createdAt DESC */
    fun observeAllTransactions(): Flow<List<Transaction>>

    /** 区间流水（按 date BETWEEN），用于"本月"/"今日"等过滤 */
    fun observeTransactionsBetween(start: Long, end: Long): Flow<List<Transaction>>

    /** 按类型 + 区间查询 */
    fun observeByTypeBetween(
        type: TransactionType,
        start: Long,
        end: Long,
    ): Flow<List<Transaction>>

    /**
     * 关键字搜索流水（7b 新增）。
     * 匹配范围：备注 + 分类名（DAO 已实现 `OR note LIKE / category.name LIKE`）。
     *
     * - 关键字为空 / 空白时返回全部流水（语义同 [observeAllTransactions]）
     * - 区分大小写（SQLite 默认 NOCASE collation 不在所有设备上保证，先按大小写敏感实现）
     */
    fun searchTransactions(keyword: String): Flow<List<Transaction>>

    // ===== 分类 =====

    /** 全部分类（按 type, sortOrder） */
    fun observeCategories(): Flow<List<FinanceCategory>>

    /** 按类型过滤的分类 */
    fun observeCategoriesByType(type: TransactionType): Flow<List<FinanceCategory>>

    /**
     * 关键字搜索分类（按分类名模糊匹配，**当前账户**）。
     *
     * 与 [searchTransactions] 同款：账户由内部的当前账户流决定，
     * 切账户 → 整条流重订阅 → 搜索结果自动换新账本。
     *
     * @param keyword 已包好 `%...%` 的关键字（与 searchTasks / searchEvents 同款约定）
     */
    fun searchCategories(keyword: String): Flow<List<FinanceCategory>>

    /**
     * 关键字搜索分类（按分类名模糊匹配，**指定账户**）。
     *
     * 与上面那个「当前账户」版本分开：调用方已经点名了账户，
     * 再套一层「跟随当前账户」会把语义搅乱（指定 A 账却搜出 B 账的分类）。
     *
     * @param accountId 目标账户 id
     * @param keyword 已包好 `%...%` 的关键字（与 searchTasks / searchEvents 同款约定）
     */
    fun searchCategories(accountId: Long, keyword: String): Flow<List<FinanceCategory>>

    /**
     * 新增或更新分类（id=0 时新增；id>0 时更新）。
     *
     * 返回落库后的 category id。
     */
    suspend fun upsertCategory(category: FinanceCategory): Long

    /**
     * 按名字找**同一组**（同 [type]）里的分类（Phase 32 C3）
     *
     * 用途：建 / 改分类时的重名校验。找不到返回 null。
     */
    suspend fun findCategoryByName(type: TransactionType, name: String): FinanceCategory?

    /**
     * 删除分类。
     *
     * - 若分类下还有交易记录，抛 [CategoryInUseException]
     *   （UI 上提示用户"该分类下还有 X 笔交易，无法删除"）
     * - id 不存在时静默 no-op
     */
    suspend fun deleteCategory(id: Long)

    // ===== Phase 30 记账改造：分类合并 =====

    /**
     * 把**源分类**合并进**目标分类**（原子操作）。
     *
     * 语义（一步到位，全成功或全回滚）：
     * 1. 源分类下的所有流水（`transactions.categoryId`）改指向目标分类
     * 2. 源分类的分类预算并进目标分类（同月累加；目标该月没有预算行则整行转移）
     * 3. 源分类被删除
     *
     * ## 为什么必须是原子的
     *
     * 「流水改指向」与「删分类」之间任何一步失败，都会留下
     * **流水指向不存在的分类**（孤儿行）—— 那是一笔既查不到分类名、
     * 又不计入任何分类汇总的账。数据库层面 `transactions` 的外键是
     * `ON DELETE RESTRICT`，能挡住「还有流水时删分类」，
     * 但**挡不住**「先改了一半指针再失败」。
     *
     * @param renameTargetToSource 是否把目标分类改名成源分类的名字（默认 false = 保持目标名）
     * @throws CategoryMergeNotAllowedException 前置校验不通过（详见 [CategoryMergeNotAllowedException.Reason]）
     */
    suspend fun mergeCategory(
        sourceId: Long,
        targetId: Long,
        renameTargetToSource: Boolean = false,
    )

    // ===== Phase 30 记账改造：拖拽排序 =====

    /**
     * **组内**拖拽排序：把 [type] 分组的分类按 [orderedIds] 的顺序重排。
     *
     * 落库时 `sortOrder` 会重新编号成**组内连续**的 `0,1,2,…`，
     * 于是历史遗留的重复/断裂 `sortOrder`（比如两个分类都是 3）也被顺手修好。
     *
     * ## 为什么排序是「组内」而不是全局
     *
     * `categories` 的读取顺序是 `ORDER BY type, sortOrder` —— 先按类型分组、
     * 组内再按 `sortOrder`。`sortOrder` 的值域因此是**按 type 分段**的
     * （内置分类里支出是 0-7、收入是 0）。若允许跨组排序，
     * 支出组的 0 会和收入组的 0 撞在一起，组内相对顺序就乱了。
     *
     * @param orderedIds 该分组内**完整**的分类 id 顺序（新的顺序）
     */
    suspend fun reorderCategories(type: TransactionType, orderedIds: List<Long>)

    // ===== 月度预算 =====

    /** 当月预算（yearMonth = 当月 yyyy-MM） */
    fun observeCurrentMonthBudget(): Flow<MonthlyBudget?>

    /** 全部预算，按 yearMonth DESC */
    fun observeAllBudgets(): Flow<List<MonthlyBudget>>

    /**
     * 设置/更新月度预算（yearMonth 已存在则覆盖）。
     *
     * - 返回落库后的 budget id
     * - 立即触发零钱池重算（不依赖 WorkManager）
     * - [warningThreshold] 传 null 表示「未设置警告阈值」，落库为 0.0；
     *   传具体数值则照存。
     */
    suspend fun setMonthlyBudget(
        yearMonth: String,
        totalAmount: Long,
        isAutoRefresh: Boolean,
        carryOverEnabled: Boolean,
        warningThreshold: Long?,
    ): Long

    // ===== 分类预算（Phase 30 记账改造）=====

    /**
     * 本账户某月的全部分类预算
     *
     * 账户隔离同其它 observe* 方法：内部 flatMapLatest 到当前账户流，切账户自动换账本。
     */
    fun observeCategoryBudgets(yearMonth: String): Flow<List<CategoryBudget>>

    /**
     * 本账户某月**按分类**的支出合计（只算支出）
     *
     * key = categoryId，value = 该分类的支出合计。
     *
     * ⚠️ 口径：**只统计支出**（`transactions.type = 0`）。
     * 收入（type=1）不算，转账（type=2/3）不算 —— 转账只是钱在账户间搬家。
     *
     * 区间是**记账账期**（受「月截止日」设置影响），与 [MonthlyBudget.yearMonth] 同口径 ——
     * 否则预算额度和花的钱会对不上账期。
     */
    fun observeExpenseByCategory(yearMonth: String): Flow<Map<Long, Long>>

    /**
     * 设置某个分类在某月的预算额度（**覆盖**语义）
     *
     * 同一个 `(accountId, categoryId, yearMonth)` 重复设置是覆盖而不是新增一行 ——
     * 表上有 UNIQUE 约束，写入时会把已有行的 id 带过去。
     *
     * @return 落库后的 id
     */
    suspend fun setCategoryBudget(
        categoryId: Long,
        yearMonth: String,
        amount: Long,
    ): Long

    /**
     * 清除某个分类在某月的分类预算（用户把输入框清空 = 不设这个分类的预算）
     */
    suspend fun clearCategoryBudget(categoryId: Long, yearMonth: String)

    // ===== 零钱池 =====

    /** 当日零钱池（date = 当天 00:00 时间戳） */
    fun observeTodayPool(): Flow<DailyPool?>

    /**
     * 刷新「传入日期」对应那天的零钱池（核心算法入口）。
     *
     * ## 算法（涟宝解读，参考说明书 5.3.2）
     * 1. 取当月 MonthlyBudget；若不存在，直接 no-op（不创建 pool）
     * 2. 取当月累计 expense（不含今日以前的支出）
     * 3. 计算 dailyBudget = (totalAmount - 已支出) / 当月剩余天数（含今日）
     * 4. 决定 carryOver：
     *    - carryOverEnabled = false → carryOver = 0
     *    - carryOverEnabled = true  → 取昨日 pool.remainingAmount（>= 0 才结转）
     * 5. 已存在当日 pool → no-op（幂等）
     *    不存在 → 创建今日 pool：
     *      dailyBudget = 上一步计算值
     *      remainingAmount = dailyBudget + carryOver
     *      lastUpdated = now
     *
     * @param today 任意时刻（用于计算当天 00:00 时间戳 + 当月 yearMonth）
     */
    suspend fun refreshDailyPool(today: Long)

    // ===== 批次 D：零钱池 =====

    /**
     * 本账户的零钱池（null = 该账户还没建过）
     *
     * 与 [observeTodayPool] 是两回事 —— 那个是系统按预算每天发的额度快照，
     * 这个是**历次日切结算累加**出来的余额。
     */
    fun observeCoinPool(): Flow<CoinPool?>

    /**
     * 批次 D：零钱池日切结算（补算 + 落结算流水 + 累加余额 + 推进水位线）
     *
     * @param settledDate 结算到哪一天（**含**）。通常是「昨天」——
     *   00:01 触发时「今天」刚开始、还没过完，结算的应该是昨天。
     * @return 本次结算的结果（结算了几天、累加了多少、结算后余额多少）
     */
    suspend fun settleCoinPool(settledDate: LocalDate): CoinPoolSettlement

    // ===== Phase 30 记账改造：固定支出 =====

    /**
     * 当前账户的固定支出（按到期日排序）
     *
     * 账户隔离同其它 observe* 方法：内部 flatMapLatest 到当前账户流，切账户自动换账本。
     */
    fun observeRecurringExpenses(): Flow<List<RecurringExpense>>

    /**
     * 新增 / 更新固定支出
     *
     * 写路径统一取当前账户快照（`entity.copy(accountId = 当前账户)`），
     * 调用方**不要**自己塞 accountId —— 塞错了就是跨账户串账。
     *
     * @return 落库后的 id
     */
    suspend fun upsertRecurringExpense(expense: RecurringExpense): Long

    /** 删除固定支出（已生成的流水不动） */
    suspend fun deleteRecurringExpense(id: Long)

    /** 启停固定支出（停用后不再生成新的流水，已生成的流水不动） */
    suspend fun setRecurringExpenseEnabled(id: Long, enabled: Boolean)

    /**
     * 生成到期的固定支出流水（**幂等**）
     *
     * - 幂等键 = 账期月：同一条固定支出在同一账期月只会有一笔
     * - 到期日按**账期口径**算（`BillingCycle.yearMonthOf`），不是自然月
     * - 停用的固定支出不生成
     * - 覆盖**所有账户**（每日任务没有「当前账户」的概念）
     *
     * @param today 任意时刻（用于判断到期日是否已到）
     * @return 本次实际生成的笔数
     */
    suspend fun generateRecurringExpenses(today: Long): Int
}

/** 分类仍有交易引用，无法删除 */
class CategoryInUseException(
    val categoryId: Long,
    val transactionCount: Int,
    /** 该分类下还挂着多少条固定支出（Phase 30 记账改造新增） */
    val recurringExpenseCount: Int = 0,
) : IllegalStateException(
    if (recurringExpenseCount > 0) {
        "分类 $categoryId 还有 $transactionCount 笔交易、$recurringExpenseCount 条固定支出，无法删除"
    } else {
        "分类 $categoryId 还有 $transactionCount 笔交易，无法删除"
    },
)

/**
 * Phase 30 记账改造：分类合并被拒绝（原因见 [reason]）。
 *
 * ## 为什么用类型区分原因而不是只给一句 message
 *
 * UI 要给出**不同的处置建议**：
 * - 源 = 目标 → 「换个目标」（用户选错了，重选即可）
 * - 跨类型 → 「支出不能并进收入」（业务规则，用户换个同类目标即可）
 * - 跨账户 → 「切换到那个账户再合并」（**必须换上下文**，重选没用）
 * - 内置分类 → 「内置分类不能合并」（用户需要新建一个自定义分类）
 *
 * 这些建议没法从一句中文里可靠地解析出来 —— 用枚举分支比解析字符串可靠。
 */
class CategoryMergeNotAllowedException(
    val reason: Reason,
    message: String,
) : IllegalStateException(message) {

    /** 拒绝原因（顺序与校验顺序一致） */
    enum class Reason {
        /** 源分类与目标分类是同一个（自己合自己是荒谬的） */
        SAME_CATEGORY,

        /** 源分类不存在 */
        SOURCE_NOT_FOUND,

        /** 目标分类不存在 */
        TARGET_NOT_FOUND,

        /** 分类属于别的账户（`categories.id` 跨账户会重复，必须连 `accountId` 一起校验） */
        DIFFERENT_ACCOUNT,

        /** 源与目标的类型不同（支出 vs 收入）—— 跨类型合并会破坏「按 type 汇总」的口径 */
        TYPE_MISMATCH,

        /** 源分类是内置分类（`isDefault = true`）—— 内置分类不可被合并掉 */
        SOURCE_IS_DEFAULT,
    }
}

/**
 * Phase 5：转账被拒绝（原因见 [message]）
 *
 * 为什么复用同一个异常类而不是抛 IllegalArgumentException：
 * UI 需要区分「用户填错了」（金额<=0 → 提示重填）和
 * 「业务规则不允许」（余额不足 / 目标是同一账户 → 提示换账户或改金额），
 * 且这两个分支的文案要能直接显示。用类型区分比解析 message 字符串可靠。
 */
class TransferNotAllowedException(
    val reason: Reason,
    message: String,
) : IllegalArgumentException(message) {

    /** 拒绝原因（顺序与校验顺序一致） */
    enum class Reason {
        /** 金额 <= 0 */
        INVALID_AMOUNT,

        /** 目标账户不存在（已删除或非法 id） */
        TARGET_NOT_FOUND,

        /** 目标就是当前账户（自己转给自己没有意义，且会造出一对无用的自指流水） */
        SELF_TRANSFER,

        /** 余额不足且该账户不允许负余额 */
        INSUFFICIENT_BALANCE,

        /** 当前账户缺少内置「转账」分类（迁移未生效或被人删了），无法满足外键 */
        TRANSFER_CATEGORY_MISSING,

        /**
         * 对转账流水调用了普通收支的删除/编辑入口。
         *
         * 与 [SELF_TRANSFER] 分开的理由：前者是「用户操作合法但选错了 API」，
         * 属于**代码 bug**（UI 应该早已把转账分流到 deleteTransfer）；
         * 后者是用户真能做错的输入。两者混在一个 reason 里，
         * 上层面就没法区分「该提 bug」和「该提示用户」。
         */
        TRANSFER_NEEDS_PAIR_DELETE,
    }
}
