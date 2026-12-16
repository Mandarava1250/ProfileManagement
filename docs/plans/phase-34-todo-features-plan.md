# Phase 34 · 任务模块增强（TODO List / Microsoft To Do 对标 + 搜索 + 自定义分类 + 新建任务重构）

> 制定日期：2026-12-10
> 基线：`main` @ `9901873`（v0.3.1）
> 状态：**已执行**（批次 1-4 全部落地，收口回归见文末）

## 0. 目标（对应用户 4 条需求）

| # | 需求 | 落点 |
|---|---|---|
| 1 | 参考 TODO List / Microsoft To Do 添加特色功能 | A 组：自然语言快速输入接入新建任务页 + 步骤（子任务）结构化 + 优先级选择器改版 |
| 2 | 搜索功能：搜索**所有**任务，最新→最久排序 | B 组：独立「搜索全部任务」页 + `UPDATED_DESC` 排序 |
| 3 | 新建任务的分类**可自定义**，不再固定四选一 | C 组：`task_categories` 新表 + 自定义分类 CRUD + 颜色 |
| 4 | 参考滴答清单风格，优化并重构新建任务整体风格 | D 组：新建任务页改版（滴答式分区 + token 化 + 内联快速输入） |

## 1. 现状盘点（已核实的关键事实）

### 1.1 已有能力（可直接复用，不要重写）

- **滴答式自然语言解析器**已存在且完整：`feature/task/domain/model/QuickInputParser.kt`
  - 支持日期（今天/明天/后天/N天后/下周一/本周三/周五/X月Y日/YYYY-MM-DD）
  - 支持 `#标签` / `~清单`
  - 纯函数，`parseQuickInput(input, today, zoneId, defaultTime)` → `ParsedQuickInput(title, dueDate, tokens)`
  - `removeTokenRange(text, range)` 用于「点 chip 删掉这一项」
- **解析结果 chip 行**已存在：`presentation/components/QuickInputChipRow.kt`（`internal`，同 module 可直接用）
- **内联快速输入条**已存在：只在 `ChecklistTab.kt`（清单页）用了，`TaskEditScreen`（新建任务页）**完全没接**
- **清单 / 标签 / 四象限 / 命名过滤器 / 完成率统计**均已实现
- **全局搜索**已存在（9 个数据源，LIKE 匹配），但**没有任务模块内的独立搜索页**，也没有「更新时间」排序项

### 1.2 分类的现状（需求 3 的核心问题）

- `TaskCategory` 是**自由文本 + 4 个写死预设**（工作/学习/生活/其他），落在 `tasks.category` 一列上，**没有独立的分类表**
- `TaskCategory.candidates(usedNames)` 已能「把用过的分类并进候选列表」—— 名字能自定义，但**颜色只有预设那 4 个**，自建分类一律 `#E8EAF6`
- 分类**没有**重名校验（`CategoryNaming.validateName` 存在但任务侧没接）
- 分类**不能删除/改名**（用不上了也只能留着）
- 筛选面板 / 清单项编辑弹窗 / 分类色条 三处**都只读 `TaskCategory.PRESETS`** → 自定义分类在这些地方**没有颜色、也没有筛选项**
- `TaskCategory.kt` 的 KDoc 已明确写下取舍：「等任务分类真要跟记账/日历的分类打通时再统一处理」—— 本 Phase 就是那一刻

### 1.3 数据层事实

- `APP_DATABASE_VERSION = 29`，`BackupFormatVersion.FORMAT_VERSION = 9`
- `tasks` 表有 `createdAt` / `updatedAt` 两列；`TaskSort` / `ChecklistSort` **都没有「更新时间」排序项**
- `TaskDao.searchTasks` 的排序是 `priority DESC, dueDate IS NULL, dueDate ASC, updatedAt DESC` —— **不是最新优先**
- 没有 FTS；`LIKE '%x%'` 必然全表扫（个人助理量级下可接受）
- 备份表清单的**唯一真源**是 `core/backup/model/BackupTableCodecs.kt` 的 `TABLE_CODECS` —— 加表只改一处 + `BackupPayload` / `BackupPayloadBuilder` 各加一个字段
- Room schema 导出已开，落在 `app/schemas/com.example.personalassistant.core.database.AppDatabase/{version}.json`

