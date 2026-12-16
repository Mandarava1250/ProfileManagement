package com.example.personalassistant.feature.settings.backup

import android.net.Uri
import com.example.personalassistant.core.backup.crypto.BackupContainerReader
import com.example.personalassistant.core.backup.crypto.BackupKeySource
import com.example.personalassistant.core.backup.diff.BackupDiffCalculator
import com.example.personalassistant.core.backup.files.BackupFileRestorer
import com.example.personalassistant.core.backup.model.BackupError
import com.example.personalassistant.core.backup.model.BackupPayload
import com.example.personalassistant.core.backup.model.ImportStrategy
import com.example.personalassistant.core.backup.model.TableDiff
import com.example.personalassistant.feature.finance.data.local.RecurringExpenseEntity
import com.example.personalassistant.feature.timetable.data.local.CourseRecordEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.InputStream

/**
 * Phase 10 10a-2：BackupPreviewViewModel JVM unit tests（6 例）
 *
 * 状态机：Idle → Loading → Ready → Importing → Imported；任意阶段失败 → Error
 *
 * ## Fake 策略
 * - [FakeBackupValidator]：实现 [com.example.personalassistant.core.backup.validator.IBackupValidator]
 *   （Phase 10 抽出），返回预设 Success/Failure
 * - [FakeBackupSnapshotProvider]：实现 [com.example.personalassistant.core.backup.snapshot.BackupSnapshotProvider]
 *   接口（Phase 9 A2 已抽出）
 * - [FakeBackupImporter]：实现 [com.example.personalassistant.core.backup.importer.IBackupImporter]
 *   （Phase 10 抽出），覆写 `importWithPreview`
 * - [BackupDiffCalculator]：用真实实例（无参、纯函数、无 Hilt 依赖 —— Phase 8 自评已注明）
 *
 * ## 协程调度
 * - `Dispatchers.setMain(UnconfinedTestDispatcher)`：拦截 viewModelScope.launch；
 *   UnconfinedTestDispatcher 立即同步执行协程，省去 advanceUntilIdle 也行。
 * - 但为了显式可控，仍调 `advanceUntilIdle()` 让所有任务跑完。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BackupPreviewViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val validator = FakeBackupValidator()
    private val snapshotProvider = FakeBackupSnapshotProvider()
    private val diffCalculator = BackupDiffCalculator()
    private val importer = FakeBackupImporter()

    /** Phase 30 P7.2：附件 / 头像落盘用的临时目录 */
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    @Before
    fun setUp() {
        // viewModelScope 默认走 Dispatchers.Main；测试里劫持到 testDispatcher 让协程同步跑
        Dispatchers.setMain(testDispatcher)
        // 探测：访问一次 Dispatchers.Main.immediate 看是否抛 NPE（诊断用）
        try {
            val probe = Dispatchers.Main.immediate
            println("DIAG: Dispatchers.Main.immediate = $probe, hash=${System.identityHashCode(probe)}")
        } catch (t: Throwable) {
            println("DIAG: Main.immediate threw ${t::class.simpleName}: ${t.message}")
        }
        // 默认 validator 返回空 bundle（保证 happy path 也能跑）
        validator.setSuccess()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun newVm(): BackupPreviewViewModel = BackupPreviewViewModel(
        validator = validator,
        snapshotProvider = snapshotProvider,
        diffCalculator = diffCalculator,
        importer = importer,
        json = json,
        // Phase 30 P7.1：解密入口。这里喂一个「什么密钥都没有」的假实现 ——
        // 本测试喂的是明文流（fakeStreamProvider 返回空字节），
        // 容器识别后原样透传，根本走不到取密钥那一步。
        containerReader = BackupContainerReader(FakeBackupKeySource()),
        // Phase 30 P7.2：附件 / 头像落盘 + 路径换算。
        // 本测试的 bundle 里没有文件区段 → 不会有任何写盘动作，
        // 给两个临时目录就够。
        fileRestorer = BackupFileRestorer(
            attachmentsDir = tempFolder.newFolder("attachments"),
            avatarsDir = tempFolder.newFolder("avatars"),
        ),
        // Phase 31：IO 调度器**注入**（生产代码不再把 PBKDF2 + 解压跑在主线程）。
        // 测试里传同一个 testDispatcher —— IO 与 Main 在同一个调度器上，
        // `advanceUntilIdle()` 依然能等它跑完（这正是 Phase 10 当年
        // 去掉 withContext(IO) 的根因：IO dispatcher 不在 testScheduler 控制下）。
        dispatcher = testDispatcher,
    )

    /** 一个始终返回空流的 lambda —— fakeStreamProvider 用 `_` 忽略参数，
     *  所以传 placeholderUri()（内部是 `null as Uri`）也不会触发 NPE。 */
    private val fakeStreamProvider: (Uri?) -> InputStream? = { _ -> ByteArrayInputStream(ByteArray(0)) }
    // 不要把 placeholderUri() 存到 val 字段 —— 字段访问会在调用 site 触发 Kotlin null check（与 Phase 4 trick 冲突）。
    // 直接在调用点用表达式 placeholderUri()，Kotlin 信任声明返回 Uri 类型，不生成 null check。

    // -----------------------------------------------------------------------
    // 1) 初始状态
    // -----------------------------------------------------------------------
    @Test
    fun `initial state is Idle`() = runTest(testDispatcher) {
        val vm = newVm()
        assertEquals(
            "新建 VM 应处于 Idle 状态",
            BackupPreviewViewModel.PreviewUiState.Idle,
            vm.state.value,
        )
    }

    // -----------------------------------------------------------------------
    // 2) load happy path: Idle → Loading → Ready
    // -----------------------------------------------------------------------
    @Test
    fun `load reaches Ready when validator returns Success`() = runTest(testDispatcher) {
        validator.setSuccess() // 空 bundle → 21 个空 TableDiff
        val vm = newVm()

        vm.load(uri = placeholderUri(), inputStreamProvider = fakeStreamProvider)
        advanceUntilIdle()

        val state = vm.state.value
        assertTrue(
            "load 完成后应处于 Ready，实际=$state",
            state is BackupPreviewViewModel.PreviewUiState.Ready,
        )
        val ready = state as BackupPreviewViewModel.PreviewUiState.Ready
        assertEquals(
            // Phase 23：加了 habits / habit_checkins 两张表，15 → 17；
            // 批次 C：加了 coin_pools 一张表，17 → 18；
            // 批次 D：加了 coin_pool_settlements 一张表，18 → 19；
            // Phase 28 P2：加了 course_sessions 一张表，19 → 20；
            // Phase 30：加了 course_records 一张表，20 → 21；
            // Phase 30 记账改造：加了 category_budgets 一张表，21 → 22；
            // 同批又加了 recurring_expenses（固定支出），22 → 23；
            // Phase 30 P6：加了 course_session_exceptions 一张表，23 → 24；
            // Phase 34：加了 task_categories 一张表，24 → 25
            "BackupPreview 应包含 25 张表的 perTable",
            25,
            ready.preview.perTable.size,
        )
        assertEquals(
            "每个 perTable 默认策略 = ADD",
            ImportStrategy.ADD,
            ready.preview.perTable.first().strategy,
        )
        assertEquals(
            "snapshot 应被调一次（load 阶段 2）",
            1,
            snapshotProvider.snapshotCallCount,
        )
        assertEquals(
            "validator 应被调一次（load 阶段 1）",
            1,
            validator.validateAndExtractCallCount,
        )
    }

    // -----------------------------------------------------------------------
    // 3) setStrategy 单表改：只动目标表，不动其它表
    // -----------------------------------------------------------------------
    @Test
    fun `setStrategy changes target table only`() = runTest(testDispatcher) {
        validator.setSuccess()
        val vm = newVm()
        vm.load(uri = placeholderUri(), inputStreamProvider = fakeStreamProvider)
        advanceUntilIdle()

        // 拿 ready 状态快照，便于比对改前 vs 改后
        val before = vm.state.value as BackupPreviewViewModel.PreviewUiState.Ready
        val targetTable = "tasks" // 普通表（无 FK SKIP）
        val originalStrategy = before.preview.perTable.first { it.tableName == targetTable }.strategy

        // 切到 OVERWRITE
        vm.setStrategy(targetTable, ImportStrategy.OVERWRITE)
        advanceUntilIdle()

        val after = vm.state.value as BackupPreviewViewModel.PreviewUiState.Ready
        val afterTarget = after.preview.perTable.first { it.tableName == targetTable }
        assertEquals(
            "目标表策略应改为 OVERWRITE",
            ImportStrategy.OVERWRITE,
            afterTarget.strategy,
        )
        // 其它表策略不变
        val otherTablesChanged = after.preview.perTable
            .filter { it.tableName != targetTable }
            .any { it.strategy != ImportStrategy.ADD }
        assertTrue(
            "非目标表策略不应被改变（仍全 ADD）",
            !otherTablesChanged,
        )
        assertTrue(
            "原策略应当是 ADD（否则用例自身假设错）",
            originalStrategy == ImportStrategy.ADD,
        )
    }

    // -----------------------------------------------------------------------
    // 3b) Phase 28 P6：courses ↔ course_sessions 绑定联动
    // -----------------------------------------------------------------------
    @Test
    fun `setStrategy on courses also switches course sessions`() = runTest(testDispatcher) {
        validator.setSuccess()
        val vm = newVm()
        vm.load(uri = placeholderUri(), inputStreamProvider = fakeStreamProvider)
        advanceUntilIdle()

        vm.setStrategy("courses", ImportStrategy.SKIP)
        advanceUntilIdle()

        val ready = vm.state.value as BackupPreviewViewModel.PreviewUiState.Ready
        val courses = ready.preview.perTable.first { it.tableName == "courses" }
        val sessions = ready.preview.perTable.first { it.tableName == "course_sessions" }
        assertEquals(
            "课程表策略应改为 SKIP",
            ImportStrategy.SKIP,
            courses.strategy,
        )
        assertEquals(
            "课时表要跟着课程一起切（只勾课程会让课时跟课程对不上）",
            ImportStrategy.SKIP,
            sessions.strategy,
        )
    }

    // -----------------------------------------------------------------------
    // 4) setAllStrategy 全表改
    // -----------------------------------------------------------------------
    @Test
    fun `setAllStrategy affects all tables`() = runTest(testDispatcher) {
        validator.setSuccess()
        val vm = newVm()
        vm.load(uri = placeholderUri(), inputStreamProvider = fakeStreamProvider)
        advanceUntilIdle()

        vm.setAllStrategy(ImportStrategy.SKIP)
        advanceUntilIdle()

        val ready = vm.state.value as BackupPreviewViewModel.PreviewUiState.Ready
        val allSkipped = ready.preview.perTable.all { it.strategy == ImportStrategy.SKIP }
        assertTrue(
            "setAllStrategy(SKIP) 应把所有表策略置为 SKIP",
            allSkipped,
        )
    }

    // -----------------------------------------------------------------------
    // 5) confirmImport 写库成功: Ready → Importing → Imported
    // -----------------------------------------------------------------------
    @Test
    fun `confirmImport reaches Imported when importer returns Success`() = runTest(testDispatcher) {
        validator.setSuccess()
        // importer 返回 totalRecordCount=N 的 payload
        importer.setSuccess(BackupPayload(userProfiles = emptyList())) // totalRecordCount = 0
        val vm = newVm()
        vm.load(uri = placeholderUri(), inputStreamProvider = fakeStreamProvider)
        advanceUntilIdle()

        assertTrue(
            "前置：应处于 Ready",
            vm.state.value is BackupPreviewViewModel.PreviewUiState.Ready,
        )

        vm.confirmImport()
        advanceUntilIdle()

        val state = vm.state.value
        assertTrue(
            "confirmImport 后应处于 Imported，实际=$state",
            state is BackupPreviewViewModel.PreviewUiState.Imported,
        )
        val imported = state as BackupPreviewViewModel.PreviewUiState.Imported
        assertEquals(
            "Imported.totalRecords 应来自 importer 返回 payload 的 totalRecordCount",
            0,
            imported.totalRecords,
        )
        assertEquals(
            "importer.importWithPreview 应被调一次",
            1,
            importer.importWithPreviewCallCount,
        )
        assertNotNull(
            "importer 应拿到 Ready 状态里的 payload 引用",
            importer.lastPayload,
        )
    }

    // -----------------------------------------------------------------------
    // 6) Error 路径：validator 返回 Failure(INVALID_ZIP) → VM 进 Error
    // -----------------------------------------------------------------------
    @Test
    fun `load fails with InvalidZip returns Error`() = runTest(testDispatcher) {
        validator.setFailure(BackupError.INVALID_ZIP, "fake invalid zip")
        val vm = newVm()

        vm.load(uri = placeholderUri(), inputStreamProvider = fakeStreamProvider)
        advanceUntilIdle()

        val state = vm.state.value
        assertTrue(
            "validator 失败时应处于 Error(INVALID_ZIP)，实际=$state",
            state is BackupPreviewViewModel.PreviewUiState.Error,
        )
        val err = state as BackupPreviewViewModel.PreviewUiState.Error
        assertEquals(BackupError.INVALID_ZIP, err.error)
        assertEquals(
            "Error.message 应来自 validator 的 Failure.message",
            "fake invalid zip",
            err.message,
        )
        // Error 路径不应触发 snapshot（snapshot 在阶段 2）
        assertEquals(
            "validator 失败时 snapshot 不应被调用",
            0,
            snapshotProvider.snapshotCallCount,
        )
        assertEquals(
            "validator 应被调一次",
            1,
            validator.validateAndExtractCallCount,
        )
    }

    // -----------------------------------------------------------------------
    // Phase 30：course_records 接入备份链路
    // -----------------------------------------------------------------------

    /**
     * Phase 30（防「零钱池坑」复现）：`decodePayload` 必须真的解出 `course_records` 的**内容**
     *
     * ## 为什么这条测试必须断言「内容」而不是「数量」
     *
     * [com.example.personalassistant.core.backup.model.BackupPayload.courseRecords]
     * 有 `= emptyList()` 默认值 —— 漏解这张表时**编译照过、运行时静默变成空列表**。
     * 后果：「恢复备份 → 预览后导入」这条路径会把备份里的成绩整个丢掉，
     * 而用户在预览屏上看到的也是「0 行」，根本不会察觉。
     *
     * 所以这里**不能**只断言 `perTable.size == 21`（那个数字由
     * [com.example.personalassistant.core.backup.diff.BackupDiffCalculator]
     * 恒定产出，与 payload 里有没有数据无关 —— 恒绿，测不出 bug）。
     * 必须喂**真的含内容**的 bundle，然后断言解出来的行数与字段值。
     */
    @Test
    fun `decodePayload 解出 course_records 的真实内容`() = runTest(testDispatcher) {
        val record = CourseRecordEntity(
            id = 42L,
            courseId = 7L,
            semester = "2026 秋",
            score = 88.5,
            credit = 3.0,
            type = "MIDTERM",
            recordedAt = 1_700_000_000_000L,
            note = "期中",
        )
        val recordBytes = json.encodeToString(
            ListSerializer(CourseRecordEntity.serializer()),
            listOf(record),
        ).toByteArray(Charsets.UTF_8)
        validator.setSuccess(mapOf("course_records" to recordBytes))

        val vm = newVm()
        vm.load(uri = placeholderUri(), inputStreamProvider = fakeStreamProvider)
        advanceUntilIdle()

        val state = vm.state.value
        assertTrue(
            "load 完成后应处于 Ready，实际=$state",
            state is BackupPreviewViewModel.PreviewUiState.Ready,
        )
        val ready = state as BackupPreviewViewModel.PreviewUiState.Ready

        // ===== 1) payload 里真的有这张表的内容（这才是核心断言）=====
        assertEquals(
            "decodePayload 必须解出 course_records 的 1 行（漏解 = 静默丢成绩）",
            1,
            ready.payload.courseRecords.size,
        )
        assertEquals(42L, ready.payload.courseRecords.single().id)
        assertEquals(7L, ready.payload.courseRecords.single().courseId)
        assertEquals(88.5, ready.payload.courseRecords.single().score, 0.0001)
        assertEquals(3.0, ready.payload.courseRecords.single().credit, 0.0001)
        assertEquals("MIDTERM", ready.payload.courseRecords.single().type)
        assertEquals("2026 秋", ready.payload.courseRecords.single().semester)

        // ===== 2) 预览里这张表也真的有 1 行（不是恒为 0 行）=====
        val diff = ready.preview.perTable.first { it.tableName == "course_records" } as TableDiff<CourseRecordEntity>
        assertEquals("预览里 course_records 应有 1 行新增", 1, diff.toAdd.size)
        assertEquals(42L, diff.toAdd.single().id)
    }

    /**
     * Phase 30 记账改造：固定支出表接入备份链路
     *
     * ## 为什么这条测试必须断言「内容」而不是「数量」
     *
     * [com.example.personalassistant.core.backup.model.BackupPayload.recurringExpenses]
     * 有 `= emptyList()` 默认值 —— 漏解这张表时**编译照过、运行时静默变成空列表**。
     * 后果：「恢复备份 → 预览后导入」这条路径会把备份里的固定支出登记整个丢掉，
     * 而用户在预览屏上看到的也是「0 行」，根本不会察觉。
     *
     * 所以这里喂**真的含内容**的 bundle，然后断言解出来的行数与字段值。
     */
    @Test
    fun `decodePayload 解出 recurring_expenses 的真实内容`() = runTest(testDispatcher) {
        val expense = RecurringExpenseEntity(
            id = 13L,
            accountId = 1L,
            categoryId = 7L,
            name = "房租",
            // Phase 31 3.3：Entity 金额存**分** —— 2000.0 元 = 200000 分
            amount = 200000L,
            dayOfMonth = 1,
            enabled = true,
            lastGeneratedYearMonth = "2026-10",
            createdAt = 1_700_000_000_000L,
            updatedAt = 1_700_000_000_000L,
        )
        val expenseBytes = json.encodeToString(
            ListSerializer(RecurringExpenseEntity.serializer()),
            listOf(expense),
        ).toByteArray(Charsets.UTF_8)
        validator.setSuccess(mapOf("recurring_expenses" to expenseBytes))

        val vm = newVm()
        vm.load(uri = placeholderUri(), inputStreamProvider = fakeStreamProvider)
        advanceUntilIdle()

        val state = vm.state.value
        assertTrue(
            "load 完成后应处于 Ready，实际=$state",
            state is BackupPreviewViewModel.PreviewUiState.Ready,
        )
        val ready = state as BackupPreviewViewModel.PreviewUiState.Ready

        // ===== 1) payload 里真的有这张表的内容（这才是核心断言）=====
        assertEquals(
            "decodePayload 必须解出 recurring_expenses 的 1 行（漏解 = 静默丢固定支出）",
            1,
            ready.payload.recurringExpenses.size,
        )
        assertEquals(13L, ready.payload.recurringExpenses.single().id)
        assertEquals(7L, ready.payload.recurringExpenses.single().categoryId)
        assertEquals("房租", ready.payload.recurringExpenses.single().name)
        assertEquals(200000L, ready.payload.recurringExpenses.single().amount)
        assertEquals(1, ready.payload.recurringExpenses.single().dayOfMonth)
        assertEquals(true, ready.payload.recurringExpenses.single().enabled)
        assertEquals("2026-10", ready.payload.recurringExpenses.single().lastGeneratedYearMonth)

        // ===== 2) 预览里这张表也真的有 1 行（不是恒为 0 行）=====
        val diff = ready.preview.perTable.first { it.tableName == "recurring_expenses" }
            as TableDiff<RecurringExpenseEntity>
        assertEquals("预览里 recurring_expenses 应有 1 行新增", 1, diff.toAdd.size)
        assertEquals(13L, diff.toAdd.single().id)
    }

    /**
     * Phase 30：`courses` 被 SKIP 时 `course_records` 自动跟着 SKIP
     *
     * `course_records.courseId → courses.id` 是真外键。
     * 若允许「课程不导入、成绩导入」，备份里的成绩会写到
     * 「当前库里同 id 但内容已换掉」的课程上 —— 静默错数据
     * （加权平均分算错，而用户看不出哪里错了）。
     *
     * 所以 `courses` / `course_sessions` / `course_records` 三张表的策略绑在一起动。
     */
    @Test
    fun `courses 被 SKIP 时 course_records 自动跟着 SKIP`() = runTest(testDispatcher) {
        validator.setSuccess()
        val vm = newVm()
        vm.load(uri = placeholderUri(), inputStreamProvider = fakeStreamProvider)
        advanceUntilIdle()

        vm.setStrategy("courses", ImportStrategy.SKIP)
        advanceUntilIdle()

        val ready = vm.state.value as BackupPreviewViewModel.PreviewUiState.Ready
        val strategyOf = { name: String ->
            ready.preview.perTable.first { it.tableName == name }.strategy
        }
        assertEquals("courses 应为 SKIP", ImportStrategy.SKIP, strategyOf("courses"))
        assertEquals(
            "上游 courses 被 SKIP 时 course_records 必须自动 SKIP（防静默挂错课）",
            ImportStrategy.SKIP,
            strategyOf("course_records"),
        )
        assertEquals(
            "既有联动不受影响：course_sessions 也要跟着 SKIP",
            ImportStrategy.SKIP,
            strategyOf("course_sessions"),
        )
    }

    /**
     * Phase 30：改 `course_records` 的策略时，课程与课时也跟着动（三张表绑在一起）
     */
    @Test
    fun `改 course_records 的策略时课程与课时也跟着动`() = runTest(testDispatcher) {
        validator.setSuccess()
        val vm = newVm()
        vm.load(uri = placeholderUri(), inputStreamProvider = fakeStreamProvider)
        advanceUntilIdle()

        vm.setStrategy("course_records", ImportStrategy.OVERWRITE)
        advanceUntilIdle()

        val ready = vm.state.value as BackupPreviewViewModel.PreviewUiState.Ready
        val strategyOf = { name: String ->
            ready.preview.perTable.first { it.tableName == name }.strategy
        }
        assertEquals(
            "course_records 应为 OVERWRITE",
            ImportStrategy.OVERWRITE,
            strategyOf("course_records"),
        )
        assertEquals(
            "courses 应跟着变（避免成绩换了但课没换）",
            ImportStrategy.OVERWRITE,
            strategyOf("courses"),
        )
        assertEquals(
            "course_sessions 应跟着变",
            ImportStrategy.OVERWRITE,
            strategyOf("course_sessions"),
        )
    }
}

