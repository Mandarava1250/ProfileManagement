package com.example.personalassistant.core.backup.importer

import androidx.room.withTransaction
import com.example.personalassistant.core.backup.crypto.BackupContainerReader
import com.example.personalassistant.core.backup.decode.BackupPayloadDecoder
import com.example.personalassistant.core.backup.files.BackupFileRestorer
import com.example.personalassistant.core.backup.model.BackupError
import com.example.personalassistant.core.backup.model.BackupPayload
import com.example.personalassistant.core.backup.model.BackupPreview
import com.example.personalassistant.core.backup.model.BackupResult
import com.example.personalassistant.core.backup.model.BackupTooLargeException
import com.example.personalassistant.core.backup.model.ImportStrategy
import com.example.personalassistant.core.backup.model.TableDiff
import com.example.personalassistant.core.backup.validator.BackupValidator
import com.example.personalassistant.core.backup.validator.ValidationBundle
import com.example.personalassistant.core.database.AppDatabase
import com.example.personalassistant.core.holiday.data.HolidayDao
import com.example.personalassistant.core.holiday.model.HolidayEntity
import com.example.personalassistant.feature.calendar.data.local.EventCategoryDao
import com.example.personalassistant.feature.calendar.data.local.EventCategoryEntity
import com.example.personalassistant.feature.calendar.data.local.EventDao
import com.example.personalassistant.feature.calendar.data.local.EventEntity
import com.example.personalassistant.feature.calendar.data.mapper.EventExDateMapper
import com.example.personalassistant.feature.finance.data.local.CategoryBudgetDao
import com.example.personalassistant.feature.finance.data.local.CategoryBudgetEntity
import com.example.personalassistant.feature.finance.data.local.RecurringExpenseEntity
import com.example.personalassistant.feature.finance.data.local.CategoryEntity
import com.example.personalassistant.feature.finance.data.local.CoinPoolEntity
import com.example.personalassistant.feature.finance.data.local.CoinPoolSettlementEntity
import com.example.personalassistant.feature.finance.data.local.DailyPoolEntity
import com.example.personalassistant.feature.finance.data.local.FinanceDao
import com.example.personalassistant.feature.finance.data.local.MonthlyBudgetEntity
import com.example.personalassistant.feature.finance.data.local.TransactionEntity
import com.example.personalassistant.feature.habit.data.local.HabitCheckInDao
import com.example.personalassistant.feature.habit.data.local.HabitCheckInEntity
import com.example.personalassistant.feature.habit.data.local.HabitDao
import com.example.personalassistant.feature.habit.data.local.HabitEntity
import com.example.personalassistant.feature.me.data.local.StudentProfileDao
import com.example.personalassistant.feature.me.data.local.StudentProfileEntity
import com.example.personalassistant.feature.task.data.local.TagDao
import com.example.personalassistant.feature.task.data.local.TagEntity
import com.example.personalassistant.feature.task.data.local.TaskCategoryDao
import com.example.personalassistant.feature.task.data.local.TaskCategoryEntity
import com.example.personalassistant.feature.task.data.local.TaskDao
import com.example.personalassistant.feature.task.data.local.TaskEntity
import com.example.personalassistant.feature.task.data.local.TaskListDao
import com.example.personalassistant.feature.task.data.local.TaskListEntity
import com.example.personalassistant.feature.task.data.local.TaskTagDao
import com.example.personalassistant.feature.task.data.local.TaskTagCrossRef
import com.example.personalassistant.feature.timetable.data.local.CourseDao
import com.example.personalassistant.feature.timetable.data.local.CourseEntity
import com.example.personalassistant.feature.timetable.data.local.CourseRecordDao
import com.example.personalassistant.feature.timetable.data.local.CourseRecordEntity
import com.example.personalassistant.feature.timetable.data.local.CourseSessionDao
import com.example.personalassistant.feature.timetable.data.local.CourseSessionEntity
import com.example.personalassistant.feature.timetable.data.local.CourseSessionExceptionDao
import com.example.personalassistant.feature.timetable.data.local.CourseSessionExceptionEntity
import com.example.personalassistant.feature.timetable.data.local.SemesterDao
import com.example.personalassistant.feature.timetable.data.local.SemesterEntity
import com.example.personalassistant.feature.profile.data.CurrentAccountRepository
import com.example.personalassistant.feature.profile.data.local.UserProfileDao
import com.example.personalassistant.feature.profile.data.local.UserProfileEntity
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 8 Sub-step 4：备份导入编排（ZIP 字节 → Room 事务写入）
 *
 * 整体流程：
 * 1. [BackupValidator.validateAndExtract] 校验 ZIP（manifest + checksum）
 * 2. 解码各表 JSON 字节为 [BackupPayload]
 * 3. 在 Room 事务里：
 *    - PRAGMA foreign_keys = OFF（避免顺序问题）
 *    - 按 manifest.DEFAULT_TABLES 顺序清理每张表
 *    - 按相同顺序插入新数据
 *    - PRAGMA foreign_keys = ON
 *    - 事务失败时整库回滚（withTransaction 自动处理）
 *
 * 关键不变量：
 * - 整个写入过程是原子的（要么全成功，要么全回滚）
 * - 外键依赖顺序（Phase 23 起 17 张表；批次 C/D 与 Phase 28 P2 后为 20 张表，
 *   Phase 30 接入 `course_records`、P6 接入 `course_session_exceptions` 后为当前 24 张表，
 *   与 BackupManifest.DEFAULT_TABLES 一致）：
 *   user_profiles → semesters → courses → course_sessions → course_records → tags
 *   → task_lists → tasks
 *   → task_tag_cross_ref → events → event_categories → categories → monthly_budgets
 *   → daily_pools → transactions → holidays → student_profile → habits → habit_checkins
 *   → coin_pools → coin_pool_settlements
 *
 * ## Phase 3：账户表与「当前账户」的一致性
 * - 新备份带 user_profiles.json → 整表替换，账户清单随备份走。
 * - 旧备份（formatVersion=1）没有这张表 → **不清空不覆盖**现有账户清单；
 *   旧备份的记账 JSON 缺 accountId 字段，靠 `@Serializable` 默认值全部落到 id=1，
 *   正好对应一定存在的默认账户（迁移 / DatabaseCallback 都保证了这点）。
 * - 导入成功后要校准 DataStore 里的当前账户 id：备份可能不含当前正在用的那个账户，
 *   不校准的话切到一个不存在的账户 = 记账页永远空白。
 *
 * ## Phase 8 Sub-step 4'（plan 8f'）：合并模式
 * - 新增入口 [importWithPreview]：接收已解码的 [BackupPayload] + [BackupPreview]，
 *   按每张表的 [ImportStrategy]（ADD / OVERWRITE / SKIP）合并写入 Room。
 *   任一行失败 → 全表回滚（withTransaction 原子保证）。
 * - 旧入口 [import] 保留不变：仍走整表替换逻辑，作为「快速替换」按钮的底层路径。
 *   两者互不影响，调用方按需选择。
 */
