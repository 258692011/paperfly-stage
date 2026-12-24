# 一步工作台纯正锤子精工 UI 重构验证记录

- **日期**：2026-12-22
- **分支**：`feat/v2-onestep-craft-ui`（基于 `feat/v2-core-multitasking`）
- **目标**：重塑 `WorkspaceMode.ONE_STEP`（一步工作台）的界面视觉、等比几何与交互细节，实现纯 Java 自绘、零新增静态图片资源的怀旧锤子精工风格，解决旧版白框杂乱、图标灰环、底部 Dock 遮挡、比例失真及设置弹窗箭头错位等问题。

## 一、核心改动与体积开销

### 1. 纯代码锤子精工原语与控件
- 新增 [OneStepCraftUi.java](../app/src/main/java/cn/paperfly/workbench/OneStepCraftUi.java)：拉丝炭黑金属顶栏渐变（`#2B2E35 → #1F2228 → #17191E` + 1px 顶部倒角高光 + 1px 底部暗槽）、凹槽式黑轨容器、实体机械键帽、亮银选中键帽、带朱红角灯的 L 形拐角键帽、22.5% 图标圆角裁切、`#2DBE60` 一步绿机械开关。
- 新增 [OneStepSideBadgesView.java](../app/src/main/java/cn/paperfly/workbench/OneStepSideBadgesView.java)：基于位掩码 `usedMask` 复用、零每帧重排与零每帧字符串分配的侧窗轻量身份徽章（纯透传触摸、无常驻关闭 `×`；窄槽或 5 侧窗自动切换紧凑模式；层级 `8dp` 位于侧窗 `4dp` 与主窗 `12–40dp` 之间）。
- 改造 [OneStepHeaderView.java](../app/src/main/java/cn/paperfly/workbench/OneStepHeaderView.java)：横屏单行 46dp 金属精工顶栏、竖屏双行紧凑顶栏；内嵌黑槽快启栏复用 `AppCatalog` + Dock 固定/最近应用排序（去除英文 `"One Step"` 标题与 `< >` 箭头）；朱红主应用底杠、绿色活窗点、跨窗暂存键帽、左右自动镜像的 L 形角标。
- 改造 [OneStepEmptySlotsView.java](../app/src/main/java/cn/paperfly/workbench/OneStepEmptySlotsView.java)：移除旧 1px 亮白窗框，改为 `0xFF0A0C10` 2dp 曜黑精密缝隙与缓存 `LinearGradient[]`（零 `onDraw` 分配）的凹槽空活窗位；收起态提供炭黑底 + 亮白描边 + 朱红竖芯的高对比度边缘把手。
- 改造 [OneStepModeController.java](../app/src/main/java/cn/paperfly/workbench/OneStepModeController.java)：接入 `AppCatalog` 观察者与增量图标刷新；修复收起态浮柄中途反向拖动的动画中断与连续增量计算；重构机械键帽风格设置面板（修复旧版 `arrow` 参数误传导致选中行显示 `>` 的 Bug）。
- 改造 [OneStepLayout.java](../app/src/main/java/cn/paperfly/workbench/OneStepLayout.java)（纯 Java）：0dp 纯直角 + 2dp 暗缝；严格求解 `w_side / h_side == w_primary / h_primary` 等比侧栏宽度（无破坏比例的最小/最大宽度钳制），平板支持 3/4/5 侧窗（75:25 / 80:20 / 83:17），手机支持 3/4 侧窗（75:25 / 80:20）；手势排除区严格控制在 196dp 预算内。
- 改造 [StagePresentation.java](../app/src/main/java/cn/paperfly/workbench/StagePresentation.java)、[StageActivity.java](../app/src/main/java/cn/paperfly/workbench/StageActivity.java)、[TransferDragOverlay.java](../app/src/main/java/cn/paperfly/workbench/TransferDragOverlay.java)、[TransferDragController.java](../app/src/main/java/cn/paperfly/workbench/TransferDragController.java)、[WorkbenchIcon.java](../app/src/main/java/cn/paperfly/workbench/WorkbenchIcon.java)、[WorkspaceModeSpec.java](../app/src/main/java/cn/paperfly/workbench/WorkspaceModeSpec.java)：分离 `dockSupportedByMode()` 与 `showsDock()`（一步模式隐藏 Dock 与“显示 Dock”胶囊且不改写用户持久化偏好，同时保留标准模式全屏渐隐过渡并防止一步模式全屏漏出普通工具栏/恢复按钮）；移除一步入场长 Toast 遮挡；一步模式下跨窗拖拽落点切换为经典一步绿（`#2DBE60`）。