### 1.4 环境事实

- `adb` 不在 PATH，但在 `D:\Software\Code\Android\Sdk\platform-tools\adb.exe`
- **有一台在线设备**：`emulator-5554`（AVD `pm_ui36`）→ 可以跑 `connectedDebugAndroidTest` 做真机迁移校验
- 基线 `:app:compileDebugKotlin` 通过

## 2. 关键设计决策（先拍板，避免返工）

### 决策 1：分类建独立表 `task_categories`（而不是继续用自由文本）

**理由**：需求 3 要「自定义分类」，而自定义分类必须有**颜色**（否则跟预设长得一样，分类就白分了）、要能**改名/删除**、要能在**筛选面板里选到**。自由文本一列做不到这三条。

**代价与取舍**（必须如实记录）：

- `tasks.category` 这一列**保留不动**，继续存分类**名字**（不是 id）。
  - 理由：改名/删分类时不必级联改 `tasks` 的行；备份里 `tasks.category` 的老数据零迁移。
  - 代价：分类名是「软引用」—— 改名后老任务上挂的是旧名。
    → **缓解**：改名时同步把 `tasks.category` 里旧名的行批量改成新名（一条 UPDATE），这样不留软引用。
- 保留 `tasks.category` 为自由文本 → **老数据零迁移**：老任务的「学习」分类自动落进新表的候选列表（首次读时按名字兜底建行）。
- 新表 `task_categories` 结构（照 `TagEntity` 的样子）：

  | 列 | 类型 | 说明 |
  |---|---|---|
  | `id` | INTEGER PK autoincrement | |
  | `name` | TEXT NOT NULL | 分类名（规范化后唯一） |
  | `displayName` | TEXT NOT NULL | UI 显示名（保留用户大小写） |
  | `colorHex` | INTEGER NOT NULL | ARGB Long（与 `TaskList.colorHex` / `TagEntity.colorHex` 同款） |
  | `iconKey` | TEXT NOT NULL DEFAULT '' | 预留图标 |
  | `sortOrder` | INTEGER NOT NULL DEFAULT 0 | 排序权重 |
  | `isDefault` | INTEGER NOT NULL DEFAULT 0 | 内置分类不可删 |
  | `createdAt` | INTEGER NOT NULL | |

  - 唯一索引：`name`（规范化小写）—— 照 `TaskListEntity` / `TagEntity` 的 `nameNormalized` 做法
  - **内置 4 个预设**（工作/学习/生活/其他）以 `isDefault=1` seed 进去，沿用现有色值 `#FFCDD2` / `#C5CAE9` / `#C8E6C9` / `#FFE0B2`

### 决策 2：「最新优先」= `updatedAt DESC`（不是 `createdAt`）

`createdAt` 是「建的时间」，`updatedAt` 是「最后改的时间」。
搜索场景里用户找的是「我刚弄过的那条」→ `updatedAt` 更有用。
口径必须写进 UI 文案（「最近更新」），避免用户以为看到的是「新建顺序」。

### 决策 3：新增独立「搜索全部任务」页（不改全局搜索页）

**理由**：

- 需求写的是「搜索**所有的任务**」—— 是一个**任务模块内**的页，不是 9 类数据的全局搜索
- 全局搜索页已有 9 类命中 + 分组渲染，塞一个「仅任务」筛选会让那页更复杂
- 入口：任务页顶栏已有「全局搜索」图标（`TaskScreen.kt:238`）
  → **更干净的方案**：任务页顶栏那枚放大镜改成跳「搜索全部任务」，全局搜索保留在「我」页入口（`MeScreen.kt:123`）

