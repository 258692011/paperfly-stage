# 外露按钮与悬浮枢纽重构验证记录（`refactor/v2-exposed-controls`）

日期：2026-12-24  
分支：`refactor/v2-exposed-controls`（基于 `feat/v2-core-multitasking`）

## 1. 重构范围与模块边界

### 1.1 纯 Java 模型与策略（`scripts/check-architecture.py` 白名单守护）
- `model/FloatingHubConfig.java`：不可变悬浮枢纽配置模型（闲置形态 `EDGE_BAR` / `TRANSLUCENT_CAPSULE`、1~4 项可编辑动作、`MENU` 必留去重校验、贴边侧 `dockedRight` 与纵向比例 `verticalFraction` 合法夹紧）。
- `model/MenuPreferences.java` & `data/WorkspaceCodec.java`（`SCHEMA_VERSION = 30`）：持久化 `floatingHub` 配置，提供 schema `< 30` 默认值迁移、缺失/非法字段回退与未来版本拒绝保护。
- `StageChromePolicy.java`：统一裁决全局主控制权（`STAGE_BAR` / `FLOATING_HUB` / `ONE_STEP_HEADER` / `NONE`）、悬浮枢纽显隐、临时放大「回到原布局」显隐、`PowerOverlayView` 与星图小地图/顶栏的避让边距、局部手势排除带计算、以及贴边细条内滑展开 vs 拖动的无竞态判定（`classifyEdgeBarMove`）。
- `WindowActionSpec.java`：统一单窗菜单（平铺 / 自由画布 / 澎湃多窗 / 星图）动作规范。
- `DividerActionSpec.java`：统一相邻分隔条关系菜单规范（`Stage` 双栏卡片 vs 非 `Stage` 精简关系菜单；区分真 50/50 与非等比默认比例复位文案）。

### 1.2 统一 UI 组件与宿主集成
- `WorkbenchFloatingHub.java` & `FloatingHubEditor.java`：全屏、隐藏/横向侧栏及全部非经典模式统一由贴边细条（4.5dp × 48dp 银边）或可选半透明胶囊承担全局入口；窗口保持 100% 满屏零顶栏压缩；支持点击/向内轻滑展开可编辑动作胶囊、长按/底部铅笔/主菜单「更多设置 → 悬浮胶囊设置」进入编辑面板、双态跨边拖拽吸附（`ACTION_CANCEL` 复位不持久化）、以及临时放大时常驻「回到原布局」银胶囊。
- `WindowHandleRenderer.java` + `WindowActionMenu.java`：统一 `ParallelWindowControls`、`OpenCanvasOverlay`、`HyperFloatingDots`、`SpatialCanvasController` 窗口顶部为无底框**裸三点**（零帧分配绘制，固定态显示绿色图钉，点击统一弹出锚定单窗菜单；星图保留三点区拖拽移动与非遮挡顶边可见性）。
- `DividerActionMenu.java`：统一 `SplitDivider`、`ParallelDividers`（含 3/4 窗坐标精准相邻窗选取 `ParallelLayout.adjacentTilesAt`）、`HyperRibbonDividers`（含局部双窗均分 `HyperRibbonSession.equalizePair`，保留其余窗宽与 `scrollX`）与 `OpenCanvasOverlay` 分隔条点击动作。
- `StageActivity.java` & `StageDock.java`：接入 `StageChromePolicy`、`WorkbenchFloatingHub`、触摸序列级返回手势屏蔽（`hubTouchSequence`）、键盘焦点保护（`floatingHub.hasFocus()`）、`PowerOverlayView` 与星图小地图展开/收起联动避让、以及 Dock 关闭态点击「展开 Dock」的防误退全屏提示。

## 2. 自动验证结果

