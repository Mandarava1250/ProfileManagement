package com.example.personalassistant.core.backup.model

import com.example.personalassistant.core.database.APP_DATABASE_VERSION

/**
 * Phase 8 Sub-step 4：备份格式版本常量
 *
 * - FORMAT_VERSION：导出/导入格式版本号（递增，破坏性变更 +1）
 * - DB_VERSION：写入此备份时 App 数据库的 schema version
 * - APPLICATION：应用包标识（防止跨应用误读备份）
 *
 * ⚠️ DB_VERSION 与 [com.example.personalassistant.core.database.AppDatabase.version] 同步维护。
 *    Phase 3 之前它长期停在 7，而实际 schema 已到 8 —— 一处未被发现的老漂移，
 *    随 Phase 3（v9）一并修正；现在它直接引用 [APP_DATABASE_VERSION]，不会再漂。
 *
 * 备份文件结构：
 * ```
 * cyrene-backup-{timestamp}.zip
 * ├── manifest.json     (格式版本 + 创建时间 + 数据库版本)
 * ├── checksums.json    (各表 JSON 的 sha256)
 * ├── data/
 * │   ├── user_profiles.json    ← Phase 3 新增（账户清单，记账数据归属根表）
 * │   ├── semesters.json
 * │   ├── courses.json
 * │   ├── course_sessions.json   ← Phase 28 P2 新增（课时，courseId → courses.id）
 * │   ├── tags.json
 * │   ├── task_lists.json       ← Phase 16 新增（清单表，tasks.listId 的父表）
 * │   ├── tasks.json
 * │   ├── task_tag_cross_ref.json
 * │   ├── events.json
 * │   ├── event_categories.json ← Phase 16 新增（日历事件分类，events.categoryId 的父表）
 * │   ├── categories.json
 * │   ├── monthly_budgets.json
 * │   ├── daily_pools.json
 * │   ├── transactions.json
 * │   ├── holidays.json         ← Phase 8 Sub-step 7 新增（v6 起）
 * │   ├── student_profile.json  ← Phase 16 新增（「我」档案，一账户一行）
 * │   ├── habits.json           ← Phase 23 新增（习惯本体）
 * │   ├── habit_checkins.json   ← Phase 23 新增（习惯打卡记录）
 * │   ├── coin_pools.json       ← 批次 C 新增（零钱池）
 * │   └── coin_pool_settlements.json ← 批次 D 新增（零钱池日切结算流水）
 * └── files/                    ← Phase 30 P7.2 新增（附件 / 头像文件）
 *     ├── attachments/{uuid}.jpg
 *     └── avatars/{uuid}.jpg
 * ```
 *
 * ⚠️ `files/` 区段里的路径与数据库里存的**绝对路径**一一对应
 * （`files/attachments/x.jpg` ↔ `file:///data/.../files/attachments/x.jpg`），
 * 换算规则见 [com.example.personalassistant.core.backup.files.BackupFilePaths]。
 */
