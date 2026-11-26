package com.example.personalassistant.feature.finance.data.local

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.personalassistant.core.database.AppDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 30 记账改造：分类合并 / 拖拽排序的 **instrumented 真跑**回归。
 *
 * 覆盖 JVM 单测给不出的两条链：
 * 1. [FinanceDao.mergeCategoryAtomically] 的**真 Room 事务**：
 *    - 成功路径：流水改指向 + 预算累加 + 源分类被删
 *    - **失败路径**：流水改指向撞外键 → 整个事务回滚 → **源分类不被删**
 *      （这就是「中间失败会留下流水指向不存在的分类」那条不变量的守卫）
 * 2. [FinanceDao.updateCategorySortOrders] 之后，DAO 按 `sortOrder` 返回的顺序确实变了
 *
 * ## 为什么走 instrumented（不是 JVM + Fake）
 *
 * 「事务回滚」与「外键违约」都是 SQLite 层面的行为，Fake 模拟不了。
 * 项目没引 Robolectric，JVM 里没有真 Room —— 只能上 AVD。
 *
 * ## 跑法
 *
 * AVD 需 `pm_api34`（aosp_atd / x86_64 / API 34）已启动：
 * ```
 * adb devices 非空
 * ./gradlew :app:connectedDebugAndroidTest \
 *   -Pandroid.testInstrumentationRunnerArguments.class=\
 *   com.example.personalassistant.feature.finance.data.local.CategoryMergeDaoTest
 * ```
 *
 * ## 风格守则（与本仓库 androidTest 约定一致）
 * - 方法名一律 camelCase：DEX 035（minSdk 26）不允许方法名含空格
 * - runBlocking { } 末尾若返回非 Unit，**显式 : Unit** 兑住推断
 */
