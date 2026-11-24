# 多功能个人助手 App（Personal Assistant）

纯离线 Android 个人助手 App，集 **课表 / 任务清单 / 记账 / 日历** 四大模块于一体，
并提供 **多账户 + 账户头像 + 跨账户转账**、**全局搜索**、**备份恢复（可选加密）**、**主题系统**、
**习惯打卡 / 零钱池** 与 **学业档案 / 自定义 GPA 制式** 等能力。

基于 **Jetpack Compose + Room + Hilt + MVVM + Clean Architecture** 构建。

![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-3DDC84?logo=android)
![Language](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin)
![Min SDK](https://img.shields.io/badge/minSdk-26-blue)
![Target SDK](https://img.shields.io/badge/targetSdk-34-blue)
![Room](https://img.shields.io/badge/Room-2.6.1-2ea44f)
![License](https://img.shields.io/badge/license-MIT-lightgrey)

---

## 功能特性

### 基础设施

- 单 Activity + Navigation Compose + 底部 4 个 Tab + 第 5 位「更多」面板（我 / 设置）
- Material 3 主题系统：樱花粉 + 浅色 / 深色 / 跟随系统 + Android 12+ 动态色
- Room 数据库 + DataStore 偏好设置 + WorkManager 后台调度
- 通知渠道 4 类（课程提醒 / 任务提醒 / 日程提醒 / 记账与零钱池）+ Android 13 通知权限引导 UI
- 通用工具：`DateUtils` / `CurrencyFormatter` / `NotificationHelper`

### 课表（timetable）

- `CourseEntity` / `SemesterEntity` / `CourseSessionEntity`（课时）+ CRUD；**一门课多课时**，真实排课在 `course_sessions`
- 周次下沉到课时（`course_sessions.weeks`，可空 = 沿用课程级）；教师 / 地点同样可按课时覆盖（空串 = 沿用课程级）
- 周视图课程网格、课程编辑页（节数滚轮 / 周次选择 / 教室 / 老师）、事件 vs 课程冲突检测
- 滴答清单导入：SAF 选 JSON → 解析（多路 rrule 兜底）→ 预览 → 逐门写入
- 调课 / 请假：按「某门课 × 某天」记**停课**或**改期**；课表上停课的块**仍然画出来**（灰底 + 名字划线 + 「已停课」），日历与日程流里**不出现**（那天就是没安排）；改期挪来的课按例外里定的新时段落位
- 课程 → 日历事件一键生成：顶栏入口，**增量**（跳过已存在）/ **覆盖**（先删后建）两种模式；幂等键 = `(课程, 原定时刻)`，同一次课无论被挪到哪一天都不会重复生成

### 任务与清单（task）

- 任务 / 子任务 / 标签（`TagEntity` + 关联表）三层 CRUD
- 优先级 5 档 + 四象限分组（Eisenhower），6 Tab 切换 + 长按自定义档名（DataStore 持久化）
- 筛选 / 排序 / 拖拽手动排序（`tasks.manualOrder`）/ 重复任务（`repeatType + repeatDays`）
- 提醒调度：WorkManager 预排 + AlarmManager 精确触发，节假日感知策略（提前 / 当天 / 跳过）
- 清单能力：分类 / 截止时间 / 优先级 / 金额 / 标签 / 分组筛选排序 / 子任务嵌套（最深 3 层）
- 清单模型合并 + 抽屉式清单页：`tasks` 承载清单项，`task_lists` 承载归属地；底栏「任务」改名「清单」，单页 + 左侧抽屉
  - 智能清单：收集箱 / 今天 / 明天 / 最近 7 天 / 全部 / 已完成
  - 用户清单：自建归属地，带未完成数徽标，可新建 / 重命名 / 删除 / 归档

### 记账（finance）

- 流水 CRUD + 分类管理（含自定义图标）+ 月度预算 + 每日零钱池（跨天刷新）
- 分类合并（多对一，分类预算额度自动累加）+ 分类拖拽排序 + 内置分类删除守卫
- 分类预算：给餐饮、交通等分类各设一份额度；总开关**默认关**（设置页 → 记账 →「按分类预算」），关闭时总额度行为与功能上线前逐字一致，已设额度不丢
- 固定支出：登记每月自动发生的支出（房租 / 订阅等），按 `lastRunYm` 幂等 —— 每月只生成一次，不重复扣零钱池
- 月度报表（柱状图 + 分类饼图，MPAndroidChart）、搜索与多维筛选、CSV 导入导出
- 报表的时间维度：**环比**（较上一账期）+ **同比**（较去年同账期）+ Top 分类近 4 个账期走势
- 多账户：记账域 4 表按 `accountId` 隔离，账户切换入口在设置页
- 附件上传：PhotoPicker + Coil 缩略图，落盘 `filesDir/attachments`（长边压至 1080 / JPEG 85）
- 账户头像：独立 `filesDir/avatars` 目录（长边 512），换图 / 清除 / 删账户三处级联清理
- 跨账户转账：两行配对（`transferPairId`）+ 派生余额（`期初 + 收 − 支 + 转入 − 转出`）+ 账户总览卡
- 分享：课表**文本**分享（按星期分组对齐）+ 账本 **CSV 文件**分享（FileProvider + `cacheDir`，带 BOM，Excel 双击不乱码）+ 一键**复制到剪贴板**

### 日历（calendar）

- 月 / 周 / 日视图 + `DayDetailSheet` + 事件编辑闭环
- 事件分类（`event_categories`）、RRULE 重复事件、事件智能提醒、冲突红条提示
- 月视图农历角标（`cn.6tail:lunar`）+ 节假日库（2025-2026 预置）

### 习惯与零钱池

- 习惯打卡：每日 / 每周目标、次数累加、支持补卡
- 连续统计：当前连续天数 + **历史最长连续纪录**
- 零钱池：账户级余额、可负数、日切结算流水、重复结算幂等

### 我（me）

- 学生档案：GPA 目标、简历文本、GPA 规则（落在 `student_profile.gpaRuleJson`）
- GPA 制式可自定义：`scaleMax`（满分绩点）/ `scaleMin`（不及格兜底绩点）/ 分数段 → 绩点映射；默认 4.0 制
- GPA 规则编辑页 + 绩点反推（绩点 ↔ 分数段互查）；规则一改，旧成绩按新规则重算
- 成绩记录页（`course_records`）：按学期分组、逐条更新成绩；同门课重修时并排显示「初学成绩 / 现有成绩」
- 加权口径：加权平均分 + 加权绩点（同一课程重修取最高绩点）

### 全局与设置

- 全局搜索：**9 个数据源**（任务 / 日历事件 / 记账流水 / 课程 / 习惯 / 任务清单 / 标签 / 记账分类 / 日历分类）聚合 + 模糊匹配 + 分组展示 + 关键字高亮
- 备份恢复：全表序列化（**24 张表**）→ SAF 导出 zip/json → 校验 → 事务化导入；WorkManager 周期备份
- 备份内容：ZIP = `manifest.json`（格式版本 + 创建时间 + 数据库版本）+ `checksums.json`（各表 JSON 的 sha256）+ `data/*.json`（各表 JSON）+ `files/attachments/` `files/avatars/`（附件与头像原文件）；**备份格式版本 6** —— v6 起附件与头像也进备份（v5 及更早的老备份只有数据库表）
- 备份加密（**可选**，默认关，设置页开启）：整个 ZIP 外面再包一层加密容器 —— **口令模式**用 AES-256-GCM + PBKDF2-HmacSHA256 派生密钥（100000 次迭代，每份备份独立的随机盐与随机 nonce）；**免口令模式**用 Android Keystore 的设备密钥（用户不用记口令，换机后解不开）
- 老备份照常能读：明文 / 密文分流只看文件头魔数（`CYRNBK01`），明文路径一个字都没改
- 设置页卡片式布局：主题切换、账户管理（新建 / 切换 / 重命名 / 删除 + 期初余额 + 头像）、备份与恢复入口、通知权限引导
- 危险操作：清除全部数据 —— 红色 Card 入口 + 「建议先备份」弹窗 + 长按 3 秒确认 + 完成反馈弹窗，覆盖 Room 表 / DataStore 偏好 / 附件 / 头像四个数据源，调度层 cancel 全部走在数据清之前

---

## 快速开始

### 前置环境

- **Android Studio** Ladybug (2024.2) 或更新（AGP 8.13.2 要求）
- **JDK 17**
- **Android SDK** 34 + Build-Tools 34.0.0
- Gradle **无需**自行安装：仓库已带 wrapper（Gradle 9.5.0，走腾讯镜像）

### 第一次打开

1. 复制 `local.properties.template` → `local.properties`，填 `sdk.dir`
2. 用 Android Studio 打开本目录，等待 Gradle Sync（首次会下载较多依赖）
3. 连接 Android 8.0+ 设备或启动模拟器，点击 ▶ Run

> `sdk.dir` 路径若含空格或单引号，建议直接用 Android Studio 打开，或使用下方 `scripts/local.ps1`（已按双引号安全处理）。

### 模拟器建议

推荐使用 **`google_apis` 镜像或真机** 进行 UI 验收。
当前 SDK 中的 `aosp_atd` 镜像存在合成子系统问题，可能出现全屏黑屏；该问题与 App 业务代码无关。
如需排查环境问题，请参阅 [`DEV_LOG.md`](DEV_LOG.md)。

### 用 PowerShell 构建并浏览界面

仓库自带 `scripts/local.ps1`，把「构建 → 安装 → 冷启动 → 导出界面控件树 → 逐屏走查」收进一条命令：

```powershell
cd <本目录>
.\scripts\local.ps1            # All：构建 + 安装 + 启动 + 导 UI + 逐屏走查四个 Tab
.\scripts\local.ps1 Build      # 只 assembleDebug
.\scripts\local.ps1 Run        # 只安装并冷启动（跳过构建）
.\scripts\local.ps1 Ui         # 导出当前屏可见文字与控件边界
.\scripts\local.ps1 Walk       # 依次点「课表 / 任务 / 记账 / 日历」，逐屏导文字并确认进程存活
.\scripts\local.ps1 Tap -Label 记账   # 按文字 / content-desc 定位并点击单个控件
.\scripts\local.ps1 Shot       # 截图到 artifacts/screen.png
.\scripts\local.ps1 Log        # 抓本进程告警及以上日志（崩溃时定位根因）
.\scripts\local.ps1 Test       # JVM 单测
.\scripts\local.ps1 Device     # 列设备与 AVD
```

脚本要点：

- 只走本机 Gradle + adb，不需要网络；产物落在 `artifacts/`（已 gitignore）。
- `Walk` 会在切屏后重试 dump，避免 Compose 页面切换动画期间 `uiautomator` 返回 `null root node` 读到脏数据。
- 文件需以 **UTF-8 with BOM** 保存，否则 Windows PowerShell 5.1 按 GBK 解码，中文字符串会破坏引号配对。

### 常用 Gradle 命令

```powershell
./gradlew :app:assembleDebug                   # 出包（会跑完整 Hilt 依赖图，提交前的最低门槛）
./gradlew :app:testDebugUnitTest               # JVM 单测
./gradlew :app:compileDebugAndroidTestKotlin   # 仪表测试源集编译
./gradlew :app:connectedDebugAndroidTest       # 需 AVD / 真机：Room 迁移 / 真实文件读写
```

---

## 项目结构

```
PersonalAssistant/
├── README.md
├── DEV_LOG.md                           # 项目开发日志（完成项 / 验证 / 踩坑，权威进度来源）
├── scripts/
│   └── local.ps1                        # 本地构建 / 安装 / 启动 / UI 走查 / 抓日志（PowerShell）
├── docs/
│   ├── specs/                           # 需求说明书
│   ├── plans/                           # 分阶段计划（Phase 30 起改存 .cyrene/docs/）
│   ├── verified/                        # 真机 / 模拟器验证留档
│   └── manual-verification/             # 人工目测清单
├── gradle/libs.versions.toml            # 版本目录（依赖集中管理）
├── app/
│   ├── build.gradle.kts                 # KSP room.schemaLocation / testOptions / androidTest assets
│   ├── schemas/                         # Room schema 快照（迁移校验用）
│   └── src/
│       ├── main/java/com/example/personalassistant/
│       │   ├── MainActivity.kt                  # 单 Activity 入口
│       │   ├── PersonalAssistantApp.kt          # Application + Hilt 根
│       │   ├── navigation/                      # Screen 路由 + BottomTab + AppNavHost
│       │   ├── core/
│       │   │   ├── database/                    # AppDatabase + Converters + Migration_*
│       │   │   ├── di/                          # CoreModule（DB / DataStore / Dispatcher）
│       │   │   ├── backup/                      # 备份：model / serializer / validator / exporter / importer / scheduler（+ crypto 加密 / decode 解码 / files 附件 / cleanup 清理 / diff 差异 / snapshot 快照）
│       │   │   ├── storage/                     # ImageEncoder（附件与头像共用的编码/删除助手）
│       │   │   ├── holiday/                     # 节假日库 + 感知策略 + 调度
│       │   │   ├── lunar/                       # 农历转换（月视图角标）
│       │   │   ├── notification/                # 通知渠道 + 权限
│       │   │   ├── academic/                    # GpaRule + GpaRuleProvider（绩点制式）+ SemesterDateResolver（周次 ↔ 日期的单一真源）
│       │   │   ├── reset/                       # 清除全部数据（Room / DataStore / 附件 / 头像）
│       │   │   ├── share/                       # 分享：ShareLauncher（chooser + 剪贴板）/ CsvEscape / CsvFileWriter
│       │   │   ├── ui/theme/                    # Color / Type / Shape / Theme
│       │   │   ├── coroutine/                   # Dispatcher 提供
│       │   │   └── utils/                       # DateUtils / CurrencyFormatter / NotificationHelper
│       │   ├── feature/                         # 每个模块内部 data / domain / presentation 三层
│       │   │   ├── timetable/                   # 课表（课时 / 编辑 / 冲突检测 / 滴答清单导入 / 调课请假 / 一键生成日历事件）
│       │   │   ├── task/                        # 任务 / 清单（四象限 / 标签 / 排序 / 重复 / 提醒）
│       │   │   ├── calendar/                    # 日历（月周日视图 / 事件分类 / RRULE / 农历）
│       │   │   ├── finance/                     # 记账（流水 / 分类 / 预算 / 零钱池 / 转账 / 报表 / 导入导出）
│       │   │   ├── habit/                       # 习惯打卡（打卡 / 统计 / 热力图）
│       │   │   ├── me/                          # 我（学生档案 + GPA 计算 + GPA 规则编辑）
│       │   │   ├── profile/                     # 多账户 + 头像
│       │   │   ├── globalsearch/                # 全局搜索
│       │   │   └── settings/                    # 设置 + 主题
│       │   └── service/reminder/                # ReminderScheduler / Receiver / BootReceiver
│       ├── test/                         # JVM 单测（Fake 优先，无 Mockito）
│       ├── androidTest/                  # 仪表测试（Room 迁移 / 真实文件 IO）
│       └── res/                          # 主题、字符串、图标、备份规则
```

---

## 数据库概览

共 **24 张表**（Room v26），主要表如下：

| 表 | 说明 |
|----|------|
| `courses` | 课程本体（dayOfWeek / startTime / endTime 收窄为**主时段镜像**；semester、weeks、reminderMinutes、credit、gradePoint） |
| `course_sessions` | 课时（courseId 外键 → courses、sortOrder、dayOfWeek、startTime/endTime 当天分钟数、teacher / location 空串 = 沿用课程级、weeks 可空 = 沿用课程级） |
| `course_records` | 成绩记录（courseId 外键 → courses、semesterName、score 百分制、gradePoint、credit；`UNIQUE(courseId, semesterName)` = 一门课一个学期一条修读记录；重修多行） |
| `course_session_exceptions` | 课时例外（调课 / 请假；courseId 外键 → courses、date、type 0=停课 1=改期、movedToDate、movedStartTime / movedEndTime、note；`UNIQUE(courseId, date)` = 一门课一天最多一条例外） |
| `semesters` | 学期（name unique、startDate、endDate、isCurrent） |
| `tasks` | 任务 = 清单项：priority、category、repeatType/repeatDays、reminderTime、manualOrder、holidayStrategy、listId、parentTaskId、amount、startAt、endAt、completedAt、isPinned |
| `task_lists` | 清单（nameNormalized、displayName、colorHex、iconKey、sortOrder、isSystem、isArchived）；内置「收集箱」id = 1 |
| `tags` / `task_tag_cross_ref` | 标签与任务 ↔ 标签关联 |
| `events` | 日历事件（date、startTime、isAllDay、reminder、categoryId、rrule、linkedCourseId / linkedCourseDate = 课程一键生成事件的幂等键） |
| `event_categories` | 事件分类（name、color、iconKey、orderIndex） |
| `transactions` | 记账流水（amount、type、categoryId、date、attachmentUri、accountId、transferAccountId、transferPairId、linkedTaskId） |
| `categories` | 记账分类（含内置「转账」分类 `type = 2`，不进选择器） |
| `monthly_budgets` | 月预算（yearMonth unique、totalAmount、carryOverEnabled） |
| `category_budgets` | 分类预算（accountId + categoryId 复合外键 → categories、yearMonth、amount；`UNIQUE(accountId, categoryId, yearMonth)`；总开关默认**关**，关闭时不读不写） |
| `daily_pools` | 每日零钱池（date unique、remainingAmount、carryOver） |
| `holidays` | 节假日（2025-2026 预置） |
| `user_profiles` | 账户（name、avatarUri、initialBalance；当前账户标记走 DataStore） |
| `student_profile` | 学生档案（GPA 目标、简历文本、GPA 规则 JSON —— `scaleMax` / `scaleMin` / 分数段 → 绩点映射） |
| `habits` | 习惯（name、iconKey、color、targetType、targetCount、unit、sortOrder、isArchived） |
| `habit_checkins` | 习惯打卡（habitId → habits、date、count、note；一天一条 + 次数累加，支持补卡） |
| `coin_pools` | 零钱池（accountId unique → user_profiles、balance 可负数、note、lastSettledDate；一个账户一个池） |
| `coin_pool_settlements` | 零钱池日切结算流水（accountId + date 唯一、amount 可负、ym 账期；重复结算靠它幂等） |
| `recurring_expenses` | 固定支出（accountId + categoryId 复合外键 → categories、amount、dayOfMonth、note、enabled、lastRunYm；`lastRunYm` 保证每月只生成一次） |


### 数据一致性约束

1. **零钱池**：`transactions` 与 `daily_pools` 的写入必须在同一 Room 事务中，否则会出现「记账了但零钱池没扣」或并发丢更新。
   参考 `FinanceDao.recordExpense / recordIncome / deleteTransactionAndRollbackPool`。
2. **转账配对**：一笔转账是两行（转出 + 转入，共享 `transferPairId`），必须 `@Transaction` 同生同灭；
   删除走 `pairId` 一次删两行，且禁止原地编辑、禁止走普通 `deleteTransaction`（DAO + Repository 两层都拦）。

### Schema 变更流程

- 改 Entity → `APP_DATABASE_VERSION + 1` → 写 Migration 并注册 → 同步 `BackupFormatVersion.DB_VERSION`
- 版本号常量是唯一真相源（`@Database` 注解与交叉引用测试都读它），不要改回字面量
- 已发布的 Migration 不得修改
- 新列名先在代码与 `app/schemas/` 里查证再编号，避免抢号

---

## 技术栈

| 类别 | 技术 | 版本 |
|------|------|------|
| 语言 | Kotlin | 2.0.21 |
| 编译 | KSP | 2.0.21-1.0.28 |
| 构建 | AGP | 8.13.2 |
| Gradle | Gradle（wrapper） | 9.5.0 |
| UI | Jetpack Compose (BOM) | 2024.02.02 |
| 主题 | Material 3 + Material Components | 1.11.0 |
| 架构 | MVVM + Clean Architecture（data / domain / presentation） | — |
| 导航 | Navigation Compose | 2.7.7 |
| 数据库 | Room | 2.6.1 |
| DI | Hilt | 2.51.1 |
| 偏好 | DataStore Preferences | 1.0.0 |
| 后台 | WorkManager（+ AlarmManager 精确闹钟） | 2.9.0 |
| 图表 | MPAndroidChart | v3.1.0 |
| 图片 | Coil Compose | 2.7.0 |
| 农历 | cn.6tail:lunar | 1.7.5 |
| 序列化 | kotlinx-serialization | 1.6.2 |
| 测试 | JUnit4 + kotlinx-coroutines-test + Room-testing + Espresso | — |
| JDK | JDK | 17 |

---

## 离线特性

- 不申请 `INTERNET` / `ACCESS_NETWORK_STATE`（Manifest 内确认无网络权限）
- `POST_NOTIFICATIONS`：课程 / 任务 / 事件提醒（Android 13+ 运行时申请，已有引导 UI）
- `RECEIVE_BOOT_COMPLETED`：开机重设 WorkManager 调度
- `SCHEDULE_EXACT_ALARM` + `USE_EXACT_ALARM`：精确提醒
- 备份走 Storage Access Framework 导出到本地，附件 / 头像存 `filesDir`（不申请存储权限），**备份时一并打包进 ZIP**
- PhotoPicker（`PickVisualMedia`）选图，立即拷为自有 `file://`，不需要持久化 URI 授权

---

## 开发规范

- **包结构**：按 feature 模块分包，模块内部 `data` / `domain` / `presentation` 三层；跨模块复用下沉到 `core/`
- **命名**：Entity 统一后缀（`CourseEntity`）、DAO 接口（`CourseDao`）、Repository 实现（`XxxRepositoryImpl`）、业务编排（`XxxUseCase`）
- **协程**：IO 操作一律挂起函数；DB 自动在 IO 线程执行
- **Flow**：DB 查询返回 `Flow`，UI 用 `collectAsStateWithLifecycle()`；`combine` 变参最多 5 路 —— 超出时先把各路元素类型统一（见全局搜索的 `SearchBucket`）再走 `combine(Iterable)`，别硬拆成 `List<Any?>`
- **ViewModel 的 `init{}` 必须写在它引用的属性之后**：`viewModelScope` 是 `Dispatchers.Main.immediate`，构造期 `launch` 的协程体会在主线程内联立即执行；若被引用的 `StateFlow` 属性尚未初始化，会读到 `null` → NPE
- **时间**：时间字段用 `Long` 毫秒时间戳，课表时间用当天分钟数（0-1439）
- **事务**：涉及多表写入的 UseCase 用 `@Transaction` 包裹
- **测试**：Fake 优先，不引入 Mockito；顺序不变量放在「能被少量 fake 覆盖」的 UseCase 切口上；仪表测试 `@Test` 方法必须显式写 `: Unit`
- **提交前**：至少 `assembleDebug`（唯一会跑完整 Hilt 依赖图的档位）+ `testDebugUnitTest` 全绿
- **错误可见**：有「合法但被拒绝」分支的操作，必须把拒绝原因显示出来，不要用无 `onFailure` 的 `runCatching` 静默吞掉

---

## 文档导航

| 文件 | 用途 |
|---|---|
| [`DEV_LOG.md`](DEV_LOG.md) | 项目开发日志：逐阶段完成项、验证结果、踩坑笔记、进度状态 |
| [`docs/specs/`](docs/specs) | 需求与功能约束 |
| [`docs/plans/`](docs/plans) | 分阶段计划文档 |
| [`docs/verified/`](docs/verified) | 真机 / 模拟器验证留档 |
| [`docs/manual-verification/`](docs/manual-verification) | 人工目测清单 |
| `app/schemas/` | Room 各版本 schema 快照，迁移正确性的机械真相 |

---

## 📄 License

本仓库的源代码遵循 [`MIT License`](LICENSE)，Copyright (c) 2026 Playa。