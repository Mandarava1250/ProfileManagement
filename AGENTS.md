# AGENTS.md

本文件面向在本仓库工作的 AI 编程代理。目标是在不破坏既有行为的前提下，用尽量小的改动完成需求，并给出可复现的验证证据。

项目文档、计划与历史记录较多；如果它们与当前代码冲突，以代码、Gradle 配置和实际运行结果为准。默认用中文回复；代码、标识符、命令、日志和异常信息保留原文。

## 1. 项目速览

纯离线 Android 个人助手 App，包含课表、任务 / 清单、记账、日历、习惯、学业档案、全局搜索、备份恢复和设置等模块。

- 单 Activity + Jetpack Compose + Navigation Compose
- Kotlin 2.0.21，AGP 8.13.2，Gradle wrapper 9.5.0，JDK 17
- `minSdk 26`，`compileSdk / targetSdk 34`
- Room + DataStore + Hilt + WorkManager / AlarmManager + MVVM + Clean Architecture
- 命名空间与 `applicationId`：`com.example.personalassistant`；debug 包名追加 `.debug`
- 本文件写作时 `versionName` 为 `0.4.0`，`versionCode` 为 `8`
- 本文件写作时 Room schema 为 v30，备份格式为 v9；以 `APP_DATABASE_VERSION` 和 `BackupFormatVersion.FORMAT_VERSION` 为准

主要代码位置：

```text
app/src/main/java/com/example/personalassistant/
├── MainActivity.kt / PersonalAssistantApp.kt
├── navigation/              # Screen 路由、底部 Tab、AppNavHost
├── core/                    # 数据库、DI、备份、主题、通用组件、工具、分享、重置
│   └── ui/theme/DesignTokens.kt   # 间距 / 圆角 / 语义色的单一真相源
├── feature/<module>/        # 每个模块内部 data / domain / presentation 三层
└── service/reminder/        # 提醒调度与广播接收器
```

测试与文档：

- `app/src/test/`：JVM 单测
- `app/src/androidTest/`：仪器测试（Room 迁移、真实文件读写、Compose UI）
- `app/schemas/`：Room schema 快照，迁移校验的机械真相
- `DEV_LOG.md`：项目进度、验证结果和踩坑的权威记录
- `docs/specs/`、`docs/plans/`、`docs/verified/`、`docs/manual-verification/`：需求、计划、验证证据和人工验收清单
- `.cyrene/`：本机历史计划、开发日志、截图和临时脚本；已被 `.gitignore` 屏蔽，只作为参考，**不要提交或移动仓库文件进去**

README 中的功能说明、表数量和版本号可能滞后于代码。涉及数据库、版本或依赖时，先查代码常量与 Gradle 配置。

## 2. 工作方式

1. **先读再改。** 先看相关代码、测试、`DEV_LOG.md` 的对应阶段，以及 `.cyrene/docs/` 或 `docs/plans/` 中仍相关的计划。不要仅凭 README 或旧计划推断现状。
2. **及时澄清。** 用户指令存在模糊之处，或存在可能影响实现方式、分支操作、提交内容或发布结果的歧义时，必须随时使用 ChatGPT 自带的提问框提问，得到明确答复后再执行；不要自行决定，也不要通过结束本轮回复代替提问。
3. **最小改动。** 只改与需求直接相关的代码；不顺手重构、不批量格式化、不升级依赖、不改无关注释。发现无关问题可以单独指出，不要混进本次改动。
4. **跟随现有风格。** 包结构、命名、KDoc / 注释语言和 UI 写法都以所在模块为准。这个项目的注释和 KDoc 主要使用中文，并习惯解释「为什么」和踩坑背景。
5. **验证后再汇报。** 区分「编译通过」「JVM 单测通过」「设备上跑过」「人工目测过」。没有实际运行的结果不要写成已验证。
6. **危险操作先确认。** 删除分支、`reset --hard`、强推、重写已推送历史、批量删除文件、发版或打 tag 等不可逆操作，必须有用户明确授权。
7. **保护工作区。** 开始前查看 `git status`；工作区可能有用户尚未提交的改动。不要用 `git checkout -- .`、`reset --hard` 或清理命令覆盖它们。
8. **临时文件归位。** 验证脚本、截图、UI dump 放在 `artifacts/`、`logs/` 或 `.cyrene/tmp/`，用完清理；不要散落在仓库根目录，也不要把它们提交进版本库。