**待拍板**：任务页顶栏只留一枚放大镜（跳「搜索全部任务」），全局搜索入口保留在「我」页 —— **推荐这个**。

### 决策 4：新建任务页「滴答化」重构，但**保留所有现有字段**

滴答清单新建任务的视觉语言：

1. 顶部**内联快速输入**（一条底线 + 占位符 + 圆形「＋」），解析结果用 chip 行显示
2. 表单区用**卡片分组**（不是一长条 Column）
3. 每个字段一行，左标签右值，点击展开底部面板
4. 底部固定「保存」按钮

**保留**：标题、描述、优先级、截止、分类、清单、重复、节假日、提醒、日程时段、子清单 —— 一个都不删。

### 决策 5：需求 1「特色功能」= 4 个具体条目（见 §3.A）

用户没指明具体哪几个特色功能。按 TODO List / Microsoft To Do 的对标，选**实现成本可控、价值明确**的 4 个：

| 特性 | 对标 | 成本 | 理由 |
|---|---|---|---|
| **① 自然语言快速输入接入新建任务页** | 滴答 / Todoist | 低 | 解析器已写好，只是没接到新建任务页 —— **白捡的差异化** |
| **② 步骤（子任务）结构化** | Microsoft To Do 的「步骤」 | 中 | 已有 `parentTaskId` 子任务能力，但新建任务页的「子清单」只是一行输入框，缺 Microsoft To Do 那种「添加多个步骤 + 完成进度 N/M」 |
| **③ 优先级选择器改版（5 档）** | TODO List | 低 | `TaskPriority` 已有 5 档，但新建页用 `SegmentedButton` 挤在一行，5 个按钮在 360dp 上很难点 |
| **④ 重复任务完成时自动生成下一次实例** | TODO List / 滴答 | 中 | `GenerateNextOccurrenceUseCase` 已写好但**从没被调用过**（真实缺口）—— 现在重复任务勾完就彻底结束了，下次得手动重设 |

**不做的**（避免范围蔓延）：附件、协作、任务时长计时、子任务嵌套层级（Figma 式）、导入导出。
**已存在不重复做**：智能清单（今天/最近7天）、四象限、命名过滤器、完成率统计。

## 3. 实施计划

### A 组 · 需求 1（特色功能）

#### A1. 新建任务页接入自然语言快速输入

- `TaskEditUiState` 加 `parsedInput: ParsedQuickInput`
- `TaskEditViewModel.onTitleChange` 里调 `parseQuickInput`（与 `ChecklistViewModel.addItem` 同款：纯函数 + `LocalDate.now()` 传入）
- `TaskEditScreen` 标题区下方挂 `QuickInputChipRow`（复用，`internal` 同 module 可见）
- 点 chip → `removeTokenRange(input, token.range)` → 重解析
- **落库口径**：标题里解析出的日期若用户没在表单里手动改过截止时间，则采用解析值（与 `ChecklistViewModel.addItemWithDetails` 同款：`dueDate == null` 才用解析值）

#### A2. 步骤（子任务）结构化（Microsoft To Do「步骤」风格）

- 新建任务页的「子清单」区改成：输入框 + 「添加」按钮 → 追加一条；每条一行，带勾选框 / 标题 / 删除
- 已完成步骤显示 `N/M` 进度（如 `2/5`），并给个进度条
- `TaskEditViewModel.addSubTask` 已有雏形，**补上「新增后可继续输入」的交互 + 进度统计**

#### A3. 优先级选择器改版（5 档 → 滴答式图标选择）

- 5 个 `SegmentedButton` 在窄屏挤成一行很难点 → 改成**图标 + 文字的横向可选行**（优先级语义色 + 文字标签）
- 复用 `LocalAppColors` 的 `priorityHigh/Medium/Low` 语义色（`TaskItem.kt` 已有同款口径）

#### A4. 重复任务完成时自动生成下一次实例

