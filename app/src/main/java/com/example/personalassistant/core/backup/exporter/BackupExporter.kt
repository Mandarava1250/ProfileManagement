package com.example.personalassistant.core.backup.exporter

import com.example.personalassistant.core.backup.crypto.BackupContainer
import com.example.personalassistant.core.backup.crypto.BackupCrypto
import com.example.personalassistant.core.backup.crypto.BackupEncryption
import com.example.personalassistant.core.backup.di.BackupJson
import com.example.personalassistant.core.backup.files.BackupFilePaths
import com.example.personalassistant.core.backup.files.BackupFilePayloadMapper
import com.example.personalassistant.core.backup.files.BackupFileStore
import com.example.personalassistant.core.backup.model.BackupChecksums
import com.example.personalassistant.core.backup.model.BackupError
import com.example.personalassistant.core.backup.model.BackupFormatVersion
import com.example.personalassistant.core.backup.model.BackupManifest
import com.example.personalassistant.core.backup.model.BackupPayload
import com.example.personalassistant.core.backup.model.BackupResult
import com.example.personalassistant.core.holiday.model.HolidayEntity
import com.example.personalassistant.feature.calendar.data.local.EventCategoryEntity
import com.example.personalassistant.feature.calendar.data.local.EventEntity
import com.example.personalassistant.feature.finance.data.local.CategoryBudgetEntity
import com.example.personalassistant.feature.finance.data.local.CategoryEntity
import com.example.personalassistant.feature.finance.data.local.CoinPoolEntity
import com.example.personalassistant.feature.finance.data.local.CoinPoolSettlementEntity
import com.example.personalassistant.feature.finance.data.local.DailyPoolEntity
import com.example.personalassistant.feature.finance.data.local.MonthlyBudgetEntity
import com.example.personalassistant.feature.finance.data.local.RecurringExpenseEntity
import com.example.personalassistant.feature.finance.data.local.TransactionEntity
import com.example.personalassistant.feature.habit.data.local.HabitCheckInEntity
import com.example.personalassistant.feature.habit.data.local.HabitEntity
import com.example.personalassistant.feature.me.data.local.StudentProfileEntity
import com.example.personalassistant.feature.task.data.local.TagEntity
import com.example.personalassistant.feature.task.data.local.TaskEntity
import com.example.personalassistant.feature.task.data.local.TaskListEntity
import com.example.personalassistant.feature.task.data.local.TaskTagCrossRef
import com.example.personalassistant.feature.timetable.data.local.CourseEntity
import com.example.personalassistant.feature.timetable.data.local.CourseRecordEntity
import com.example.personalassistant.feature.timetable.data.local.CourseSessionEntity
import com.example.personalassistant.feature.timetable.data.local.CourseSessionExceptionEntity
import com.example.personalassistant.feature.timetable.data.local.SemesterEntity
import com.example.personalassistant.feature.profile.data.local.UserProfileEntity
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 8 Sub-step 4：备份导出器（Payload -> ZIP）
 *
 * 把 [BackupPayload] 序列化为 JSON 写入 ZIP 压缩包，并写入 manifest / checksums。
 *
 * Phase 16：15 张表（原 13 张 - `sub_tasks` + `task_lists` + `event_categories` + `student_profile`）。
 * Phase 23：17 张表（+ `habits` + `habit_checkins`）。
 * 批次 C：18 张表（+ `coin_pools`）；批次 D：19 张表（+ `coin_pool_settlements`）。
 * Phase 28 P2：20 张表（+ `course_sessions`）。
 * Phase 30：21 张表（+ `course_records`）。
 * Phase 30 P6：24 张表（+ `course_session_exceptions`）—— 当前。
 *
 * ## Phase 30 P7.2：附件 / 头像也进备份
 * 除 24 张表的 JSON 外，ZIP 里还会多一棵 `files/` 子树（附件 / 头像文件本体），
 * 路径与 JSON 里存的**相对路径**一一对应（换算见
 * [com.example.personalassistant.core.backup.files.BackupFilePaths]）。
 *
 * 写出顺序与 [BackupManifest.DEFAULT_TABLES] 保持一致 —— 父表先写，导入侧读回来时顺序才对得上。
 */