- `python3 scripts/check-architecture.py`：**通过**（model/storage/layout/legacy 边界全部通过，`.runtime/architecture-health.html` 已刷新）。
- `:app:testDebugUnitTest`：**通过**（共 **1,189** 个单元测试，0 failures / 0 errors / 0 skipped）。
  - 新增 `StageChromePolicyTest`：覆盖 `FloatingHubConfig` 校验与必留 `MENU`、`StageChromePolicy` 全模式控制权与避让计算、`classifyEdgeBarMove` 阈值防竞态序列、`WindowActionSpec` / `DividerActionSpec`、`ParallelLayout.adjacentTilesAt`（四宫格上下段、三窗左主）、`HyperRibbonSession.equalizePair` 局部均分与 `scrollX` 保持、`CardSession.swapPrimarySplitMembers`。
  - 更新 `ScenePersistenceTest`、`WorkspaceRepositoryTest`、`LegacyWorkspaceFixture`、`StageMenuPresentationTest`：覆盖 schema 29→30 迁移、损坏/未来版本保护、往返读写与主菜单「悬浮胶囊设置」入口。
- `:app:assembleDebug`：**通过**（Debug APK 编译打包成功）。
- `:app:lintDebug`：**通过**（0 errors）。

## 3. 跨模型交叉审阅记录（`codex / gpt-6.3-astra`，`medium`）

- **第 1 轮审阅**：发现 4 项 P1（右侧细条内滑被宿主 `StageBackGesture` 抢占、3/4 窗 Parallel 分隔条选错相邻窗、`TRANSLUCENT_CAPSULE` 不可拖动及 `ACTION_CANCEL` 误保存、Hyper 均分重置全部窗口与 `scrollX` / 非等比文案失实）与 3 项 P2（手势排除矩形延迟更新与额外分配、键盘确认键转发、星图小地图切换未同步重排功耗浮标）——**全部 7 项均已采纳并修复**。
- **第 2 轮复审**：确认第 1 轮修复方向正确，并新发现 2 项 P1（细条内滑展开与 `touchSlop` 存在阈值竞争、星图窗口仍用旧标题条未统一裸三点）与 2 项 P2（`ParallelDividers` 3/4 窗分隔条无障碍 `clickable`/描述未同步刷新、Dock 关闭时悬浮按钮误退全屏）——**全部 4 项均已采纳并修复**，并重新通过全部本地构建、单测、Lint 与架构检查。

## 4. 拟真测试（`docs/realistic-use-validation.md`）

- **实测设备**：小米 18（`Android_0JIWT2Z6.local:38061`，`M261DB` / Android 17，竖屏 `1120×2436`，已安装 `cn.paperfly.workbench.v2` 并通过 `scripts/activate-usb.command` 激活）。测试前已完整备份 `workspaces.json` 与 `workspace.xml` 至 `.runtime/mi18-test/`。
- **走查路径与发现 → 修复 → 复验**：
  1. **二级设置菜单与返回链路**（主菜单 → 更多设置 → 贴边悬浮胶囊 / 屏幕息屏策略 / 背景与微调 / 切换模式）：
     - 首次实测发现 3 项视觉问题：① 竖屏窄屏下迷你屏幕示意卡左侧的「贴边胶囊」标签因外置超界未绘出；② 在亮白色应用（微博/微信）上方，`WorkbenchUi.panel` 背景仍略有底字透出；③ 悬浮胶囊编辑器底部「自动收成贴边细长条」「保持半透明悬浮胶囊」在窄屏各多折出 1 个孤字；另发现 `功耗悬浮胶囊` 副标题重复「右上角」、竖排平铺分隔条副标题显示「等宽对齐」、模式面板星图描述仍写旧「标题」。
     - **修复与复验**：全部修正后重装复验，二级弹窗底板清晰无透字，迷你屏幕示意卡完整呈现 4 块区域（「贴边胶囊」「底部 Dock 栏」「功耗浮标」「应用窗口」）且随停靠侧与功耗开关实时联动；「贴边悬浮胶囊」完成返回更多设置并即时更新 `4 键 · 贴边细条`；「功耗悬浮胶囊」原地拨动不退出；「屏幕息屏策略」点选后自动返回更多设置并刷新徽章；各级 `←` 返回与「返回主菜单」均顺畅回退。
  2. **多任务平铺外露控件、裸三点与分隔条菜单**（微博 + 微信上下平铺）：
     - **首次实测捕获 1 项真实缺陷**：`StageActivity` 中 `parallelWindowControls.update(...)` 仍使用 `presentation.parallelControlsVisible()` 控制显示，导致多任务平铺在浮动 Dock 收起时顶边裸三点完全隐藏；同时亮白应用顶栏上裸三点与贴边银条对比度偏淡。
     - **修复与复验**：改为在非拖拽/非动画态常显顶边裸三点并强化双层对比描边，同时增强贴边银条暗边对比度。重装复验确认：100% 满屏无顶栏压缩；微博与微信顶边裸三点清晰可辨，轻点即时弹出锚定单窗菜单 `WindowActionMenu`；左右贴边细条向内轻滑展开与跨边拖拽吸附顺滑，右侧内滑不触发系统或宿主返回；轻点分隔条弹出精简版 `DividerActionMenu`（对称双窗交换、`同步滑动`、`50/50 均分 / 等高对齐`、`关闭 微博 / 微信`）。