**缺口**：`GenerateNextOccurrenceUseCase`（`domain/usecase/GenerateNextOccurrenceUseCase.kt`）已实现但**全项目没有任何调用点**
（`rg GenerateNextOccurrence` 只命中它自己 + 它的单测）。现在重复任务勾完就结束了，下次得手动重设。

- **落点**：`TaskRepositoryImpl.toggleTaskComplete` 标记完成后，若该任务有重复规则 → 用 `GenerateNextOccurrenceUseCase` 算出下次日期 → 插入一条新任务
- **新实例继承**：标题 / 分类 / 清单 / 优先级 / 提醒时刻模式 / 重复规则 / 节假日策略
- **边界**：`GenerateNextOccurrenceUseCase` 已处理「无 dueDate → 不生成」「超过 repeatEndDate → 不生成」「CustomWeekdays 为空 → 不生成」
- ⚠️ **这是本次唯一动到核心完成路径的改动** —— 必须在清单页 / 任务页两条完成路径上都验一遍
- 测试：`GenerateNextOccurrenceUseCase` 已有单测；本条补**「完成后确实多出一条」**的用例级测试

### B 组 · 需求 2（搜索全部任务）

#### B1. DAO / Repository：按更新时间倒序的搜索

- `TaskDao` 新增 `searchTasksByRecency(keyword)`：`ORDER BY t.updatedAt DESC`（投影整段照抄 `searchTasks` 的 `matchedTagNames` / `matchedListName` 两个子查询，否则「标签：X / 清单：X」的命中来源会丢）
- `TaskRepository` 加 `searchTasksByRecency(keyword)`；实现里**必须**走 `LikeEscape.contains(keyword)`（否则 `%` `_` 被当通配符）

#### B2. 排序项补齐

- `TaskSort` 加 `UPDATED_DESC`（`toComparator()` 补分支：`isPinned DESC, updatedAt DESC`）
- `ChecklistSort` 加 `UPDATED_DESC`（`sortItems()` 补分支）
- `SortOptions.kt` / `strings.xml` 补展示文案（「最近更新」）

#### B3. 新页面 `TaskSearchScreen`

- 路由：`Screen.TaskSearch = Screen("tasks/search")`，`AppNavHost` 注册（**不进** `BOTTOM_BAR_ROUTES` —— 二级页无底栏，跟 `GlobalSearch` 一致）
- ViewModel：照 `GlobalSearchViewModel` 的模式（250ms debounce + `distinctUntilChanged` + `flatMapLatest` + `stateIn`）
- UI：
  - 搜索框用**内联底线**样式（`feature/finance/presentation/components/SearchBar.kt` 是现成范例），**不用** `OutlinedTextField` 方框壳（Phase 26 已判定为过时样式）
  - 结果项复用 `feature/globalsearch/presentation/components/HighlightedText.kt`（关键字高亮）
  - 每条结果显示：标题（高亮）/ 分类竖条 / 清单 / 截止 / **最近更新时间**（口径写进 UI）
  - 点结果 → `Screen.DetailTask.build(id)`
- 入口：任务页顶栏放大镜 → 改跳 `Screen.TaskSearch`（「我」页保留全局搜索入口）

### C 组 · 需求 3（自定义分类）

#### C1. `task_categories` 表 + 迁移 v29 → v30

- 新 Entity `TaskCategoryEntity`（结构见决策 1）+ DAO + Repository + UseCase
- 迁移 `MIGRATION_29_30`：建表 + 索引 + seed 4 个内置分类
- `APP_DATABASE_VERSION` 29 → 30
- `app/schemas/.../30.json`（由 Room 自动导出，**必须提交**）
- `Migration_29_30Test`（androidTest，跑在 `emulator-5554` 上）—— 用 `runMigrationsAndValidate(name, 30, …)` 做 schema 逐字段校验

#### C2. 备份链路接入新表

