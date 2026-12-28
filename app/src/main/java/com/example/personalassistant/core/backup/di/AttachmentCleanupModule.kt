package com.example.personalassistant.core.backup.di

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.personalassistant.core.backup.cleanup.AttachmentCleanupWorker
import com.example.personalassistant.core.backup.files.BackupFilePaths
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton
import com.example.personalassistant.feature.finance.data.local.FinanceDao
import com.example.personalassistant.feature.task.data.local.TaskDao
import com.example.personalassistant.feature.task.domain.repository.TaskDraftRepository
import com.example.personalassistant.feature.task.domain.repository.TaskTemplateRepository
import com.example.personalassistant.core.storage.StoredAttachmentCodec
import com.example.personalassistant.feature.profile.data.local.UserProfileDao
import com.example.personalassistant.core.backup.cleanup.AttachmentCleanupLogic

/**
 * Phase 8 Sub-step 5（plan 8c.2）：附件 / 头像孤儿清理 Hilt 绑定
 *
 * - [AttachmentCleanupLogic]：目录 + 引用集合 + 删除器，通过本模块用 @Provides 装出来
 *   （Phase 2.8 起是**两个**目录：附件 / 头像，各配各的引用集合）
 * - [AttachmentCleanupScheduler]：调度入口（仿 [BackupWorkerSchedulerImpl] 模式）
 *
 * 与 [BackupModule] 拆成两个文件是为了让模块不会膨胀：
 * BackupModule 管备份 + 还原；本模块只管附件清理。
 */
@Module
@InstallIn(SingletonComponent::class)
object AttachmentCleanupModule {

    /** 附件清理 Worker 唯一名（24h 周期） */
    internal const val WORK_NAME_ATTACHMENT_CLEANUP = "cyrene-attachment-cleanup"

    @Provides
    @Singleton
    fun provideAttachmentCleanupLogic(
        @ApplicationContext context: Context,
        financeDao: FinanceDao,
        taskDao: TaskDao,
        draftRepository: TaskDraftRepository,
        templateRepository: TaskTemplateRepository,
        userProfileDao: UserProfileDao,
    ): AttachmentCleanupLogic {
        // 两个目录：附件 / 头像。
        // 子目录名与 [BackupFilePaths] 共用同一份常量 —— 两边各写一份字符串然后漂移，
        // 就会出现「备份里带着头像，导入后头像 404」这种查不出来的怪事。
        val attachmentsDir = File(context.filesDir, BackupFilePaths.SUBDIR_ATTACHMENTS)
        val avatarsDir = File(context.filesDir, BackupFilePaths.SUBDIR_AVATARS)
        return AttachmentCleanupLogic(
            attachmentDir = attachmentsDir,
            // 附件引用：记账单图附件 + 任务的多附件 JSON。
            referencedUrisProvider = {
                financeDao.allAttachmentUris() + taskDao.getAllTasks().flatMap { task ->
                    StoredAttachmentCodec.decode(task.attachmentsJson).map { it.uri }
                } + draftRepository.loadDraft()?.attachments.orEmpty().map { it.uri } +
                    templateRepository.loadAll().flatMap { template ->
                        template.content.attachments.map { it.uri }
                    }
            },
            fileDeleter = { fileName -> File(attachmentsDir, fileName).delete() },
            // Phase 2.8：头像引用：user_profiles.avatarUri
            //
            // 少了这一项，头像文件会被当成「没人引用」删掉 ——
            // 而 user_profiles 里那一行还指着它 → 用户资料里的头像 404。
            avatarsDir = avatarsDir,
            referencedAvatarUrisProvider = {
                userProfileDao.getAll().mapNotNull { profile -> profile.avatarUri }
            },
            avatarFileDeleter = { fileName -> File(avatarsDir, fileName).delete() },
        )
    }

    @Provides
    @Singleton
    fun provideAttachmentCleanupScheduler(
        @ApplicationContext context: Context,
    ): AttachmentCleanupScheduler = AttachmentCleanupSchedulerImpl(context)
}

/**
 * 附件清理 Worker 调度入口（暴露给 [com.example.personalassistant.PersonalAssistantApp] 启动时注册）
 */
interface AttachmentCleanupScheduler {
    /** 调度附件清理周期任务（首次调度会立即触发一次） */
    fun schedulePeriodic()

    /** 取消 */
    fun cancel()
}

class AttachmentCleanupSchedulerImpl @javax.inject.Inject constructor(
    private val context: Context,
) : AttachmentCleanupScheduler {

    override fun schedulePeriodic() {
        // 不需要网络 / 不需要充电 —— 用户每天开 app 时跑就够
        val constraints = Constraints.Builder().build()

        val request = PeriodicWorkRequestBuilder<AttachmentCleanupWorker>(
            repeatInterval = 24,
            repeatIntervalTimeUnit = TimeUnit.HOURS,
        )
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            AttachmentCleanupModule.WORK_NAME_ATTACHMENT_CLEANUP,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    override fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(
            AttachmentCleanupModule.WORK_NAME_ATTACHMENT_CLEANUP,
        )
    }
}

/** 备用：测试时如果想替换 attachmentDir 子目录名，可打这个 qualifier */
@Retention(AnnotationRetention.BINARY)
@Qualifier
annotation class AttachmentCleanupDir