### 2. 体积与性能开销核查
- **新增资源文件**：0 个 PNG/WebP/字体/XML（`resources.arsc` 无增量）。
- **新增字节码**：`OneStepCraftUi*.class`（6.5 KB）+ `OneStepSideBadgesView*.class`（8.8 KB），压缩打包进 APK 实际增量 **< 25 KB**。
- **高频热路径检查**：
  - `OneStepEmptySlotsView.onDraw()` 零对象分配（按槽位缓存 `LinearGradient[]`）；
  - `OneStepSideBadgesView` 采用 `usedMask` 位掩码在 `endFrame()` 差量隐藏，仅内容或展示模式变化时重测，无逐帧 `requestLayout()` 或字符串拼接；
  - `StageActivity.fillCardBounds()` 使用复用的 `float[4]` 缓存定位多成员分屏卡片整卡边界；
  - 零跨窗口实时背景模糊，零新增后台轮询或定时器。

## 二、自动检查结果

- `python3 scripts/check-architecture.py`：**通过**（`Architecture boundaries passed: model, storage, layout and legacy persistence access.`）
- `./gradlew :app:testDebugUnitTest`：**通过**（1180 项单元测试全部通过，0 失败，0 跳过；含窄屏 `320×720dp`、超宽屏 `1920×800dp`、`599/600dp` 临界等比误差 < 1.5% 单测及 Dock 模式隔离/全屏隔离单测）
- `./gradlew :app:assembleDebug`：**通过**
- `./gradlew :app:lintDebug`：**通过**（0 错误；一步工作台相关类 0 警告）

## 三、跨模型交叉审阅（Codex `gpt-6.3-astra`）与处置

共检出 0 项 P0、3 项 P1、2 项 P2，逐项核实源码后全部采纳修复：
1. **[P1] `OneStepLayout` 最小/最大宽度钳制在 320dp 窄屏与超宽屏破坏严格等比** → 已移除钳制、删除冗余常量，并补充窄屏/超宽屏/600dp 临界单测。
2. **[P1] `OneStepSideBadgesView` `beginFrame()` 全量置 `GONE` 导致每帧布局请求及多成员字符串分配** → 已改为 `usedMask` + `endFrame()` 差量隐藏，并缓存原始标签与成员数仅变更时格式化与重测。
3. **[P1] `StageActivity` 全屏过渡中 `showsDock()` 立即为 false 导致标准模式 Dock 渐隐中断，且 `renderFullscreenChrome()` 缺少一步模式判断可能恢复普通工具栏/恢复按钮** → 已拆分 `StagePresentation.dockSupportedByMode()`，普通模式保留原有渐隐过渡，一步模式全屏全程隐藏普通工具栏、恢复按钮、顶部把手、Dock 与提示条。
4. **[P2] 分屏多成员侧窗角标仅取代表成员几何且切换紧凑模式未重测** → 已新增零分配 `fillCardBounds()` 按整卡边界定位，并在内容/模式变化时置位 `needsMeasure` 同帧重测。
5. **[P2] 收起动画中途按住边缘浮柄反向拖动未取消旧动画且起点跳跃** → 已在 `ACTION_DOWN` 调用 `cancelOpenAnimator()` 并记录 `edgeHandleStartProgress` 与 `edgeHandleDragOriginX` 实现无跳变连续反拉。

## 四、拟真测试结果（隔离 AVD `WorkbenchRegression36` API 36）

通过正常应用入口实跑验证并逐帧检视截图（临时截图保留在 `.runtime/onestep-visual-verify/`，全流程 `am_crash`/`am_anr` = 0）：

