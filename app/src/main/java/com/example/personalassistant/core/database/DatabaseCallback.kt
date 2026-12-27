package com.example.personalassistant.core.database

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.personalassistant.feature.calendar.data.seed.DefaultEventCategories
import com.example.personalassistant.feature.finance.data.local.FinanceDao
import com.example.personalassistant.feature.finance.data.seed.DefaultCategories
import com.example.personalassistant.feature.profile.data.local.AccountIds
import com.example.personalassistant.feature.profile.data.local.UserProfileEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 7a + 8 Sub-step 7：数据库首次创建时的初始化回调
 *
 * - onCreate：数据库文件首次创建（即首次安装）时插入默认数据
 *   - 默认账户（Phase 3，id=1「默认账户」）
 *   - finance 内置分类（8 支出 + 1 收入，挂在默认账户下）
 *   - 节假日预置数据 2025 + 2026（Phase 8 Sub-step 7 新增）
 *
 * - onOpen / onDestructiveMigrate：暂不做事，留扩展点
 *
 * ## 设计动机
 * - 用户首次打开 Finance tab 看到空分类列表会一脸懵，"快速记账"体验差
 * - 用 Room Callback + IO 协程异步 seed，不阻塞 UI 启动
 *
 * ## 依赖注入说明
 * - callback 在 Room.build() 时被传入；那时 AppDatabase 还没建好，不能直接 inject
 * - 解法：CoreModule.provideAppDatabase 里先构建 holder，db 建好后 set back
 *   callback 真正 onCreate 时再从 holder 拿 db
 *
 * ## 重要约定
 * - 此回调只在数据库**首次创建**时触发，不要往里写"应用每次启动都要跑的逻辑"
 *   （那种应该放在 PersonalAssistantApp.onCreate() 里）
 */
@Singleton
class DatabaseCallback @Inject constructor() : RoomDatabase.Callback() {

    private var database: AppDatabase? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 由 CoreModule 在 db.build() 完成后回填 */
    fun attachDatabase(db: AppDatabase) {
        database = db
    }

    override fun onCreate(db: SupportSQLiteDatabase) {
        super.onCreate(db)

        // ===== Phase 34：任务侧的内置数据 —— **同步**种下 =====
        //
        // ⚠️ 为什么这两条不走下面的协程：
        // `tasks.listId` 的默认值是 1，且有外键指向 `task_lists.id`。
        // 内置收集箱如果没种上，**第一次加任务就撞外键**：
        // `FOREIGN KEY constraint failed (code 787)`。
        //
        // 协程里种就有个竞态窗口（用户手快点一下就撞上），所以这里用
        // `execSQL` **同步**种 —— onCreate 是在建库事务里跑的，此刻插最安全。
        //
        // 任务分类同理：内置的 4 个分类只在 `Migration_29_30` 里种过，
        // 而迁移**只在升级时跑** —— 新装库的话分类表是空的。
        //
        // 升级路径由 `Migration_29_30` 种（同一份 SQL，见 `DatabaseSeeds`），两条路不会重复。
        runCatching { db.execSQL(seedInboxTaskListSql()) }
        runCatching { seedDefaultTaskListsSql().forEach { db.execSQL(it) } }
        runCatching { seedTaskCategoriesSql().forEach { db.execSQL(it) } }

        // 数据库首次创建时，异步插入默认数据
        scope.launch {
            seedDefaultAccount()
            seedDefaultCategories()
            seedEventCategories()
        }
    }

    override fun onOpen(db: SupportSQLiteDatabase) {
        super.onOpen(db)
        // 暂不做事；扩展点：未来可在这里检查 schema 版本兼容性等
    }

    /**
     * Phase 3：默认账户 seed。
     *
     * - id 必须固定为 [AccountIds.DEFAULT_ACCOUNT_ID]，与 [Migration_8_9] 里
     *   `INSERT OR IGNORE INTO user_profiles ... VALUES (1, ...)` 保持一致；
     *   记账实体的 accountId 默认值也是它，错开会让首次记账撞 FK。
     * - 必须在 seedDefaultCategories 之前跑：分类行带 accountId=1。
     */
    private suspend fun seedDefaultAccount() {
        val db = database ?: return
        db.userProfileDao().insert(
            UserProfileEntity(
                id = AccountIds.DEFAULT_ACCOUNT_ID,
                name = AccountIds.DEFAULT_ACCOUNT_NAME,
            ),
        )
    }

    private suspend fun seedDefaultCategories() {
        val db = database ?: return  // 极端兜底：attachDatabase 还没跑
        val financeDao: FinanceDao = db.financeDao()
        // onCreate 只在数据库首次创建时触发，此时 categories 表为空；
        // 直接 REPLACE 插入即可（不存在冲突目标）。
        // 若未来需要迁移时也 seed，请改用 OnConflictStrategy.IGNORE 风格的 DAO 方法。
        // Phase 3：内置分类挂在默认账户下；新建账户时由账户管理 UI 再 seed 一套
        DefaultCategories.build(AccountIds.DEFAULT_ACCOUNT_ID).forEach { entity ->
            financeDao.insertCategory(entity)
        }
    }

    /**
     * Phase 8 Sub-step 9：日历事件分类预置数据 seed。
     *
     * - [DefaultEventCategories.build] 含 8 个内置分类（工作/学习/生活/健康/财务/社交/生日/其他）
     * - EventCategoryDao 用 OnConflictStrategy.IGNORE，迁移场景安全
     * - 首次安装时 event_categories 表为空 → 全部插入
     */
    private suspend fun seedEventCategories() {
        val db = database ?: return
        db.eventCategoryDao().insertAll(DefaultEventCategories.build())
    }

    /**
     * Phase 31：节假日预置数据的 seed **已移出**。
     *
     * 原来在 `onCreate` 里 seed 一次 —— 但 `onCreate` 只在数据库**首次创建**时触发，
     * 已装用户升级后拿不到修正后的数据（2026 春节块错位、少两天、
     * 多个放假区间缺一半、9/27 被错标成补班日……）。
     *
     * 现在改由 [com.example.personalassistant.core.holiday.data.HolidayPresetSyncer]
     * 在 App 启动时做**整年替换**（删掉该年再重插），
     * 既能补缺失的，也能清掉多出来的错条目。
     */
}

/**
 * Hilt 注入的中间 holder：让 [DatabaseCallback] 能拿到 AppDatabase
 * 而不破坏 Room.build() 的时序约束。
 *
 * Hilt @Inject 构造时拿到 DatabaseCallback singleton 实例，存进来供 CoreModule 读取。
 */
@Singleton
class DatabaseCallbackHolder @Inject constructor(
    val callback: DatabaseCallback,
)