@Singleton
class BackupExporter @Inject constructor(
    @BackupJson private val json: Json,
) {

    /**
     * 把 payload 写入 [outputStream]。
     *
     * @param encryption 这次备份要不要加密、用哪种方式。
     *   - [BackupEncryption.Plaintext]：直接写明文 ZIP（**老行为，一个字节都不变**）
     *   - [BackupEncryption.Passphrase]：口令派生密钥，ZIP 外面再包一层加密容器
     *   - [BackupEncryption.DeviceKey]：Keystore 设备密钥，同上
     *   - [BackupEncryption.Unavailable]：用户开了加密但这台设备拿不到密钥
     *     → **直接失败**，绝不退化成明文备份（用户以为加密了，实际是明文）
     */
    fun export(
        payload: BackupPayload,
        outputStream: OutputStream,
        encryption: BackupEncryption,
    ): BackupResult<Unit> {
        return try {
            when (encryption) {
                is BackupEncryption.Plaintext -> {
                    writeZip(payload, outputStream, encrypted = false, algorithm = null)
                }

                is BackupEncryption.Passphrase -> {
                    // 每次导出都用**全新**的盐与 nonce —— 复用会毁掉 GCM 的安全性
                    val salt = BackupCrypto.randomSalt()
                    val nonce = BackupCrypto.randomNonce()
                    val key = BackupCrypto.deriveKey(encryption.passphrase, salt)
                    val zipBytes = writeZipToBytes(payload, encrypted = true, algorithm = ALGORITHM_PASSPHRASE)
                    val container = BackupContainer.wrap(zipBytes, salt, BackupCrypto.KDF_ITERATIONS, nonce, key)
                    outputStream.use { it.write(container) }
                }

                is BackupEncryption.DeviceKey -> {
                    val zipBytes = writeZipToBytes(payload, encrypted = true, algorithm = ALGORITHM_DEVICE_KEY)
                    val container = BackupContainer.wrapWithDeviceKey(zipBytes, encryption.key)
                    outputStream.use { it.write(container) }
                }

                is BackupEncryption.Unavailable -> {
                    return BackupResult.Failure(
                        BackupError.EXPORT_FAILED,
                        "备份加密密钥不可用，已中止导出（不会退化成明文备份）",
                    )
                }
            }
            BackupResult.Success(Unit)
        } catch (t: Throwable) {
            BackupResult.Failure(
                error = BackupError.EXPORT_FAILED,
                message = t.message ?: "export failed: ${t::class.java.simpleName}",
            )
        }
    }

    /** 先把明文 ZIP 写进内存（加密需要整包 ZIP 才能包容器） */
    private fun writeZipToBytes(payload: BackupPayload, encrypted: Boolean, algorithm: String?): ByteArray {
        val buffer = java.io.ByteArrayOutputStream()
        writeZip(payload, buffer, encrypted, algorithm)
        return buffer.toByteArray()
    }

    /**
     * 写出明文 ZIP（`manifest.json` + `checksums.json` + `data` 目录下的各表 JSON
     * + `files` 目录下的附件 / 头像文件）。
     *
     * ZIP 内部结构（除新增的 `files/` 区段外）**一个字都没动** ——
     * 加密是在 ZIP 外面再包一层容器，所以明文老备份与解密后的备份走的是同一条读写路径。
     *
     * ## Phase 30 P7.2：附件 / 头像
     * - `transactions.attachmentUri` / `user_profiles.avatarUri` 在写进 JSON 前
     *   被换成**相对路径**（`files/attachments/x.jpg`）——
     *   绝对路径换台设备就全失效了，换算规则见 [BackupFilePaths]。
     * - 被引用的文件本体以同样的相对路径写进 ZIP 的 `files/` 区段。
     * - 文件**读不到**（已被清理 / 路径不认识）→ 不写文件条目，
     *   但 JSON 里的路径照旧换算 —— 导入后那条记录会指向一个不存在的文件，
     *   这是**如实反映**（文件确实没了），比悄悄换成 null 更好排查。
     */
    private fun writeZip(
        payload: BackupPayload,
        outputStream: OutputStream,
        encrypted: Boolean,
        algorithm: String?,
    ) {
        // Phase 30 P7.2：先把绝对路径换算成备份里的相对路径
        val relPayload = BackupFilePayloadMapper.toRelative(payload)
        ZipOutputStream(outputStream).use { zipOut ->
            val checksums = mutableMapOf<String, String>()

            // Phase 3：账户表最先写（记账 4 表的 accountId 指向它）
            writeUserProfiles(zipOut, relPayload.userProfiles, checksums)
            writeSemesters(zipOut, relPayload.semesters, checksums)
            writeCourses(zipOut, relPayload.courses, checksums)
            // Phase 28 P2：课时表 —— courseId → courses.id，必须在 courses 之后写
            writeCourseSessions(zipOut, relPayload.courseSessions, checksums)
            // Phase 30：成绩记录表 —— courseId → courses.id，同样必须在 courses 之后写
            writeCourseRecords(zipOut, relPayload.courseRecords, checksums)
            // Phase 30 P6：课时例外表 —— courseId → courses.id，同样必须在 courses 之后写
            writeCourseSessionExceptions(zipOut, relPayload.courseSessionExceptions, checksums)
            writeTags(zipOut, relPayload.tags, checksums)
            // Phase 16：清单表 —— tasks.listId 指向它，必须先写
            writeTaskLists(zipOut, relPayload.taskLists, checksums)
            writeTasks(zipOut, relPayload.tasks, checksums)
            writeTaskTagCrossRefs(zipOut, relPayload.taskTagCrossRefs, checksums)
            writeEvents(zipOut, relPayload.events, checksums)
            // Phase 16：日历事件分类 —— events.categoryId 指向它
            writeEventCategories(zipOut, relPayload.eventCategories, checksums)
            writeCategories(zipOut, relPayload.categories, checksums)
            // Phase 30 记账改造：分类预算表 —— categories 的子表，必须在 categories 之后写
            writeCategoryBudgets(zipOut, relPayload.categoryBudgets, checksums)
            // Phase 30 记账改造：固定支出表 —— categories 的子表，同样在 categories 之后写
            writeRecurringExpenses(zipOut, relPayload.recurringExpenses, checksums)
            writeMonthlyBudgets(zipOut, relPayload.monthlyBudgets, checksums)
            writeDailyPools(zipOut, relPayload.dailyPools, checksums)
            writeTransactions(zipOut, relPayload.transactions, checksums)
            writeHolidays(zipOut, relPayload.holidays, checksums)
            // Phase 16：「我」档案 —— 叶子表
            writeStudentProfile(zipOut, relPayload.studentProfile, checksums)
            // Phase 23：习惯本体 —— habit_checkins 的父表，必须先写
            writeHabits(zipOut, relPayload.habits, checksums)
            // Phase 23：习惯打卡记录 —— 叶子表，最后写
            writeHabitCheckIns(zipOut, relPayload.habitCheckIns, checksums)
            // 批次 C：零钱池 —— 叶子表，排最后
            writeCoinPools(zipOut, relPayload.coinPools, checksums)
            // 批次 D：零钱池日切结算流水 —— 叶子表，排最后
            writeCoinPoolSettlements(zipOut, relPayload.coinPoolSettlements, checksums)

            // Phase 30 P7.2：附件 / 头像文件（用**原始** payload 里的绝对路径去读文件）
            writeFiles(zipOut, payload)

            val manifest = BackupManifest(
                application = BackupFormatVersion.APPLICATION,
                formatVersion = BackupFormatVersion.FORMAT_VERSION,
                dbVersion = BackupFormatVersion.DB_VERSION,
                createdAt = System.currentTimeMillis(),
                tables = BackupManifest.DEFAULT_TABLES,
                // Phase 30 P7.1：写清楚这份备份有没有加密、用什么算法。
                // ⚠️ 这两个字段**不能**用来做明文/密文分流（解密前读不到 manifest），
                //    分流只认文件头魔数。它们只用于「解密之后告诉用户这份备份怎么加密的」。
                encrypted = encrypted,
                encryption = algorithm,
            )
            val manifestJson = json.encodeToString(BackupManifest.serializer(), manifest)
            zipOut.putNextEntry(ZipEntry(BackupFormatVersion.FILE_MANIFEST))
            zipOut.write(manifestJson.toByteArray(Charsets.UTF_8))
            zipOut.closeEntry()

            val checksumsWrapper = BackupChecksums(checksums)
            val checksumsJson = json.encodeToString(BackupChecksums.serializer(), checksumsWrapper)
            zipOut.putNextEntry(ZipEntry(BackupFormatVersion.FILE_CHECKSUMS))
            zipOut.write(checksumsJson.toByteArray(Charsets.UTF_8))
            zipOut.closeEntry()
        }
    }

    /**
     * Phase 30 P7.2：把被引用的附件 / 头像写进 ZIP 的 `files/` 区段。
     *
     * @param payload **原始** payload（里面还是绝对路径 —— 文件要按绝对路径去读）
     */
    private fun writeFiles(zipOut: ZipOutputStream, payload: BackupPayload) {
        // 相对路径 → 绝对 URI（同一路径可能被多行引用，用 LinkedHashSet 去重）
        val targets = LinkedHashMap<String, String>()
        payload.transactions.forEach { tx ->
            val uri = tx.attachmentUri ?: return@forEach
            val rel = BackupFilePaths.toRelativePath(uri) ?: return@forEach
            targets.putIfAbsent(rel, uri)
        }
        payload.userProfiles.forEach { profile ->
            val uri = profile.avatarUri ?: return@forEach
            val rel = BackupFilePaths.toRelativePath(uri) ?: return@forEach
            targets.putIfAbsent(rel, uri)
        }

        targets.forEach { (relPath, absoluteUri) ->
            val bytes = BackupFileStore.readBytes(absoluteUri) ?: return@forEach
            zipOut.putNextEntry(ZipEntry(relPath))
            zipOut.write(bytes)
            zipOut.closeEntry()
        }
    }

    // 24 张表分别 dispatch（用唯一方法名避免 JVM signature clash）
    private fun writeUserProfiles(zipOut: ZipOutputStream, data: List<UserProfileEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "user_profiles",
            json.encodeToString(ListSerializer(UserProfileEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    private fun writeSemesters(zipOut: ZipOutputStream, data: List<SemesterEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "semesters",
            json.encodeToString(ListSerializer(SemesterEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    private fun writeCourses(zipOut: ZipOutputStream, data: List<CourseEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "courses",
            json.encodeToString(ListSerializer(CourseEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    private fun writeTags(zipOut: ZipOutputStream, data: List<TagEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "tags",
            json.encodeToString(ListSerializer(TagEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    /**
     * Phase 28 P2：课时表（一门课的多个上课时段）
     *
     * 写出去的顺序必须与 [com.example.personalassistant.core.backup.model.BackupManifest.DEFAULT_TABLES]
     * 一致 —— `course_sessions` 排在 `courses` 之后（父表先写）。
     */
    private fun writeCourseSessions(
        zipOut: ZipOutputStream,
        data: List<CourseSessionEntity>,
        checksums: MutableMap<String, String>,
    ) =
        writeBytes(zipOut, "course_sessions",
            json.encodeToString(ListSerializer(CourseSessionEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    /**
     * Phase 30：成绩记录表（一门课的多次成绩）
     *
     * 写出去的顺序必须与 [com.example.personalassistant.core.backup.model.BackupManifest.DEFAULT_TABLES]
     * 一致 —— `course_records` 排在 `course_sessions` 之后、`courses` 之后（父表先写）。
     */
    private fun writeCourseRecords(
        zipOut: ZipOutputStream,
        data: List<CourseRecordEntity>,
        checksums: MutableMap<String, String>,
    ) =
        writeBytes(zipOut, "course_records",
            json.encodeToString(ListSerializer(CourseRecordEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    /** Phase 16：清单表（tasks.listId 的父表） */
    private fun writeTaskLists(zipOut: ZipOutputStream, data: List<TaskListEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "task_lists",
            json.encodeToString(ListSerializer(TaskListEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    private fun writeTasks(zipOut: ZipOutputStream, data: List<TaskEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "tasks",
            json.encodeToString(ListSerializer(TaskEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    private fun writeTaskTagCrossRefs(zipOut: ZipOutputStream, data: List<TaskTagCrossRef>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "task_tag_cross_ref",
            json.encodeToString(ListSerializer(TaskTagCrossRef.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    private fun writeEvents(zipOut: ZipOutputStream, data: List<EventEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "events",
            json.encodeToString(ListSerializer(EventEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    /** Phase 16：日历事件分类（events.categoryId 的父表） */
    private fun writeEventCategories(zipOut: ZipOutputStream, data: List<EventCategoryEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "event_categories",
            json.encodeToString(ListSerializer(EventCategoryEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    private fun writeCategories(zipOut: ZipOutputStream, data: List<CategoryEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "categories",
            json.encodeToString(ListSerializer(CategoryEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    /**
     * Phase 30 记账改造：分类预算表（`categories` 的子表）
     *
     * 写出去的顺序必须与 [com.example.personalassistant.core.backup.model.BackupManifest.DEFAULT_TABLES]
     * 一致 —— `category_budgets` 排在 `categories` 之后（父表先写）。
     */
    private fun writeCategoryBudgets(zipOut: ZipOutputStream, data: List<CategoryBudgetEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "category_budgets",
            json.encodeToString(ListSerializer(CategoryBudgetEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    /**
     * Phase 30 记账改造：固定支出表（`categories` 的子表）
     *
     * 写出去的顺序必须与 [com.example.personalassistant.core.backup.model.BackupManifest.DEFAULT_TABLES]
     * 一致 —— `recurring_expenses` 排在 `categories` 之后（父表先写）。
     */
    private fun writeRecurringExpenses(zipOut: ZipOutputStream, data: List<RecurringExpenseEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "recurring_expenses",
            json.encodeToString(ListSerializer(RecurringExpenseEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    private fun writeMonthlyBudgets(zipOut: ZipOutputStream, data: List<MonthlyBudgetEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "monthly_budgets",
            json.encodeToString(ListSerializer(MonthlyBudgetEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    private fun writeDailyPools(zipOut: ZipOutputStream, data: List<DailyPoolEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "daily_pools",
            json.encodeToString(ListSerializer(DailyPoolEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    private fun writeTransactions(zipOut: ZipOutputStream, data: List<TransactionEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "transactions",
            json.encodeToString(ListSerializer(TransactionEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    private fun writeHolidays(zipOut: ZipOutputStream, data: List<HolidayEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "holidays",
            json.encodeToString(ListSerializer(HolidayEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    /** Phase 16：「我」档案（一账户一行） */
    private fun writeStudentProfile(zipOut: ZipOutputStream, data: List<StudentProfileEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "student_profile",
            json.encodeToString(ListSerializer(StudentProfileEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    /** Phase 23：习惯本体（habit_checkins 的父表） */
    private fun writeHabits(zipOut: ZipOutputStream, data: List<HabitEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "habits",
            json.encodeToString(ListSerializer(HabitEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    /** Phase 23：习惯打卡记录 */
    private fun writeHabitCheckIns(zipOut: ZipOutputStream, data: List<HabitCheckInEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "habit_checkins",
            json.encodeToString(ListSerializer(HabitCheckInEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    /** 批次 C：零钱池（accountId → user_profiles.id） */
    private fun writeCoinPools(zipOut: ZipOutputStream, data: List<CoinPoolEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "coin_pools",
            json.encodeToString(ListSerializer(CoinPoolEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    /** 批次 D：零钱池日切结算流水（accountId → user_profiles.id） */
    /**
     * Phase 30 P6：课时例外表（调课 / 请假）
     *
     * 写出去的顺序必须与 [com.example.personalassistant.core.backup.model.BackupManifest.DEFAULT_TABLES]
     * 一致 —— `course_session_exceptions` 是 `courses` 的子表，父表先写。
     */
    private fun writeCourseSessionExceptions(
        zipOut: ZipOutputStream,
        data: List<CourseSessionExceptionEntity>,
        checksums: MutableMap<String, String>,
    ) =
        writeBytes(zipOut, "course_session_exceptions",
            json.encodeToString(ListSerializer(CourseSessionExceptionEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    private fun writeCoinPoolSettlements(zipOut: ZipOutputStream, data: List<CoinPoolSettlementEntity>, checksums: MutableMap<String, String>) =
        writeBytes(zipOut, "coin_pool_settlements",
            json.encodeToString(ListSerializer(CoinPoolSettlementEntity.serializer()), data).toByteArray(Charsets.UTF_8),
            checksums)

    private fun writeBytes(
        zipOut: ZipOutputStream,
        tableName: String,
        jsonBytes: ByteArray,
        checksums: MutableMap<String, String>,
    ) {
        zipOut.putNextEntry(ZipEntry("${BackupFormatVersion.DIR_DATA}/$tableName.json"))
        zipOut.write(jsonBytes)
        zipOut.closeEntry()
        checksums[tableName] = sha256Hex(jsonBytes)
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(separator = "") { "%02x".format(it) }
    }

    companion object {
        /** manifest 里记的加密算法描述：口令模式 */
        const val ALGORITHM_PASSPHRASE: String = "AES-256-GCM/PBKDF2-HmacSHA256"

        /** manifest 里记的加密算法描述：免口令模式（Keystore 设备密钥） */
        const val ALGORITHM_DEVICE_KEY: String = "AES-256-GCM/KeystoreKey"
    }
}