## 3. 构建与验证

### 环境

- JDK 17；Android SDK 34 + Build-Tools 34.0.0
- 仓库自带 Gradle wrapper，不需要全局安装 Gradle
- `local.properties` 需要配置 `sdk.dir`；该文件和 `keystore.properties`、`*.jks` 都不进版本库
- Windows PowerShell 使用 `.\gradlew.bat`；Git Bash / CI 使用 `./gradlew`

### 常用命令

```powershell
# 最低提交门槛：编译 debug，并跑完整 Hilt 依赖图
.\gradlew.bat :app:assembleDebug

# JVM 单测
.\gradlew.bat :app:testDebugUnitTest

# 只编译仪器测试源码，不代表测试已经运行
.\gradlew.bat :app:compileDebugAndroidTestKotlin

# 在已连接的设备 / 模拟器上跑仪器测试
.\gradlew.bat :app:connectedDebugAndroidTest

# R8 + lintVital；没有配置签名时产物会是未签名 APK
.\gradlew.bat :app:assembleRelease
```

聚焦单个 JVM 测试类：

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.personalassistant.core.database.Migration_29_30Test"
```

聚焦单个仪器测试类：

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest `
  -Pandroid.testInstrumentationRunnerArguments.class=com.example.personalassistant.core.database.Migration_29_30Test
