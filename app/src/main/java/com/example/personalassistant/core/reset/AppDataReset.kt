package com.example.personalassistant.core.reset

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.room.RoomDatabase
import com.example.personalassistant.core.database.AppDatabase
import com.example.personalassistant.core.storage.AttachmentStore
import com.example.personalassistant.feature.task.data.preferences.TaskEditorStateStore
import com.example.personalassistant.navigation.MainRouteStore
import com.example.personalassistant.core.storage.AVATAR_SUBDIR
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 阶段 Phase 6：应用数据清除（设置页「清除全部数据」入口的实际执行者）。
 *
 * ## 范围（不可恢复，UI 层需 3 秒长按 + 二次确认）
 * 1. [Room] 业务表：25 张全部清空（[RoomDatabase.clearAllTables]，事务内）。
 *    ⚠️ 不会触发 [com.example.personalassistant.core.database.DatabaseCallback.onCreate]，
 *    因此**默认账户不会被重新 seed**（决策 1A：完全清空，不留默认行）。
 *    下次启动 FinanceTab 会显示空账户列表，由用户在设置页建账户。
 *    （v15 / Phase 16 起是 15 张：v13 的 16 张减去已废弃的 `sub_tasks`
 *    与 `sub_task_tag_cross_ref`，加上新建的 `task_lists`；
 *    Phase 30 加 `category_budgets` / `recurring_expenses` / `course_session_exceptions`，
 *    Phase 31 3.2 加 `event_exdates` —— Room v28 是 **25 张**。）
 * 2. [DataStore<Preferences>]：单一 Preferences 实例（"settings"）所有 key 一起清。
 *    含主题 / 当前账户 id / 通知询问 / 任务显示 / 备份 / 节假日等所有偏好。
 *    清完后 `currentAccountId` 回到默认 0（[com.example.personalassistant.feature.profile.data.local.AccountIds.DEFAULT_ACCOUNT_ID]）。
 * 3. [filesDir/attachments/]：调用 [AttachmentStore.deleteAllInDir]。
 *    附件是「数据库引用的私有数据」，删表后必须删盘，否则孤立文件吃空间。
 * 4. [filesDir/avatars/]：`AvatarStorage` 接口没有 `deleteAll`，但本类持有
 *    [Context]，按 [AVATAR_SUBDIR] 路径整目录 `deleteRecursively()` 后重建。
 *    头像路径**不写入数据库**清空后的 `user_profiles`，故删盘安全。
 *
 * ## 不做的事（明确边界）
 * - **不**清 SAF 备份目录里的导出 zip：那是用户主动存到外部的，不归 App 管。
 * - **不**碰 `cacheDir`（图片缓存由系统在低空间时自动回收）。
 * - **不**重置 `APP_DATABASE_VERSION` / 写 Migration：`clearAllTables` 只清行，不动 schema。
 *
 * ## 调度与闹钟
 * WorkManager 的 Work 由系统级 WorkManager.cancelAllWork() 一并清，本类不单独处理；
 * AlarmManager 上的精确闹钟（任务/事件）靠 [BootReceiver] 下次开机按空表重建，
 * 本类清完后建议 UI 提示用户「重启一次 App」，避免残留闹钟弹通知。
 * `BackupWorkerScheduler` / `HolidayReminderScheduler` / `DailyPoolRefreshScheduler`
 * 各自的 cancel 由上层 [com.example.personalassistant.core.reset.ResetRepositoryImpl] 调用，
 * 不在本类里 —— 本类只负责「数据层」，调度层是另一回事。
 */