- **平板横屏（2560×1800 @ 320dpi）**：
  - 正常台前调度菜单 → 模式选择器进入一步工作台：单行金属顶栏、黑槽快启栏、22.5% 图标、朱红主窗杠、绿点活窗状态、暂存键帽、L 形角标均清晰对齐；底部 Dock 与“显示 Dock”胶囊完全隐藏。
  - **过程中通过看屏发现并当场修复的 3 处视觉细节**：
    1. 初版顶栏黑槽内图标盒比滚动容器高出 1px 导致朱红杠紧贴槽底 → 调整槽高为 `36dp` 与内部留白后已完全居中清晰；
    2. 设置面板复用通用白轨黑球开关在深色卡片上易看反 → 新增锤子经典一步绿（`#2DBE60`）滑轨 + 纯白滑块；
    3. 抽查主次切换中途帧（140ms）发现侧窗徽章 `translationZ=46dp` 高于主窗 `40dp` 会浮在切入主窗之上 → 改为 `8dp` 后中途帧复验确认主窗正常盖在侧窗徽章上方。
  - 设置面板 3/4/5 窗机械键帽切换 + 左右方位切换：切至 4 窗左侧后 L 形角标自动镜像至左上角，主区随侧窗数量增加自动扩大。
  - 侧窗切换主应用（Clock ↔ Settings）：首次切入主窗同步画布后，Clock 退回侧窗呈现 100% 严格等比，无裁切、无黑边。
  - 拐角锚点收起与侧边把手拉回：纯白设置界面下右侧炭黑描边 + 朱红竖芯把手对比度清晰，轻点即展开还原。
  - 一步模式工作台全屏：贴边满屏无状态栏/导航栏黑边，且 `StageDock=G`、无普通工具栏/恢复按钮漏出。
  - 切回台前调度（STAGE）及台前调度全屏：底部 Dock 完整恢复（`StageDock=V`），再进台前调度全屏正常隐藏（`StageDock=G`）。
- **手机竖屏（1080×2400 @ 420dpi）**：
  - 紧凑双行金属顶栏 + 全宽黑槽快启栏 + 3 个竖屏等比侧窗（75:25）布局整齐，紧凑模式徽章自动省略文字防截断；设置面板仅展示 3 窗与 4 窗选项，无拥挤 5 窗项。

### 尚待真机验证项
- 真机高刷屏（120Hz）同条件修改前后 `dumpsys gfxinfo framestats` A/B 帧耗时对照（本次模拟器使用 `swiftshader_indirect` 软件渲染，不代表真机 GPU 帧率）。
- 一步绿（`#2DBE60`）跨窗文本/图片真实拖拽落点交互与跨窗暂存架角标实时 `+1`（需实机跨应用拖放测试）。
- 手机横屏与多成员分屏卡片在一步侧窗内的实机外观复核。

---

## 五、追加迭代：默认经典胡桃木纹主题与双材质切换（2026-12-22）

按用户要求（“能不能默认木纹主题”），一步工作台升级为**默认经典胡桃木纹（`OneStepCraftUi.Theme.WALNUT`）**，并在一步精工布局设置面板提供实时切换**经典木纹 | 炭黑精工**。

### 1. 改动与性能/体积开销说明
- [OneStepCraftUi.java](../app/src/main/java/cn/paperfly/workbench/OneStepCraftUi.java)：
  - 新增 `Theme.WALNUT`（默认）与 `Theme.CHARCOAL` 双主题；
  - 纯 Java 程序化生成无缝 `512×64` 直锯胡桃木纹瓦片（**零外部 PNG/WebP 资源**，`OneStepCraftUi*.class` 增量约 15.5 KB 未压缩，压缩入 APK 增量约 7 KB）；
  - **严格懒初始化**：仅在首次实际绘制一步胡桃木纹界面时才生成一次并进程内缓存（128 KiB `ARGB_8888` 位图 + 生成瞬间 128 KiB 临时 `int[]` 立即释放），预计算周期查找表避免热点三角函数重算；未进入一步模式时对其他工作台模式冷启动零耗时、零内存开销；
  - 新增 `WoodSurfaceDrawable`（含完整 `getOutline()` 圆角裁剪与阴影轮廓、`scaleAlpha()` 透明度缩放与 `setColorFilter()`），支持木纹顶栏与木纹设置面板（配合 [WorkbenchDialog.java](../app/src/main/java/cn/paperfly/workbench/WorkbenchDialog.java) 的 `customSurface()`）；
  - 搭配暖象牙选中键帽（`#F7EEDB → #E2D1B2`）、古铜细描边、深胡桃凹槽与朱红/一步绿点缀。