object BackupFormatVersion {
    /**
     * 当前备份格式版本
     *
     * Phase 3 没有升它：按 [BackupManifest] 的增量规则「新增表只往 tables 加一项，
     * FORMAT_VERSION 不必升」，user_profiles 属于新增表；
     * 记账 4 表新增 accountId 字段则靠 `@Serializable` 默认值向后兼容（旧 JSON 缺该字段 → 落 1L）。
     *
     * Phase 16：**升到 2**。理由是这次动到了「字段删除」这条红线 ——
     * `sub_tasks` 表整张消失，[BackupPayload.subTasks] 字段被删除。
     * 按 [BackupManifest] 的增量规则「删除字段：FORMAT_VERSION + 1」，
     * 旧备份（formatVersion=1）解出来的 payload 少了这张表，
     * 导入端必须能识别出「这份备份来自 sub_tasks 还在的年代」。
     *
     * 新增表（task_lists / event_categories / student_profile）本身不构成升版理由 ——
     * 它们都有 `@Serializable` 默认值，旧 JSON 缺字段时解出空列表即可。
     *
     * Phase 23：**没升它**（仍是 2）。理由与 Phase 3 的 user_profiles 完全一样 ——
     * 本次只是**新增两张表**（habits / habit_checkins），没有删字段、没有改字段语义，
     * 按 [BackupManifest] 的增量规则「新增表：往 tables 加一项，FORMAT_VERSION 不必升」。
     * 两个新字段都有 `@Serializable` 默认值（`= emptyList()`），
     * 旧备份（formatVersion ≤ 2）解出来是空列表 → 导入端据此判断「备份没带这两张表」
     * → 不清空用户现有的习惯数据。
     *
     * 批次 C：**同样没升它**（仍是 2）。新增 `coin_pools` 属于「新增表」，
     * `BackupPayload.coinPools` 有 `= emptyList()` 默认值 → 旧备份解出空列表 →
     * 导入端按「备份里有没有这个条目」判断要不要清表（见 `BackupImporter`）。
     *
     * 批次 D：**同样没升它**（仍是 2）。新增 `coin_pool_settlements` 属于「新增表」，
     * `BackupPayload.coinPoolSettlements` 有 `= emptyList()` 默认值 → 旧备份解出空列表 →
     * 导入端按「备份里有没有这个条目」判断要不要清表（见 `BackupImporter`）。
     *
     * ⚠️ `coin_pools` 本次**新增了一列** `lastSettledDate`（有 `@Serializable` 默认值 0L）——
     * 按规则「字段变更」本该升版，但这一列是**加列**不是**改语义**：
     * 旧备份解出来是 0（= 从没结算过），语义与新装 App 一致，
     * 所以不升版 —— 与记账 4 表当年新增 `accountId` 字段的处理一致。
     *
     * Phase 28 P2：**升到 3**。理由与 Phase 16 一样 —— 动到了红线：
     * `courses` 表的 `dayOfWeek` / `startTime` / `endTime` 三列**语义变了**
     * （从「这门课唯一的上课时段」收窄为「主时段镜像 = 第一个课时」）。
     *
     * 按 [BackupManifest] 的增量规则「改字段语义：FORMAT_VERSION + 1」：
     * 旧备份（formatVersion ≤ 2）里这三列存的还是「唯一的上课时段」，
     * 导入端必须能识别出「这份备份来自一课一时段的年代」——
     * 导入时课时表为空，课程用这三列兜底出一个单课时，行为与改造前完全一致。
     *
     * ⚠️ 向后兼容：`BackupValidator` 只拒绝 `formatVersion > FORMAT_VERSION`，
     * 所以升到 3 之后 **formatVersion ≤ 3 的老备份依然能读**，
     * 且旧备份解出来的 [BackupPayload.courseSessions] 是空列表
     * （`= emptyList()` 默认值），导入端据此走「镜像兜底」分支。
     *
     * Phase 28 P10：**升到 4**。理由是 `course_sessions` 表**新增了两列**
     * （`teacher` / `location`）—— 课时的教师与地点。
     *
     * 按 [BackupManifest] 的增量规则「字段变更：FORMAT_VERSION + 1」：
     * 老备份（formatVersion = 3）里课时没有这两列，解出来是空串
     * （`CourseSessionEntity.teacher/location` 有 `@Serializable` 默认值 `""`），
     * 正好等于「沿用课程级」—— 渲染时回落课程级那份，行为与改造前完全一致。
     *
     * Phase 29：**升到 5**。理由与 Phase 28 P10 一致 —— `course_sessions` 表**新增了一列**
     * （`weeks`）—— 课时的周次规则。
     *
     * 按 [BackupManifest] 的增量规则「字段变更：FORMAT_VERSION + 1」：
     * 老备份（formatVersion = 4）里课时没有这一列，解出来是 `null`
     * （`CourseSessionEntity.weeks` 有 `@Serializable` 默认值 `null`），
     * 正好等于「沿用课程级」—— 渲染时回落课程级那份，行为与改造前完全一致。
     *
     * ⚠️ 向后兼容：`BackupValidator` 只拒绝 `formatVersion > FORMAT_VERSION`，
     * 所以升到 5 之后 **formatVersion ≤ 5 的老备份依然能读**。
     *
     * Phase 30 P7.2：**升到 6**。理由是这次**改了既有字段的语义** ——
     * `transactions.attachmentUri` 与 `user_profiles.avatarUri` 从「本机绝对路径」
     * 改成「**相对于备份根目录**的路径」（`files/attachments/x.jpg`）。
     *
     * 按 [BackupManifest] 的增量规则「改字段语义：FORMAT_VERSION + 1」：
     * 老备份（formatVersion ≤ 5）里这两列存的还是**来源设备**的绝对路径，
     * 导入端必须能区分「这是老格式的绝对路径」与「这是新格式的相对路径」——
     * 判据是「看起来像绝对路径」（见
     * [com.example.personalassistant.core.backup.files.BackupFilePaths.looksAbsolute]）：
     * 绝对路径 → **原样保留**（老备份本来就没带文件，换算也换不出来）；
     * 相对路径 → 换算成本机绝对路径。
     *
     * ⚠️ 向后兼容：`BackupValidator` 只拒绝 `formatVersion > FORMAT_VERSION`，
     * 所以升到 6 之后 **formatVersion ≤ 6 的老备份依然能读**。
     *
     * ⚠️ 什么时候才需要升 v7：删字段 / 改字段语义 / 改表集合的**既有**表结构时。
     *
     * Phase 31 3.2：**升到 7**。理由是 `events.rrule` 字符串**多了 EXDATE 段**
     * （重复事件的排除日期）。
     *
     * - 老备份（formatVersion ≤ 6）里 `rrule` 没有 EXDATE 段 →
     *   解析出来 [com.example.personalassistant.feature.calendar.domain.recurrence.RecurrenceRule.exDates]
     *   就是**空集**，行为与改造前完全一致 —— 这就是「旧备份可解」。
     * - 新备份里 `rrule` 带 EXDATE → 排除日期跟着事件一起走，
     *   恢复后不用改表结构（`event_exdates` 表是本地权威存储，
     *   备份里靠 rrule 字符串携带，导入端解析后回填）。
     *
     * ⚠️ 向后兼容：`BackupValidator` 只拒绝 `formatVersion > FORMAT_VERSION`，
     * 所以升到 7 之后 **formatVersion ≤ 7 的老备份依然能读**。
     *
     * Phase 31 3.3：**升到 8**。理由是这次**同时改了键名和单位语义**：
     * 备份里所有金额列的键名从 `amount` / `totalAmount` / `initialBalance` … 改成
     * `amountCents` / `totalAmountCents` / `initialBalanceCents` …，
     * 单位也从「元（`Double`）」改成「分（`Long`）」。
     *
     * - **为什么键名必须改**：同一个键名没法区分「12.34 元」与「12 分」。
     *   沿用旧键的话，老备份里的 12.34 元会被读成 12 分（差 100 倍）——
     *   那比「直接丢失」更难被用户察觉（数字看着还挺正常）。
     * - **为什么必须升版**：键名变了 = JSON 结构变了 = 破坏性变更，
     *   按 [BackupManifest] 的增量规则「改字段语义：FORMAT_VERSION + 1」。
     *
     * ## ⚠️ 老备份（formatVersion ≤ 7）的金额会怎么读
     *
     * 老备份里金额的键名是老的、单位是「元」。如果直接用新序列化器去解：
     *
     * - `ignoreUnknownKeys = true` → 老键 `amount` 被当成未知键**跳过**；
     * - 新键 `amountCents` 缺失 → 落属性默认值 `0L`；
     * - 结果：**9 张表 14 列金额全部归零**，不报错、不崩溃。
     *
     * 那就是**静默错账** —— 用户恢复完备份发现「账上没钱了」，却没有任何提示。
     *
     * 所以导入端有一层**兼容层**：
     * [com.example.personalassistant.core.backup.decode.LegacyMoneyDecoder]
     * 在解码前把老 JSON 就地改写成新格式（`{"amount": 25.5}` → `{"amountCents": 2550}`），
     * 于是 **formatVersion ≤ 7 的老备份能原样恢复**，金额不丢。
     *
     * ⚠️ 向后兼容：`BackupValidator` 只拒绝 `formatVersion > FORMAT_VERSION`，
     * 所以升到 8 之后 **formatVersion ≤ 8 的备份依然能读**。
     *
     * Phase 32 B1：**升到 9**。理由是 `user_profiles` 表**新增了一列**
     * （`categoryBudgetEnabled` —— 分类预算总开关从 DataStore 迁进 Room）。
     *
     * 按 [BackupManifest] 的增量规则「字段变更：FORMAT_VERSION + 1」
     * （与 Phase 28 P10 给 `course_sessions` 加两列时一样）：
     * 导入端要能识别出「这份备份来自开关还在 DataStore 的年代」。
     *
     * ⚠️ 向后兼容：`[UserProfileEntity.categoryBudgetEnabled]` 有默认值 `false`，
     * 老备份解出来自然是「关」；`BackupValidator` 只拒绝 `formatVersion > FORMAT_VERSION`，
     * 所以升到 9 之后 **formatVersion ≤ 9 的备份依然能读**。
     */
    /** v13：tasks 新增提醒结束基准与持续提醒字段，旧备份缺省为 false。 */
    const val FORMAT_VERSION: Int = 13