- `BackupPayload` 加 `taskCategories: List<TaskCategoryEntity> = emptyList()`
- `BackupPayloadBuilder` 加字段 + `build()` 传入
- `BackupTableCodecs.TABLE_CODECS` 加**一行**（顺序：排在 `tasks` **前** —— 它是 `tasks.category` 的语义来源）
- `BackupSerializer` / `BackupCurrentSnapshotProvider` 拉数据
- `BackupExporter` 写 ZIP；`BackupImporter` 插入 + 清表
- `CurrentDbSnapshot` + `BackupDiffCalculator` 加 diff
- **`FORMAT_VERSION` 要不要升？**
  - 按 `BackupManifest` 规则「新增表：FORMAT_VERSION 不必升」→ **不升**，保持 9
  - 理由：新表有 `= emptyList()` 默认值，老备份解出空列表；导入端按「备份里没带这张表」判断不清表

#### C3. 分类管理 UI（新建 / 改名 / 删除 / 选色）

- 新增「分类管理」入口：从**分类选择 sheet** 里加一行「管理分类…」→ 弹管理页
- 管理页能力：新建（名字 + 颜色）/ 改名 / 删除 / 改色
- 选色：复用 `core/category/CategoryPalette` 的 8 色 —— **新写一个通用 `ColorPickerRow` 到 `core/ui/components/`**（现有的 3 个色板选择器一个是 private、一个写死色板，都不可复用）
- 名字校验：接 `core/category/CategoryNaming.validateName`（**与记账 / 日历同一份规则**）→ 重名当场红字提示
- 内置分类（`isDefault=1`）不可删（数据层兜底抛 `core/category/BuiltInCategoryException`）
- 删除分类：把 `tasks.category` 里等于该分类名的任务**置空**（不删任务）

#### C4. 把「只读 PRESETS」的 5 处改成读新表

以下几处现在都硬编码 `TaskCategory.PRESETS`，自定义分类在这里**看不到 / 筛不到 / 没颜色**：

| 位置 | 现状 | 改法 |
|---|---|---|
| `presentation/components/TaskFilterSheet.kt:75` | 分类筛选 chip | 读新表全部分类 |
| `presentation/ChecklistFilterSheet.kt:71` | 分类筛选 chip | 同上 |
| `presentation/ChecklistItemEditSheet.kt:147` | 分类选择 chip | 同上 |
| `presentation/components/ChecklistItem.kt:364` (`categoryBarColor`) | 颜色查 PRESETS | 按名字查新表颜色；查不到退回中性色 |
| `feature/calendar/presentation/components/TaskScheduleColor.kt:21` | 颜色查 PRESETS | 同上 |

- `TaskCategory` domain 模型改造：保留 `id` / `name` / `colorHex`，但 `colorHex` 从 `#RRGGBB` 文本改成 **ARGB Long**（与 `TaskList.colorHex` / `TagEntity.colorHex` 统一）
  - 这是**破坏性**改动 —— `categoryBarColor` / `TaskScheduleColor` 两处解析逻辑要跟着改
- 老数据兜底：`TaskCategory.candidates(usedNames)` 保留，作为「老任务里的分类名还没进新表」的兜底（首次读到时补建行）

### D 组 · 需求 4（新建任务页重构）

#### D1. 视觉与结构重构（`TaskEditScreen.kt`）

- **token 化**：现在整页用裸 `dp`（`16.dp` / `12.dp` / `8.dp`），改成 `AppSpacing`（xxs 4 / xs 8 / sm 12 / md 16 / lg 20 / xl 24）
- **顶部内联快速输入**：标题用 `BasicTextField`（底线样式，照 `ChecklistTab.kt:353-454` 的写法），下方挂 `QuickInputChipRow`
- **卡片分组**：用 `AppCard`（`core/ui/components/AppCard.kt`，`AppRadii.card14` 圆角 + 品牌色 tinted 阴影）把表单分成 3 组：
  1. 「内容」：标题 / 描述 / 步骤
  2. 「时间」：截止 / 提醒 / 重复 / 节假日 / 日程时段
  3. 「归属」：分类 / 清单 / 优先级