@RunWith(AndroidJUnit4::class)
class CategoryMergeDaoTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private val dao: FinanceDao get() = db.financeDao()

    /** Phase 30 P5：分类预算拆去了独立 DAO */
    private val budgetDao: CategoryBudgetDao get() = db.categoryBudgetDao()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown(): Unit = db.close()

    // ===== 1. 合并成功路径 =====

    @Test
    fun mergeCategoryRepointsTransactionsAndDeletesSource(): Unit = runBlocking {
        val source = dao.insertCategory(category(id = 0L, name = "奶茶", sortOrder = 0))
        val target = dao.insertCategory(category(id = 0L, name = "餐饮", sortOrder = 1))
        dao.insertTransaction(
            TransactionEntity(
                accountId = ACCOUNT_ID,
                // Phase 31 3.3：Entity 金额存**分** —— 12.0 元 = 1200 分
                amount = 1200L,
                type = 0,
                categoryId = source,
                date = 1_700_000_000_000L,
            ),
        )

        mergeCategory(
            accountId = ACCOUNT_ID,
            source = requireNotNull(dao.getCategoryById(ACCOUNT_ID, source)),
            target = requireNotNull(dao.getCategoryById(ACCOUNT_ID, target)),
            renameTargetToSource = false,
        )

        // 流水改指向了
        val txs = dao.observeAllTransactions(ACCOUNT_ID).first()
        assertEquals(1, txs.size)
        assertEquals(target, txs.single().categoryId)
        // 源分类被删了
        assertNull("源分类应已删除", dao.getCategoryById(ACCOUNT_ID, source))
        assertNotNull("目标分类应还在", dao.getCategoryById(ACCOUNT_ID, target))
    }

    @Test
    fun mergeCategoryAccumulatesBudgetsOfSameMonth(): Unit = runBlocking {
        val source = dao.insertCategory(category(id = 0L, name = "奶茶", sortOrder = 0))
        val target = dao.insertCategory(category(id = 0L, name = "餐饮", sortOrder = 1))
        budgetDao.setCategoryBudget(
            CategoryBudgetEntity(
                accountId = ACCOUNT_ID,
                categoryId = source,
                yearMonth = "2026-09",
                // Phase 31 3.3：Entity 金额存**分** —— 100.0 元 = 10000 分
                amount = 10000L,
            ),
        )
        budgetDao.setCategoryBudget(
            CategoryBudgetEntity(
                accountId = ACCOUNT_ID,
                categoryId = target,
                yearMonth = "2026-09",
                amount = 50000L,
            ),
        )

        mergeCategory(
            accountId = ACCOUNT_ID,
            source = requireNotNull(dao.getCategoryById(ACCOUNT_ID, source)),
            target = requireNotNull(dao.getCategoryById(ACCOUNT_ID, target)),
            renameTargetToSource = false,
        )

        val budgets = budgetDao.observeCategoryBudgets(ACCOUNT_ID, "2026-09").first()
        assertEquals("同月只应剩一行", 1, budgets.size)
        assertEquals(target, budgets.single().categoryId)
        assertEquals("额度应累加", 60000L, budgets.single().amount)
    }

    @Test
    fun mergeCategoryMovesBudgetWhenTargetHasNoRowForThatMonth(): Unit = runBlocking {
        val source = dao.insertCategory(category(id = 0L, name = "奶茶", sortOrder = 0))
        val target = dao.insertCategory(category(id = 0L, name = "餐饮", sortOrder = 1))
        budgetDao.setCategoryBudget(
            CategoryBudgetEntity(
                accountId = ACCOUNT_ID,
                categoryId = source,
                yearMonth = "2026-09",
                amount = 10000L,
            ),
        )

        mergeCategory(
            accountId = ACCOUNT_ID,
            source = requireNotNull(dao.getCategoryById(ACCOUNT_ID, source)),
            target = requireNotNull(dao.getCategoryById(ACCOUNT_ID, target)),
            renameTargetToSource = false,
        )

        val budgets = budgetDao.observeCategoryBudgets(ACCOUNT_ID, "2026-09").first()
        assertEquals(1, budgets.size)
        assertEquals(target, budgets.single().categoryId)
        assertEquals(10000L, budgets.single().amount)
    }

    // ===== 2. 事务性：流水改指向失败 → 源分类不被删 =====

    @Test
    fun mergeCategoryRollsBackWhenRepointViolatesForeignKey(): Unit = runBlocking {
        val source = dao.insertCategory(category(id = 0L, name = "奶茶", sortOrder = 0))
        dao.insertTransaction(
            TransactionEntity(
                accountId = ACCOUNT_ID,
                amount = 1200L,
                type = 0,
                categoryId = source,
                date = 1_700_000_000_000L,
            ),
        )
        // 目标分类**根本不存在** → 改指向会撞复合外键 (accountId, categoryId) → (accountId, id)
        val ghostTarget = CategoryEntity(
            id = 9999L,
            accountId = ACCOUNT_ID,
            name = "不存在的目标",
            type = 0,
            sortOrder = 2,
        )

        var thrown = false
        try {
            mergeCategory(
                accountId = ACCOUNT_ID,
                source = requireNotNull(dao.getCategoryById(ACCOUNT_ID, source)),
                target = ghostTarget,
                renameTargetToSource = false,
            )
        } catch (e: Exception) {
            thrown = true
        }
        assertTrue("应当因为外键违约抛异常", thrown)

        // ===== 关键不变量：整个事务回滚了 =====
        assertNotNull(
            "源分类不能被删（否则流水就成了孤儿行）",
            dao.getCategoryById(ACCOUNT_ID, source),
        )
        val txs = dao.observeAllTransactions(ACCOUNT_ID).first()
        assertEquals("流水不该丢", 1, txs.size)
        assertEquals("流水不该被改指向", source, txs.single().categoryId)
    }

    // ===== 3. 拖拽排序：DAO 按 sortOrder 返回的顺序确实变了 =====

    @Test
    fun updateCategorySortOrdersChangesQueryOrder(): Unit = runBlocking {
        val a = dao.insertCategory(category(id = 0L, name = "A", sortOrder = 0))
        val b = dao.insertCategory(category(id = 0L, name = "B", sortOrder = 1))
        val c = dao.insertCategory(category(id = 0L, name = "C", sortOrder = 2))

        assertEquals(
            "初始顺序应按 sortOrder",
            listOf(a, b, c),
            dao.observeAllCategories(ACCOUNT_ID).first().map { it.id },
        )

        dao.updateCategorySortOrders(
            ACCOUNT_ID,
            listOf(
                CategorySortOrder(id = c, sortOrder = 0),
                CategorySortOrder(id = b, sortOrder = 1),
                CategorySortOrder(id = a, sortOrder = 2),
            ),
        )

        assertEquals(
            "重排后 DAO 查询顺序应已改变",
            listOf(c, b, a),
            dao.observeAllCategories(ACCOUNT_ID).first().map { it.id },
        )
        assertEquals(
            "sortOrder 应是组内连续的 0,1,2",
            listOf(0, 1, 2),
            dao.observeAllCategories(ACCOUNT_ID).first().map { it.sortOrder },
        )
    }

    // ===== helpers =====

    /**
     * 合并分类（**跨表事务**）
     *
     * Phase 30 P5 把分类预算拆去了独立的 [CategoryBudgetDao]，
     * 而 Room 的 `@Transaction` 默认方法**只覆盖同一个 DAO 内部**——
     * 跨 DAO 的原子性要用 `db.withTransaction { }`（room-ktx）。
     *
     * 这里复刻 `FinanceRepositoryImpl.mergeCategory` 的编排，
     * 所以这枚测试验的仍然是「真 Room 事务 + 真外键」的行为。
     */
    private suspend fun mergeCategory(
        accountId: Long,
        source: CategoryEntity,
        target: CategoryEntity,
        renameTargetToSource: Boolean,
    ): Unit = db.withTransaction {
        // ===== 1. 分类预算 =====
        val budgets = budgetDao.getCategoryBudgetsForMerge(accountId, source.id, target.id)
        val targetByMonth = budgets
            .filter { it.categoryId == target.id }
            .associateBy { it.yearMonth }
        for (row in budgets.filter { it.categoryId == source.id }) {
            val existing = targetByMonth[row.yearMonth]
            if (existing == null) {
                budgetDao.updateCategoryBudget(row.copy(categoryId = target.id))
            } else {
                budgetDao.updateCategoryBudget(
                    existing.copy(amount = existing.amount + row.amount)
                )
                budgetDao.deleteCategoryBudgetById(row.id)
            }
        }

        // ===== 2. 流水改指向 =====
        dao.repointTransactionsToCategory(accountId, source.id, target.id)

        // ===== 3. 可选：把目标改名成源的名字 =====
        if (renameTargetToSource && target.name != source.name) {
            dao.updateCategory(target.copy(name = source.name))
        }

        // ===== 4. 删源分类 =====
        dao.deleteCategory(source)
    }

    private fun category(id: Long, name: String, sortOrder: Int) = CategoryEntity(
        id = id,
        accountId = ACCOUNT_ID,
        name = name,
        type = 0,
        iconName = "Restaurant",
        color = 0xFFE91E63.toInt(),
        isDefault = false,
        sortOrder = sortOrder,
    )

    private companion object {
        const val ACCOUNT_ID = 1L
    }
}
