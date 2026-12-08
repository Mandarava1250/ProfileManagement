package com.example.personalassistant.core.backup.importer

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.personalassistant.core.backup.crypto.BackupContainerReader
import com.example.personalassistant.core.backup.crypto.BackupEncryption
import com.example.personalassistant.core.backup.crypto.BackupKeySource
import com.example.personalassistant.core.backup.exporter.BackupExporter
import com.example.personalassistant.core.backup.files.BackupFilePaths
import com.example.personalassistant.core.backup.files.BackupFileRestorer
import com.example.personalassistant.core.backup.model.BackupError
import com.example.personalassistant.core.backup.model.BackupPayload
import com.example.personalassistant.core.backup.model.BackupPreview
import com.example.personalassistant.core.backup.model.BackupResult
import com.example.personalassistant.core.backup.model.ImportStrategy
import com.example.personalassistant.core.backup.model.TableDiff
import com.example.personalassistant.core.backup.validator.BackupValidator
import com.example.personalassistant.core.database.AppDatabase
import com.example.personalassistant.core.holiday.model.HolidayEntity
import com.example.personalassistant.core.holiday.model.HolidayType
import com.example.personalassistant.feature.finance.data.local.CategoryEntity
import com.example.personalassistant.feature.finance.data.local.RecurringExpenseEntity
import com.example.personalassistant.feature.finance.data.local.TransactionEntity
import com.example.personalassistant.feature.profile.data.CurrentAccountRepository
import com.example.personalassistant.feature.profile.data.local.UserProfileEntity
import com.example.personalassistant.feature.task.data.local.TagEntity
import com.example.personalassistant.feature.task.data.local.TaskEntity
import com.example.personalassistant.feature.task.data.local.TaskListEntity
import com.example.personalassistant.feature.task.data.local.TaskTagCrossRef
import com.example.personalassistant.feature.timetable.data.local.SemesterEntity
import com.example.personalassistant.feature.timetable.data.local.CourseEntity
import com.example.personalassistant.feature.timetable.data.local.CourseRecordEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Phase 9 A1：[BackupImporter] 的 instrumented 真跑回归
 *
 * 覆盖 JVM 单测（[com.example.personalassistant.core.backup.model.BackupLegacyCompatTest]）给不出的四条链：
 * 1. ZIP 字节 → [BackupValidator] → [com.example.personalassistant.core.backup.validator.ValidationBundle] → [BackupPayload] 解码
 * 2. [BackupPayload] → Room 21 张表原子事务写入（含 PRAGMA foreign_keys OFF/ON 切换）
 * 3. 整表替换：第二次导入会清掉旧行
 * 4. 旧备份兼容：user_profiles 为空 → 现有账户不清空（plan §0.3 P3 关键不变量）
 * 5. 随机字节（非 ZIP）→ [BackupError.INVALID_MANIFEST]（与生产路径同源）：
 *    注：`BackupImporter` 只在 [BackupValidator] **抛 IOException** 时才返回 INVALID_ZIP；
 *    `ZipInputStream` 对纯文本宽容（静默返回空 entries），所以「烂文本」实际走 INVALID_MANIFEST。
 *    这是已知行为，本测试钉住它；想验 INVALID_ZIP 路径得喂会触发 `ZipInputStream` 抛异常的二进制头。
 *
 * ## 为什么走 instrumented（不是 JVM + Fake）
 * `import` / `importWithPreview` 是 `suspend` 且直接依赖 `AppDatabase`；
 * JVM 没有真 Room（项目没引 Robolectric），整条事务写入链根本没机会跑。
 * 用 `Room.inMemoryDatabaseBuilder` 在 AVD 上建一份真库，与生产同 schema。
 *
 * ## 跑法
 * AVD 需 `pm_api34`（aosp_atd / x86_64 / API 34）已启动：
 *   adb devices 非空
 *   ./gradlew :app:connectedDebugAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.class=\
 *     com.example.personalassistant.core.backup.importer.BackupImporterTest
 *
 * ## 风格守则（与本仓库 androidTest 约定一致）
 * - 方法名一律 camelCase：DEX 035（minSdk 26）不允许方法名含空格（见 Phase 3 踩坑 15）
 * - runBlocking { } 末尾若返回非 Unit，**显式 : Unit** 兑住推断；JUnit4 会拒非 void 测试
 *   （见 [com.example.personalassistant.feature.profile.data.AvatarStorageImplTest] 顶部注释）
 */