@Singleton
class AppDataReset @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: AppDatabase,
    private val dataStore: DataStore<Preferences>,
    private val attachmentStore: AttachmentStore,
    private val taskEditorStateStore: TaskEditorStateStore,
) : DataResetExecutor {

    /**
     * 同步清除全部数据。
     *
     * 实现要点：
     * - Room 清表必须在 IO 线程 → 本方法挂起，调用方负责切线程。
     * - DataStore.edit 是事务性写入，安全。
     * - 文件 IO 顺序：先清数据库（事务内）→ 再清盘（否则删盘后数据库还引用旧 URI，
     *   后续读头像/附件会 404，且事务回滚也救不了）。
     * - 单步失败会让后续步骤照常尝试；UI 用「部分成功」状态反馈。
     *
     * @return 各步骤是否成功的快照，UI 据此提示「部分步骤失败」。
     */
    override suspend fun resetAll(): ResetReport {
        val dbOk = runCatching { database.clearAllTables() }.isSuccess
        val dataStoreOk = runCatching { dataStore.edit { it.clear() } }.isSuccess
        val taskEditorOk = runCatching { taskEditorStateStore.clearAll() }.getOrDefault(false)
        val navigationOk = runCatching { MainRouteStore.clear(context) }.getOrDefault(false)
        val attachmentsOk = runCatching { attachmentStore.deleteAllInDir() }.isSuccess
        // Phase 2.8：头像清理要**如实**报告失败数。
        // 以前 `wipeAvatarsDir()` 恒返回 true，`File.delete()` 的返回值被丢掉 ——
        // 于是「有 3 个头像没删掉」也会被报成「头像已清空」。
        val avatarWipe = runCatching { wipeAvatarsDir() }
            .getOrElse { AvatarWipeOutcome(deleted = 0, failures = 1) }
        return ResetReport(
            databaseCleared = dbOk,
            datastoreCleared = dataStoreOk && taskEditorOk && navigationOk,
            attachmentsCleared = attachmentsOk,
            avatarsCleared = avatarWipe.succeeded,
            avatarDeleteFailures = avatarWipe.failures,
        )
    }

    /**
     * 清空头像目录：删目录下所有文件后重建空目录。
     *
     * 直接走文件系统（不绕 [AvatarStorage] 接口），因为该接口不暴露「清整个目录」
     * 这一动作 —— 我们也**不应该**往业务接口里加这个方法（业务接口只服务业务用例，
     * 「清所有头像」是平台级动作，应在平台层做）。
     *
     * ## Phase 2.8：失败必须被数出来
     *
     * 以前这里是「删完就返回 true」，`File.delete()` 的返回值直接被丢掉 ——
     * 文件被占用 / 只读 / 权限不足时，报告依然说「头像已清空」。
     * 现在逐个统计：有任何一次删除失败 → 整体算失败（[ResetReport.avatarsCleared] = false），
     * 失败个数写进 [ResetReport.avatarDeleteFailures]。
     *
     * 残留的后果：上一行 [resetAll] 已经把 `user_profiles` 表清完，
     * 下次启动不会有头像引用，残留盘文件也只是吃空间，不会导致 404。
     */
    private fun wipeAvatarsDir(): AvatarWipeOutcome {
        val dir = File(context.filesDir, AVATAR_SUBDIR)
        if (!dir.exists()) {
            // `mkdirs()` 返回 false 有两种可能：真失败，或者别的线程刚好建好了。
            // 两种都不该报「清空失败」—— 目录在就算成功。
            if (!dir.mkdirs() && !dir.isDirectory) {
                return AvatarWipeOutcome(deleted = 0, failures = 1)
            }
            return AvatarWipeOutcome(deleted = 0, failures = 0)
        }
        // listFiles() 返回 null = I/O 错误或目录不可读 —— 同样是「没清干净」
        val files = dir.listFiles()
            ?: return AvatarWipeOutcome(deleted = 0, failures = 1)
        var deleted = 0
        var failures = 0
        // listFiles().forEach { delete() } 比 deleteRecursively() 安全：
        // 头像目录只有 1 层文件，没有子目录；后者会顺手清掉意外产生的子目录，
        // 而那些子目录可能是别的逻辑期望保留的（例如未来加 thumbnail/ 子目录）。
        files.forEach { file ->
            if (file.delete()) deleted++ else failures++
        }
        return AvatarWipeOutcome(deleted = deleted, failures = failures)
    }

    /**
     * 清头像目录的结果。
     *
     * @param deleted 成功删除的文件数
     * @param failures 删除失败的文件数（目录建不出来 / listFiles 失败也算 1）
     */
    private data class AvatarWipeOutcome(val deleted: Int, val failures: Int) {
        /** 一个都没失败 = 清干净了 */
        val succeeded: Boolean get() = failures == 0
    }
}

/**
 * 清除结果报告（给 UI 用：哪个步骤成功了、哪个失败）。
 *
 * @param avatarDeleteFailures Phase 2.8：头像目录里删除失败的文件数。
 *   0 = 全删干净；> 0 时 [avatarsCleared] 一定是 false。
 */
data class ResetReport(
    val databaseCleared: Boolean,
    val datastoreCleared: Boolean,
    val attachmentsCleared: Boolean,
    val avatarsCleared: Boolean,
    val avatarDeleteFailures: Int = 0,
) {
    /** 全部成功才算「真·清除干净」 */
    val allSucceeded: Boolean
        get() = databaseCleared && datastoreCleared && attachmentsCleared && avatarsCleared
}