    /**
     * App 数据库 schema version（备份时的 schema 版本）
     *
     * ⚠️ Phase 5：必须与 [com.example.personalassistant.core.database.APP_DATABASE_VERSION] 同步。
     * 它由 BackupFormatVersionTest 直接引用那个常量比对，不是比对字面量。
     *
     * Phase 16（v15）：新建 `task_lists` + `tasks` 加 7 列 + `sub_tasks` 整表并入 `tasks`。
     * 这里**不再写字面量** —— 直接引用 [APP_DATABASE_VERSION]，
     * 以后 schema 升版只要动数据库那边一个常量，备份这边自动跟上（老漂移的根治）。
     */
    const val DB_VERSION: Int = APP_DATABASE_VERSION

    /** 应用包名（写入 manifest 用于跨应用保护）*/
    const val APPLICATION: String = "com.example.personalassistant"

    /** manifest 文件名 */
    const val FILE_MANIFEST: String = "manifest.json"

    /** checksums 文件名 */
    const val FILE_CHECKSUMS: String = "checksums.json"

    /** data 目录 */
    const val DIR_DATA: String = "data"

    /**
     * 文件区段目录（Phase 30 P7.2）
     *
     * ZIP 里 `files/attachments/…` 与 `files/avatars/…` 两棵子树的根。
     * 路径常量本体在
     * [com.example.personalassistant.core.backup.files.BackupFilePaths]，
     * 这里只留一份给校验器 / 导入侧判断「这个条目是不是文件区段」。
     */
    const val DIR_FILES: String = "files"

    /** ZIP 文件名前缀 */
    const val ZIP_PREFIX: String = "cyrene-backup-"

    /** ZIP 文件名后缀 */
    const val ZIP_SUFFIX: String = ".zip"

    /**
     * 生成 ZIP 文件名（如 cyrene-backup-20260907-181500.zip）
     */
    fun defaultZipName(timestamp: Long = System.currentTimeMillis()): String {
        // 时间戳格式化为本地时间 yyyyMMdd-HHmmss
        val formatter = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US)
        return "$ZIP_PREFIX${formatter.format(java.util.Date(timestamp))}$ZIP_SUFFIX"
    }
}