- **字段行统一**：`FieldRow` 现在是「左标签右值 + 手写 ›」→ 换成 `Icons.Rounded.ChevronRight` 图标 + `AppMetaChip` 风格的值胶囊
- **底部固定保存**：现在保存按钮在顶栏（`AppTopBar` 的 actions）→ 改成底部固定条（滴答风格），顶栏只留返回 + 删除
- **分隔**：区块之间靠 `SectionLabel` + 留白，不画横线（Phase 26「秩序 / 留白」方案）

#### D2. 文案统一

- `strings.xml` 补新建任务页的标题（现在大部分硬编码中文）

## 4. 影响面清单（新增 / 修改）

### 4.1 新增文件

```
feature/task/data/local/TaskCategoryEntity.kt
feature/task/data/local/TaskCategoryDao.kt
feature/task/data/mapper/TaskCategoryMapper.kt
feature/task/data/repository/TaskCategoryRepositoryImpl.kt
feature/task/domain/repository/TaskCategoryRepository.kt
feature/task/domain/usecase/CreateTaskCategoryUseCase.kt
feature/task/domain/usecase/RenameTaskCategoryUseCase.kt
feature/task/domain/usecase/DeleteTaskCategoryUseCase.kt
feature/task/presentation/edit/components/TaskCategoryManageSheet.kt
feature/task/presentation/search/TaskSearchScreen.kt
feature/task/presentation/search/TaskSearchViewModel.kt
feature/task/presentation/search/TaskSearchUiState.kt
core/ui/components/ColorPickerRow.kt          # 通用色板选择器
core/database/Migration_29_30.kt
test/.../feature/task/presentation/search/TaskSearchViewModelTest.kt
androidTest/.../core/database/Migration_29_30Test.kt
```

### 4.2 修改文件（按组）

- **A 组**：`TaskEditUiState.kt` / `TaskEditViewModel.kt` / `TaskEditScreen.kt`
- **B 组**：`TaskDao.kt` / `TaskRepository.kt` / `TaskRepositoryImpl.kt` / `TaskSort.kt` / `ChecklistFilter.kt`(ChecklistSort) / `SortOptions.kt` / `Screen.kt` / `AppNavHost.kt` / `TaskScreen.kt` / `strings.xml`
- **C 组**：`TaskCategory.kt` / `ObserveTaskCategoriesUseCase.kt` / `TaskEditViewModel.kt` / `CategoryPickerSheet.kt` / `TaskFilterSheet.kt` / `ChecklistFilterSheet.kt` / `ChecklistItemEditSheet.kt` / `ChecklistItem.kt` / `TaskScheduleColor.kt` / `TaskModule.kt` / `AppDatabase.kt` / 备份 6 个文件 / `strings.xml`
- **D 组**：`TaskEditScreen.kt` / `TaskEditUiState.kt` / `strings.xml`

### 4.3 测试替身需要跟改

- `FakeTaskRepository`（`feature/task/data/repository/FakeTaskRepository.kt`）—— `searchTasksByRecency` 加默认实现
- 备份相关测试：`BackupPayloadDecoderTest` 的守门测试会断言 codec 清单与 `DEFAULT_TABLES` 一致 → **加表后必须同步**

## 5. 验证方案（每组都有明确的「做完怎么证明对」）

