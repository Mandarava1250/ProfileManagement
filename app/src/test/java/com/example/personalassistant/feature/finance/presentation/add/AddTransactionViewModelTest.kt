package com.example.personalassistant.feature.finance.presentation.add

import com.example.personalassistant.feature.finance.data.repository.FakeFinanceRepository
import com.example.personalassistant.feature.finance.domain.model.Transaction
import com.example.personalassistant.feature.finance.domain.model.TransactionType
import com.example.personalassistant.feature.finance.domain.usecase.AddTransactionUseCase
import com.example.personalassistant.feature.finance.domain.usecase.DeleteTransactionUseCase
import com.example.personalassistant.feature.finance.domain.usecase.DeleteTransferUseCase
import com.example.personalassistant.feature.finance.domain.usecase.ObserveCategoriesUseCase
import com.example.personalassistant.feature.finance.domain.usecase.UpdateTransactionUseCase
import com.example.personalassistant.feature.finance.domain.usecase.UpsertCategoryUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Phase 7b：AddTransactionViewModel 单元测试
 *
 * 覆盖：
 * - setAmount 解析字符串为 Double
 * - setType 切换会清空 categoryId（避免类型不匹配遗留）
 * - save 缺 categoryId 时不调 UseCase
 * - save 新增模式 → addTransaction
 * - loadForEdit + save → updateTransaction（编辑模式）
 * - deleteCurrent → DeleteTransactionUseCase
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AddTransactionViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var repo: FakeFinanceRepository
    private lateinit var vm: AddTransactionViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        repo = FakeFinanceRepository()
        vm = AddTransactionViewModel(
            observeCategories = ObserveCategoriesUseCase(repo),
            addTransaction = AddTransactionUseCase(repo),
            updateTransaction = UpdateTransactionUseCase(repo),
            deleteTransaction = DeleteTransactionUseCase(repo),
            // Phase 5：转账走独立的成对删 UseCase（构造参数新增，旧用例不测转账）
            deleteTransfer = DeleteTransferUseCase(repo),
            attachmentStore = FakeAttachmentStore(testDispatcher),
            upsertCategory = UpsertCategoryUseCase(repo),
        )
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `setAmount parses numeric string`() = runTest(testDispatcher) {
        vm.setAmount("42.5")
        assertEquals("42.5", vm.state.value.amountText)
        assertEquals(42.5, vm.state.value.amount, 0.001)
    }

    @Test
    fun `setAmount with non-numeric becomes zero`() = runTest(testDispatcher) {
        vm.setAmount("abc")
        assertEquals(0.0, vm.state.value.amount, 0.001)
    }

    @Test
    fun `setType clears categoryId`() = runTest(testDispatcher) {
        vm.setCategory(7L)
        vm.setType(TransactionType.INCOME)
        assertNull(vm.state.value.categoryId)
        assertEquals(TransactionType.INCOME, vm.state.value.type)
    }

    @Test
    fun `addCategory creates category and selects it`() = runTest(testDispatcher) {
        vm.addCategory("宠物", TransactionType.EXPENSE, "Category", 0xFF123456.toInt())
        advanceUntilIdle()
        val state = vm.state.value
        assertTrue(state.categoryId != null)
        assertEquals("宠物", repo.findCategoryByName(TransactionType.EXPENSE, "宠物")?.name)
    }

    @Test
    fun `setDate normalizes selected day to local midnight`() = runTest(testDispatcher) {
        val zone = ZoneId.systemDefault()
        val selected = LocalDate.of(2026, 12, 20)
            .atTime(15, 30)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
        val expected = LocalDate.of(2026, 12, 20)
            .atStartOfDay(zone)
            .toInstant()
            .toEpochMilli()

        vm.setDate(selected)

        assertEquals(expected, vm.state.value.date)
    }

    @Test
    fun `save without categoryId does not invoke add`() = runTest(testDispatcher) {
        vm.setAmount("30.0")
        vm.save(onDone = {})
        advanceUntilIdle()
        assertTrue("No transaction should be added", repo.observeAllTransactions().first().isEmpty())
    }

    @Test
    fun `save with categoryId invokes addTransaction path`() = runTest(testDispatcher) {
        val catId = repo.seedExpenseCategory("午餐")
        vm.setType(TransactionType.EXPENSE)
        vm.setCategory(catId)
        vm.setAmount("25.0")
        val zone = ZoneId.systemDefault()
        val selectedDay = LocalDate.of(2026, 12, 20).atStartOfDay(zone).toInstant().toEpochMilli()
        vm.setDate(selectedDay)
        var doneCalled = false
        vm.save(onDone = { doneCalled = true })
        advanceUntilIdle()
        val txs = repo.observeAllTransactions().first()
        assertEquals(1, txs.size)
        // Phase 31 3.3：流水落库是**分** —— 25.0 元 = 2500 分
        assertEquals(2500L, txs[0].amount)
        assertEquals(selectedDay, txs[0].date)
        assertTrue("onDone should be called after successful save", doneCalled)
    }

    @Test
    fun `loadForEdit populates state then save updates existing transaction`() = runTest(testDispatcher) {
        val catId = repo.seedExpenseCategory("原分类")
        repo.seedTransaction(TransactionType.EXPENSE, 100.0, catId, "原备注", 1000L)
        val existing = repo.observeAllTransactions().first().first()

        // load for edit
        vm.loadForEdit(existing)
        advanceUntilIdle()
        assertEquals(100.0, vm.state.value.amount, 0.001)
        assertEquals(catId, vm.state.value.categoryId)
        assertEquals(
            com.example.personalassistant.feature.finance.presentation.util.FinanceDateUtils
                .startOfDayMillis(existing.date),
            vm.state.value.date,
        )

        // 修改金额并 save
        vm.setAmount("150.0")
        var doneCalled = false
        vm.save(onDone = { doneCalled = true })
        advanceUntilIdle()

        val updated = repo.observeAllTransactions().first()
        assertEquals(1, updated.size)
        // 150.0 元 = 15000 分
        assertEquals(15000L, updated[0].amount)
        assertEquals(existing.id, updated[0].id)
        assertTrue(doneCalled)
    }

    @Test
    fun `deleteCurrent removes editing transaction`() = runTest(testDispatcher) {
        val catId = repo.seedExpenseCategory("c")
        repo.seedTransaction(TransactionType.EXPENSE, 50.0, catId, null, 2000L)
        val existing = repo.observeAllTransactions().first().first()

        vm.loadForEdit(existing)
        advanceUntilIdle()
        var doneCalled = false
        vm.deleteCurrent(onDone = { doneCalled = true })
        advanceUntilIdle()
        assertTrue(repo.observeAllTransactions().first().isEmpty())
        assertTrue(doneCalled)
    }

    @Test
    fun `save during isSubmitting ignores duplicate submit`() = runTest(testDispatcher) {
        val catId = repo.seedExpenseCategory("午餐")
        vm.setCategory(catId)
        vm.setAmount("25.0")
        var doneCount = 0
        vm.save(onDone = { doneCount++ })
        assertTrue(vm.state.value.isSubmitting)
        vm.save(onDone = { doneCount++ })
        advanceUntilIdle()

        assertEquals(1, repo.observeAllTransactions().first().size)
        assertEquals(1, doneCount)
        assertTrue(!vm.state.value.isSubmitting)
    }

    @Test
    fun `save failure resets isSubmitting and keeps error`() = runTest(testDispatcher) {
        vm.setCategory(0L)
        vm.setAmount("25.0")
        vm.save(onDone = {})
        assertTrue(vm.state.value.isSubmitting)
        advanceUntilIdle()

        assertTrue(!vm.state.value.isSubmitting)
        assertEquals("分类 id 非法", vm.state.value.error)
    }

    @Test
    fun `delete during isSubmitting ignores duplicate submit`() = runTest(testDispatcher) {
        val catId = repo.seedExpenseCategory("c")
        repo.seedTransaction(TransactionType.EXPENSE, 50.0, catId, null, 2000L)
        val existing = repo.observeAllTransactions().first().first()
        vm.loadForEdit(existing)
        advanceUntilIdle()
        var doneCount = 0
        vm.deleteCurrent(onDone = { doneCount++ })
        assertTrue(vm.state.value.isSubmitting)
        vm.deleteCurrent(onDone = { doneCount++ })
        advanceUntilIdle()

        assertTrue(repo.observeAllTransactions().first().isEmpty())
        assertEquals(1, doneCount)
        assertTrue(!vm.state.value.isSubmitting)
    }

    @Test
    fun `delete failure resets isSubmitting and keeps error`() = runTest(testDispatcher) {
        val missingTransfer = Transaction(
            id = 999L,
            amount = 100L,
            type = TransactionType.TRANSFER_OUT,
            categoryId = -2L,
            date = 2000L,
        )
        vm.loadForEdit(missingTransfer)
        advanceUntilIdle()
        vm.deleteCurrent(onDone = {})
        assertTrue(vm.state.value.isSubmitting)
        advanceUntilIdle()

        assertTrue(!vm.state.value.isSubmitting)
        assertEquals("没找到这笔转账", vm.state.value.error)
    }
}
