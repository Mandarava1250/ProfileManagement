package com.example.personalassistant.core.backup.crypto

import javax.crypto.SecretKey

/**
 * Phase 30 P7.1：解密时**取密钥**的来源。
 *
 * ## 为什么抽成接口
 * 真实现（[BackupPassphraseStore]）要 Android Keystore + DataStore，
 * JVM 单测里根本跑不起来。抽成接口后，测试可以塞一个假实现，
 * 而 [BackupContainerReader] 的解密逻辑（口令派生 / 设备密钥 / GCM 校验）
 * 就能被真正测到。
 */
interface BackupKeySource {

    /**
     * 口令模式的当前口令。
     *
     * @return null = 本机没有可用口令（用户没设 / Keystore 解不开）
     */
    suspend fun currentPassphrase(): CharArray?

    /**
     * 免口令模式的设备密钥（Keystore 里的不可导出密钥）。
     *
     * @return null = 拿不到（Keystore 不可用 / 密钥已被删）
     */
    suspend fun deviceKey(): SecretKey?
}
