package com.example.personalassistant.core.backup.crypto

import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.crypto.SecretKey
import javax.inject.Inject
import javax.inject.Singleton

/** 备份加密模式 */
enum class BackupEncryptionMode {
    /** 口令模式：用户设口令，PBKDF2 派生 */
    PASSPHRASE,

    /** 免口令模式：Android Keystore 里的不可导出设备密钥 */
    DEVICE_KEY,
}

/**
 * 备份加密的当前设置（UI 状态）。
 *
 * @param enabled 用户是否开启了备份加密
 * @param mode 当前模式
 * @param hasPassphrase 本机是否存着一份可用的口令（用于 UI 提示「已设置口令」）
 */
data class BackupEncryptionSettings(
    val enabled: Boolean = false,
    val mode: BackupEncryptionMode = BackupEncryptionMode.PASSPHRASE,
    val hasPassphrase: Boolean = false,
)

/**
 * Phase 30 P7.1：备份加密的口令 / 密钥存取。
 *
 * ## 口令绝不落明文
 * DataStore 里存的是「口令的密文」：口令先被 [BackupKeystore.passphraseWrappingKey]
 * （AndroidKeyStore 里不可导出的密钥）加密，再 Base64 存进 DataStore。
 * 攻击者拿到 DataStore 只能拿到一串密文，没有 Keystore 密钥解不开。
 *
 * ## 为什么不用 EncryptedSharedPreferences
 * `EncryptedSharedPreferences` 本身也是「Keystore 密钥 + 密文」那一套，
 * 看起来更省事 —— 但它要引 `androidx.security:security-crypto` 这个新依赖，
 * 而本项目 P7.1 明确「不新增 Gradle 依赖」。所以这里用**已有的** DataStore +
 * 手写的 Keystore 包装，功能等价，少一个依赖。
 *
 * ## 偏好放哪
 * DataStore 的 Preferences 文件是全 App 共用的那一个（`settings`），
 * 键名前缀 `backup_encryption_*` 以免和别的偏好撞名。
 * ⚠️ DataStore 是**明文落盘**的 —— 所以这里绝不能放口令本身，
 * 只能放「口令的密文」和「模式开关」。
 */
@Singleton
class BackupPassphraseStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val keystore: BackupKeystore,
) : BackupKeySource {

    /** 当前加密设置（设置页订阅它） */
    val settings: Flow<BackupEncryptionSettings> = dataStore.data.map { prefs ->
        BackupEncryptionSettings(
            enabled = prefs[KEY_ENABLED] ?: false,
            mode = prefs[KEY_MODE]
                ?.let { name -> runCatching { BackupEncryptionMode.valueOf(name) }.getOrNull() }
                ?: BackupEncryptionMode.PASSPHRASE,
            hasPassphrase = !prefs[KEY_PASSPHRASE_BLOB].isNullOrBlank(),
        )
    }

    /**
     * 开启加密并设置口令。
     *
     * 口令的密文会被写进 DataStore；口令本身用完立刻擦掉。
     *
     * @return true = 成功；false = 拿不到 Keystore 密钥（调用方要提示用户，**不能**静默降级）
     */
    suspend fun enableWithPassphrase(passphrase: CharArray): Boolean {
        require(passphrase.isNotEmpty()) { "口令不能为空" }
        val blob = try {
            val cipherText = keystore.encryptWithWrappingKey(passphrase.toUtf8Bytes())
            Base64.encodeToString(cipherText, Base64.NO_WRAP)
        } catch (t: Throwable) {
            passphrase.fill('\u0000')
            return false
        } finally {
            passphrase.fill('\u0000')
        }
        dataStore.edit { prefs ->
            prefs[KEY_ENABLED] = true
            prefs[KEY_MODE] = BackupEncryptionMode.PASSPHRASE.name
            prefs[KEY_PASSPHRASE_BLOB] = blob
        }
        return true
    }

    /**
     * 开启「免口令」模式：直接用 Keystore 里的设备密钥。
     *
     * 设备密钥是**不可导出**的，所以备份文件离开本机就解不开。
     *
     * @return true = 成功；false = Keystore 不可用
     */
    suspend fun enableWithDeviceKey(): Boolean {
        // 先确保密钥存在（首次调用会创建），后面导出时直接用
        val key = runCatching { keystore.deviceKey() }.getOrNull() ?: return false
        if (key == null) return false
        dataStore.edit { prefs ->
            prefs[KEY_ENABLED] = true
            prefs[KEY_MODE] = BackupEncryptionMode.DEVICE_KEY.name
        }
        return true
    }

    /**
     * 关闭加密（回到明文备份）。
     *
     * ⚠️ 口令的密文**保留不删** —— 用户可能只是临时关掉加密，
     * 之前用口令加密的备份还得能读回来。删掉的话那些备份就永久打不开了。
     */
    suspend fun disable() {
        dataStore.edit { prefs ->
            prefs[KEY_ENABLED] = false
        }
    }

    /**
     * 取回当前口令（没有 / 解不开时返回 null）。
     */
    override suspend fun currentPassphrase(): CharArray? {
        val blob = dataStore.data.first()[KEY_PASSPHRASE_BLOB] ?: return null
        return runCatching {
            val cipherText = Base64.decode(blob, Base64.NO_WRAP)
            val plain = keystore.decryptWithWrappingKey(cipherText)
            String(plain, Charsets.UTF_8).toCharArray()
        }.getOrNull()
    }

    /**
     * 取回设备密钥（Keystore 不可导出，只能在设备上现取）。
     */
    override suspend fun deviceKey(): SecretKey? = runCatching { keystore.deviceKey() }.getOrNull()

    /**
     * 当前这次备份该用哪种加密。
     *
     * ⚠️ 返回 [BackupEncryption.Unavailable] 表示「用户开了加密但拿不到密钥」——
     * 调用方必须**失败**，绝不能退化成明文（见 [BackupEncryption] 的说明）。
     */
    suspend fun currentEncryption(): BackupEncryption {
        val current = settings.first()
        if (!current.enabled) return BackupEncryption.Plaintext
        return when (current.mode) {
            BackupEncryptionMode.PASSPHRASE ->
                currentPassphrase()?.let { BackupEncryption.Passphrase(it) }
                    ?: BackupEncryption.Unavailable

            BackupEncryptionMode.DEVICE_KEY ->
                deviceKey()?.let { BackupEncryption.DeviceKey(it) }
                    ?: BackupEncryption.Unavailable
        }
    }

    /**
     * 口令 → UTF-8 字节。
     *
     * 用 UTF-8 而不是「每个 char 取低 8 位」—— 后者会毁掉非 ASCII 口令
     * （中文口令存进去就变乱码，用户会发现自己的口令怎么输都不对）。
     */
    private fun CharArray.toUtf8Bytes(): ByteArray =
        String(this).toByteArray(Charsets.UTF_8)

    companion object {
        /** 加密总开关 */
        val KEY_ENABLED = booleanPreferencesKey("backup_encryption_enabled")

        /** 加密模式（[BackupEncryptionMode] 的 name） */
        val KEY_MODE = stringPreferencesKey("backup_encryption_mode")

        /** 口令密文（Base64）。口令本身永不落盘 */
        val KEY_PASSPHRASE_BLOB = stringPreferencesKey("backup_encryption_passphrase_blob")
    }
}
