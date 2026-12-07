package com.example.personalassistant.feature.finance.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.personalassistant.core.database.AppDatabase
import com.example.personalassistant.feature.finance.data.local.CategoryBudgetEntity
import com.example.personalassistant.feature.finance.data.local.CategoryEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 32 G9：分类预算的**级联删除**（instrumented 真跑）。
 *
 * ## 这条链路以前没有测试守着
 *
 * `category_budgets` 的复合外键是 `(accountId, categoryId) → categories(accountId, id)`，
 * 带 ON DELETE CASCADE —— 但**外键检查开关会被临时关掉**（导入 / 重置路径），
 * 那条路径下 CASCADE 不触发，分类预算就会变成孤儿行：
 * accountId 指向已不存在的账户，UI 永远看不到，也找不到任何入口删掉。
 *
 * 所以 `AccountRepositoryImpl.deleteAccount` 里有一行**显式**清理
 * （`financeDao.deleteCategoryBudgetsByAccount`），跟零钱池那几张表一个写法。
 * 本测试守的就是这条显式清理 + CASCADE 本身没坏。
 *
 * ## 为什么必须是 instrumented
 *
 * 外键与 CASCADE 是 SQLite 的行为，JVM 里的 Fake 模拟不出来 ——
 * Fake 没有外键，也没有「外键检查开关被关掉」这种路径。
 *
 * ## 跑法
 *
 * AVD 需 `pm_api34`（aosp_atd / x86_64 / API 34）已启动：
 * ```
 * adb devices 非空
 * ./gradlew :app:connectedDebugAndroidTest \
 *   -Pandroid.testInstrumentationRunnerArguments.class=
 *   com.example.personalassistant.feature.finance.data.local.CategoryBudgetCascadeTest
 * ```
 *
 * 风格守则（与本仓库 androidTest 约定一致）：
 * - 方法名一律 camelCase：DEX 035（minSdk 26）不允许方法名含空格
 * - runBlocking { } 末尾若返回非 Unit，**显式 : Unit** 兑住推断
 */
@RunWith(AndroidJUnit4::class)
class CategoryBudgetCascadeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private val dao: FinanceDao get() = db.financeDao()
    private val budgetDao: CategoryBudgetDao get() = db.categoryBudgetDao()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown(): Unit = db.close()

    // ===== 删分类 → 预算跟着走 =====

    @Test
    fun deletingTheCategoryAlsoDropsItsBudget(): Unit = runBlocking {
        val food = dao.insertCategory(category(ACCOUNT_ID, "餐饮", 0))
        budgetDao.setCategoryBudget(
            CategoryBudgetEntity(
                accountId = ACCOUNT_ID,
                categoryId = food,
                yearMonth = YEAR_MONTH,
                amount = 50_000L,
            )
        )

        // 删分类 —— 复合外键 CASCADE 会把它的预算行一起带走
        assertEquals(1, dao.deleteCategoriesByAccount(ACCOUNT_ID))

        // 再显式清一次预算：已经没有行可删了（返回 0 = 没有残留）
        assertEquals(
            "删分类后不该留下孤儿预算行",
            0,
            dao.deleteCategoryBudgetsByAccount(ACCOUNT_ID),
        )
    }

    // ===== 删账户 → 显式清理只碰本账户的 =====

    @Test
    fun clearingBudgetsByAccountOnlyTouchesThatAccount(): Unit = runBlocking {
        val mine = dao.insertCategory(category(ACCOUNT_ID, "餐饮", 0))
        val theirs = dao.insertCategory(category(OTHER_ACCOUNT_ID, "餐饮", 0))
        budgetDao.setCategoryBudget(
            CategoryBudgetEntity(
                accountId = ACCOUNT_ID,
                categoryId = mine,
                yearMonth = YEAR_MONTH,
                amount = 50_000L,
            )
        )
        budgetDao.setCategoryBudget(
            CategoryBudgetEntity(
                accountId = OTHER_ACCOUNT_ID,
                categoryId = theirs,
                yearMonth = YEAR_MONTH,
                amount = 60_000L,
            )
        )

        // 清本账户的：只该删掉自己那一条
        assertEquals(1, dao.deleteCategoryBudgetsByAccount(ACCOUNT_ID))

        // 别人的那份**不该被动过**
        assertEquals(1, dao.deleteCategoryBudgetsByAccount(OTHER_ACCOUNT_ID))
    }

    // ===== 重复清理是幂等的 =====

    @Test
    fun clearingTwiceIsIdempotent(): Unit = runBlocking {
        val food = dao.insertCategory(category(ACCOUNT_ID, "餐饮", 0))
        budgetDao.setCategoryBudget(
            CategoryBudgetEntity(
                accountId = ACCOUNT_ID,
                categoryId = food,
                yearMonth = YEAR_MONTH,
                amount = 50_000L,
            )
        )

        assertEquals(1, dao.deleteCategoryBudgetsByAccount(ACCOUNT_ID))
        assertEquals(0, dao.deleteCategoryBudgetsByAccount(ACCOUNT_ID))
    }

    // ===== helpers =====

    private fun category(accountId: Long, name: String, sortOrder: Int) = CategoryEntity(
        id = 0L,
        accountId = accountId,
        name = name,
        type = 0,
        iconName = "Restaurant",
        isDefault = false,
        sortOrder = sortOrder,
    )

    private companion object {
        const val ACCOUNT_ID = 1L
        const val OTHER_ACCOUNT_ID = 2L
        const val YEAR_MONTH = "2026-12"
    }
}
