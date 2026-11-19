package com.example.personalassistant.feature.me.data.repository

import com.example.personalassistant.feature.me.domain.model.StudentProfile
import com.example.personalassistant.feature.me.domain.repository.StudentProfileRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * 单元测试用的最小 [StudentProfileRepository] stub
 *
 * 档案是**单行**（一个账户一行），但接口按 accountId 查 ——
 * 这里按 accountId 分桶存，测试要多账户时也不难。
 */
class FakeStudentProfileRepository : StudentProfileRepository {

    private val profilesState = MutableStateFlow<Map<Long, StudentProfile>>(emptyMap())

    override fun observeProfile(accountId: Long): Flow<StudentProfile?> =
        profilesState.map { it[accountId] }

    override suspend fun getProfile(accountId: Long): StudentProfile? =
        profilesState.value[accountId]

    override suspend fun upsertProfile(profile: StudentProfile) {
        profilesState.value = profilesState.value + (profile.accountId to profile)
    }

    // ===== 测试辅助 helpers =====

    /** 塞一份档案 */
    suspend fun seed(profile: StudentProfile) = upsertProfile(profile)
}