```

### 本地运行与界面走查

仓库提供 `scripts/local.ps1`：

```powershell
.\scripts\local.ps1            # 构建 + 安装 + 启动 + 导 UI + 走查四个 Tab
.\scripts\local.ps1 Build      # 只 assembleDebug
.\scripts\local.ps1 Run        # 安装并冷启动
.\scripts\local.ps1 Test       # JVM 单测
.\scripts\local.ps1 Device     # 查看设备与 AVD
.\scripts\local.ps1 Log        # 抓本进程告警及以上日志
```

- 修改 PowerShell 脚本时保持 **UTF-8 with BOM**，否则 Windows PowerShell 5.1 可能按 GBK 解码并破坏中文引号。
- `artifacts/` 和 `logs/` 是本地产物，已被忽略，不要提交。
- 旧文档里的 `pm_api34` 可能不存在；以 `scripts/local.ps1 Device` 或 `adb devices` 的实时结果为准。仓库历史中常用 `pm_ui36`。
- 全量 `connectedDebugAndroidTest` 可能耗时二十分钟以上；改动明确时优先跑聚焦测试类。

### 验证口径

- 普通代码改动：至少 `:app:assembleDebug` + `:app:testDebugUnitTest`。
- 改动仪器测试或触及数据库迁移 / 真实文件 IO：再跑对应的 `connectedDebugAndroidTest`。
- 改动 UI 布局、间距或交互：自动测试只能证明「能渲染、控件在」，不能证明「好看」；需要设备走查，或在汇报中明确写「未做人工目测」。
- 不要因为任务显示 `UP-TO-DATE` 就断言测试通过；需要时用 `--rerun-tasks` 强制重跑。
- 依赖下载被镜像拦截时，优先用临时 `--init-script` 解决，不要为了临时网络问题永久修改 `settings.gradle.kts`，也不要把临时脚本提交进仓库。

## 4. 架构与编码约定

### 分层与依赖

- 每个 feature 内部保持 `data` / `domain` / `presentation` 三层：Entity、DAO、Mapper、Repository 实现在 `data`；模型、仓库接口、UseCase 在 `domain`；Screen、ViewModel、UiState、组件在 `presentation`。
- 跨 feature 复用的内容下沉到 `core/`。**不要让 feature 反向依赖另一个 feature**；出现跨模块需求时先找 `core/` 的合适落点。
- 依赖注入使用 Hilt。模块级绑定放在 feature 的 `di/`，全局基础设施放在 `core/di/`。
- 新增页面时同步处理 `navigation/Screen.kt` 路由、`AppNavHost.kt` 注册和必要的底部 Tab / 返回栈行为；二级页面通常不带底栏。

### 命名

- Entity：`XxxEntity`；DAO：`XxxDao`；仓库接口：`XxxRepository`；实现：`XxxRepositoryImpl`；业务编排：`XxxUseCase`；页面：`XxxScreen`；状态：`XxxUiState`。
- 数据库版本常量使用 `APP_DATABASE_VERSION`，备份版本使用 `BackupFormatVersion.FORMAT_VERSION` / `DB_VERSION`，不要再写一份字面量。

### 协程、Flow 与 ViewModel

- IO 操作使用挂起函数；Room 查询返回 `Flow` 时，UI 用 `collectAsStateWithLifecycle()` 收集。
- `combine` 的变参上限是 5 路。超过时先把各路元素统一成同一种类型（例如搜索用的 `SearchBucket`），再使用 `combine(Iterable)`；不要硬拆成 `List<Any?>` 再强转。
- ViewModel 的 `init {}` 必须放在它引用的属性之后。`viewModelScope` 使用 `Dispatchers.Main.immediate`，构造期启动的协程可能立即执行；属性尚未初始化时读取会得到 `null` / NPE。
- 生产代码避免新增 `GlobalScope` 或不受生命周期管理的收集。`runBlocking` 只用于同步系统 API 的边界（例如 `CourseReminderScheduler` 里的 AlarmManager 路径），不要用它包住普通业务逻辑。

### 时间、金额与颜色

- 时间字段统一用 `Long` 毫秒时间戳；课表时刻用当天分钟数（0–1439）。
- 周次与日期的换算以 `core/academic/SemesterDateResolver` 为单一真源；日期工具优先复用 `DateUtils`，不要在各模块重复实现一套周次算法。
- 金额在领域层和数据库中使用 `Long`，单位是**分**。新增字段不要退回 `Double`；展示使用 `CurrencyFormatter.formatCents`，输入解析使用 `CurrencyFormatter.parse` / `AmountParser`。
- 持久化的颜色值使用 ARGB `Long`（与 `tags` / `task_lists` / 分类表一致）。Compose 中再转成 `Color`。
- UI 间距只用 `AppSpacing` 的六档，圆角优先用 `AppRadii`；语义色从 `LocalAppColors` 取，暖白表面色从 `LocalAppSurfaces` 取。不要在组件里写死 `Color(0x...)`。
- 优先复用 `core/ui/components/` 的组件（`AppCard`、`AppTopBar`、`AppDivider`、`EmptyState`、`InlineSearchBar` 等），避免每个页面各造一套。

### 文案与错误

- 用户可见文案目前中文直写与 `strings.xml` 并存；跟随所在模块和文件的既有做法，不要借机全量迁移。
- 「合法但被拒绝」的分支必须把原因显示给用户。不要用没有 `onFailure` 的 `runCatching` 静默吞掉异常。

## 5. 数据一致性红线

### 记账与账户

- 记账相关表都按 `accountId` 隔离；新增查询、统计、写入、删除时必须带当前账户条件，禁止跨账户读写。
- `transactions` 与 `daily_pools` 的写入必须在同一个 Room 事务中，否则会出现「记了账但零钱池没扣」或并发丢更新。参考 `FinanceDao.recordExpense`、`recordIncome`、`deleteTransactionAndRollbackPool`。
- 一笔跨账户转账是两行（转出 `type=2` + 转入 `type=3`），共享同一个 `transferPairId`，必须同生同灭。删除按 `pairId` 一次删两行；禁止原地编辑转账，也禁止走普通流水删除路径。
- 删除账户时，要清掉本账户的数据，以及 `transferAccountId` 指向本账户的配对行；新增带 `accountId` 或转账引用的表时，必须接入账户删除 / 重置链路。
- 记账分类、任务分类、日历分类的命名校验统一走 `core/category/CategoryNaming`，不要各写一套重名规则。

### Room 事务

- 涉及多表写入的 UseCase 使用 `@Transaction`，或在 Repository 中用 `withTransaction` 包裹。
- 唯一约束、外键级联和「删除前引用计数」属于数据层职责，不能只靠 UI 禁用按钮。

## 6. Room schema 与备份

### Schema 变更流程

1. 修改 Entity。
2. 将 `APP_DATABASE_VERSION` + 1。
3. 新建 `Migration_<旧>_<新>`，在 `AppDatabase.ALL_MIGRATIONS` 中注册。
4. 确认 `BackupFormatVersion.DB_VERSION` 仍引用同一个常量，不要改成新的字面量。
5. 构建后提交 `app/schemas/com.example.personalassistant.core.database.AppDatabase/<新版本>.json`；不要手改生成文件。
6. 写两类测试：
   - JVM：断言迁移 SQL 的形状、语句数、默认值和注册关系。
   - androidTest：`runMigrationsAndValidate(name, 新版本, true, MIGRATION_X_Y)`，并验证老数据保留、索引 / 唯一约束和 seed 数据。

硬性规则：

- 已发布的 Migration 不得修改，版本号不得回退或复用。
- 迁移中的 `DEFAULT` 必须与 Entity 的 `defaultValue` 逐字一致；Room 会通过 `PRAGMA table_info.dflt_value` 在运行时比对。
- 可空且迁移中没有 `DEFAULT` 的列，不要声明 `defaultValue = "NULL"`，否则 schema 校验会失败。
- JVM 测 SQL 形状不等于迁移可用；没有跑过 `runMigrationsAndValidate` 就不能声称迁移已验证。
- 新列名先在现有 Entity、迁移和 schema JSON 中查证，避免抢号或重复命名。

### 备份链路

备份格式版本规则集中在 `BackupManifest` / `BackupFormatVersion`：

- 新增表：把表加入清单即可，`FORMAT_VERSION` 不必升。
- 新增字段或有默认值的兼容性加法：按现有注释判断；字段变更、删除字段、改变字段语义通常需要升 `FORMAT_VERSION`。
- 老备份必须继续可读；导入侧对缺失字段要有默认值或明确容错。

新增可备份的表或字段时，通常要同步检查整条链路：

```text
BackupPayload
BackupPayloadBuilder
BackupTableCodecs
BackupSerializer
BackupExporter
BackupImporter（合并与整表替换两条路径）
BackupCurrentSnapshotProvider
CurrentDbSnapshot
BackupDiffCalculator
BackupPreviewScreen
```

- 导入顺序必须尊重外键：父表在前，子表在后；例如 `task_categories` 必须排在 `tasks` 前。
- 备份 ZIP 还包含 `manifest.json`、`checksums.json`、`data/*.json`、附件和头像；改动文件类数据时同时检查 `core/backup/files/`。
- 备份加密是可选层，明文路径必须保持兼容；不要因为加密改动破坏 `CYRNBK01` 魔数分流。
- 备份格式变化必须补兼容性测试（至少覆盖旧格式解析），不能只测新格式导出。

## 7. 离线与平台约束

- App 是纯离线的，不申请 `INTERNET` / `ACCESS_NETWORK_STATE`。没有用户明确要求时，不要新增网络权限、云服务依赖或在线同步。
- 现有权限只围绕通知、开机重建调度和精确闹钟；新增权限需要明确的产品理由。
- 提醒与后台任务走现有 `ReminderScheduler` / WorkManager / AlarmManager 体系，不要另起一套调度。
- 附件、头像、备份文件都落在应用自有目录或 SAF；不要假设有广泛存储权限。

## 8. 测试写法

- JVM 单测使用 JUnit4 + `kotlinx-coroutines-test`，协程用 `runTest`，Flow 常用 `.first()` 取一次值。
- **Fake 优先，不引入 Mockito**。需要替身时写 `FakeXxxRepository` / `FakeXxxDao`，并放在与被测代码对应的测试目录。
- 顺序不变量尽量放在能被少量 Fake 覆盖的 UseCase 切口上，而不是堆在 UI 或真实数据库测试里。
- 仪器测试类使用 `@RunWith(AndroidJUnit4::class)`；方法名用 camelCase。由于 `minSdk 26` 对应的 DEX 版本不允许方法名含空格，**androidTest 不要使用反引号方法名**。
- 仪器测试的 `@Test` 方法如果使用表达式体，显式写 `: Unit`，避免返回类型推断带来的问题。
- Compose UI 测试依赖 `LocalSnackbarMessenger` 等 CompositionLocal 时，记得在测试环境提供对应值，不要绕过 `AppNavHost` 后让页面直接读取未提供的 local。
- 数据库测试注意复合外键：`transactions.categoryId` 指向 `categories(accountId, id)`，测试 helper 写死账户 id 会导致「对方账户」插入失败。

## 9. 文档、提交与分支

### DEV_LOG

- 完成一个阶段或计划后，在 `DEV_LOG.md` 追加一节，记录：完成了什么、关键文件、验证命令与结果、踩坑和仍未验证的部分。
- 状态标记沿用项目习惯：`✅` 只给真正跑通并验证过的项；环境阻塞或只完成代码的写 `🟨` / `⛔`，不要虚标。
- 「编译通过」和「测试真的跑过」要分开写。

### 提交信息

需要提交时沿用现有风格：Conventional Commits 前缀 + 中文摘要，例如：

```text
feat(phase34): 任务分类改为独立表
fix(backup): 修复旧备份导入时的外键顺序
refactor(core): 收敛分类命名校验
test(phase34): 补任务搜索 DAO 测试
docs(dev-log): 补 Phase 34 验证结果
chore(release): 版本号 0.3.1
```

仓库历史中常见「两步式提交」：先提交功能改动并推送，拿到短 hash 后，再单独提交 `chore(dev_log): ... @<hash>` 台账。需要提交时按此节奏执行；DEV_LOG 提交应与对应功能处于同一分支。

### 分支与发布

- `main` 只记录已发布的版本，不接受日常开发改动；只能在正式发布流程中更新。
- `Develop` 是开发集成分支，不能在该分支上直接修改代码、文档、配置或执行回退。
- 所有开发、调试、修复和回退都在从最新 `Develop` 创建的子分支中进行；阶段性大改沿用 `feature/phase-<编号>-<主题>` 等分支命名。
- 子分支完成本轮工作后，必须经用户明确确认才能合并回 `Develop`。
- 正式发布时，从最新 `Develop` 创建 `release/vX.Y.Z`，经用户确认后合并到 `main`；在 `main` 上创建 `VX.Y.Z` 标签，推送 `main` 和标签，并创建 GitHub Release。发布完成后，将 `main` 同步回 `Develop`。
- 只有用户明确提出 Release 并提交时，才执行正式发布；未经用户明确要求，不得合并到 `main`、推送发布标签或创建 GitHub Release。
- 个人清单采用 `V<主版本>.<小版本>.<对小版本中出现的 BUG 的修复>` 格式，三个版本号均由用户直接指定。
- `.cyrene/`、`artifacts/`、`logs/`、`local.properties`、`keystore.properties`、`*.jks` 都不应提交。

## 10. 完成标准

开始前把任务转成可验证的目标，例如：

- 修 bug：先复现或找到失败测试，再做最小修复，最后重跑同一路径。
- 加校验：验证非法输入被拒绝，合法输入仍然可用。
- 重构：改动前后行为一致，相关测试全部通过。
- 改 UI：编译通过、交互测试通过，并说明是否做过设备走查。
- 改数据库：JVM SQL 形状测试 + androidTest 迁移实跑 + 老数据保留验证。

汇报时说明：改了什么、为什么改、跑了哪些命令、结果如何，以及哪些部分没有验证或仍有风险。保持简洁，不要用「应该可以」代替实际结果。