| 组 | 验证手段 |
|---|---|
| A1 | `TaskEditViewModelTest`：标题含「明天」→ 解析出 dueDate；含 `#Work` → 标题去掉 token；点 chip → 文本被删 |
| A2 | `TaskEditViewModelTest`：添加 3 个步骤 → `subTasks.size == 3`；勾选 1 个 → 进度 1/3 |
| A3 | 编译通过 + 手工视觉检查（5 档在 360dp 上可点） |
| B1 | androidTest（`emulator-5554`）：造 3 条任务，`updatedAt` 递增 → 搜索结果按 `updatedAt` 倒序 |
| B2 | `TaskSortTest` / `ChecklistFilterTest`：`UPDATED_DESC` 排序断言 |
| B3 | `TaskSearchViewModelTest`：debounce 行为 / 空查询短路 / 结果排序 |
| C1 | `Migration_29_30Test`（androidTest，`runMigrationsAndValidate(name, 30, …)`）—— schema 逐字段校验 |
| C2 | 备份往返测试：导出的 `task_categories.json` 能不能读回来 |
| C3 | `CreateTaskCategoryUseCaseTest` / `RenameTaskCategoryUseCaseTest` / `DeleteTaskCategoryUseCaseTest`：重名拒绝 / 内置不可删 / 删除后任务分类置空 |
| C4 | 分类色来源改为新表后，原有 5 处 UI 的行为**不变**（预设 4 个分类色值保持一致）—— 回归靠现有测试 + 视觉检查 |
| D1/D2 | 编译通过 + 手工视觉检查（与 `ChecklistTab` 的视觉语言对齐） |

**收口回归**（每组合入前）：

```
gradlew.bat :app:testDebugUnitTest :app:assembleRelease
```

**设备可用时**：

```
gradlew.bat :app:connectedDebugAndroidTest
```

## 6. 风险与取舍（如实记录）

| 风险 | 应对 |
|---|---|
| 分类改独立表 → schema v30 迁移**必须真机验** | `emulator-5554` 在线，可跑 `Migration_29_30Test`；`DEFAULT` 值必须与实体上的 `defaultValue` **逐字一致**（Room 拿 `PRAGMA table_info.dflt_value` 比对，编译期看不出来） |
| `TaskCategory.colorHex` 类型从 `#RRGGBB` 文本改成 ARGB Long → 破坏性 | 5 个调用点要一起改（`ChecklistItem.kt` / `TaskScheduleColor.kt` / `CategoryPickerSheet.kt` / 筛选 2 处）；旧色值语义等价，视觉不变 |
| `tasks.category` 存名字不存 id → 改名后可能留软引用 | 改名时**同步 UPDATE** `tasks.category`；删除时置空。代价是改名要一次全表 UPDATE（个人助理量级可忽略） |
| 任务页顶栏搜索入口从「全局搜索」改成「搜索全部任务」 | 「我」页**保留**全局搜索入口（`MeScreen.kt:123`），全局搜索页本身**不动** → 不丢功能，只是入口换了位置 |
| 新建任务页大改 → 可能影响既有 `TaskEditScreenTest`（androidTest） | 改动前先跑一遍现有 `TaskEditScreenTest` 拿基线；改完后按新的 UI 结构调整断言 |
| `LIKE '%x%'` 全表扫 | 个人助理量级（几千条任务）无感；**不上 FTS5**（建虚拟表 + 触发器 + 迁移，代价远大于收益） |
| 备份 `FORMAT_VERSION` 不升 | 按 `BackupManifest` 规则「新增表不必升版」；新表有 `= emptyList()` 默认值，老备份兼容 |

## 7. 执行顺序（建议）

```
批次 1：C 组（自定义分类）  ← 需求 3，也是 A/D 两组的地基
批次 2：B 组（搜索）        ← 需求 2，独立，可并行
批次 3：A 组（特色功能）     ← 需求 1，依赖 C 组的分类能力
批次 4：D 组（新建任务重构）  ← 需求 4，最后做（此时表单字段已定型）
批次 5：收口回归 + DEV_LOG 记录
```

## 8. 待用户确认的点

1. **任务页顶栏的搜索入口**：改成跳「搜索全部任务」，全局搜索留在「我」页 —— 还是两枚图标都留？
2. **「最新优先」口径**：`updatedAt`（最近更新）还是 `createdAt`（最近创建）？本计划默认 `updatedAt`。
3. **特色功能的具体条目**：本计划选了 3 个（快速输入接入 / 步骤结构化 / 优先级选择器改版）。是否要换成别的组合？

## 9. 执行结果（实测数据）

### 已完成

