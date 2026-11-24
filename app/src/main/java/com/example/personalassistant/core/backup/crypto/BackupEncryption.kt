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

    /** 口令模式：口令派生出的密钥 */
    class Passphrase(val passphrase: CharArray) : BackupEncryption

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
