package com.example.personalassistant.feature.finance.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.personalassistant.core.database.AppDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 30 P5：finance DAO 的 **instrumented 真跑**回归。
 *
 * ## 为什么 finance 域必须有这枚测试
 *
 * 在这之前，finance 域 100% 靠 JVM 的 Fake 兜底 —— **SQL 写错不会红**。
 * Fake 模拟的是「Repository 该返回什么」，模拟不了「SQL 真的算对了吗」。
 *
 * 计划里把它列为「最大盲区」，本轮补上。
 *
 * ## 本枚重点验一条不变式
 *
 * **「Top 分类加起来」必须等于「本月总支出」。**
 *
 * 这两个数读的是**同一批流水**，但走的是**两条不同的 SQL**：
 * - `observeMonthlyExpense` —— 一直就是左闭右开
 * - `getExpenseByCategory` —— 本轮从 `BETWEEN`（闭区间）改成左闭右开
 *
 * 口径不一致的后果是「Top 分类加起来比本月总支出大一块」—— 边界日被重复计入。
 * 这个 bug 编译不报错、单测不报错、UI 上只是一点点偏差 —— 正是需要真 SQL 才能逮住的那类。
 *
 * ## 跑法
 *
 * AVD 需 `pm_api34`（aosp_atd / x86_64 / API 34）已启动：
 * ```
 * adb devices 非空
 * ./gradlew :app:connectedDebugAndroidTest \
 *   -Pandroid.testInstrumentationRunnerArguments.class=\
 *   com.example.personalassistant.feature.finance.data.local.FinanceDaoTest
 * ```
 *
 * ## 风格守则（与本仓库 androidTest 约定一致）
 * - 方法名一律 camelCase：DEX 035（minSdk 26）不允许方法名含空格
 * - runBlocking { } 末尾若返回非 Unit，**显式 : Unit** 兑住推断
 */
