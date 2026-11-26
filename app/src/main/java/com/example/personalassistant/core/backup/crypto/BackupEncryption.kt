package com.example.personalassistant.core.backup.crypto

import javax.crypto.SecretKey

/**
 * Phase 30 P7.1：一次备份要用的加密方式。
 *
 * ## 为什么要显式建模「明文」而不是用一个 nullable
 * 「用户开了加密」和「这台设备拿不到密钥」是**两回事**：
 * 前者要正常加密，后者必须**失败**。
 * 如果用 `null` 表示「不加密」，很容易在某个分支里把「拿不到密钥」悄悄降级成明文备份 ——
 * 用户以为备份加密了，实际躺在硬盘上的是明文。
 *
 * 所以这里有第四个状态 [Unavailable]：拿不到密钥时**明确失败**，绝不降级。
 */
sealed interface BackupEncryption {

    /** 明文 ZIP（用户没开加密；老备份也是这个形态） */
    data object Plaintext : BackupEncryption

    /**
     * 口令模式：口令派生出的密钥
     *
     * ## Phase 31：口令的生命周期由**持有者**负责
     *
     * [passphrase] 是调用方的缓冲区。导出器**不会**去改它 ——
     * 调用方可能还要复用（导出完再拿它去解密校验，测试里就是这么用的）。
     *
     * 用完之后想擦掉口令，持有者显式调 [wipe]：
     *
     * ```kotlin
     * val encryption = passphraseStore.currentEncryption()
     * try {
     *     exporter.export(payload, out, encryption)
     * } finally {
     *     (encryption as? BackupEncryption.Passphrase)?.wipe()
     * }
     * ```
     *
     * 读取侧（[com.example.personalassistant.core.backup.crypto.BackupContainerReader]）
     * 是**自己**擦的 —— 因为它自己从 Keystore 解出了那份 char[]，
     * 那份数组的生命周期就在它手上。
     */
    class Passphrase(val passphrase: CharArray) : BackupEncryption {
        /**
         * 擦掉口令（把 char[] 全部填成 `\u0000`）。
         *
         * 幂等：擦过之后再擦没有副作用。
         */
        fun wipe() {
            passphrase.fill('\u0000')
        }
    }

    /** 免口令模式：Android Keystore 里的不可导出设备密钥 */
    class DeviceKey(val key: SecretKey) : BackupEncryption

    /**
     * 用户开了加密，但当前设备拿不到对应密钥
     * （口令没设 / Keystore 密钥失效 / 备份是别的设备用设备密钥做的）。
     *
     * 调用方**必须**把它当成失败处理 —— 不能退化成 [Plaintext]。
     */
    data object Unavailable : BackupEncryption
}
