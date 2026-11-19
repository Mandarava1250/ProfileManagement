package com.example.personalassistant.feature.me.di

import com.example.personalassistant.core.academic.GpaRuleProvider
import com.example.personalassistant.feature.me.data.repository.StudentProfileGpaRuleProvider
import com.example.personalassistant.feature.me.data.repository.StudentProfileRepositoryImpl
import com.example.personalassistant.feature.me.domain.repository.StudentProfileRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class MeModule {

    @Binds
    @Singleton
    abstract fun bindStudentProfileRepository(
        impl: StudentProfileRepositoryImpl,
    ): StudentProfileRepository

    /**
     * GPA 规则的读取实现绑到 core 的接口 ——
     * 课表侧（课程编辑页录绩点）只认 [GpaRuleProvider]，不必认识 me 模块。
     */
    @Binds
    @Singleton
    abstract fun bindGpaRuleProvider(
        impl: StudentProfileGpaRuleProvider,
    ): GpaRuleProvider
}