- [OneStepHeaderView.java](../app/src/main/java/cn/paperfly/workbench/OneStepHeaderView.java)、[OneStepEmptySlotsView.java](../app/src/main/java/cn/paperfly/workbench/OneStepEmptySlotsView.java)、[OneStepSideBadgesView.java](../app/src/main/java/cn/paperfly/workbench/OneStepSideBadgesView.java)、[OneStepModeController.java](../app/src/main/java/cn/paperfly/workbench/OneStepModeController.java)：
  - 全链路支持 `setTheme()` 实时重绘，设置面板内切换“怀旧材质主题”可同步刷新顶栏、空活窗位、收起把手、侧窗微徽章与当前打开的设置弹窗；
  - `OneStepHeaderView` 新增 `loadedIcons` 缓存，主题切换或横竖屏重建图标条时不丢失已异步加载的应用图标；
  - `OneStepEmptySlotsView.onDraw()` 改用局部浮点平移计算空槽位置，消除收展动画期间每帧 `Bounds` 对象分配。

### 2. 跨模型交叉审阅（Codex `gpt-6.3-astra`）与处置
共检出 0 项 P0、3 项 P1、3 项 P2，全部采纳修复：
1. **[P1] `WoodSurfaceDrawable` 缺失 `getOutline()` 影响弹窗圆角裁剪与阴影** → 已覆写 `getOutline()` 输出圆角轮廓与对应透明度。
2. **[P1] `OneStepHeaderView.setTheme()` 重建图标条可能丢失异步加载的图标** → 已新增 `loadedIcons` 保留映射并在 `bindApps()`/`updateAppIcon()` 同步维护。
3. **[P1] 构造期提前生成木纹瓦片影响非一步模式冷启动** → 已改为在 `WoodSurfaceDrawable.draw()` 与 `OneStepEmptySlotsView.onDraw()` 首次绘制木纹时懒初始化，并预计算周期表加速生成。
4. **[P2] 空槽动画 `sideSlotBounds(i, openProgress)` 逐帧分配 `Bounds`** → 已在 `OneStepEmptySlotsView.onDraw()` 改为直接读取基础 `Bounds` 并用局部浮点位移绘制。
5. **[P2] `WoodSurfaceDrawable.setAlpha()` / `setColorFilter()` 不完整且未 `invalidateSelf()`** → 已保存全局 `drawableAlpha` 按层缩放各色通道并统一 `invalidateSelf()`。
6. **[P2] `styleCraftSwitch()` 动态替换 `StateListDrawable` 未同步状态** → 已调用 `track.setState()` / `thumb.setState()` 与 `jumpDrawablesToCurrentState()`，并在模拟器实测开启态往返切主题验证通过。

### 3. 自动检查与拟真看屏验证
- **自动检查**：`python3 scripts/check-architecture.py` 通过；`:app:testDebugUnitTest`（1180 项全过）；`:app:assembleDebug` 通过；`:app:lintDebug` 通过（一步相关文件 0 警告）。
- **拟真看屏验证（隔离 AVD `WorkbenchRegression36` API 36，`am_crash`/`am_anr` = 0，截图留存于 `.runtime/onestep-walnut-verify/`）**：
  - 首轮看屏发现 2 处真实问题并当场修复：初版 `256×96` 强扭曲木纹在大面积空活窗位上呈现较弯曲波浪纹 → 升级为 `512×64` 直锯顺丝胡桃木纹与细长木孔后质感自然细腻；初版切至炭黑时已开启开关轨道短时显灰（正中 Codex P2-3）→ 修复状态同步后复验一步绿轨道保持准确；
  - 终轮看屏确认：平板横屏默认胡桃木纹 3 窗、4 窗左侧镜像、收起态深胡桃+香槟描边+朱红芯把手、一步模式木纹工作台全屏、实时切炭黑精工（开关一步绿与顶栏图标均不丢失）、手机竖屏双行木纹顶栏与木纹圆角设置面板（无背景文字透穿、上限 4 窗）全部正常。
  - **尚待真机验证**：真机首次进入一步模式木纹生成耗时（预期 < 1ms）及 120Hz 高刷屏 `dumpsys gfxinfo framestats` 实机对照。