| 组 | 落地内容 | 关键文件 |
|---|---|---|
| **C** | `task_categories` 新表（schema v29→v30）+ 迁移 + 备份接入 + 分类管理 UI（新建/改名/删除/改色）+ 5 处「只读 PRESETS」改成读新表 + `colorHex` 从 `#RRGGBB` 文本改成 ARGB Long | `TaskCategoryEntity/Dao/Mapper`、`TaskCategoryRepositoryImpl`、`Migration_29_30`、`TaskCategoryManageSheet`、`TaskCategoryColors` |
| **B** | 独立「搜索全部任务」页（`tasks/search`）+ `searchTasksByRecency` DAO 查询 + `UPDATED_DESC` 排序项（TaskSort + ChecklistSort） | `TaskSearchScreen/ViewModel/UiState`、`TaskDao`、`Screen.TaskSearch` |
| **A** | ① 自然语言快速输入接入新建任务页（日期/标签/清单三合一）② 步骤（子任务）结构化 + N/M 进度 ③ 5 档优先级选择器改版 ④ 重复任务完成后自动生成下一次实例 | `TaskEditViewModel`、`PriorityPicker`、`TaskRepositoryImpl.toggleTaskComplete` |
| **D** | 新建任务页改版：内容/时间/归属 三段卡片分组 + AppSpacing token 化 + 字段行胶囊化 + 底部固定保存条 | `TaskEditScreen` |

### 顺手修掉的既有问题（都是被新功能暴露出来的）

| 问题 | 说明 |
|---|---|
| **新建的步骤 id 全是 0** | 勾掉「第一步」会把**所有**步骤一起勾掉（按 id 匹配，全是 0）。改成发**临时负 id**（落库时重置成 0 让 Room 自增）。 |
| **筛选面板最后一段被挤出屏幕** | 分类变可自定义 + 排序多一项之后，分类 chip 变多，面板装不下 → 「视图切换」那��点不到。给三个面板加了**滚动**。 |
| **`TaskRepository.searchTasks` 的 KDoc 与实现相反** | 文档说「接收已包好 `%...%` 的字符串」，实现与 Fake 都是内部包装。以实现为准，改正文档。 |
| **备份的合并路径会漏表** | `recurring_expenses` 当年漏了「预览后导入」那条路径。新表 `task_categories` **两条路径都加了**（`strategyByTable` + `mergeTaskCategories`）。 |

### 实测结果

| 项目 | 结果 |
|---|---|
| JVM 单测 | **2200 个用例 / 0 失败**（本批新增：`Migration_29_30Test` 4 + `TaskSearchViewModelTest` 4 + `TaskEditViewModelTest` 4 条 Phase 34 用例） |
| androidTest（`pm_ui36(AVD) - 16`） | **143 条 / 0 失败**（1 skipped）—— 新增 `Migration_29_30Test` 2 条 + `TaskSearchDaoTest` 2 条 |
| `runMigrationsAndValidate(name, 30, …)` | **通过** —— Room 拿 `30.json` 逐表逐列比对迁移后的库结构（列名/列序/类型/NOT NULL/DEFAULT/索引全对） |
| release 构建 | `:app:assembleRelease` **BUILD SUCCESSFUL**（含 lintVital + R8） |

### 尚未验证（如实记录）

- **新建任务页的视觉改版没有人工走查** —— 改的是布局与间距（卡片分组 / 胶囊 / 底部保存条），自动测试守得住「能编译、字段都在」，守不住「好不好看」。建议在设备上实际看一眼。
- **`RepeatRulePickerSheet` 仍不可滚** —— 它的高度是固定的（几行选项），加自定义星期也没加行，暂时不会溢出。没动它。
- **`LIKE '%x%'` 仍是全表扫** —— 个人助理量级（几千条任务）无感；不上 FTS5（建虚拟表 + 触发器 + 迁移，代价远大于收益）。
- **`tasks.category` 存名字不存 id** —— 改名时同步 UPDATE 消除软引用；删除时置空。这是有意的取舍（老数据零迁移），代价是改名要一次全表 UPDATE。
