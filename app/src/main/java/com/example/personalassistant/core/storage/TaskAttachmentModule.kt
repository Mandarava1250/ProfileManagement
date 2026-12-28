package com.example.personalassistant.core.storage

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class TaskAttachmentModule {
    @Binds
    @Singleton
    abstract fun bindTaskAttachmentManager(impl: TaskAttachmentStore): TaskAttachmentManager
}
