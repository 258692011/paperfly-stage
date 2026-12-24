# 添加应用页面优化与顶部自定义编辑验证记录

- **日期**：2026-12-24
- **分支**：`feat/app-picker-redesign`（基于 `refactor/v2-exposed-controls` `7da9bbb`）
- **配置版本**：`WorkspaceCodec.SCHEMA_VERSION = 31`

## 改动摘要

1. **纯 Java 偏好模型与 schema 31 持久化**：
   - 新增 `model/AppPickerPreferences.java`（模块开关与顺序 `COMBOS/RECENT/FAVORITES`、组合样式 `CHIP/CARD`、主列表排布 `FLAT/ALPHA_SECTIONS`、网格密度 `STANDARD/COMPACT`、排序 `RECENT/NAME/INSTALLED`、收藏列表 `favoriteApps` 及 `resetLayoutKeepingFavorites()`）。
   - `model/MenuPreferences.java` 与 `data/WorkspaceCodec.java` 递增至 schema 31，支持 schema 30 → 31 无损迁移、严格校验与损坏/未来版本不覆盖保护；暂不可用收藏项加载时不自动删除。
2. **纯 Java 多类型行规划器**：
   - 新增 `AppPickerLayout.java`（纳入 `scripts/check-architecture.py` 纯 Java 边界检查），将组合胶囊/卡片、最近使用横条、☆ 常用收藏与连续网格 / A–Z 分组网格规划为统一 `ListView` 多类型行，并生成右侧 A–Z 速跳索引。
   - `AppPanelGeometry.java` 新增 `GridDensity` 列数重载与 `fitsHeaderEditLabel()` 窄屏/大字体自适应判断。
3. **选择器 UI 与工作台联调**：
   - `AppPanel.java` 改用多类型行复用 `ListView`，默认高密度布局（紧凑组合胶囊 + 最近使用 + 连续网格，空组合与空收藏自动折叠），新增顶部「多选」批量加入（带底部选中预览与确认栏）及顶部「编辑」原地自定义面板（含独立「管理常用收藏」与长按快速收藏）。
   - `StageActivity.java` 接入偏好持久化、已保存组合异步刷新与一键打开、以及 `addAppsBatch()` 批量加入；保留 `onClose`、替换槽位、新建组合、Dock 固定与文件夹/场景选择器等所有既有入口行为。

## 自动检查与单元测试

- `python3 scripts/check-architecture.py`：通过（含新增 `AppPickerLayout.java` 与 `model/AppPickerPreferences.java` 边界校验）。
- `./gradlew :app:testDebugUnitTest`：全部通过（含新增 `AppPickerPreferencesTest`、`AppPickerLayoutTest`、`AppPanelGeometryTest` 紧凑列数用例与 `WorkspaceRepositoryTest` schema 30→31 迁移及损坏保护用例）。
- `./gradlew :app:assembleDebug`：通过。
- `./gradlew :app:lintDebug`：通过（0 错误）。

## 跨模型交叉审阅（`codex / gpt-6.3-astra`）

审阅提出 4 项 P1 与 3 项 P2，核实后全部采纳并修复，复跑全部自动检查通过：
- P1-1：统一批量勾选与提交阶段的同用户同包去重身份（`selectedByUserPackage` + `batchPickPackageIndex`）。
- P1-2：`AppPickerLayout.resolveRecents()` 优先精确匹配 `userId:component`，无用户前缀记录仅匹配主用户 `0`，避免跨用户误匹配分身或同包次入口。
- P1-3：编辑态「重置」改为 `resetLayoutKeepingFavorites()`，恢复推荐布局同时完整保留收藏。
- P1-4：`AppPanel` 异步 `iconChanged` 回调改为按 `key` 增量更新多选底栏对应图标，不再重建整栏。
- P2-1 / P2-2：`ComboRowView` 增加内容签名缓存避免重复重建子视图，并在滚动停止时补绑可见占位图标。
- P2-3：`AppPickerPreferences.matchingFavoriteKey()` 统一动态图标回退匹配与取消收藏，消除重复占额。

## 拟真测试（只读 API 36 模拟器）

- **环境**：独立只读 `WorkbenchRegression36`（API 36，`2560×1800`，横屏 + 竖屏），截图留存 `.runtime/picker-val/`（不入库）。
- **已验证路径**：
  1. 空工作台首次进入自动弹出「添加应用」：顶栏「已加入 0 / 多选 / 编辑 / ×」清晰无截断，无组合时自动隐藏组合条，下方 8 列连续网格正常展示。
  2. 点击「多选」勾选 Clock 与 Settings：图标右上角显示序号 `1 / 2`，底部展示缩略图标与「加入工作台 (2)」，确认后 Clock 升为主卡打开、Settings 进入侧栏。
  3. 通过主菜单「应用组合 → 保存当前组合」新建组合后重开「添加应用」：顶部出现紧凑「当前工作台 2」胶囊条（含双应用缩略图标）与「最近使用」卡，下方连续网格无重叠。
  4. 点击顶部「编辑」切换组合为「卡片」、排布为「A–Z 分组」、密度为「紧凑」，进入「管理 ›」勾选收藏 2 个应用并返回「完成」：确认组合大卡（含「打开」按钮）、金星收藏行、紧凑 10 列 A–Z 换行分组与右侧速跳条渲染正常。
  5. 切竖屏并点击「编辑 → 重置」，执行 `am force-stop` 进程重启后核实 `workspaces.json` 保持 `schemaVersion: 31`，布局恢复默认且已收藏项完整保留，竖屏 6 列排版正常，0 崩溃 / 0 ANR。
- **未验证范围**：
  - 手机直板机窄屏（`< 360 dp`）「编辑」缩为纯图标按钮与软键盘弹出压缩高度，以及分身用户（`userId != 0`）真机实测与多帧滚动帧率对比，尚待真机补验。