- **未验证项**：
  - 本轮实测基于竖屏手机（小米 18，2 窗平铺与经典台前调度）；平板横屏 3/4 窗平铺、澎湃连排、全景虚拟屏、星图白板实机画面与外接键盘快捷键、以及 `dumpsys gfxinfo` 帧率对照尚待后续在平板设备补测。
- **现场恢复**：测试结束后已恢复原经典台前调度工作台（微博 + 微信双卡、默认 3 键悬浮胶囊、功耗浮标关闭），原设备 schema 31 备份留存于本机 `.runtime/mi18-test/workspaces-backup.json`。

## 5. 补充：二级设置菜单信息架构、可读性与返回上一级重构

### 5.1 改动摘要
- **纯 Java 分组与摘要策略**：新增 `StageSettingsSpec.java`（已注册至 `scripts/check-architecture.py` 白名单）及 `StageSettingsSpecTest.java`，将「更多设置」按屏幕对应区域划分为 **外露控件（屏幕边缘 · 底部）**、**显示与功耗（整屏亮屏 · 右上角）**、**交互与效率（手势 · 键盘）**、**当前窗口（焦点应用）** 四大分组，并生成实时状态胶囊摘要。
- **统一返回上一级与原地开关原语**：升级 `WorkbenchDialog.java` 与 `WorkbenchUi.java`，新增 `backAction(parentLabel, onBack)`（顶部 `←` 返回按钮、层级面包屑及 `onBackPressed()` 返回上级）、`settingsGroup(title, scopeTag)`、`settingsRow(...)` 高可读性行排版（提亮副标题 `MUTED_READABLE`、36dp 图标底托、状态胶囊）以及 `switchRowLive(...)`（使用 `OnCheckedChangeListener` 原地切换不退出，同时兼容点击与拖动滑块）。
- **二级菜单全面升级与返回闭环**：
  - `StageMorePanel.java`：顶部新增零帧分配迷你屏幕位置示意卡 `ScreenZoneMapView`（直观标示贴边胶囊、底部 Dock、右上角功耗浮标、应用窗口，并随功耗浮标开关实时更新）；`screenOnPicker` 选定后保存并自动返回「更多设置」。
  - `DockPreferencesPanel.java` + `AppPanel.java`：按显示方式与固定应用分组；单项编辑子页与「添加固定应用」选择器完成或返回后均回到 Dock 设置页；Dock 设置页返回「更多设置」。
  - `FloatingHubEditor.java`：顶部预览卡标明当前停靠侧，从「更多设置」进入时完成后返回并刷新摘要。
  - `ShortcutsPanel.java`：多指手势改为原地实时开关，按屏幕区域重排手势说明，移除已否决的旧快捷键 `Ctrl+Alt+R`，支持返回「更多设置」。
  - `WorkspaceStylePanel.java`：重排为底层壁纸、侧栏/主窗微调、虚拟键盘三张分组卡片；独立拆分 IME 保存后的画布刷新路径与返回主菜单导航；自选背景图片完成或取消后自动返回背景设置页。
  - `SpatialDisplayPanel.java` / `StageModePanel.java` / `StageActivity.showMemory`：统一补齐返回主菜单导航；星图更新为顶边裸三点提示且小地图开关改为原地实时生效。
  - `MainActivity.java`：首页「帮助与设置」按分组卡片重排，「启动时加载」选定后保存并自动返回「帮助与设置」（带 `dialogNavGeneration` 代次防覆盖）。

