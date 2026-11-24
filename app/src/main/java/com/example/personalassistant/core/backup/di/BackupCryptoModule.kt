package com.example.personalassistant.core.backup.di

import com.example.personalassistant.core.backup.crypto.AndroidBackupKeystore
import com.example.personalassistant.core.backup.crypto.BackupKeystore
import com.example.personalassistant.core.backup.crypto.BackupKeySource
import com.example.personalassistant.core.backup.crypto.BackupPassphraseStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Phase 30 P7.1：备份加密相关的 Hilt 绑定。
 *
 * ## 只有一个需要显式提供的绑定
 * [BackupKeystore] —— 平台相关（AndroidKeyStore），没法靠 `@Inject constructor` 自动装。
 * 其余的（[com.example.personalassistant.core.backup.crypto.BackupPassphraseStore]、
 * [com.example.personalassistant.core.backup.crypto.BackupContainerReader]）
 * 都是 `@Inject constructor` + `@Singleton`，Hilt 自己能装。
 *
 * ## 为什么单独一个文件而不是塞进 [BackupModule]
 * [BackupModule] 里已经有 `abstract class BackupBindingsModule`（`@Binds`）
 * 与 `object BackupModule`（`@Provides`）两个 module —— Hilt 不允许同一个 `@Module`
 * 里同时出现非静态 `@Provides` 与 abstract `@Binds`，所以本来就分了两个文件。
 * 加密是独立关注点，再拆一个文件更清楚（与
 * [com.example.personalassistant.core.backup.di.AttachmentCleanupModule] 同款做法）。
 */
@Module
@InstallIn(SingletonComponent::class)
object BackupCryptoModule {

    /**
     * Android Keystore 封装。
     *
     * @Singleton：Keystore 里的密钥是全局唯一的，多实例没意义；
     * 复用同一个实例也让「首次创建密钥」的竞态更少。
     */
    @Provides
    @Singleton
    fun provideBackupKeystore(): BackupKeystore = AndroidBackupKeystore()
}

/**
 * [BackupKeySource] → [BackupPassphraseStore] 的绑定。
 *
 * ## 为什么单独一个 module
 * Hilt 不允许**同一个** `@Module` 里同时出现非静态 `@Provides` 与 abstract `@Binds`
 * —— 所以这里跟 [BackupCryptoModule] 分成两个类（与
 * [com.example.personalassistant.core.backup.di.BackupModule] 里
 * `BackupBindingsModule` + `BackupModule` 同款做法）。
 *
 * ## 为什么要这个接口
 * [com.example.personalassistant.core.backup.crypto.BackupContainerReader] 依赖
 * [BackupKeySource] 而不是具体实现 —— 这样 JVM 单测能塞假实现，
 * 把解密逻辑（口令派生 / 设备密钥 / GCM tag 校验）真正测到。
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class BackupCryptoBindingsModule {

    @Binds
    @Singleton
    abstract fun bindBackupKeySource(store: BackupPassphraseStore): BackupKeySource
}