@RunWith(AndroidJUnit4::class)
class BackupImporterTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    // 与生产 BackupModule 提供的 @BackupJson 行为完全一致：忽略未知键 / 宽松 / encodeDefaults
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    private lateinit var db: AppDatabase
    private lateinit var currentAccountRepo: FakeCurrentAccountRepository
    private lateinit var validator: BackupValidator
    private lateinit var importer: BackupImporter
    private lateinit var exporter: BackupExporter

    @Before
    fun setUp() {
        // in-memory DB：用现有 schema（v10）直接建，无需 migrations
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        currentAccountRepo = FakeCurrentAccountRepository(initialId = 1L)
        validator = BackupValidator(json)
        // 与生产 DI 注入同形：database + validator + currentAccountRepo + json
        // + containerReader（解密入口）+ fileRestorer（附件 / 头像落盘）
        importer = BackupImporter(
            database = db,
            validator = validator,
            currentAccountRepository = currentAccountRepo,
            json = json,
            // 本测试喂的是明文 ZIP —— 容器识别后原样透传，取不到密钥也走不到那一步。
            containerReader = BackupContainerReader(FakeBackupKeySource()),
            // 附件 / 头像的落盘目录（与生产一致：filesDir 下的两个子目录）
            fileRestorer = BackupFileRestorer(
                attachmentsDir = File(context.filesDir, BackupFilePaths.SUBDIR_ATTACHMENTS),
                avatarsDir = File(context.filesDir, BackupFilePaths.SUBDIR_AVATARS),
            ),
        )
        exporter = BackupExporter(json)
    }

    @After
    fun tearDown(): Unit = db.close()

    // ====== 1. happy path：单账户 + 1 条流水 全量恢复 ======

    @Test
    fun importHappyPathInsertsAllRowsIntoRoom(): Unit = runBlocking {
        val payload = samplePayload(
            accounts = listOf(UserProfileEntity(id = 1L, name = "默认账户")),
            categories = listOf(
                CategoryEntity(id = 1L, accountId = 1L, name = "餐饮", type = 0),
                CategoryEntity(id = 2L, accountId = 1L, name = "工资", type = 1),
            ),
            transactions = listOf(
                TransactionEntity(
                    id = 1L,
                    accountId = 1L,
                    // Phase 31 3.3：Entity 金额存**分** —— 25.0 元 = 2500 分
                    amount = 2500L,
                    type = 0,
                    categoryId = 1L,
                    date = 1_700_000_000_000L,
                    note = "午饭",
                ),
            ),
        )
        val bytes = exportToBytes(payload)

        val result = importer.import(ByteArrayInputStream(bytes))

        // ====== 1) BackupResult.Success，且 payload 内容回吐与送入一致 ======
        val success = result as BackupResult.Success
        assertEquals(1, success.value.userProfiles.size)
        assertEquals(2, success.value.categories.size)
        assertEquals(1, success.value.transactions.size)
        assertEquals("午饭", success.value.transactions[0].note)

        // ====== 2) DB 实际行数（这次写到的）======
        assertEquals(1, db.userProfileDao().getAll().size)
        assertEquals(2, db.financeDao().getAllCategories().size)
        assertEquals(1, db.financeDao().getAllTransactions().size)
        // 任务/课程/事件 等未在 payload 里的表，应仍为 0 行
        assertEquals(0, db.taskDao().getAllTasks().size)
        assertEquals(0, db.courseDao().getAllCourses().size)
        assertEquals(0, db.eventDao().getAllEvents().size)

        // ====== 3) 关键字段落库正确（避免「塞进去是塞了但值串了」）======
        val savedAcc = db.userProfileDao().getAll().first()
        assertEquals("默认账户", savedAcc.name)
        // Phase 31 3.3：金额是整数**分** —— Long 没有 delta 重载，直接比
        assertEquals(0L, savedAcc.initialBalance)
        val savedTxn = db.financeDao().getAllTransactions().first()
        assertEquals(2500L, savedTxn.amount)
        assertEquals(0, savedTxn.type)
    }

    // ====== 2. 整表替换：第二次导入会清掉旧数据 ======

    @Test
    fun importReplacesExistingDataOnSecondRun(): Unit = runBlocking {
        val first = samplePayload(
            accounts = listOf(UserProfileEntity(id = 1L, name = "默认账户")),
            categories = listOf(CategoryEntity(id = 1L, accountId = 1L, name = "餐饮", type = 0)),
            transactions = listOf(
                TransactionEntity(
                    id = 1L,
                    accountId = 1L,
                    // Phase 31 3.3：Entity 金额存**分** —— 10.0 元 = 1000 分
                    amount = 1000L,
                    type = 0,
                    categoryId = 1L,
                    date = 1_700_000_000_000L,
                ),
            ),
        )
        val second = samplePayload(
            accounts = listOf(
                UserProfileEntity(id = 1L, name = "默认账户"),
                UserProfileEntity(id = 2L, name = "副卡"),
            ),
            categories = listOf(
                CategoryEntity(id = 1L, accountId = 1L, name = "餐饮", type = 0),
                CategoryEntity(id = 2L, accountId = 1L, name = "工资", type = 1),
                CategoryEntity(id = 3L, accountId = 2L, name = "餐饮", type = 0),
            ),
            transactions = emptyList(),
        )

        // 第一次导入
        val r1 = importer.import(ByteArrayInputStream(exportToBytes(first)))
        assertTrue("第一次导入应成功", r1 is BackupResult.Success)
        assertEquals(1, db.financeDao().getAllTransactions().size)
        assertEquals(1, db.userProfileDao().getAll().size)

        // 第二次导入（不同账户集合 + 空 transactions）
        val r2 = importer.import(ByteArrayInputStream(exportToBytes(second)))
        assertTrue("第二次导入应成功", r2 is BackupResult.Success)

        // 第二次后：transactions 应被清空、accounts 应为 2 个、categories 应为 3
        assertEquals("transactions 应被清空", 0, db.financeDao().getAllTransactions().size)
        assertEquals("accounts 应被新集合替换", 2, db.userProfileDao().getAll().size)
        assertEquals("categories 应为 3 条", 3, db.financeDao().getAllCategories().size)

        // ====== 关键不变量：当前账户在重新导入后被 reconcile ======
        // 第二次导入后 user_profiles 全部替换（id=1 和 id=2），旧 id=1 还在 → 不会改 currentAccountId
        assertEquals("currentAccountId 应仍为 1（id=1 仍在）", 1L, currentAccountRepo.currentAccountId())
    }

    // ====== 3. 旧备份兼容：user_profiles 空 → 现有账户不清空 ======

    @Test
    fun importWithEmptyUserProfilesKeepsExistingAccounts(): Unit = runBlocking {
        // 预置一个默认账户
        db.userProfileDao().insert(UserProfileEntity(id = 1L, name = "默认账户"))

        // 旧备份（formatVersion=1，没有 user_profiles.json）—— userProfiles 留空
        val legacyPayload = samplePayload(
            accounts = emptyList(),
            categories = listOf(CategoryEntity(id = 1L, accountId = 1L, name = "餐饮", type = 0)),
            transactions = listOf(
                TransactionEntity(
                    id = 1L,
                    accountId = 1L,
                    // Phase 31 3.3：Entity 金额存**分** —— 5.0 元 = 500 分
                    amount = 500L,
                    type = 0,
                    categoryId = 1L,
                    date = 1_700_000_000_000L,
                ),
            ),
        )
        val r = importer.import(ByteArrayInputStream(exportToBytes(legacyPayload)))

        assertTrue("旧备份应能成功导入", r is BackupResult.Success)
        // ====== 关键不变量：旧备份不清空现有账户 ======
        val accs = db.userProfileDao().getAll()
        assertEquals("旧备份不应清空现有账户", 1, accs.size)
        assertEquals("默认账户名应保留", "默认账户", accs[0].name)
        // 流水 1 条成功（归到默认账户 id=1）
        assertEquals(1, db.financeDao().getAllTransactions().size)
    }

    // ====== 4. 随机字节（非 ZIP）→ INVALID_MANIFEST ======
    //
    // 实际返回 INVALID_MANIFEST 而非 INVALID_ZIP，原因是 `ZipInputStream` 对纯文本宽容：
    // 它找不到 ZIP header 就静默返回空 entries，让 validator 走到「manifest.json 不存在」分支。
    // 想验 INVALID_ZIP 路径得喂会触发 `ZipInputStream` 抛 IOException 的二进制头（不在本测试范围内）。
    // 见 [BackupValidator.validateAndExtract] 的 manifest 校验 + 顶部类注释第 5 条。
    @Test
    fun importWithGarbageBytesReturnsInvalidManifest(): Unit = runBlocking {
        val garbage = "this is definitely not a zip file".toByteArray(Charsets.UTF_8)
        val r = importer.import(ByteArrayInputStream(garbage))
        assertTrue("非 ZIP 字节应返回 Failure，实际=$r", r is BackupResult.Failure)
        assertEquals(BackupError.INVALID_MANIFEST, (r as BackupResult.Failure).error)
    }

    // ====== 5. Phase 30：成绩记录表（course_records）接入备份链路 ======

    /**
     * 备份里的成绩记录必须真的写回 Room，且外键指向存在的课程。
     *
     * 漏掉这一步 = 恢复备份后成绩历史整个清零（用户攒了一学期的绩点没了）。
     */
    @Test
    fun importWritesCourseRecordsIntoRoom(): Unit = runBlocking {
        val course = CourseEntity(
            id = 1L,
            name = "高等数学",
            dayOfWeek = 1,
            startTime = 480,
            endTime = 570,
            color = 0xFF112233.toInt(),
            semester = "2026 秋",
        )
        val record = CourseRecordEntity(
            id = 5L,
            courseId = 1L,
            semester = "2026 秋",
            score = 92.5,
            credit = 4.0,
            type = "FINAL",
            recordedAt = 1_700_000_000_000L,
            note = "期末",
        )
        val payload = BackupPayload(
            userProfiles = listOf(UserProfileEntity(id = 1L, name = "默认账户")),
            // ⚠️ courses.semester 有外键指向 semesters(name)。
            // 备份里必须**带着**学期行 —— 否则导入器插课程时外键失败，整个导入直接报错。
            semesters = listOf(
                SemesterEntity(
                    name = "2026 秋",
                    startDate = 1_700_000_000_000L,
                    endDate = 1_800_000_000_000L,
                    isCurrent = true,
                )
            ),
            courses = listOf(course),
            courseRecords = listOf(record),
        )

        val r = importer.import(ByteArrayInputStream(exportToBytes(payload)))
        assertTrue("导入应成功，实际=$r", r is BackupResult.Success)

        // ====== 1) 父行（课程）已落库 ======
        val courses = db.courseDao().getAllCourses()
        assertEquals("课程应写回 Room", 1, courses.size)
        assertEquals("高等数学", courses[0].name)

        // ====== 2) 成绩记录写回 Room ======
        val records = db.courseRecordDao().getAll()
        assertEquals("成绩记录应写回 Room", 1, records.size)
        assertEquals(5L, records[0].id)
        assertEquals(92.5, records[0].score, 0.0001)
        assertEquals(4.0, records[0].credit, 0.0001)
        assertEquals("FINAL", records[0].type)

        // ====== 3) 外键正确：courseId 指向**真实存在**的课程 ======
        val parent = db.courseDao().getById(records[0].courseId)
        assertNotNull("成绩的 courseId 必须指向存在的课程（否则是孤儿行）", parent)
        assertEquals("高等数学", parent!!.name)
    }

    /**
     * 导入前必须**无条件清空**成绩记录表。
     *
     * `courses` 在整表替换路径里是无条件整表替换的 —— 若留着旧成绩记录，
     * 残留的行会指向「id 相同但内容已换掉」的新课程：
     * 「高等数学 92 分」挂到「线性代数」上 = **静默错数据**
     * （加权平均分算错，而用户在界面上完全看不出哪里出错）。
     *
     * 另外：本事务开头关了外键检查（PRAGMA foreign_keys = OFF），
     * 所以 `ON DELETE CASCADE` 不会兜底 —— 必须显式清。
     */
    @Test
    fun importClearsOldCourseRecordsBeforeWriting(): Unit = runBlocking {
        // 预置：课程 id=1「旧课程」+ 一条旧成绩
        // ⚠️ 先插学期 —— courses.semester 有外键指向 semesters(name)，没有父行插不进去。
        db.semesterDao().insert(
            SemesterEntity(
                name = "2026 秋",
                startDate = 1_700_000_000_000L,
                endDate = 1_800_000_000_000L,
                isCurrent = true,
            )
        )
        db.courseDao().insert(
            CourseEntity(
                id = 1L,
                name = "旧课程",
                dayOfWeek = 1,
                startTime = 480,
                endTime = 570,
                color = 0xFF112233.toInt(),
                semester = "2026 秋",
            ),
        )
        db.courseRecordDao().insert(
            CourseRecordEntity(
                id = 99L,
                courseId = 1L,
                semester = "2026 秋",
                score = 55.0,
                credit = 2.0,
                type = "INITIAL",
                recordedAt = 1_600_000_000_000L,
            ),
        )
        assertEquals("前置条件：库里应有 1 条旧成绩", 1, db.courseRecordDao().getAll().size)

        // 导入一份新备份：同 id 的课程（内容换了）+ 新成绩
        val payload = BackupPayload(
            userProfiles = listOf(UserProfileEntity(id = 1L, name = "默认账户")),
            semesters = listOf(
                SemesterEntity(
                    name = "2026 秋",
                    startDate = 1_700_000_000_000L,
                    endDate = 1_800_000_000_000L,
                    isCurrent = true,
                )
            ),
            courses = listOf(
                CourseEntity(
                    id = 1L,
                    name = "线性代数",
                    dayOfWeek = 3,
                    startTime = 600,
                    endTime = 690,
                    color = 0xFF445566.toInt(),
                    semester = "2026 秋",
                ),
            ),
            courseRecords = listOf(
                CourseRecordEntity(
                    id = 7L,
                    courseId = 1L,
                    semester = "2026 秋",
                    score = 88.0,
                    credit = 3.0,
                    type = "FINAL",
                    recordedAt = 1_700_000_000_000L,
                ),
            ),
        )
        val r = importer.import(ByteArrayInputStream(exportToBytes(payload)))
        assertTrue("导入应成功，实际=$r", r is BackupResult.Success)

        // ====== 旧成绩不能残留（否则就挂到新内容的新课程上了）======
        val records = db.courseRecordDao().getAll()
        assertEquals("旧成绩应被清掉，只剩备份里的 1 条", 1, records.size)
        assertEquals("残留的应是备份里的那条成绩", 7L, records[0].id)
        assertEquals(88.0, records[0].score, 0.0001)
        // 旧行 id=99 必须已经不在（没被 REPLACE 保留下来）
        assertTrue("旧成绩 id=99 不应残留", records.none { it.id == 99L })
    }

    /**
     * Phase 30 记账改造：固定支出登记必须真的写回 Room。
     *
     * 漏掉这张表的后果：备份里明明有「房租 2000/月」，恢复后却一条都没有 ——
     * 而用户在恢复界面上看到的是「成功」，完全察觉不到。
     */
    @Test
    fun importWritesRecurringExpensesIntoRoom(): Unit = runBlocking {
        val payload = BackupPayload(
            userProfiles = listOf(UserProfileEntity(id = 1L, name = "默认账户")),
            categories = listOf(CategoryEntity(id = 1L, name = "房租", type = 1)),
            recurringExpenses = listOf(
                RecurringExpenseEntity(
                    id = 5L,
                    accountId = 1L,
                    categoryId = 1L,
                    name = "房租",
                    // Phase 31 3.3：Entity 金额存**分** —— 2000.0 元 = 200000 分
                    amount = 200000L,
                    dayOfMonth = 1,
                    enabled = true,
                    lastGeneratedYearMonth = "2026-10",
                    createdAt = 1_700_000_000_000L,
                    updatedAt = 1_700_000_000_000L,
                ),
            ),
        )

        val r = importer.import(ByteArrayInputStream(exportToBytes(payload)))
        assertTrue("导入应成功，实际=$r", r is BackupResult.Success)

        // ====== 1) 固定支出写回 Room ======
        val expenses = db.financeDao().getAllRecurringExpenses()
        assertEquals("固定支出应写回 Room", 1, expenses.size)
        assertEquals(5L, expenses[0].id)
        assertEquals(1L, expenses[0].accountId)
        assertEquals(1L, expenses[0].categoryId)
        assertEquals("房租", expenses[0].name)
        assertEquals(200000L, expenses[0].amount)
        assertEquals(1, expenses[0].dayOfMonth)
        assertEquals(true, expenses[0].enabled)
        // 水位线也要写回来：丢了它 → 恢复后同一个账期月会重复生成一笔
        assertEquals("2026-10", expenses[0].lastGeneratedYearMonth)
    }

    /**
     * 导入前必须**无条件清空**固定支出表。
     *
     * 与成绩记录同口径：留着旧行的话，残留的行会指向「id 相同但内容已换掉」的分类，
     * 用户看到的是「上个月的房租登记」却挂在「这个月的分类」上 —— 静默错数据。
     *
     * 另外：本事务开头关了外键检查（PRAGMA foreign_keys = OFF），
     * 所以 `ON DELETE RESTRICT` 不会兜底 —— 必须显式清。
     */
    @Test
    fun importClearsOldRecurringExpensesBeforeWriting(): Unit = runBlocking {
        // 预置：一条旧固定支出（挂在分类 1 上）
        db.userProfileDao().insert(UserProfileEntity(id = 1L, name = "默认账户"))
        db.financeDao().insertCategory(CategoryEntity(id = 1L, name = "旧分类", type = 1))
        db.financeDao().insertRecurringExpense(
            RecurringExpenseEntity(
                id = 99L,
                accountId = 1L,
                categoryId = 1L,
                name = "旧房租",
                // Phase 31 3.3：Entity 金额存**分** —— 1500.0 元 = 150000 分
                amount = 150000L,
                dayOfMonth = 5,
                enabled = true,
                createdAt = 1_600_000_000_000L,
                updatedAt = 1_600_000_000_000L,
            ),
        )
        assertEquals(
            "前置条件：库里应有 1 条旧固定支出",
            1,
            db.financeDao().getAllRecurringExpenses().size,
        )

        // 导入一份新备份：同 id 的分类（内容换了）+ 新固定支出
        val payload = BackupPayload(
            userProfiles = listOf(UserProfileEntity(id = 1L, name = "默认账户")),
            categories = listOf(CategoryEntity(id = 1L, name = "新分类", type = 1)),
            recurringExpenses = listOf(
                RecurringExpenseEntity(
                    id = 7L,
                    accountId = 1L,
                    categoryId = 1L,
                    name = "房租",
                    // Phase 31 3.3：Entity 金额存**分** —— 2000.0 元 = 200000 分
                    amount = 200000L,
                    dayOfMonth = 1,
                    enabled = true,
                    createdAt = 1_700_000_000_000L,
                    updatedAt = 1_700_000_000_000L,
                ),
            ),
        )
        val r = importer.import(ByteArrayInputStream(exportToBytes(payload)))
        assertTrue("导入应成功，实际=$r", r is BackupResult.Success)

        // ====== 旧固定支出不能残留 ======
        val expenses = db.financeDao().getAllRecurringExpenses()
        assertEquals("旧固定支出应被清掉，只剩备份里的 1 条", 1, expenses.size)
        assertEquals("残留的应是备份里的那条", 7L, expenses[0].id)
        assertEquals(200000L, expenses[0].amount)
        assertTrue("旧固定支出 id=99 不应残留", expenses.none { it.id == 99L })
    }

    // ====== 6. Phase 31：合并模式（importWithPreview）的写入语义 ======
    //
    // Phase 31 把 23 个 merge 函数收敛成 6 个策略，这里是**行为回归**：
    // 每种策略钉一条，防止重构把语义改歪 —— 尤其是「OVERWRITE 时 toAdd 到底插不插」，
    // 这种差异用户看不见，但数据会悄悄不对。

    /** 构造一份只含指定表的预览（没列出的表一律不动）。 */
    private fun previewOf(vararg diffs: TableDiff<*>): BackupPreview = BackupPreview(
        formatVersion = 1,
        sourceDbVersion = 1,
        createdAt = 1L,
        perTable = diffs.toList(),
    )

    /** 预置一个账户 + 一条分类（分类的 accountId 指向账户）。 */
    private suspend fun seedOneCategory() {
        db.userProfileDao().insert(UserProfileEntity(id = 1L, name = "默认账户"))
        db.financeDao().insertCategories(
            listOf(CategoryEntity(id = 1L, accountId = 1L, name = "旧餐饮", type = 0)),
        )
    }

    /** PrimaryKey 策略：OVERWRITE = 插 toAdd + 覆盖 toOverwrite。 */
    @Test
    fun importWithPreviewOverwriteUpdatesRowsAndInsertsToAdd(): Unit = runBlocking {
        seedOneCategory()

        val preview = previewOf(
            TableDiff(
                tableName = "categories",
                strategy = ImportStrategy.OVERWRITE,
                toAdd = listOf(CategoryEntity(id = 2L, accountId = 1L, name = "新餐饮", type = 0)),
                toOverwrite = listOf(CategoryEntity(id = 1L, accountId = 1L, name = "改过的餐饮", type = 0)),
            ),
        )

        val r = importer.importWithPreview(BackupPayload(), preview)
        assertTrue("合并导入应成功，实际=$r", r is BackupResult.Success)

        val cats = db.financeDao().getAllCategories().associateBy { it.id }
        assertEquals("被覆盖的行应改成备份里的值", "改过的餐饮", cats[1L]?.name)
        assertEquals("toAdd 也应插进来", "新餐饮", cats[2L]?.name)
    }

    /** ADD 策略：只插 toAdd，不动已有行。 */
    @Test
    fun importWithPreviewAddDoesNotTouchExistingRows(): Unit = runBlocking {
        seedOneCategory()

        val preview = previewOf(
            TableDiff(
                tableName = "categories",
                strategy = ImportStrategy.ADD,
                toAdd = listOf(CategoryEntity(id = 2L, accountId = 1L, name = "新餐饮", type = 0)),
                toOverwrite = listOf(CategoryEntity(id = 1L, accountId = 1L, name = "改过的餐饮", type = 0)),
            ),
        )

        importer.importWithPreview(BackupPayload(), preview)

        val cats = db.financeDao().getAllCategories().associateBy { it.id }
        assertEquals("ADD 不该覆盖旧行", "旧餐饮", cats[1L]?.name)
        assertEquals("ADD 该插 toAdd", "新餐饮", cats[2L]?.name)
    }

    /** SKIP 策略：这张表一个字都不写。 */
    @Test
    fun importWithPreviewSkipLeavesTableUntouched(): Unit = runBlocking {
        seedOneCategory()

        val preview = previewOf(
            TableDiff(
                tableName = "categories",
                strategy = ImportStrategy.SKIP,
                toAdd = listOf(CategoryEntity(id = 2L, accountId = 1L, name = "新餐饮", type = 0)),
                toOverwrite = listOf(CategoryEntity(id = 1L, accountId = 1L, name = "改过的餐饮", type = 0)),
            ),
        )

        importer.importWithPreview(BackupPayload(), preview)

        val cats = db.financeDao().getAllCategories()
        assertEquals("SKIP 的表不该有任何写入", 1, cats.size)
        assertEquals("旧餐饮", cats[0].name)
    }

    /**
     * PrimaryKeyOnly 策略：OVERWRITE 时**只**覆盖 toOverwrite，**不**重插 toAdd。
     *
     * （`task_lists` 用的就是这个策略 —— 清单表有 CASCADE 外键，绝不能「先删后插」。）
     */
    @Test
    fun importWithPreviewTaskListsOverwriteDoesNotReinsertToAdd(): Unit = runBlocking {
        db.taskListDao().insert(
            TaskListEntity(id = 1L, nameNormalized = "inbox", displayName = "收集箱", isSystem = true),
        )
        db.taskListDao().insert(
            TaskListEntity(id = 2L, nameNormalized = "gongzuo", displayName = "工作"),
        )

        val preview = previewOf(
            TableDiff(
                tableName = "task_lists",
                strategy = ImportStrategy.OVERWRITE,
                toAdd = listOf(TaskListEntity(id = 3L, nameNormalized = "xuexi", displayName = "学习")),
                toOverwrite = listOf(
                    TaskListEntity(id = 2L, nameNormalized = "gongzuo", displayName = "改名后的工作"),
                ),
            ),
        )

        importer.importWithPreview(BackupPayload(), preview)

        val lists = db.taskListDao().getAllTaskLists().associateBy { it.id }
        assertEquals("被覆盖的清单应改名", "改名后的工作", lists[2L]?.displayName)
        assertTrue("OVERWRITE 不该插 toAdd", lists[3L] == null)
        assertEquals("没被勾选的清单原样留着", "收集箱", lists[1L]?.displayName)
    }

    /** RebuildAfterDelete 策略：标签是 IGNORE 语义 → 先按 id 删旧行再插。 */
    @Test
    fun importWithPreviewTagsOverwriteRebuildsRows(): Unit = runBlocking {
        db.tagDao().insert(
            TagEntity(id = 1L, nameNormalized = "work", displayName = "Work", colorHex = 0L),
        )

        val preview = previewOf(
            TableDiff(
                tableName = "tags",
                strategy = ImportStrategy.OVERWRITE,
                toAdd = listOf(TagEntity(id = 2L, nameNormalized = "home", displayName = "Home", colorHex = 0L)),
                toOverwrite = listOf(
                    TagEntity(id = 1L, nameNormalized = "work", displayName = "改名后的 Work", colorHex = 0L),
                ),
            ),
        )

        importer.importWithPreview(BackupPayload(), preview)

        val tags = db.tagDao().getAllTags().associateBy { it.id }
        assertEquals("标签应被重建（先删后插）", "改名后的 Work", tags[1L]?.displayName)
        assertEquals("toAdd 也应插进来", "Home", tags[2L]?.displayName)
    }

    /** RebuildAfterClear 策略：节假日表只提供 clearAll() → OVERWRITE = 清空 + 重插全部。 */
    @Test
    fun importWithPreviewHolidaysOverwriteClearsTable(): Unit = runBlocking {
        db.holidayDao().insertAll(
            listOf(
                HolidayEntity(id = 1L, dateEpochDay = 100L, name = "旧的", type = HolidayType.HOLIDAY, year = 2026),
                HolidayEntity(id = 2L, dateEpochDay = 101L, name = "更旧的", type = HolidayType.HOLIDAY, year = 2026),
            ),
        )

        val preview = previewOf(
            TableDiff(
                tableName = "holidays",
                strategy = ImportStrategy.OVERWRITE,
                toAdd = listOf(
                    HolidayEntity(id = 3L, dateEpochDay = 102L, name = "新的", type = HolidayType.HOLIDAY, year = 2026),
                ),
                toOverwrite = listOf(
                    HolidayEntity(id = 4L, dateEpochDay = 103L, name = "覆盖的", type = HolidayType.HOLIDAY, year = 2026),
                ),
            ),
        )

        importer.importWithPreview(BackupPayload(), preview)

        val holidays = db.holidayDao().getAll()
        assertEquals("OVERWRITE 会整表重建，只剩备份里的两行", 2, holidays.size)
        assertEquals("新的", holidays.first { it.id == 3L }.name)
        assertEquals("覆盖的", holidays.first { it.id == 4L }.name)
    }

    /** Link 策略：关联行没有「覆盖」，两批一起 attach。 */
    @Test
    fun importWithPreviewCrossRefsAttachesBothBatches(): Unit = runBlocking {
        db.taskListDao().insert(
            TaskListEntity(id = 1L, nameNormalized = "inbox", displayName = "收集箱", isSystem = true),
        )
        val taskId = db.taskDao().insert(TaskEntity(title = "写周报"))
        val tagId = db.tagDao().insert(
            TagEntity(nameNormalized = "work", displayName = "Work", colorHex = 0L),
        )

        val preview = previewOf(
            TableDiff(
                tableName = "task_tag_cross_ref",
                strategy = ImportStrategy.OVERWRITE,
                toAdd = listOf(TaskTagCrossRef(taskId = taskId, tagId = tagId)),
                toOverwrite = emptyList(),
            ),
        )

        importer.importWithPreview(BackupPayload(), preview)

        val refs = db.taskTagDao().getAllCrossRefs()
        assertEquals("关联行应被 attach 上", 1, refs.size)
        assertEquals(taskId, refs[0].taskId)
        assertEquals(tagId, refs[0].tagId)
    }

    // ====== helpers ======

    private fun samplePayload(
        accounts: List<UserProfileEntity>,
        categories: List<CategoryEntity>,
        transactions: List<TransactionEntity>,
    ): BackupPayload = BackupPayload(
        userProfiles = accounts,
        categories = categories,
        transactions = transactions,
    )

    /** 用真 [BackupExporter] 把 payload 写成 ZIP 字节流 —— 与生产路径同源 */
    private fun exportToBytes(payload: BackupPayload): ByteArray {
        val out = ByteArrayOutputStream()
        val r = exporter.export(payload, out, BackupEncryption.Plaintext)
        assertTrue("exporter 应成功，实际=$r", r is BackupResult.Success)
        return out.toByteArray()
    }

    /**
     * 什么密钥都没有的假实现 —— 本测试只喂明文 ZIP，
     * 容器识别后原样透传，根本走不到取密钥那一步。
     */
    private class FakeBackupKeySource : BackupKeySource {
        override suspend fun currentPassphrase(): CharArray? = null
        override suspend fun deviceKey(): javax.crypto.SecretKey? = null
    }

    /**
     * 内存版 CurrentAccountRepository —— 仅记录当前 id + 暴露 Flow
     * 与生产 [com.example.personalassistant.feature.profile.data.CurrentAccountRepositoryImpl] 行为一致
     */
    private class FakeCurrentAccountRepository(initialId: Long) : CurrentAccountRepository {
        private val state = MutableStateFlow(initialId)
        override suspend fun currentAccountId(): Long = state.value
        override fun currentAccountIdFlow(): Flow<Long> = state.asStateFlow()
        override suspend fun setCurrentAccountId(accountId: Long) {
            state.value = accountId
        }
    }
}