### 5.2 交叉审阅与复验（`codex / gpt-6.3-astra`，`medium`）
- 审阅发现 2 项 P1（仅改 IME 策略时未执行 `flushPendingImeCompatResize()`；`switchRowLive` 用 `OnClickListener` 拖动滑块可能漏触发）与 3 项 P2（添加固定应用后未返回 Dock 设置、自选背景图片后未返回背景页、异步保存完成时可能覆盖新弹窗）——**全部 5 项均已采纳并修复**。
- 修正后复验全部通过：`python3 scripts/check-architecture.py` 通过，`:app:testDebugUnitTest` **1,192** 项全过（0 failures / 0 errors），`:app:assembleDebug` 成功，`:app:lintDebug` 0 errors。

## 6. 补充：全屏有空档不收起、横竖屏统一双键可配置胶囊与设置精简

- **改动摘要**：
  - `StageChromePolicy`：台前调度左/右侧栏可见时（含工作台全屏与分屏卡片），始终在侧栏上方空档展示 `STAGE_BAR`，不再收成贴边条；无侧栏空档时才收成 `FLOATING_HUB`。
  - `StageControls` & `FloatingHubConfig`：统一由同一份 `FloatingHubConfig` 驱动（默认 2 键 `[SWITCH_MODE, MENU]`），移除硬编码返回首页按钮与窄屏退化为单键逻辑；宽侧栏横向、窄侧栏纵向，横竖屏与全屏完全统一；取消展开胶囊底部常驻编辑铅笔按钮；主菜单「退出工作台」更名为「回到主页面」；大幅精简二级设置页文案并将「控制胶囊」置顶至「更多设置」首位。
- **跨模型交叉审阅（`codex / gpt-6.3-astra`，`medium`）与修正**：
  - 3 项 P1（`StageLayout.topControlReservePx` 纳入纵向胶囊高度与全屏刘海预留防卡片重叠；非经典模式主菜单增加 `REVEAL_DOCK`「展开 Dock」保证默认 2 键下仍可触控呼出 Dock；临时放大恢复胶囊同侧避让控制胶囊底边）与 2 项 P2（`StageControls` 按配置/方向变更缓存防重复重建中断长按；右侧栏 `STAGE_BAR` 时右上角功耗浮标同步左移避让）——**全部 5 项均已采纳并修复**。
- **自动检查与小米 18 实机复验**：
  - `python3 scripts/check-architecture.py`、`:app:testDebugUnitTest`（1,192 项全过）、`:app:assembleDebug`、`:app:lintDebug`（0 errors）全部通过。
  - 小米 18 实机确认：竖屏普通态与工作台全屏态均在左侧栏上方空档稳定显示 2 键纵向胶囊（无单键退化、无全屏收起、避让挖孔且不遮侧栏卡片），主菜单底部已更新为「回到主页面」，「更多设置」副标题突出「胶囊 / Dock / 息屏」。