@RunWith(AndroidJUnit4::class)
class FinanceDaoTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private val dao: FinanceDao get() = db.financeDao()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown(): Unit = db.close()

    // ===== 口径一致：Top 分类合计 == 本月总支出 =====

    @Test
    fun categorySumsMatchTheMonthlyTotal(): Unit = runBlocking {
        val food = dao.insertCategory(category(ACCOUNT_ID, "餐饮", 0))
        val traffic = dao.insertCategory(category(ACCOUNT_ID, "交通", 1))

        dao.insertTransaction(tx(food, 100.0, type = 0, date = DAY_1))
        dao.insertTransaction(tx(food, 50.0, type = 0, date = DAY_2))
        dao.insertTransaction(tx(traffic, 30.0, type = 0, date = DAY_2))
        // 收入：不该进支出汇总
        dao.insertTransaction(tx(food, 999.0, type = 1, date = DAY_2))
        // 落在区间**之外**的支出：不该进本期
        dao.insertTransaction(tx(food, 70.0, type = 0, date = OUTSIDE))

        val byCategory = dao.getExpenseByCategory(ACCOUNT_ID, START, END).first()
        val monthlyTotal = dao.observeMonthlyExpense(ACCOUNT_ID, START, END).first() ?: 0.0

        assertEquals(
            "「Top 分类加起来」必须等于「本月总支出」",
            monthlyTotal,
            byCategory.sumOf { it.total },
            0.0001,
        )
        assertEquals(180.0, monthlyTotal, 0.0001)
    }

    // ===== 区间右端排他 =====

    @Test
    fun categoryRangeEndIsExclusive(): Unit = runBlocking {
        val food = dao.insertCategory(category(ACCOUNT_ID, "餐饮", 0))
        // 恰好落在 end 上的那一笔 —— 属于**下一期**，不该被本期计入
        dao.insertTransaction(tx(food, 100.0, type = 0, date = DAY_1))
        dao.insertTransaction(tx(food, 70.0, type = 0, date = END))

        val inRange = dao.getExpenseByCategory(ACCOUNT_ID, START, END).first()
        assertEquals("end 那一笔不该被计入", 100.0, inRange.sumOf { it.total }, 0.0001)

        // 区间往后挪一天，那笔就该进来了 —— 证明它不是被丢掉，而是归到了下一期
        val nextPeriod = dao.getExpenseByCategory(ACCOUNT_ID, END, END + DAY_MS).first()
        assertEquals(70.0, nextPeriod.sumOf { it.total }, 0.0001)
    }

    @Test
    fun trendRangeEndIsExclusive(): Unit = runBlocking {
        val food = dao.insertCategory(category(ACCOUNT_ID, "餐饮", 0))
        dao.insertTransaction(tx(food, 100.0, type = 0, date = DAY_1))
        // 恰好落在 end 上的那一笔
        dao.insertTransaction(tx(food, 70.0, type = 0, date = END))

        val trend = dao.getExpenseTrend(ACCOUNT_ID, START, END).first()
        assertEquals("end 那一笔不该进趋势", 1, trend.size)
        assertEquals(100.0, trend.single().total, 0.0001)
    }

    @Test
    fun monthlyExpenseRangeEndIsExclusive(): Unit = runBlocking {
        val food = dao.insertCategory(category(ACCOUNT_ID, "餐饮", 0))
        dao.insertTransaction(tx(food, 100.0, type = 0, date = DAY_1))
        dao.insertTransaction(tx(food, 70.0, type = 0, date = END))

        val total = dao.observeMonthlyExpense(ACCOUNT_ID, START, END).first() ?: 0.0
        assertEquals(100.0, total, 0.0001)
    }

    // ===== 账户隔离 =====

    @Test
    fun otherAccountsAreExcluded(): Unit = runBlocking {
        val mine = dao.insertCategory(category(ACCOUNT_ID, "餐饮", 0))
        val theirs = dao.insertCategory(category(OTHER_ACCOUNT_ID, "餐饮", 0))
        dao.insertTransaction(tx(mine, 100.0, type = 0, date = DAY_1))
        dao.insertTransaction(tx(theirs, 500.0, type = 0, date = DAY_1))

        val sums = dao.getExpenseByCategory(ACCOUNT_ID, START, END).first()
        assertEquals(1, sums.size)
        assertEquals(100.0, sums.single().total, 0.0001)

        val total = dao.observeMonthlyExpense(ACCOUNT_ID, START, END).first() ?: 0.0
        assertEquals(100.0, total, 0.0001)
    }

    // ===== 只算支出 =====

    @Test
    fun incomeIsNotCountedAsExpense(): Unit = runBlocking {
        val food = dao.insertCategory(category(ACCOUNT_ID, "餐饮", 0))
        dao.insertTransaction(tx(food, 100.0, type = 0, date = DAY_1))
        dao.insertTransaction(tx(food, 999.0, type = 1, date = DAY_1))

        val sums = dao.getExpenseByCategory(ACCOUNT_ID, START, END).first()
        assertEquals(100.0, sums.sumOf { it.total }, 0.0001)
        assertTrue("支出汇总里不该出现收入分类的影子", sums.all { it.total > 0 })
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

    private fun tx(categoryId: Long, amount: Double, type: Int, date: Long) = TransactionEntity(
        accountId = ACCOUNT_ID,
        amount = amount,
        type = type,
        categoryId = categoryId,
        date = date,
    )

    private companion object {
        const val ACCOUNT_ID = 1L
        const val OTHER_ACCOUNT_ID = 2L

        const val DAY_MS = 86_400_000L

        /** 区间起点 */
        const val START = 0L

        /** 区间内的一天（dayBucket = 1） */
        const val DAY_1 = 86_400_000L

        /** 区间内的另一天（dayBucket = 2） */
        const val DAY_2 = 172_800_000L

        /** 区间右端（排他）—— 恰好落在这里的流水属于下一期 */
        const val END = 259_200_000L

        /** 区间之外的某天 */
        const val OUTSIDE = 400_000_000L
    }
}
