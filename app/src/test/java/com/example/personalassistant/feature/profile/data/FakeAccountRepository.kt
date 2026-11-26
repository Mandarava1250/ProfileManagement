package com.example.personalassistant.feature.profile.data

import com.example.personalassistant.core.money.yuanToCents
import com.example.personalassistant.feature.profile.data.local.UserProfileEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Phase 4：测试用 Fake [AccountRepository]
 *
 * 只需要覆盖头像链路真正会走到的方法；其余方法保留合理默认行为，
 * 一旦被本 Phase 的测试意外调用，[unexpected] 会让测试直接失败 ——
 * 这样「头像逻辑偷偷去碰记账表」这类越界会被立刻发现。
 *
 * @param accounts 初始账户清单
 * @param orderLog 与 [FakeAvatarStorage] 共享的调用序列，用于断言**跨对象**顺序
 *                 （「先写库后删旧文件」这条不变量必须两边合起来才看得出来）
 */
class FakeAccountRepository(
    accounts: List<UserProfileEntity> = listOf(DEFAULT),
    private val orderLog: MutableList<String> = mutableListOf(),
) : AccountRepository {

    val unexpected: MutableList<String> = mutableListOf()

    private val items = MutableStateFlow(accounts)

    /** 写库调用记录：形如 `setAvatar(1 -> file://...)` */
    val avatarWrites: List<String>
        get() = orderLog.filter { it.startsWith("setAvatar(") }

    override fun observeAccounts(): Flow<List<UserProfileEntity>> = items

    override suspend fun findAccount(accountId: Long): UserProfileEntity? =
        items.value.firstOrNull { it.id == accountId }

    override suspend fun exists(accountId: Long): Boolean =
        items.value.any { it.id == accountId }

    /**
     * 写头像列。这里**直接改内存里的实体**，好让后续 findAccount 读到新值 ——
     * 否则测不了「连续换两次头像时，第二次删的应是第一次写入的那个文件」。
     */
    override suspend fun setAvatarUri(accountId: Long, avatarUri: String?) {
        orderLog.add("setAvatar($accountId -> $avatarUri)")
        items.value = items.value.map {
            if (it.id == accountId) it.copy(avatarUri = avatarUri) else it
        }
    }

    // ===== 本 Phase 不该用到的方法：记下来，断言没人调用 =====

    /**
     * Phase 5：期初余额与头像同属账户列写入，这里真改内存，
     * 让「设完期初再读余额」这类链路能在 JVM 测试里跑通。
     * 记录前缀不同（setInitial），不会混进 [avatarWrites]。
     *
     * ## 单位：入参是「元」，实体存的是「分」（Phase 31 3.3）
     *
     * [com.example.personalassistant.feature.profile.data.AccountRepository.setInitialBalance]
     * 的入参**刻意保持「元」** —— 调用链是「期初余额对话框（用户输入的元）→
     * SettingsViewModel → 本仓库」，而 [UserProfileEntity.initialBalance] 与
     * `user_profiles.initialBalance` 列都已经是**整数分**（余额是派生值，
     * 要跟流水金额（分）加减，用浮点会随累加漂移）。
     *
     * 换算放在**这一层**做，与
     * [com.example.personalassistant.feature.profile.data.AccountRepositoryImpl.setInitialBalance]
     * 的做法完全一致（那边是 `dao.updateInitialBalance(id, yuanToCents(balance))`）。
     * 少这一步，100 元会被写成 100 分 —— 余额凭空差 100 倍。
     */
    override suspend fun setInitialBalance(accountId: Long, balance: Double) {
        orderLog.add("setInitial($accountId -> $balance)")
        items.value = items.value.map {
            if (it.id == accountId) it.copy(initialBalance = yuanToCents(balance)) else it
        }
    }

    override suspend fun createAccount(name: String): Long {
        unexpected.add("createAccount($name)"); return 0L
    }

    override suspend fun renameAccount(accountId: Long, name: String) {
        unexpected.add("renameAccount($accountId, $name)")
    }

    override suspend fun transactionCount(accountId: Long): Int {
        unexpected.add("transactionCount($accountId)"); return 0
    }

    override suspend fun deleteAccount(accountId: Long) {
        unexpected.add("deleteAccount($accountId)")
    }

    companion object {
        val DEFAULT: UserProfileEntity
            get() = UserProfileEntity(id = 1L, name = "默认账户")

        /** 带旧头像的账户：换头像/清除头像两条路径的前置状态 */
        val WITH_AVATAR: UserProfileEntity
            get() = UserProfileEntity(
                id = 1L,
                name = "默认账户",
                avatarUri = "file:///data/user/0/app/files/avatars/old-uuid.jpg",
            )
    }
}