---

## 六、官方真机取色校准与三套锤子经典主题（2026-12-22）

对比官方《锤子桌面》“胡桃木”实拍、Smartisan T1 四大经典主题及坚果 Pro 3 / R2 一步 3.0 / 3.5 真机录屏取色，完成最终视觉校准与顶栏减负：

### 1. 官方取色校准与改动
- [OneStepCraftUi.java](../app/src/main/java/cn/paperfly/workbench/OneStepCraftUi.java)：
  - **经典胡桃木（默认，`Theme.WALNUT`）**：按官方《锤子桌面》胡桃木实拍校准为焦糖琥珀胡桃木色阶（`#966037 → #AD7344 → #BD814D → #CC9059`），横屏/竖屏顶栏使用横向细顺木纹，竖向空活窗位与设置弹窗复用同一张懒加载 `512×64` 位图（128 KiB）并经 `Matrix` 旋转 90° 呈现竖向顺丝木纹；
  - **一步经典绿（`Theme.SAGE_GREEN`）**：按坚果 Pro 3 一步 3.0 官方实拍取色校准为哑光鼠尾草绿（`#72926A → #607E58`）；
  - **T1 经典黑（`Theme.CLASSIC_BLACK`）**：按 Smartisan T1 官方磨砂黑校准（`#36393E → #22252A`）；
  - 窗口缝隙统一为原版一步 3.0/3.5 的 `0xFF000000` 2dp 纯黑精密缝隙；
  - 分离顶栏轻透内嵌槽 `appTrack()` 与设置分段凹槽 `recessedGroove()`，让木纹/松绿自然贯穿整个顶栏。
- [OneStepHeaderView.java](../app/src/main/java/cn/paperfly/workbench/OneStepHeaderView.java)、[OneStepEmptySlotsView.java](../app/src/main/java/cn/paperfly/workbench/OneStepEmptySlotsView.java)、[OneStepModeController.java](../app/src/main/java/cn/paperfly/workbench/OneStepModeController.java)：
  - 顶栏与空槽纯白文字增加克制微投影提升暖木/松绿底上的锐度；空槽文字投影改用独立 `emptyLabelShadow` Paint 按 `openProgress` 同步淡出，避免折叠中途残留；
  - 设置面板顶部提供 **经典胡桃木 | 一步经典绿 | T1 经典黑** 三项实时切换，按钮支持 `9–11sp` 自适应字号与省略防窄屏/大字体截断。

### 2. 跨模型交叉审阅（Codex `gpt-6.3-astra`）
- 结论：**0 项 P0、0 项 P1**，3 项 P2 建议（空槽文字投影折叠同步淡出、240dp 窄弹窗与大字体下三项主题名防截断、类注释色值与实现同步）已全部采纳修复。

### 3. 自动检查与拟真看屏验证
- **自动检查**：`python3 scripts/check-architecture.py` 通过；`:app:testDebugUnitTest`（1180 项全过）；`:app:assembleDebug` 通过；`:app:lintDebug` 通过（一步相关文件 0 警告）。
- **拟真看屏验证（隔离 AVD `WorkbenchRegression36` API 36，`am_crash`/`am_anr` = 0，截图留存于 `.runtime/onestep-official3-verify/`）**：
  - 平板横屏：默认焦糖胡桃木 3 窗、胡桃木全屏、胡桃木设置弹窗、实时切「一步经典绿」（顶栏与弹窗同步切为原版哑光鼠尾草绿）、实时切「T1 经典黑」均对齐清晰；
  - 手机竖屏（`1080×2400 @ 420dpi`）：双行胡桃木顶栏 + 竖纹空槽 + 竖纹焦糖胡桃设置弹窗（三主题分段按钮与 3/4 窗分段均无截断、无背景透穿）。
  - **尚待真机验证**：真机系统超大字体下 240dp 极限窄弹窗复核、折叠动画中后段连续帧复核及真机 120Hz `dumpsys gfxinfo framestats` 对照。