/**
 * Phase 10 10a-3 验证：JVM stub 下：
 * - `Uri.EMPTY` 是 null（反射已确认）
 * - `android.net.Uri$StringUri` 反射找不到（stub 不生成内部类）
 * - `Uri.parse(...)` 拋 NPE（stub 里有 `Preconditions.checkNotNull(..., "parse(...) must not be null")`）
 * - `Uri.Builder.scheme()` 返回 null（stub 返 default value）
 * - Kotlin 对 [BackupPreviewViewModel.load] 的 [Uri] 参数编译期生成 null check，
 *   [nullAs] trick 只能绕过调用 site，绕不过 callee 函数体内的 [Intrinsics.checkNotNullParameter]。
 *
 * **决定**：把 VM 的 [BackupPreviewViewModel.load] 第一个参数改成 [Uri]?（plan 微调），
 * 测试里直接传 [null]，fakeStreamProvider 用 `_` 忽略参数即可。
 * 生产代码里 VM 不会真的解引用 `uri`（仅传给 lambda + 拼错误消息），
 * 改 nullable 对运行行为无影响（lambda 永远拿到非空 Uri.EMPTY fallback）。
 *
 * 同模式见 Phase 4 的 [com.example.personalassistant.feature.profile.data.placeholderUri]，
 * 那里的 useCase.invoke 不需要改（operator invoke + Kotlin 优化路径不一样）。
 */
private fun placeholderUri(): Uri = nullAs()

@Suppress("UNCHECKED_CAST")
private fun <T> nullAs(): T = null as T

/**
 * Phase 30 P7.1：假的密钥来源 —— 永远拿不到口令 / 设备密钥。
 *
 * 本测试喂的是明文流，容器识别后原样透传，用不到密钥；
 * 万一走到解密分支，也应该明确失败（而不是意外成功）。
 */
private class FakeBackupKeySource : BackupKeySource {
    override suspend fun currentPassphrase(): CharArray? = null
    override suspend fun deviceKey(): javax.crypto.SecretKey? = null
}