@Singleton
class BackupImporter @Inject constructor(
    private val database: AppDatabase,
    private val validator: BackupValidator,
    private val currentAccountRepository: CurrentAccountRepository,
    @com.example.personalassistant.core.backup.di.BackupJson
    private val json: Json,
    private val containerReader: BackupContainerReader,
    private val fileRestorer: BackupFileRestorer,
) : IBackupImporter {

    /**
     * 主入口：从输入流读取备份，校验后写入 Room
     *
     * ## Phase 30 P7.1：解密放在最前面
     * [containerReader] 负责「读文件 → 判断明文/密文 → 必要时解密 → 给出明文 ZIP 字节」。
     * - 明文老备份：字节**原样**通过，后面一个字都不改；
     * - 密文备份：先解密成明文 ZIP，再走原来那套校验 / 解码 / 写库。
     *
     * ⚠️ 解密**必须在 Room 事务外** —— 先在内存里把明文 ZIP 拿到手，
     * 后面才开事务写库。解密 + 写库放同一个事务里 = 整个加密包进 SQLite 事务，
     * 大文件直接把库卡死。
     *
     * ## Phase 31：**接管并关闭**传入的流
     *
     * 修复前**整条链没有一处 close**：
     * [BackupContainerReader.readPlainZip] 只 `readBytes()` 不关，
     * 这里也不关，调用方（[com.example.personalassistant.feature.settings.SettingsViewModel.importNow]）
     * 同样不关。
     *
     * 后果：每次恢复备份都漏一个文件描述符 + 一块 native 缓冲区。
     * 用户反复试几次「这个备份不行，换一个」→ FD 泄漏累积；
     * Android 的进程 FD 上限有限，泄漏多了会直接崩在别处（症状离现场很远，难查）。
     *
     * 所以这里用 `use` 接管所有权：**无论成功、失败还是抛异常，流都会被关闭**。
     * 调用方**不要**再自己 close（重复 close 无害，但说明所有权没理清）。
     */
    suspend fun import(inputStream: InputStream): BackupResult<BackupPayload> = inputStream.use { stream ->
        val plainZip = when (val result = containerReader.readPlainZip(stream)) {
            is BackupResult.Failure -> return@use result
            is BackupResult.Success -> result.value
        }
        val zipIn = ZipInputStream(ByteArrayInputStream(plainZip))
        val validation = try {
            validator.validateAndExtract(zipIn)
        } catch (e: BackupTooLargeException) {
            // Phase 2.8：体积超限要**单独**报，不能混进「ZIP 解析失败」——
            // 用户看到「文件损坏」只会反复重试一个根本重试不好的文件。
            return@use BackupResult.Failure(
                BackupError.BACKUP_TOO_LARGE,
                e.message ?: "备份内容过大，无法导入",
            )
        } catch (t: Throwable) {
            return@use BackupResult.Failure(
                BackupError.INVALID_ZIP,
                "ZIP 解析失败：${t.message ?: t::class.java.simpleName}",
            )
        }

        when (validation) {
            is BackupResult.Failure -> validation
            is BackupResult.Success -> importValidatedBundle(validation.value)
        }
    }

    private suspend fun importValidatedBundle(bundle: ValidationBundle): BackupResult<BackupPayload> {
        // ===== 解码各表 JSON 字节 =====
        //
        // Phase 30 P7.1：解码清单收拢到 [BackupPayloadDecoder] —— 整表替换与
        // 「预览后导入」两条路径共用同一份表清单（以前各自维护一份，
        // P6.1 加 course_session_exceptions 时漏改一处，预览路径静默丢表）。
        val decoded = try {
            // Phase 31 3.3：带上 manifest 的 formatVersion ——
            // 老备份（≤ 7）里金额的键名是 `amount`（单位：元），
            // 不做兼容改写的话，9 张表 14 列金额会**全部落 0**（静默错账）。
            BackupPayloadDecoder.decode(
                tableBytes = bundle.tableBytes,
                json = json,
                formatVersion = bundle.manifest.formatVersion,
            )
        } catch (t: Throwable) {
            return BackupResult.Failure(
                BackupError.SERIALIZATION_FAILED,
                "JSON 解析失败：${t.message ?: t::class.java.simpleName}",
            )
        }

        // ===== Phase 30 P7.2：附件 / 头像文件落盘 + 路径换算 =====
        //
        // 必须在**写库之前**做完：
        // 1. 文件先落进本机存储目录（`filesDir/attachments` / `filesDir/avatars`）；
        // 2. JSON 里的相对路径（`files/attachments/x.jpg`）换成本机绝对路径 ——
        //    **库里永远存绝对路径**，只有备份文件里用相对路径。
        //
        // 老备份（formatVersion ≤ 5）里的绝对路径**原样保留**（它本来就没带文件）。
        val payload = fileRestorer.restore(bundle.fileBytes, decoded)

        // Phase 16：三张新表（task_lists / event_categories / student_profile）在旧备份里
        // 根本没有这些条目。判据用「备份里有没有这张表」而不是「解出来有没有行」——
        // 后者分不清「备份带了但本来就是空表」（该清）与「备份根本没带」（不该清）。
        val hasTaskLists = bundle.tableBytes.containsKey("task_lists")
        val hasEventCategories = bundle.tableBytes.containsKey("event_categories")
        val hasStudentProfile = bundle.tableBytes.containsKey("student_profile")
        // Phase 23：习惯两张表同理 —— 旧备份没有这两个条目，
        // 无条件清空 = 把用户攒了很久的习惯与打卡历史删光，而备份里又没有数据可写回来。
        val hasHabits = bundle.tableBytes.containsKey("habits")
        val hasHabitCheckIns = bundle.tableBytes.containsKey("habit_checkins")
        // 批次 C：零钱池同理 —— 旧备份没有这个条目，
        // 无条件清空 = 把用户攒的零钱池余额删光，而备份里又没有数据可写回来。
        val hasCoinPools = bundle.tableBytes.containsKey("coin_pools")
        // 批次 D：结算流水同理 —— 旧备份没有这个条目，
        // 无条件清空 = 把用户攒的结算历史删光，而备份里又没有数据可写回来。
        val hasCoinPoolSettlements = bundle.tableBytes.containsKey("coin_pool_settlements")
        // Phase 34：任务分类表同理 —— 旧备份没有这个条目，
        // 无条件清空 = 把用户自建的分类删光，而备份里又没有数据可写回来。
        val hasTaskCategories = bundle.tableBytes.containsKey("task_categories")

        // ===== Room 事务批量写入 =====
        return try {
            database.withTransaction {
                // 关闭外键检查（避免插入顺序问题）
                database.openHelper.writableDatabase.execSQL("PRAGMA foreign_keys = OFF")

                try {
                    val taskDao: TaskDao = database.taskDao()
                    val taskListDao: TaskListDao = database.taskListDao()
                    val courseDao: CourseDao = database.courseDao()
                    // Phase 28 P2：课时表 DAO（course_sessions 是 courses 的子表）
                    val courseSessionDao: CourseSessionDao = database.courseSessionDao()
                    // Phase 30：成绩记录表 DAO（course_records 是 courses 的子表）
                    val courseRecordDao: CourseRecordDao = database.courseRecordDao()
                    // Phase 30 P6：课时例外表 DAO（course_session_exceptions 是 courses 的子表）
                    val courseSessionExceptionDao: CourseSessionExceptionDao =
                        database.courseSessionExceptionDao()
                    val semesterDao: SemesterDao = database.semesterDao()
                    val tagDao: TagDao = database.tagDao()
                    val taskTagDao: TaskTagDao = database.taskTagDao()
                    val eventDao: EventDao = database.eventDao()
                    val eventCategoryDao: EventCategoryDao = database.eventCategoryDao()
                    val financeDao: FinanceDao = database.financeDao()
                    val holidayDao: HolidayDao = database.holidayDao()
                    val userProfileDao: UserProfileDao = database.userProfileDao()
                    val studentProfileDao: StudentProfileDao = database.studentProfileDao()
                    // Phase 23：习惯两张表的 DAO（habit_checkins 的父表 habits 必须先清）
                    val habitDao: HabitDao = database.habitDao()
                    val habitCheckInDao: HabitCheckInDao = database.habitCheckInDao()

                    // ===== 清空所有表（按 manifest.DEFAULT_TABLES 反序）=====
                    //
                    // 每张表一次 `DELETE FROM <table>`。
                    // 原来是「先把整表读回内存，再逐行 delete」—— 10 万行流水就是
                    // 10 万次读 + 10 万次 DELETE。整表删除与「读回全表再逐行删」语义完全一致
                    // （都是把该表清空），但 IO 往返从 O(N) 降到 O(1)。
                    //
                    // 当前 24 张表，清空顺序 = DEFAULT_TABLES 的**反序**（先删子表、再删父表）。
                    // ⚠️ task_lists 排在 tasks 之后清 —— tasks.listId → task_lists.id 是 CASCADE，
                    //    反过来清会把清单下的任务一起带走。
                    // ⚠️ habits 排在 habit_checkins 之后清 —— habit_checkins.habitId → habits.id 是 CASCADE，
                    //    反过来清会把习惯下的打卡记录一起带走（虽然这里两张表都要清，
                    //    但顺序保持「子表先删」的一致性，将来任一张表单独清时不会踩坑）。
                    //
                    // Phase 16 的三张新表（task_lists / event_categories / student_profile）
                    // 只在**备份里确实带了这些表**时才整表替换：旧备份（formatVersion=1）
                    // 根本没有这些条目，无条件清空 = 把用户现有的清单 / 日历分类 / 档案删光，
                    // 而备份里又没有对应数据可写回来 = 纯数据丢失。
                    //
                    // Phase 23 的习惯两张表同理 —— 旧备份不带它们，就绝不能清空用户的习惯数据。
                    // 批次 C：零钱池（叶子表，先清；外键 CASCADE 也会兜底）
                    if (hasCoinPools) {
                        clearTable { financeDao.clearCoinPools() }
                    }
                    // 批次 D：零钱池结算流水（叶子表，先清；外键 CASCADE 也会兜底）
                    if (hasCoinPoolSettlements) {
                        clearTable { financeDao.clearCoinPoolSettlements() }
                    }
                    if (hasHabitCheckIns) {
                        clearTable { habitCheckInDao.clearAll() }
                    }
                    if (hasHabits) {
                        clearTable { habitDao.clearAll() }
                    }
                    if (hasStudentProfile) {
                        clearTable { studentProfileDao.clearAll() }
                    }
                    clearTable { holidayDao.clearAll() }
                    clearTable { financeDao.clearTransactions() }
                    clearTable { financeDao.clearDailyPools() }
                    clearTable { financeDao.clearMonthlyBudgets() }
                    // Phase 30 记账改造：分类预算是 `categories` 的子表 —— **先清子表、再清父表**
                    //
                    // ⚠️ 这里**无条件清**（与 course_sessions / course_records 同一口径）：
                    // `categories` 在下面是无条件整表替换的，若留着旧分类预算，
                    // 残留的行会指向已经不存在的分类（孤儿行），
                    // 甚至挂到 id 相同但内容已换掉的新分类上 —— 那是「静默错数据」。
                    //
                    // ⚠️ 另外注意：本事务开头关掉了外键检查（PRAGMA foreign_keys = OFF），
                    // 所以 `ON DELETE CASCADE` 不会兜底删掉这些子表行 —— 必须显式清。
                    clearTable { database.categoryBudgetDao().clearCategoryBudgets() }
                    // Phase 30 记账改造：固定支出同样是 `categories` 的子表 —— **无条件清**
                    // （理由同上：残留的行会指向已经不存在的分类，是「静默错数据」）
                    clearTable { financeDao.clearRecurringExpenses() }
                    clearTable { financeDao.clearCategories() }
                    if (hasEventCategories) {
                        clearTable { eventCategoryDao.clearAll() }
                    }
                    // Phase 31：事件排除日（EXDATE）—— `events` 的子表，**无条件清**。
                    //
                    // ⚠️ 为什么无条件清（与 category_budgets 同一口径）：
                    // `events` 在下面是无条件整表替换的，而本事务开头关掉了外键检查
                    //（PRAGMA foreign_keys = OFF）→ `ON DELETE CASCADE` 不会兜底删掉这些行。
                    // 留着旧的排除日 = 它们指向**已经被替换掉**的事件
                    //（甚至 id 相同、内容已换的新事件）—— 那是「静默错数据」：
                    // 读的时候排除日取「rrule ∪ 表」的并集，
                    // 于是「本来该发生的例会不发生了」。
                    //
                    // 排除日本身不随备份单独走 —— 它由 `events.rrule` 的 EXDATE 段携带
                    //（见 BackupFormatVersion v7 的说明），清空后由下面的
                    // syncEventExDates 按 rrule 回填 —— 这正是那段 KDoc 承诺的
                    // 「导入端解析后回填」。
                    clearTable { database.eventExDateDao().clearAll() }
                    clearTable { eventDao.clearAll() }
                    clearTable { taskTagDao.clearCrossRefs() }
                    clearTable { taskDao.clearTasks() }
                    // Phase 34：任务分类表 —— **有条件清**（旧备份不带它）
                    if (hasTaskCategories) {
                        clearTable { database.taskCategoryDao().clearCategories() }
                    }
                    if (hasTaskLists) {
                        clearTable { taskListDao.clearTaskLists() }
                    }
                    clearTable { tagDao.clearTags() }
                    // Phase 28 P2：课时表是 courses 的子表 —— 必须**先**清课时再清课程。
                    //
                    // ⚠️ 这里**无条件清**（不像 habits / coin_pools 那样「备份没带就不清」）：
                    // `courses` 在下面是无条件整表替换的，若留着旧课时表，
                    // 残留的课时会指向已经不存在的课程（孤儿行），
                    // 甚至挂到 id 相同但内容已换掉的新课程上 —— 那是「静默错数据」。
                    clearTable { courseSessionDao.clearAll() }
                    // Phase 30：成绩记录表同样是 courses 的子表 —— 同样**先**清成绩再清课程。
                    //
                    // ⚠️ 为什么**无条件清**（与 course_sessions 同一口径）：
                    // `courses` 在下面是无条件整表替换的，若留着旧成绩记录，
                    // 残留的行会指向已经不存在的课程（孤儿行），
                    // 甚至挂到 id 相同但内容已换掉的新课程上 ——
                    // 比如「高等数学 92 分」被挂到「线性代数」上，那是**静默错数据**：
                    // 加权平均分会算错，而用户完全看不出哪里出了错。
                    //
                    // ⚠️ 另外注意：本事务开头关掉了外键检查（PRAGMA foreign_keys = OFF），
                    // 所以 `ON DELETE CASCADE` 不会兜底删掉这些子表行 —— 必须显式清。
                    clearTable { courseRecordDao.clearAll() }
                    // Phase 30 P6：课时例外表同样是 courses 的子表 —— 同样**先**清例外再清课程。
                    //
                    // ⚠️ 为什么**无条件清**（与 course_sessions / course_records 同一口径）：
                    // `courses` 在下面是无条件整表替换的，若留着旧例外记录，
                    // 残留的行会指向已经不存在的课程（孤儿行），
                    // 甚至挂到 id 相同但内容已换掉的新课程上 ——「这周的课停课」挂到别的课上，
                    // 用户看到的课表就是错的，而且完全看不出哪里出了错。
                    //
                    // ⚠️ 走「无条件清」还有一层原因：本事务开头关掉了外键检查
                    //（PRAGMA foreign_keys = OFF），`ON DELETE CASCADE` 不会兜底删 —— 必须显式清。
                    clearTable { courseSessionExceptionDao.clearAll() }
                    clearTable { courseDao.clearAll() }
                    clearTable { semesterDao.clearAll() }
                    // 账户表只在备份里确实有内容时才清空（否则会把现有账户连默认账户一起删光）
                    if (payload.userProfiles.isNotEmpty()) {
                        clearTable { userProfileDao.clearAll() }
                    }

                    // ===== 按 manifest.DEFAULT_TABLES 顺序插入新数据 =====
                    //
                    // 每张表一次批量 INSERT（Room 生成的批量接口内部逐行 bind，
                    // 冲突策略与对应的单条方法逐字一致 → 落库结果与逐行插完全相同），
                    // 但省掉了 Kotlin 侧的 N 次往返与 N 次方法调用。
                    if (payload.userProfiles.isNotEmpty()) {
                        userProfileDao.insertAll(payload.userProfiles)
                    }
                    if (payload.semesters.isNotEmpty()) {
                        semesterDao.insertAll(payload.semesters)
                    }
                    if (payload.courses.isNotEmpty()) {
                        courseDao.insertAll(payload.courses)
                    }
                    // Phase 28 P2：课时表 —— courseId → courses.id，父行已就位
                    if (payload.courseSessions.isNotEmpty()) {
                        courseSessionDao.insertAll(payload.courseSessions)
                    }
                    // Phase 30：成绩记录表 —— courseId → courses.id，父行已就位
                    if (payload.courseRecords.isNotEmpty()) {
                        courseRecordDao.insertAll(payload.courseRecords)
                    }
                    // Phase 30 P6：课时例外表 —— courseId → courses.id，父行已就位
                    if (payload.courseSessionExceptions.isNotEmpty()) {
                        courseSessionExceptionDao.insertAll(payload.courseSessionExceptions)
                    }
                    // Phase 28 P2：回写 courses 表的三列镜像 = 该课的**第一个**课时。
                    //
                    // 为什么要重算：备份里的 courses 行可能带着「课程本体改过、但主时段没同步」
                    // 的三列（镜像与课时表不一致）。导入后以**课时表为准**重算镜像，
                    // 保证「courses.dayOfWeek/startTime/endTime == 第一个课时的对应值」这条不变量。
                    //
                    // 旧备份（formatVersion ≤ 2）没有课时表 → payload.courseSessions 为空 →
                    // 不做任何回写，courses 保持备份里带来的三列（那正是「唯一的上课时段」），
                    // 渲染层用镜像兜底出单课时，行为与改造前完全一致。
                    syncCourseMirrorColumns(courseDao, payload.courses, payload.courseSessions)
                    if (payload.tags.isNotEmpty()) {
                        tagDao.insertTags(payload.tags)
                    }
                    if (payload.taskLists.isNotEmpty()) {
                        taskListDao.insertTaskLists(payload.taskLists)
                    }
                    // Phase 34：任务分类表 —— 必须在 tasks 之前插（分类是 tasks.category 的语义来源）
                    if (payload.taskCategories.isNotEmpty()) {
                        database.taskCategoryDao().insertCategories(payload.taskCategories)
                    }
                    if (payload.tasks.isNotEmpty()) {
                        taskDao.insertTasks(payload.tasks)
                    }
                    if (payload.taskTagCrossRefs.isNotEmpty()) {
                        taskTagDao.attachAll(payload.taskTagCrossRefs)
                    }
                    if (payload.events.isNotEmpty()) {
                        eventDao.insertAll(payload.events)
                        // Phase 31：按 `events.rrule` 的 EXDATE 段回填排除日。
                        //
                        // 备份链路不带 `event_exdates` 表 —— 排除日靠 rrule 携带
                        //（BackupFormatVersion v7 的说明），所以这里解析后回填，
                        // 兑现那句承诺（以前只写了承诺、没写实现）。
                        syncEventExDates(payload.events)
                    }
                    if (payload.eventCategories.isNotEmpty()) {
                        eventCategoryDao.insertAll(payload.eventCategories)
                    }
                    if (payload.categories.isNotEmpty()) {
                        financeDao.insertCategories(payload.categories)
                    }
                    // Phase 30 记账改造：分类预算 —— categories 的子表，父行已就位
                    if (payload.categoryBudgets.isNotEmpty()) {
                        database.categoryBudgetDao().insertCategoryBudgets(payload.categoryBudgets)
                    }
                    // Phase 30 记账改造：固定支出 —— categories 的子表，父行已就位
                    if (payload.recurringExpenses.isNotEmpty()) {
                        financeDao.insertRecurringExpenses(payload.recurringExpenses)
                    }
                    if (payload.monthlyBudgets.isNotEmpty()) {
                        financeDao.insertMonthlyBudgets(payload.monthlyBudgets)
                    }
                    if (payload.dailyPools.isNotEmpty()) {
                        financeDao.insertDailyPools(payload.dailyPools)
                    }
                    if (payload.transactions.isNotEmpty()) {
                        financeDao.insertTransactions(payload.transactions)
                    }
                    if (payload.holidays.isNotEmpty()) {
                        holidayDao.insertAll(payload.holidays)
                    }
                    if (payload.studentProfile.isNotEmpty()) {
                        studentProfileDao.insertAll(payload.studentProfile)
                    }
                    // Phase 23：习惯本体 —— habit_checkins 的父表，必须先于打卡记录落库
                    if (payload.habits.isNotEmpty()) {
                        habitDao.insertAll(payload.habits)
                    }
                    // Phase 23：习惯打卡记录 —— habitId 指向 habits.id，父行已就位
                    if (payload.habitCheckIns.isNotEmpty()) {
                        habitCheckInDao.insertAll(payload.habitCheckIns)
                    }
                    // 批次 C：零钱池 —— accountId → user_profiles.id，父行已就位
                    if (payload.coinPools.isNotEmpty()) {
                        financeDao.insertCoinPools(payload.coinPools)
                    }
                    // 批次 D：零钱池结算流水 —— accountId → user_profiles.id，父行已就位
                    if (payload.coinPoolSettlements.isNotEmpty()) {
                        financeDao.insertCoinPoolSettlements(payload.coinPoolSettlements)
                    }
                } finally {
                    database.openHelper.writableDatabase.execSQL("PRAGMA foreign_keys = ON")
                }
            }
            // 事务成功后：当前账户若已不在库里（备份里没有它），切回第一个可用账户
            reconcileCurrentAccount()
            BackupResult.Success(payload)
        } catch (t: Throwable) {
            // withTransaction 已经在内部回滚
            BackupResult.Failure(
                BackupError.IMPORT_FAILED,
                "数据库写入失败：${t.message ?: t::class.java.simpleName}",
            )
        }
    }

    private inline fun clearTable(block: () -> Unit) = block()

    /**
     * Phase 31：把一批事件的排除日（EXDATE）按 `events.rrule` 同步进 `event_exdates` 表。
     *
     * **先清后插**（与 [com.example.personalassistant.feature.calendar.data.repository.CalendarRepositoryImpl]
     * 的 `saveEventExDates` 同一口径）：rrule 是这次导入带来的**新**版本，
     * 它没有的排除日就不该留下。
     *
     * ## 为什么备份要靠 rrule 携带
     *
     * `event_exdates` **不在**备份的表清单里 —— 排除日跟着 `events.rrule` 的
     * `EXDATE=` 段走（`BackupFormatVersion` v7 的说明写得很清楚：
     * 「备份里靠 rrule 字符串携带，导入端解析后回填」）。
     * 以前这句只是**承诺**，导入端从来没实现 → 表里留着导入前的孤儿行，
     * 而读的时候排除日取「rrule ∪ 表」的并集，
     * 于是孤儿行会**继续生效**：「本来该发生的例会不发生了」。
     *
     * 现在这条承诺兑现了：清空 + 按 rrule 回填。
     */
    private suspend fun syncEventExDates(events: List<EventEntity>) {
        val dao = database.eventExDateDao()
        for (event in events) {
            dao.deleteByEventId(event.id)
        }
        val rows = EventExDateMapper.fromRruleStrings(events)
        if (rows.isNotEmpty()) {
            dao.insertAll(rows)
        }
    }

    /**
     * Phase 28 P2：按导入的课时重算 `courses` 表的三列镜像
     *
     * `courses.dayOfWeek` / `startTime` / `endTime` 现在只是「主时段镜像（= 第一个课时）」。
     * 备份里的 courses 行可能与课时表不一致（课程本体改过但镜像没同步），
     * 导入后以**课时表为准**重算，保证这条不变量成立。
     *
     * - 没有课时的课程 → **不动**（保持备份带来的三列）
     *   旧备份（formatVersion ≤ 2）就是这种情况：课时表为空，那三列存的仍是
     *   「这门课唯一的上课时段」，渲染层用它兜底出单课时。
     * - 镜像已经一致 → 不写（省一次 UPDATE）
     */
    private suspend fun syncCourseMirrorColumns(
        courseDao: CourseDao,
        courses: List<CourseEntity>,
        sessions: List<CourseSessionEntity>,
    ) {
        if (sessions.isEmpty()) return
        val firstSessionByCourseId = sessions
            .groupBy { it.courseId }
            .mapValues { (_, list) -> list.minWithOrNull(compareBy({ it.sortOrder }, { it.id })) }
        courses.forEach { course ->
            val first = firstSessionByCourseId[course.id] ?: return@forEach
            val needsUpdate = course.dayOfWeek != first.dayOfWeek ||
                course.startTime != first.startTime ||
                course.endTime != first.endTime
            if (!needsUpdate) return@forEach
            courseDao.update(
                course.copy(
                    dayOfWeek = first.dayOfWeek,
                    startTime = first.startTime,
                    endTime = first.endTime,
                ),
            )
        }
    }

    /**
     * Phase 3：导入后校准「当前账户」偏好。
     *
     * DataStore 里的 currentAccountId 不在恢复出的账户清单时（典型场景：
     * 在 A 设备用账户 3 记账 → 备份 → 在 B 设备恢复，B 原本没有账户 3 之后又被覆盖），
     * 记账页会查一个不存在的账户而永远空白。这里回退到 id 最小的账户。
     *
     * 放在事务外：DataStore 不参与 Room 事务，回滚时不应误改偏好。
     */
    private suspend fun reconcileCurrentAccount() {
        val accounts = database.userProfileDao().getAll()
        if (accounts.isEmpty()) return  // 理论上不会发生（旧备份分支不清表），保底不动
        val current = currentAccountRepository.currentAccountId()
        if (accounts.none { it.id == current }) {
            currentAccountRepository.setCurrentAccountId(accounts.first().id)
        }
    }

    // ==================== Phase 8 Sub-step 4'（plan 8f'）：合并模式 ====================

    /**
     * 合并模式：按 [BackupPreview] 中每张表指定的 [ImportStrategy] 合并写入
     *
     * 与 [import] 的本质区别：
     * - [import] 走 `clearAll + insertAll` 整表替换（外键全 OFF）
     * - [importWithPreview] 走 per-table 策略（外键全 OFF，但依赖顺序仍按
     *   [BackupManifest.DEFAULT_TABLES]）
     *
     * 事务语义：**整体原子** —— 任一行写入失败 → 全部回滚。
     *
     * ## 各表策略语义
     * - [ImportStrategy.SKIP] 或 [TableDiff.skippedByForeignKey] == true → 跳过该表
     * - [ImportStrategy.ADD] → `insertAll(toAdd)`（同主键视为冲突 → 让 Room 抛 → 触发回滚）
     * - [ImportStrategy.OVERWRITE] → `insertAll(toAdd)` + `toOverwrite` 按主键 UPDATE
     *
     * ## 账户表（user_profiles）特例
     * `toOverwrite` 行若 id 与当前表撞车 → UPDATE（Room `@Update`）
     * `toAdd` 行 id = 0L 或撞车失败 → 走 INSERT（Room 自动分配新 id）
     *
     * ## reconcileCurrentAccount
     * 仅当 user_profiles 的策略非 SKIP 且实际写了至少一行才校准「当前账户」
     * （其它情况：现有账户清单没变，没必要动 DataStore）。
     */
    override suspend fun importWithPreview(
        payload: BackupPayload,
        preview: BackupPreview,
    ): BackupResult<BackupPayload> {
        val strategyByTable: Map<String, TableDiff<*>> = preview.perTable.associateBy { it.tableName }
        var userProfilesTouched = false

        return try {
            database.withTransaction {
                database.openHelper.writableDatabase.execSQL("PRAGMA foreign_keys = OFF")
                try {
                    val taskDao: TaskDao = database.taskDao()
                    val taskListDao: TaskListDao = database.taskListDao()
                    val courseDao: CourseDao = database.courseDao()
                    // Phase 28 P2：课时表 DAO（course_sessions 是 courses 的子表）
                    val courseSessionDao: CourseSessionDao = database.courseSessionDao()
                    // Phase 30：成绩记录表 DAO（course_records 是 courses 的子表）
                    val courseRecordDao: CourseRecordDao = database.courseRecordDao()
                    // Phase 30 P6：课时例外表 DAO（course_session_exceptions 是 courses 的子表）
                    val courseSessionExceptionDao: CourseSessionExceptionDao =
                        database.courseSessionExceptionDao()
                    val semesterDao: SemesterDao = database.semesterDao()
                    val tagDao: TagDao = database.tagDao()
                    val taskTagDao: TaskTagDao = database.taskTagDao()
                    val eventDao: EventDao = database.eventDao()
                    val eventCategoryDao: EventCategoryDao = database.eventCategoryDao()
                    val financeDao: FinanceDao = database.financeDao()
                    val holidayDao: HolidayDao = database.holidayDao()
                    val userProfileDao: UserProfileDao = database.userProfileDao()
                    val studentProfileDao: StudentProfileDao = database.studentProfileDao()
                    // Phase 23：习惯两张表的 DAO（habit_checkins 依赖 habits，写入顺序不能反）
                    val habitDao: HabitDao = database.habitDao()
                    val habitCheckInDao: HabitCheckInDao = database.habitCheckInDao()

                    // ===== user_profiles =====
                    strategyByTable["user_profiles"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeUserProfiles(userProfileDao, diff as TableDiff<UserProfileEntity>)
                            userProfilesTouched = true
                        }
                    }

                    // ===== semesters =====
                    strategyByTable["semesters"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeSemesters(semesterDao, diff as TableDiff<SemesterEntity>)
                        }
                    }

                    // ===== courses =====
                    strategyByTable["courses"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeCourses(courseDao, diff as TableDiff<CourseEntity>)
                        }
                    }

                    // ===== course_sessions =====（Phase 28 P2：courses 的子表，必须排在 courses 后）
                    strategyByTable["course_sessions"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeCourseSessions(
                                courseSessionDao,
                                diff as TableDiff<CourseSessionEntity>,
                            )
                        }
                    }

                    // ===== course_records =====（Phase 30：courses 的子表，必须排在 courses 后）
                    strategyByTable["course_records"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeCourseRecords(
                                courseRecordDao,
                                diff as TableDiff<CourseRecordEntity>,
                            )
                        }
                    }

                    // ===== course_session_exceptions =====（Phase 30 P6：courses 的子表）
                    strategyByTable["course_session_exceptions"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeCourseSessionExceptions(
                                courseSessionExceptionDao,
                                diff as TableDiff<CourseSessionExceptionEntity>,
                            )
                        }
                    }

                    // ===== tags =====
                    strategyByTable["tags"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeTags(tagDao, diff as TableDiff<TagEntity>)
                        }
                    }

                    // ===== task_lists =====（Phase 16：tasks.listId 的父表，必须排在 tasks 前）
                    strategyByTable["task_lists"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeTaskLists(taskListDao, diff as TableDiff<TaskListEntity>)
                        }
                    }

                    // ===== task_categories =====（Phase 34：tasks.category 的语义来源，必须排在 tasks 前）
                    //
                    // ⚠️ 这条路径**不能漏** —— 漏了的话「预览后导入」会静默丢掉整张分类表
                    //（与 `recurring_expenses` 当年漏掉的那次同一类问题）。
                    strategyByTable["task_categories"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeTaskCategories(
                                database.taskCategoryDao(),
                                diff as TableDiff<TaskCategoryEntity>,
                            )
                        }
                    }

                    // ===== tasks =====
                    strategyByTable["tasks"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeTasks(taskDao, diff as TableDiff<TaskEntity>)
                        }
                    }

                    // ===== task_tag_cross_ref =====
                    strategyByTable["task_tag_cross_ref"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeCrossRefs(taskTagDao, diff as TableDiff<TaskTagCrossRef>)
                        }
                    }

                    // ===== events =====
                    strategyByTable["events"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeEvents(eventDao, diff as TableDiff<EventEntity>)
                        }
                    }

                    // ===== event_categories =====（Phase 16：events.categoryId 的父表）
                    strategyByTable["event_categories"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeEventCategories(eventCategoryDao, diff as TableDiff<EventCategoryEntity>)
                        }
                    }

                    // ===== categories =====
                    strategyByTable["categories"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeCategories(financeDao, diff as TableDiff<CategoryEntity>)
                        }
                    }

                    // ===== category_budgets =====（Phase 30 记账改造：categories 的子表，必须排在 categories 后）
                    strategyByTable["category_budgets"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeCategoryBudgets(
                                database.categoryBudgetDao(),
                                diff as TableDiff<CategoryBudgetEntity>,
                            )
                        }
                    }

                    // ===== monthly_budgets =====
                    strategyByTable["monthly_budgets"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeMonthlyBudgets(financeDao, diff as TableDiff<MonthlyBudgetEntity>)
                        }
                    }

                    // ===== daily_pools =====
                    strategyByTable["daily_pools"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeDailyPools(financeDao, diff as TableDiff<DailyPoolEntity>)
                        }
                    }

                    // ===== coin_pools =====
                    strategyByTable["coin_pools"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeCoinPools(financeDao, diff as TableDiff<CoinPoolEntity>)
                        }
                    }

                    // ===== coin_pool_settlements =====
                    strategyByTable["coin_pool_settlements"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeCoinPoolSettlements(
                                financeDao,
                                diff as TableDiff<CoinPoolSettlementEntity>,
                            )
                        }
                    }

                    // ===== transactions =====
                    strategyByTable["transactions"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeTransactions(financeDao, diff as TableDiff<TransactionEntity>)
                        }
                    }

                    // ===== holidays =====
                    strategyByTable["holidays"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeHolidays(holidayDao, diff as TableDiff<HolidayEntity>)
                        }
                    }

                    // ===== student_profile =====（Phase 16：叶子表）
                    strategyByTable["student_profile"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeStudentProfile(studentProfileDao, diff as TableDiff<StudentProfileEntity>)
                        }
                    }

                    // ===== habits =====（Phase 23：habit_checkins 的父表，必须排在打卡记录前）
                    strategyByTable["habits"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeHabits(habitDao, diff as TableDiff<HabitEntity>)
                        }
                    }

                    // ===== habit_checkins =====（Phase 23：叶子表，最后写）
                    strategyByTable["habit_checkins"]?.let { diff ->
                        if (shouldWrite(diff)) {
                            mergeHabitCheckIns(habitCheckInDao, diff as TableDiff<HabitCheckInEntity>)
                        }
                    }
                } finally {
                    database.openHelper.writableDatabase.execSQL("PRAGMA foreign_keys = ON")
                }
            }
            if (userProfilesTouched) reconcileCurrentAccount()
            BackupResult.Success(payload)
        } catch (t: Throwable) {
            BackupResult.Failure(
                BackupError.IMPORT_FAILED,
                "数据库写入失败：${t.message ?: t::class.java.simpleName}",
            )
        }
    }

    /**
     * 该表是否要执行写入
     * - SKIP 策略 → 否
     * - skippedByForeignKey == true（被上游拖累） → 否
     * - 其他 → 是
     */
    private fun shouldWrite(diff: TableDiff<*>): Boolean {
        if (diff.skippedByForeignKey) return false
        if (diff.strategy == ImportStrategy.SKIP) return false
        return true
    }

    // ---------- 24 张表的合并写入（per-strategy） ----------

    /**
     * Phase 31：**合并策略** —— 一张表在 OVERWRITE 时「怎么把备份里的行写回库里」。
     *
     * ## 为什么抽成策略
     *
     * 以前 24 张表各写一份 `when (diff.strategy)`，彼此只差一两个动作。
     * 加第 25 张表时最容易漏抄某个分支 —— 而漏抄的后果是**静默的行为差异**
     * （比如「OVERWRITE 时 `toAdd` 到底插不插」），这种差异测试未必抓得到。
     *
     * 收敛成策略之后，新表 = 一行声明 + 挑一个已有语义，抄不错。
     *
     * ## 为什么是 sealed + object，而不是普通 enum
     *
     * 每个策略是**独立的类型**，才能给模板函数写**重载** ——
     * 每个重载只带这个策略真正用得到的写入原语，
     * 不会出现「传了一个用不到的 lambda」这种噪音。
     *
     * 策略集合是**封闭**的：加新策略必须在这里加一支，编译器会强制你处理。
     */
    private sealed interface MergeStrategy {

        /**
         * **主键覆盖**（最常见的一类，13 张表用它）。
         *
         * - ADD：批量插 `toAdd`
         * - OVERWRITE：批量插 `toAdd` + 逐行覆盖 `toOverwrite`
         *
         * 覆盖用 UPDATE 而不是 REPLACE：REPLACE = 删旧行 + 插新行，
         * 会触发子表外键的 CASCADE（删一门课连带删掉它的成绩 / 删一个习惯连带删掉它的打卡），
         * 那是「合并」不该有的副作用（用户完全可能把子表选成 SKIP）。
         */
        data object PrimaryKey : MergeStrategy

        /**
         * **只覆盖、不重插 `toAdd`**。
         *
         * 与 [PrimaryKey] 唯一的区别：OVERWRITE 分支**不写** `toAdd`。
         *
         * - ADD：批量插 `toAdd`
         * - OVERWRITE：只逐行覆盖 `toOverwrite`
         */
        data object PrimaryKeyOnly : MergeStrategy

        /**
         * **唯一键覆盖**。
         *
         * 整批插入由 DAO 层的 REPLACE / IGNORE 按唯一键兜底，
         * `toOverwrite` 也走批量插入（不逐行 UPDATE）。
         *
         * - ADD：批量插 `toAdd`
         * - OVERWRITE：批量插 `toAdd` + 批量插 `toOverwrite`
         */
        data object UniqueKey : MergeStrategy

        /**
         * **关联行并集**。
         *
         * 纯关联表（任务 ↔ 标签）没有「覆盖」这回事 ——
         * `toAdd + toOverwrite` 一起 attach。
         *
         * - ADD：批量 attach `toAdd`
         * - OVERWRITE：批量 attach `toAdd + toOverwrite`
         */
        data object Link : MergeStrategy

        /**
         * **重建（先按 id 删，后插）**。
         *
         * INSERT 是 IGNORE 语义（同名即重复）时，覆盖必须先删掉旧行才写得进去。
         *
         * - ADD：批量插 `toAdd`
         * - OVERWRITE：逐行按 id 删 `toOverwrite` → 批量插 `toAdd` → 批量插 `toOverwrite`
         */
        data object RebuildAfterDelete : MergeStrategy

        /**
         * **整表重建（先清空，后插全部）**。
         *
         * 表只提供 `clearAll()` 时用这个（清空 + 重插全部 ≡ 覆盖）。
         *
         * - ADD：批量插 `toAdd`
         * - OVERWRITE：整表清空 → 批量插 `toAdd + toOverwrite`
         */
        data object RebuildAfterClear : MergeStrategy
    }

    // ---------- 策略模板（每个策略一个重载） ----------

    /** 模板：[MergeStrategy.PrimaryKey] —— 插 `toAdd` + 逐行覆盖 `toOverwrite`。 */
    private suspend fun <E : Any> MergeStrategy.PrimaryKey.mergeTable(
        diff: TableDiff<E>,
        insertAll: suspend (List<E>) -> Unit,
        overwriteOne: suspend (E) -> Unit,
    ) {
        when (diff.strategy) {
            ImportStrategy.ADD -> insertAll(diff.toAdd)
            ImportStrategy.OVERWRITE -> {
                insertAll(diff.toAdd)
                for (row in diff.toOverwrite) overwriteOne(row)
            }
            ImportStrategy.SKIP -> Unit
        }
    }

    /** 模板：[MergeStrategy.PrimaryKeyOnly] —— 只逐行覆盖 `toOverwrite`，**不**重插 `toAdd`。 */
    private suspend fun <E : Any> MergeStrategy.PrimaryKeyOnly.mergeTable(
        diff: TableDiff<E>,
        insertAll: suspend (List<E>) -> Unit,
        overwriteOne: suspend (E) -> Unit,
    ) {
        when (diff.strategy) {
            ImportStrategy.ADD -> insertAll(diff.toAdd)
            ImportStrategy.OVERWRITE -> {
                for (row in diff.toOverwrite) overwriteOne(row)
            }
            ImportStrategy.SKIP -> Unit
        }
    }

    /** 模板：[MergeStrategy.UniqueKey] —— `toAdd` / `toOverwrite` 都走批量插入。 */
    private suspend fun <E : Any> MergeStrategy.UniqueKey.mergeTable(
        diff: TableDiff<E>,
        insertAll: suspend (List<E>) -> Unit,
    ) {
        when (diff.strategy) {
            ImportStrategy.ADD -> insertAll(diff.toAdd)
            ImportStrategy.OVERWRITE -> {
                insertAll(diff.toAdd)
                insertAll(diff.toOverwrite)
            }
            ImportStrategy.SKIP -> Unit
        }
    }

    /** 模板：[MergeStrategy.Link] —— 关联行并集：两批一起 attach。 */
    private suspend fun <E : Any> MergeStrategy.Link.mergeTable(
        diff: TableDiff<E>,
        insertAll: suspend (List<E>) -> Unit,
    ) {
        when (diff.strategy) {
            ImportStrategy.ADD -> insertAll(diff.toAdd)
            ImportStrategy.OVERWRITE -> insertAll(diff.toAdd + diff.toOverwrite)
            ImportStrategy.SKIP -> Unit
        }
    }

    /** 模板：[MergeStrategy.RebuildAfterDelete] —— 先按 id 删旧行，再插。 */
    private suspend fun <E : Any> MergeStrategy.RebuildAfterDelete.mergeTable(
        diff: TableDiff<E>,
        insertAll: suspend (List<E>) -> Unit,
        deleteById: suspend (E) -> Unit,
    ) {
        when (diff.strategy) {
            ImportStrategy.ADD -> insertAll(diff.toAdd)
            ImportStrategy.OVERWRITE -> {
                for (row in diff.toOverwrite) deleteById(row)
                insertAll(diff.toAdd)
                insertAll(diff.toOverwrite)
            }
            ImportStrategy.SKIP -> Unit
        }
    }

    /** 模板：[MergeStrategy.RebuildAfterClear] —— 整表清空后重插全部。 */
    private suspend fun <E : Any> MergeStrategy.RebuildAfterClear.mergeTable(
        diff: TableDiff<E>,
        insertAll: suspend (List<E>) -> Unit,
        clearAll: suspend () -> Unit,
    ) {
        when (diff.strategy) {
            ImportStrategy.ADD -> insertAll(diff.toAdd)
            ImportStrategy.OVERWRITE -> {
                clearAll()
                insertAll(diff.toAdd + diff.toOverwrite)
            }
            ImportStrategy.SKIP -> Unit
        }
    }

    private suspend fun mergeUserProfiles(
        dao: UserProfileDao,
        diff: TableDiff<UserProfileEntity>,
    ) = MergeStrategy.PrimaryKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertAll(it) },
        overwriteOne = { dao.update(it) },
    )

    private suspend fun mergeSemesters(
        dao: SemesterDao,
        diff: TableDiff<SemesterEntity>,
    ) = MergeStrategy.PrimaryKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertAll(it) },
        overwriteOne = { dao.update(it) },
    )

    private suspend fun mergeCourses(
        dao: CourseDao,
        diff: TableDiff<CourseEntity>,
    ) = MergeStrategy.PrimaryKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertAll(it) },
        overwriteOne = { dao.update(it) },
    )

    /**
     * Phase 28 P2：合并课时表（[MergeStrategy.PrimaryKey]）
     *
     * `insertAll` 是 REPLACE 语义：
     * - 主键 id 相同 → 原地覆盖（备份里 id 与库里一致时就是这个路径）
     * - `(courseId, sortOrder)` 唯一索引冲突 → REPLACE 删掉冲突行再插新行
     *   （用户在「删过一个课时又新增一个」之后会出现这种情况，结果仍是「一课一位置一行」✓）
     *
     * ⚠️ 合并模式**不清**课时表：这是「合并」而不是「替换」，
     * 用户没勾选覆盖的行要原样留着。
     *
     * Phase 31：覆盖用 `update`（UPDATE）而不是 `insertAll`（REPLACE）。
     *
     * REPLACE = 删旧行 + 插新行 → 触发 `course_sessions.courseId` 的 CASCADE，
     * 把这**门课下的成绩记录一起删掉**（用户会发现「导入后成绩全没了」）。
     * UPDATE 不删行 → 不触发任何级联。
     */
    private suspend fun mergeCourseSessions(
        dao: CourseSessionDao,
        diff: TableDiff<CourseSessionEntity>,
    ) = MergeStrategy.PrimaryKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertAll(it) },
        overwriteOne = { dao.update(it) },
    )

    /**
     * Phase 30：合并成绩记录表（[MergeStrategy.PrimaryKey]）
     *
     * `insertAll` 是 REPLACE 语义：
     * - 主键 id 相同 → 原地覆盖（备份里 id 与库里一致时就是这个路径）
     * - id 不同 → 插新行（备份里新增的成绩）
     *
     * ⚠️ 合并模式**不清**成绩表：这是「合并」而不是「替换」，
     * 用户没勾选覆盖的行要原样留着 —— 成绩历史是用户攒下来的，
     * 静默删掉比「多了一行重复成绩」更不可接受。
     *
     * Phase 31：覆盖用 `update`（UPDATE）而不是 `insertAll`（REPLACE）。
     *
     * REPLACE 会先删旧行 → 触发 `course_records.courseId → courses.id` 的 CASCADE，
     * 把这**门课下的其它数据一起带走**。UPDATE 不删行 → 安全。
     */
    private suspend fun mergeCourseRecords(
        dao: CourseRecordDao,
        diff: TableDiff<CourseRecordEntity>,
    ) = MergeStrategy.PrimaryKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertAll(it) },
        overwriteOne = { dao.update(it) },
    )

    /**
     * Phase 30 P6：合并课时例外表（[MergeStrategy.PrimaryKey]）
     *
     * 语义与 [mergeCourseRecords] 一致：
     * - `insertAll` 是 REPLACE 语义 —— 主键 id 相同 → 原地覆盖；id 不同 → 插新行
     * - 合并模式**不清**表：用户没勾选覆盖的行原样留着
     *
     * ⚠️ 例外表有 `(courseId, date)` 唯一索引，`insertAll` 的 REPLACE 冲突策略
     * 同样按这个唯一键兜底 —— 备份里同一门课同一天有多条时，后写的替换先写的。
     *
     * Phase 31：覆盖用 `update`（UPDATE）而不是 `insertAll`（REPLACE）。
     *
     * REPLACE 会先删旧行 → 触发 CASCADE；而且行 id 会变
     * （REPLACE 分配新 id），下游拿着旧 id 的引用就失效了。
     */
    private suspend fun mergeCourseSessionExceptions(
        dao: CourseSessionExceptionDao,
        diff: TableDiff<CourseSessionExceptionEntity>,
    ) = MergeStrategy.PrimaryKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertAll(it) },
        overwriteOne = { dao.update(it) },
    )

    /**
     * 合并标签表（[MergeStrategy.RebuildAfterDelete]）
     *
     * TagDao.insert 是 IGNORE 语义（同 normalized name 视为重复）；
     * OVERWRITE 需要“重建”，所以先按 id 删除旧行再插新行
     * （删除仍是逐行：标签数量很小，而批量删除要另开一个 IN 查询接口，收益不抵复杂度）
     */
    private suspend fun mergeTags(
        dao: TagDao,
        diff: TableDiff<TagEntity>,
    ) = MergeStrategy.RebuildAfterDelete.mergeTable(
        diff = diff,
        insertAll = { dao.insertTags(it) },
        deleteById = { dao.deleteById(it.id) },
    )

    /**
     * Phase 16：清单表合并写入（[MergeStrategy.PrimaryKeyOnly]）
     *
     * TaskListDao.insert 是 IGNORE 语义（同 normalized name 视为重复）。
     * OVERWRITE 走 `update` 而不是「先删后插」——
     * `tasks.listId → task_lists.id` 是 CASCADE，删清单会把清单下的任务一起带走，
     * 那是「合并」不该有的副作用（用户完全可能把 tasks 表选成 SKIP）。
     *
     * ⚠️ OVERWRITE 分支**不**重插 `toAdd`（与 [MergeStrategy.PrimaryKeyOnly] 的语义一致）。
     */
    private suspend fun mergeTaskLists(
        dao: TaskListDao,
        diff: TableDiff<TaskListEntity>,
    ) = MergeStrategy.PrimaryKeyOnly.mergeTable(
        diff = diff,
        insertAll = { dao.insertTaskLists(it) },
        overwriteOne = { dao.update(it) },
    )

    /** 合并任务表（[MergeStrategy.PrimaryKey]）。 */
    private suspend fun mergeTasks(
        dao: TaskDao,
        diff: TableDiff<TaskEntity>,
    ) = MergeStrategy.PrimaryKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertTasks(it) },
        overwriteOne = { dao.update(it) },
    )

    /** Phase 34：合并任务分类表（[MergeStrategy.PrimaryKey]）。 */
    private suspend fun mergeTaskCategories(
        dao: TaskCategoryDao,
        diff: TableDiff<TaskCategoryEntity>,
    ) = MergeStrategy.PrimaryKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertCategories(it) },
        overwriteOne = { dao.update(it) },
    )

    // Phase 16：`sub_tasks` 已整表并入 `tasks`（子项改由 `tasks.parentTaskId` 自引用表达），
    // 备份链路不再有独立的 mergeSubTasks。

    /**
     * 合并任务 ↔ 标签的关联行（[MergeStrategy.Link]）
     *
     * 纯关联表没有「覆盖」这回事 —— 两批一起 attach 即可。
     */
    private suspend fun mergeCrossRefs(
        dao: TaskTagDao,
        diff: TableDiff<TaskTagCrossRef>,
    ) = MergeStrategy.Link.mergeTable(
        diff = diff,
        insertAll = { dao.attachAll(it) },
    )

    /**
     * 合并日历事件表（[MergeStrategy.PrimaryKey]）。
     *
     * Phase 31：事件被写入之后，它的排除日（EXDATE）也要按 rrule 一起同步 ——
     * 否则「备份里带 EXDATE 的事件」在库里只有 rrule、没有 `event_exdates` 行，
     * 两份存储就不一致了（读的时候取并集，**行为**仍对，但表不再是权威存储）。
     *
     * ⚠️ 只同步**真正被写入**的那些行：ADD 只写 `toAdd`，
     * OVERWRITE 写 `toAdd + toOverwrite`，SKIP 一个都不写 ——
     * 跟 [MergeStrategy.PrimaryKey] 的语义逐字对齐。
     */
    private suspend fun mergeEvents(
        dao: EventDao,
        diff: TableDiff<EventEntity>,
    ) {
        MergeStrategy.PrimaryKey.mergeTable(
            diff = diff,
            insertAll = { dao.insertAll(it) },
            overwriteOne = { dao.update(it) },
        )
        val written = when (diff.strategy) {
            ImportStrategy.ADD -> diff.toAdd
            ImportStrategy.OVERWRITE -> diff.toAdd + diff.toOverwrite
            ImportStrategy.SKIP -> emptyList()
        }
        if (written.isNotEmpty()) {
            syncEventExDates(written)
        }
    }

    /**
     * Phase 16：日历事件分类合并写入（[MergeStrategy.PrimaryKeyOnly]）
     *
     * EventCategoryDao.insert 是 IGNORE 语义（与单条 insert 逐字一致）；
     * OVERWRITE 用 `update` 按主键覆盖，不做「删后重插」。
     *
     * ⚠️ OVERWRITE 分支**不**重插 `toAdd`（与 [MergeStrategy.PrimaryKeyOnly] 的语义一致）。
     */
    private suspend fun mergeEventCategories(
        dao: EventCategoryDao,
        diff: TableDiff<EventCategoryEntity>,
    ) = MergeStrategy.PrimaryKeyOnly.mergeTable(
        diff = diff,
        insertAll = { dao.insertAll(it) },
        overwriteOne = { dao.update(it) },
    )

    /** 合并记账分类表（[MergeStrategy.PrimaryKey]）。 */
    private suspend fun mergeCategories(
        dao: FinanceDao,
        diff: TableDiff<CategoryEntity>,
    ) = MergeStrategy.PrimaryKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertCategories(it) },
        overwriteOne = { dao.updateCategory(it) },
    )

    /**
     * 合并写入分类预算（Phase 30 记账改造）—— [MergeStrategy.PrimaryKey]
     *
     * ⚠️ 合并模式**不清**分类预算表：这是「合并」而不是「替换」，
     * 用户没勾选覆盖的行要原样留着 —— 分类额度是用户自己定的规划，
     * 静默删掉比「多了一行重复额度」更不可接受。
     *
     * （整表替换路径的 `import` 里则是**无条件清**的 —— 那里 `categories`
     * 本身就被无条件替换，留着旧的分类预算会挂到已经不存在的分类上。）
     */
    private suspend fun mergeCategoryBudgets(
        dao: CategoryBudgetDao,
        diff: TableDiff<CategoryBudgetEntity>,
    ) = MergeStrategy.PrimaryKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertCategoryBudgets(it) },
        overwriteOne = { dao.updateCategoryBudget(it) },
    )

    /** 合并月度预算表（[MergeStrategy.UniqueKey]）。 */
    private suspend fun mergeMonthlyBudgets(
        dao: FinanceDao,
        diff: TableDiff<MonthlyBudgetEntity>,
    ) = MergeStrategy.UniqueKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertMonthlyBudgets(it) },
    )

    /** 合并日预算池表（[MergeStrategy.UniqueKey]）。 */
    private suspend fun mergeDailyPools(
        dao: FinanceDao,
        diff: TableDiff<DailyPoolEntity>,
    ) = MergeStrategy.UniqueKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertDailyPools(it) },
    )

    /**
     * 批次 C：零钱池的合并写入（[MergeStrategy.UniqueKey]）
     *
     * ## 为什么按 accountId 而不是 id 判等（`BackupDiffCalculator` 那边也是这个口径）
     *
     * `coin_pools` 的 UNIQUE 是 `accountId`，业务主键也是 accountId（一账户一个池子）。
     * `id` 只是自增列，备份导入走 REPLACE 时**会变** ——
     * 用 id 判等会出现「备份里 id=5、库里 id=9，accountId 都是 1 →
     * diff 认为要新增一行 → REPLACE 撞 UNIQUE(accountId) → 把 id=9 那行顶掉」，
     * 结果碰巧是对的，但那是**碰巧**：diff 报告的「新增 1 行」与实际发生的
     * 「覆盖 1 行」对不上，预览界面会骗用户。
     *
     * 改成按 accountId 判等（照 `student_profile` 的先例）之后，
     * diff 说的「覆盖」就是真的覆盖。
     *
     * ## REPLACE 的副作用
     *
     * `insertCoinPools` 用 REPLACE：备份行的 id 与库里不同时，
     * REPLACE 会删掉冲突行（accountId 相同）并插入新行 → 结果仍是一账户一行 ✓，
     * 只是 `id` / `createdAt` 变成备份里的值 —— 这是「恢复备份」的预期语义。
     */
    private suspend fun mergeCoinPools(
        dao: FinanceDao,
        diff: TableDiff<CoinPoolEntity>,
    ) = MergeStrategy.UniqueKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertCoinPools(it) },
    )

    /**
     * 批次 D：合并零钱池结算流水（[MergeStrategy.UniqueKey]）
     *
     * ## 为什么按 (accountId, date) 判等
     *
     * `coin_pool_settlements` 的 UNIQUE 是 (accountId, date)，那才是业务主键；
     * `id` 只是自增列，备份导入 REPLACE 时会变。按 id 判等会让 diff 报告与实际写入对不上
     * （详见 `BackupDiffCalculator` 里同名的注释）。
     *
     * ## REPLACE 的副作用
     *
     * `insertCoinPoolSettlements` 用 REPLACE：备份行的 id 与库里不同时，
     * REPLACE 会删掉冲突行（accountId + date 相同）并插入新行
     * → 结果仍是「一账户一天一条」✓，只是 `id` / `createdAt` 变成备份里的值
     * —— 这是「恢复备份」的预期语义。
     */
    private suspend fun mergeCoinPoolSettlements(
        dao: FinanceDao,
        diff: TableDiff<CoinPoolSettlementEntity>,
    ) = MergeStrategy.UniqueKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertCoinPoolSettlements(it) },
    )

    /** 合并记账流水表（[MergeStrategy.PrimaryKey]）。 */
    private suspend fun mergeTransactions(
        dao: FinanceDao,
        diff: TableDiff<TransactionEntity>,
    ) = MergeStrategy.PrimaryKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertTransactions(it) },
        overwriteOne = { dao.updateTransaction(it) },
    )

    /**
     * 合并节假日表（[MergeStrategy.RebuildAfterClear]）
     *
     * HolidayDao 只提供 clearAll()（节假日表全表是冷数据，覆盖语义上
     * 清空重建与「逐行删 + 插」等价）。OVERWRITE 路径：清空后重插 all。
     */
    private suspend fun mergeHolidays(
        dao: HolidayDao,
        diff: TableDiff<HolidayEntity>,
    ) = MergeStrategy.RebuildAfterClear.mergeTable(
        diff = diff,
        insertAll = { dao.insertAll(it) },
        clearAll = { dao.clearAll() },
    )

    /**
     * Phase 16：「我」档案合并写入（[MergeStrategy.PrimaryKeyOnly]）
     *
     * StudentProfileDao 只提供 `upsert`（REPLACE 语义），没有 @Update 方法；
     * OVERWRITE 逐行 upsert 即可 —— REPLACE 就是「删旧行 + 插新行」，主键是 accountId。
     *
     * ⚠️ OVERWRITE 分支**不**重插 `toAdd`（与 [MergeStrategy.PrimaryKeyOnly] 的语义一致）。
     */
    private suspend fun mergeStudentProfile(
        dao: StudentProfileDao,
        diff: TableDiff<StudentProfileEntity>,
    ) = MergeStrategy.PrimaryKeyOnly.mergeTable(
        diff = diff,
        insertAll = { dao.insertAll(it) },
        overwriteOne = { dao.upsert(it) },
    )

    /**
     * Phase 23：习惯本体合并写入（[MergeStrategy.PrimaryKey]）
     *
     * HabitDao.insertAll 是 REPLACE 语义（与单条 insert 逐字一致）；
     * OVERWRITE 用 `update` 按主键覆盖 —— 不做「删后重插」，
     * 因为 `habit_checkins.habitId → habits.id` 是 CASCADE，
     * 删习惯会把打卡记录一起带走（那是「合并」不该有的副作用）。
     */
    private suspend fun mergeHabits(
        dao: HabitDao,
        diff: TableDiff<HabitEntity>,
    ) = MergeStrategy.PrimaryKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertAll(it) },
        overwriteOne = { dao.update(it) },
    )

    /**
     * Phase 23：习惯打卡记录合并写入（[MergeStrategy.PrimaryKey]）
     *
     * HabitCheckInDao.insertAll 是 IGNORE 语义（与单条 insert 逐字一致）：
     * `(habitId, date)` 唯一索引冲突时静默跳过 —— ADD 策略保持保守，不覆盖已有打卡。
     * OVERWRITE 走 `update` 按主键覆盖。
     */
    private suspend fun mergeHabitCheckIns(
        dao: HabitCheckInDao,
        diff: TableDiff<HabitCheckInEntity>,
    ) = MergeStrategy.PrimaryKey.mergeTable(
        diff = diff,
        insertAll = { dao.insertAll(it) },
        overwriteOne = { dao.update(it) },
    )
}
