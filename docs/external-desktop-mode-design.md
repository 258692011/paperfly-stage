# 开放工作台 · 外接桌面模式（超越 DeX / 台前调度桌面）架构与实现方案

> 状态：**架构设计定稿（待分阶段实现）** · 2026-12-03
>
> 适用基线：开放工作台 Android 1.0.0 / schema 10，遵循 [AGENTS.md](../AGENTS.md) 与 [architecture.md](architecture.md) 全部模块边界与安全约束。
>
> 本文档用于指导后续 Agent 分里程碑实施与验收；未经显式要求，**不改变本机普通工作台的既有交互约定**。

---

## 1. 产品定位与「超越 DeX」的核心差异化

插上有线 USB-C DP / HDMI 显示器后，外接屏**自动全屏**呈现兼具 **自由窗口桌面 + 左侧台前调度（Stage Manager）+ 液态玻璃质感** 的桌面环境；本机手机/平板屏幕同步化身 **超级触控板 + 键盘输入中心**（支持一键切换至「副屏工作台」或「息屏省电」）。

### 为什么开放工作台天生能“超越 DeX”

三星 DeX 及多数厂商原生桌面模式受限于系统原生 Freeform Windowing Mode，存在四大结构性瓶颈；开放工作台现有的 **可信 VirtualDisplay + TextureView + BLAST 帧同步 + 独立会话引擎** 恰好逐项击穿这些限制：

| 维度 | 三星 DeX / 厂商原生桌面 | 开放工作台外接桌面模式 | 依托的现有底座能力 |
| --- | --- | --- | --- |
| **机型与系统门槛** | 绑定特定旗舰机，需开启厂商定制桌面模式 | **跨品牌免定制**，支持 USB-C 视频输出的 Android 14–17 手机/平板即可，免 Root（无线/USB/Shizuku）+ 可选 Root | `Presentation` 全屏承载 + 现有辅助服务体系 |
| **进出/拔插体验** | 进入/退出桌面模式常杀进程或触发 App 重载 | **零重启无缝迁移**：插线时把正在运行的应用窗口直接换绑到大屏，拔线无损退回本机工作台 | `LiveWindowEngine.rebindInstanceSurface` 保留原 `VirtualDisplay` 与任务 |
| **顽固 App 适配** | 微信/小红书/B站/工具类 App 经常锁定竖屏、禁缩放或直接黑屏崩溃 | **每窗口独立形态 + DPI + 纯 View 无损缩放 + 强制大屏重排**，任何 App 都能按最舒服的比例和字号呈现 | `LiveDisplay`、`CanvasSize`、`setIgnoreActivitySizeRestrictions`、View 变换 |
| **窗口组织与功耗** | 仅传统重叠窗口 + 简陋二分屏，开多窗持续吃满 GPU | **自由窗口 + 磁吸/FancyZones 平铺 + 左侧 3D 透视台前调度工作组**；切走的非当前工作组自动暂停并保留真实最后帧 | `WindowPlacement`、`ParallelLayout`（12 种预设）、`StageLayout.CardPose`、`setLiveWindowsActive` |
| **本机屏幕价值** | 仅提供简陋黑色触控板 | **超级触控板（多指手势 + 虚拟软键盘/输入法直通大屏 + 快捷工具栏）**，可一键切副屏协同或护眼息屏 | 同进程双屏宿主共享输入管线与本地 IME |
| **视觉观感** | 传统实色深灰标题栏，割裂安卓感 | 统一 **中性银灰 Liquid Glass 液态玻璃**、微光描边、聚焦层级光晕、悬浮任务栏与圆角动效 | `WorkbenchUi.glass` / `RenderNode` 实时磨砂 / `StageMotion` |

---

## 2. 外接屏发现、全屏承载与生命周期

### 2.1 为什么采用 `Presentation` 作为默认主路线

在国产 Android 设备（小米 HyperOS、荣耀 MagicOS、联想 ZUXOS 等）上，插上 USB-C DP/HDMI 线默认进入**镜像模式**；若要求用户去开发者选项打开“启用自由窗口/强制桌面模式”，不仅门槛高，还容易与系统自有电脑模式/平行视界冲突。

因此采用 **「`Presentation` 全屏承载为主 + 预留扩展屏独立 Activity」** 策略：
1. **零配置可用**：只要系统把外接屏识别为 `DISPLAY_CATEGORY_PRESENTATION`（几乎所有 USB-C DP/HDMI 投屏设备均满足），宿主在前台即可直接在外接物理屏创建全屏 `Presentation`，自动覆盖镜像画面，实现**真扩展、独立分辨率、独立内容**。
2. **与本机输入源天然同进程零延迟**：本机 `StageActivity`（作为超级触控板与键盘输入中心）和外接屏 `ExternalDesktopPresentation` 运行在同一进程、共享同一个 `IBinder session` 与窗口池，触控板坐标、软键盘文字和跨屏 `rebindInstanceSurface` 零跨进程延迟。
3. **全屏占满外接屏**：
   - `ExternalDesktopPresentation` 构造时使用 `displayContext = context.createDisplayContext(externalDisplay)`；
   - Window 布局参数设为 `MATCH_PARENT × MATCH_PARENT`，开启 `WindowCompat.setDecorFitsSystemWindows(window, false)`、`LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`、`FLAG_LAYOUT_IN_SCREEN` 与沉浸隐藏系统栏（`WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`），确保外接显示器 **100% 边缘到边缘全屏展示**，无黑边、无系统状态栏/导航条侵占；
   - 提供可选的「显示器安全边距（过扫描补偿 0%–5%）」设置，默认 `0%` 全屏贴边，兼容老旧电视 HDMI 裁边场景。

### 2.2 外接屏识别与过滤（避坑红线）

> [!CAUTION]
> **严禁把工作台自己创建的 `VirtualDisplay` 误识别为外接物理显示器！**
>
> 本应用每个运行中的 App 都会创建一个带 `VIRTUAL_DISPLAY_FLAG_PRESENTATION` 标志的 `VirtualDisplay`（名称前缀 `OpenWorkbench `）。

新增 `ExternalDisplayMonitor`（监听 `DisplayManager.DisplayListener`），识别物理外接屏必须同时满足：
1. `display.getDisplayId() != Display.DEFAULT_DISPLAY`
2. 位于 `dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)` 中
3. **排除本服务自有虚拟显示器**：不在当前已知 `liveWindowDisplayIds` 集合内，且 `!display.getName().startsWith("OpenWorkbench ")`（进一步结合 `Display.FLAG_PRESENTATION` 且排除 `Display.TYPE_VIRTUAL`，若反射字段可用优先校验 `type == TYPE_EXTERNAL` / `TYPE_WIFI` 等非自有虚拟屏）
4. `display.getState() != Display.STATE_OFF` 且物理宽高 `>= 640 × 480`。

### 2.3 插拔与会话状态机

```mermaid
stateDiagram-v2
    [*] --> LocalStage: 仅本机屏幕
    LocalStage --> ExternalReady: 检测到外接物理屏(onDisplayAdded)
    ExternalReady --> ExternalDesktop: 自动进入或用户确认启动桌面模式
    ExternalDesktop --> LocalStage: 拔线(onDisplayRemoved) / 手动退出桌面\n[rebindInstanceSurface 零重启回落本机]
    ExternalDesktop --> ExternalDesktop: 切换本机形态\n(超级触控板 ↔ 副屏工作台 ↔ 息屏省电)
    ExternalDesktop --> Standby: 本机按电源键/Home暂离\n[收敛动画、保存草稿、保留会话]
    Standby --> ExternalDesktop: 回到前台且外接屏仍在\n[恢复 Presentation 并 rebind]
```

**核心不变量**：
- **插线无缝接管**：已在本机 `StageActivity` 运行的窗口不关闭、不重启，挂载外接屏后将各窗口的 `TextureView` Surface 通过 `rebindInstanceSurface` 迁移至外接桌面，再按新窗口目标几何做一次平滑 `resizeLiveWindow`（保持原任务与用户进度）。
- **拔线零丢失回落**：监听到 `onDisplayRemoved` 或 `Presentation.onDismiss` 时，先安全释放外接 `Presentation` 的 `TextureView`，再自动将原窗口 `rebindInstanceSurface` 回本机 `StageActivity` 槽位，不销毁任务、不黑屏闪退。
- **单会话所有权不变**：无论单屏还是双屏，进程对 `WorkbenchService` 只维护一个有效 `session` Token，遵循原有 UID/session/显示器归属校验与后台交还逻辑。

---

## 3. 界面观感与视觉体系（Liquid Glass + 台前调度桌面）

延续并升华 [WorkbenchUi.java](../app/src/main/java/cn/paperfly/workbench/WorkbenchUi.java) 的中性银灰 Liquid Glass 视觉语言，避免厚重纯黑/传统安卓桌面感。

### 3.1 外接屏全屏空间布局

```mermaid
flowchart LR
    subgraph EXT["外接显示器（100% Edge-to-Edge 全屏）"]
        direction TB
        subgraph BODY["主桌面区（壁纸 + 可选细微环境暗角）"]
            direction LR
            RAIL["左侧台前调度栏\n(Stage Rail)\n共享3D透视工作组\n可常驻/智能避让/隐藏"]
            CANVAS["自由窗口画布\n(Desktop Canvas)\n多自由窗口 / 磁吸分屏 / 平铺组\n+ 软件光标层 + 磁吸毛玻璃预览层"]
        end
        BAR["底部悬浮液态玻璃任务栏 (Floating Glass Dock & Tray)\n[启动器/搜索] | [固定应用 / 文件夹 / 运行窗口] | [模式/键盘/电量/时间/设置]"]
    end
```

### 3.2 视觉打磨规范（“更好的界面观感”）

1. **窗口外观（`DesktopWindowChrome`）**：
   - 圆角：`14 dp` 统一外轮廓，应用画面底部圆角裁切与标题栏无缝衔接。
   - 标题栏高度：`30 dp` 紧凑悬浮感液态玻璃条（聚焦窗口：`WorkbenchUi.glass` + 1 px 高光亮边 `0x48ffffff` + 柔和底层投影；非聚焦窗口：半透明低对比度 `0x9616181d` + 弱化按钮不透明度至 `0.55f`，让视觉焦点瞬间收敛到当前窗口）。
   - 标题栏排布：左侧 `[18 dp 原生应用图标] + [窗口名（12 sp Medium）]`；右侧依次为：
     - **形态/缩放胶囊按钮**（一眼可见如 `桌面` / `平板` / `手机` / `125%`，点击展开锚定轻菜单调形态、DPI、无损缩放、强制大屏重排）；
     - **置顶（Pin）**（常驻最前，适合悬浮看视频/查词/聊天）；
     - **最小化**（收入任务栏，支持 `setLiveWindowsActive(false)` 省电暂停）；
     - **最大化 / 还原**（铺满桌面区或退出；悬停/长按弹出 **Snap Layouts 磁吸平铺预设浮条**）；
     - **关闭**（走原有 `LiveTaskHandoff` 后台交还，不杀进程不抢焦点）。
   - **极简模式（单窗最大化时）**：最大化窗口可自动收窄或融合边框，顶部保留细微触达区，将空间还给内容。
2. **左侧台前调度栏（Stage Rail on External Desktop）**：
   - 直接复用项目最具辨识度的 **共享透视 3D 侧栏**（`StageLayout.CardPose` 28° 透视 + `RailAppBadge` 深色半透明图标徽章），展示最多 4–5 个近期工作组（Card / 应用组合）。
   - **三种显隐策略**：
     - **智能避让（默认）**：桌面窗口未侵入左侧栏区域时常驻展示；任意窗口拖入或最大化覆盖左侧时平滑滑出隐藏，光标贴靠屏幕左边缘即唤出；
     - **始终显示**：桌面自由区自动向右缩进留出侧栏宽度，像 iPadOS / macOS 台前调度一样随时一键切工作组；
     - **关闭（纯桌面）**：全宽传统自由桌面，工作组切换改由任务栏/快捷键完成。
   - **联动省电**：切离当前台前工作组时，对侧栏中非播放白名单的工作组窗口自动执行 `setLiveWindowsActive(false)` 暂停渲染，保留真实最后帧预览，外接 2K/4K 下显著降功耗发热。
3. **底部悬浮液态玻璃任务栏（`DesktopTaskbar`）**：
   - 距屏幕底边 `8 dp` 的居中悬浮胶囊（或贴底全宽，可设置），高度 `52 dp`，`16 dp` 圆角，`RenderNode` 局部实时磨砂（API 31+，沿用 [architecture.md:23](architecture.md#L23) 的无截图实时模糊路径）。
   - 三段结构：
     - **左区**：应用启动器按钮（呼出居中 Spotlight 式 `AppPanel`，支持全局拼音搜索与方向键回车启动）+ 台前调度开关；
     - **中区**：复用 `WorkspaceOptions.dockEntries`（固定应用 + 文件夹）与当前外接桌面运行中的窗口图标，运行中下方显示银白短线指示，聚焦窗外围微亮底板；支持右键/长按弹出窗口操作菜单（置顶、形态预设、移回本机、关闭）；
     - **右区**：紧凑系统状态胶囊——时间日期、电量百分比、网络状态、输入源状态图标（触控板/实体键鼠）、快速切换本机屏模式按钮、外接桌面快捷设置。
   - **自动隐藏**：与窗口区域重叠或手动开启时下滑隐藏，光标触底唤出；不影响已打开应用的逻辑画布尺寸（沿用现有不因 Dock 显隐反复 resize 应用的原则）。
4. **外接屏壁纸与色彩统一**：
   - 复用 `WorkspaceBackground`（系统壁纸 / 自选图片 / 纯色），外接屏独立适配横屏居中裁切（`centerCrop`），底层叠加极轻渐变暗角，保证浅色壁纸下玻璃控件和白字依然清晰。

---

## 4. 四大核心子系统详细设计

### 4.1 子系统 A：自由窗口管理与磁吸分屏（纯 Java `desktop/` 层）

新增独立纯 Java 包/类群（**严禁依赖任何 `android.*` 类**，纳入 `scripts/check-architecture.py` 强制校验）：

1. **`DesktopWindowState`（会话内窗口几何与状态）**：
   - 绑定稳定 `windowId`（来自 `AppTarget.id`），记录：
     - 归一化矩形 `normalBounds`（`WindowPlacement` 的扩展，允许外接桌面宽屏最小宽低至 `0.10f`、最小高 `0.12f`，突破平板端 `0.15f` 限制）；
     - 窗口态：`NORMAL`、`MAXIMIZED`、`SNAPPED(SnapZone)`、`MINIMIZED`；
     - 层级：`zOrder`、`alwaysOnTop`（置顶窗口独立分层位于普通窗口之上）；
     - 形态配置：`DesktopWindowProfile`（见 4.2 节）。
2. **`DesktopLayout`（八向缩放与边界约束）**：
   - 定义 8 个缩放命中边/角：`N, S, E, W, NE, NW, SE, SW`，热区宽度 `10 dp`（外扩 `4 dp` + 内缩 `6 dp`，避免遮挡应用边缘控件又极易抓取）；
   - 光标悬停在对应边/角时，外接屏软件光标自动切换为水平/垂直/斜向双向缩放箭头；
   - **防丢窗保护**：拖拽标题栏时，保证至少 `48 dp` 宽度与整个标题栏高度留在外接屏可见范围内；双击标题栏在 `NORMAL ↔ MAXIMIZED` 间切换。
3. **`DesktopSnap`（磁吸贴边 + FancyZones 预设）**：
   - 拖动窗口时，按**光标位置**检测磁吸热区并绘制液态玻璃预览框（动画连续过渡）：
     - 屏幕左边边缘 → **左半屏 (50%)**
     - 屏幕右边边缘 → **右半屏 (50%)**
     - 屏幕四角 → **四分之一屏 (25%)**
     - 屏幕顶边 → **最大化**
     - 拖动接近顶边中央停留 `> 200 ms` → 顶部下滑展开 **Snap Layouts 布局胶囊**，提供：二分屏（50/50、65/35）、三列并排（超宽屏神器）、左一右二、四宫格（直接复用 [ParallelLayout.java](../app/src/main/java/cn/paperfly/workbench/ParallelLayout.java) 的几何算法），光标悬停哪一格即高亮预览，松手直接落位并可自动触发相邻槽位补选。
4. **缩放过程中的丝滑与零闪烁原则（继承项目核心纪律）**：
   - 拖动/缩放期间（`ACTION_MOVE`）**严禁**逐帧调用 `resizeLiveWindow` Binder 或写磁盘；
   - 拖动位置只更新 View `translationX/Y`；拖拽缩放仅实时更新 View 的 `scaleX/Y` 与外框几何（实时画面即时跟手）；
   - 松手（`ACTION_UP`）后仅当逻辑画布宽/高/DPI 实际发生变化时，才调用一次 `resizeLiveWindow`，并通过既有 `CanvasCommitQueue`（稳定画布）或 resize 回执（普通回退）等待新帧匹配后再切换裁剪与变换，绝不先回弹旧尺寸、绝不盖加载层。

### 4.2 子系统 B：每窗口独立形态 / DPI / 无损缩放（专治顽固 App）

这是**超越 DeX 最具感知力的核心差异点**。针对微信、B站、小红书、抖音、银行/办公软件在大屏上的不同脾气，把画布逻辑尺寸与屏幕上呈现尺寸彻底解耦：

1. **`DesktopWindowProfile`（窗口显示配置）**：
   - **`formFactor`（画布形态预设）**：
     - `DESKTOP`（默认）：画布尺寸跟随窗口当前像素矩形，使用外接屏推荐桌面 DPI（如 1080p 下 `160–200 dpi`，2K 下 `220–240 dpi`，4K 下 `280–320 dpi`，可全局调节“界面缩放 100%/125%/150%/200%”）；
     - `TABLET`：强制给应用横屏平板逻辑画布（如 `1280×800 @ 240 dpi`），适合强制开启平板双栏的 App（如微信平板版、笔记、阅读器、B站 HD）；
     - `PHONE`：强制给应用标准手机竖屏画布（如 `1080×2280 @ 420 dpi` 或 `720×1520 @ 280 dpi`），窗口自动锁定竖屏比例（如 `9:19.5`），专治横屏必崩/布局错乱的纯竖屏手机 App；
     - `NATIVE_COMPAT`：保留设备兼容特例（如荣耀微信原生画布策略，遵循 `WindowCanvasPolicy`）。
   - **`dpiOffset`（独立字号/密度微调）**：`-2 / -1 / 0 / +1 / +2`（每档约 ±15% DPI），单窗独立调大/调小字体与信息密度。
   - **`viewZoom`（纯 View 无损缩放倍率）**：`0.75f` / `1.0f` / `1.25f` / `1.5f`。**只缩放窗口显示大小，不改变应用逻辑画布、不触发应用重载**——手机竖屏挂机窗可以缩小到 `75%` 置顶放角落，或者把文字太小的手机窗直接无损放大到 `125%` 阅读。
   - **`ignoreSizeRestrictions`（每包名强制大屏重排开关，Android 16+）**：
     - 在 [LiveCanvasPolicy.java](../app/src/main/java/cn/paperfly/workbench/LiveCanvasPolicy.java) 保留现有 `tv.danmaku.bili` / `tv.danmaku.bilibilihd` 默认开启；
     - 允许外接桌面按用户勾选的包名在创建 `VirtualDisplay` 时传入 `ignoreSizeRestrictions=true`（通过 `openLiveInstance` 的可选参数或新增参数包传递，严禁开放全局系统设置），让更多原本被系统强制竖屏 letterbox 的 App 在外接大屏上自然铺开。
2. **高分辨率（2K / 4K）画布上限策略**：
   - 当前 [LiveWindowEngine.java:64](../app/src/main/java/cn/paperfly/workbench/LiveWindowEngine.java#L64) 限制画布最大 `3200×3200`，[CanvasSize.java:10](../app/src/main/java/cn/paperfly/workbench/CanvasSize.java#L10) 与 [LiveCanvasArea.java:12](../app/src/main/java/cn/paperfly/workbench/LiveCanvasArea.java#L12) 限制长边最大 `1920`。
   - **大屏升级方案**：
     - 将 `LiveWindowEngine` 合法画布上限放宽至 **`3840 × 2160`（或长边 3840、像素总数 `<= 3840*2160`）**，防止 4K 全屏窗报错；
     - 新增 `CanvasSize.desktop(windowW, windowH, displayScale, profile)`：在 4K 显示器 150%–200% 推荐缩放下，默认把单窗逻辑画布控制在舒适清晰的 1080p–1440p（如 `<= 2560` 长边）并匹配对应 DPI，既获得超清桌面观感，又避免同时开 4–6 个 4K `VirtualDisplay` 撑爆手机 GPU/显存；
     - `LiveCanvasArea` 策略：当请求的逻辑画布 `width <= 1920 && height <= 1920` 且设备允许稳定画布时，继续走 `LiveCanvasArea`（无闪烁稳定缓冲区）；当大屏单个窗口逻辑画布超过 `1920`（例如 2K/4K 满屏窗口）时，自动回退普通 `VirtualDisplay`（按需动态 resize 缓冲区），**不要盲目把所有小窗的 `BUFFER_EDGE` 暴力改成 3840 导致显存暴涨 4 倍**。

### 4.3 子系统 C：本机屏幕变身「超级触控板 + 键盘输入中心」

这是用户最核心的交互诉求：**插上线后，平板/手机本体立刻成为比外接蓝牙触控板还好用的全能输入源**。

#### 本机屏幕三种形态（顶部极简胶囊一键切换）
1. **形态 1：超级触控板 + 键盘中心（默认）**
2. **形态 2：副屏独立工作台**（本机继续运行原有开放工作台，支持与外接桌面一键互抛窗口）
3. **形态 3：护眼防烧屏锁屏（接实体键鼠时推荐）**（纯黑低亮度屏，仅保留微小移动防烧屏解锁提示，双击唤醒，同时保持 `Presentation` 存活不断连）

#### 超级触控板界面布局（横竖屏自适应）
- **顶部控制条（44 dp）**：当前外接屏连接信息（如 `HDMI 2560×1440 60Hz`）+ 模式切换胶囊（触控板 / 副屏 / 息屏）+ 退出桌面模式按钮。
- **中上快捷键盘功能条（40 dp，可横向滚动/折叠）**：
  - `[⌨️ 软键盘开关]`、`[Esc]`、`[Tab]`、`[Ctrl]`、`[Alt]`、`[Win/Meta]`（粘滞修饰键，轻点一次生效于下一个键，双击锁定）、`[← ↑ ↓ →]`、`[返回]`、`[搜索/启动器]`、`[触控板设置]`。
- **主体超大触控板区（占剩余全部空间，低亮度深色微噪点防反光玻璃）**：
  - 底部可选显示左右实体模拟按键条（左键 / 右键，默认开启半透明细线区，可配置关闭为纯全域手势）。
  - **手势与外接屏光标映射表**（纯 Java 识别器 `TrackpadGestureEngine`，完整单测覆盖）：

| 本机触控板手势 | 外接桌面行为 | 底层注入事件 |
| --- | --- | --- |
| 单指移动 | 移动外接屏软件光标（带速度加速度曲线） | 对光标所在窗口发送 `ACTION_HOVER_MOVE`（源 `SOURCE_MOUSE`） |
| 单指轻点 | 左键点击 / 聚焦窗口 | `ACTION_DOWN` + `ACTION_UP`（`BUTTON_PRIMARY`） |
| 单指双击并按住拖动 | 拖拽窗口标题栏 / 缩放边角 / 应用内选区拖曳 | 保持 `ACTION_DOWN` → `ACTION_MOVE` → `ACTION_UP` |
| 双指轻点（或点右键区） | 右键菜单（桌面/任务栏/窗口标题栏/应用内） | 宿主先处理桌面菜单，否则注入 `BUTTON_SECONDARY` |
| 双指上下/左右滑动 | 平滑惯性滚动（页面/列表/代码/横向表格） | `ACTION_SCROLL`（`AXIS_VSCROLL` / `AXIS_HSCROLL`） |
| 双指捏合/张开 | 应用内缩放（图片/网页/地图） | 合成双指绕光标中心缩放手势或 `Ctrl + Scroll`（可按应用策略） |
| 三指上滑 | 切换左侧台前调度栏 / 显示全部窗口 | 宿主本地执行 |
| 三指左右滑 | 切换台前调度工作组（上一个/下一个 Card） | 宿主本地执行 |
| 三指下滑 | 最小化当前窗口 / 显示桌面 | 宿主本地执行 |

#### 键盘输入直通大屏方案（根治安卓外接屏中文输入法世纪难题）

> [!IMPORTANT]
> 传统外接屏直接把 IME 绑定到外接 VirtualDisplay 时，国产系统极易出现键盘不弹出、弹在错误屏幕、裁切按键或无法打中文的问题。**本机既然就在用户手里，把本机变成“带原生中文输入法的遥控键盘”反而是最稳、最顺手的解法！**

实现机制（`TrackpadImeBridge`）：
1. 在本机 `HostControllerSurface` 内放置一个透明不可见但可聚焦的自定义 `ImeProxyView`（重写 `onCreateInputConnection` 返回自定义 `BaseInputConnection`）。
2. 当用户在触控板点击外接屏窗口内的输入框、或点击顶部 `[⌨️ 软键盘]` 按钮时，本机屏幕底部直接平滑弹出用户本机系统输入法（搜狗/Gboard/微信输入法/语音/手写全兼容），触控板区域自动上缩腾出空间。
3. **文字与编辑指令转发**：
   - `commitText(text, newCursorPosition)`：
     - 若为 ASCII 字符或单键，可直接转标准 `KeyEvent` 或通过文本提交通道送入目标 `displayId`；
     - **中文/Emoji/长词组（关键！）**：常规 `injectInputEvent(KeyEvent)` 无法直接注入任意中文 Unicode 字符（除非构造 `KeyEvent(uptime, characters, deviceId, flags)` `ACTION_MULTIPLE`，但部分新系统/WebView 对 `ACTION_MULTIPLE` 兼容性参差不齐）。
     - **推荐双轨提交策略（留在服务层 `LiveWindowEngine.commitText` 封装，严守安全边界）**：
       - 优先轨：在目标自有显示器构造标准 `KeyEvent`（ASCII/数字/退格/回车/方向键直接走 `injectInputEvent`，响应零延迟）；
       - 中文/Unicode 轨：先尝试服务层剪贴板安全桥接或 `ACTION_MULTIPLE` + 粘贴补偿，或者**结合实机探测结果在 M2 阶段验证最稳定的中文提交方式**（方案包括：① `KeyEvent.ACTION_MULTIPLE` 注入；② 通过 `IClipboard` 暂存原剪贴板 → 写入文本 → 向目标 `displayId` 注入 `Ctrl+V` (`KEYCODE_V` + `META_CTRL_ON`) → 异步还原原剪贴板；③ 若系统允许物理屏 fallback IME 直接输入目标 `VirtualDisplay`（本机屏幕已经拥有 `HostImeLayer`！），**直接复用已有经过 4 台设备实机验证的 `HostImeLayer` 物理屏 fallback IME 路径**——用户点外接屏里的输入框，键盘直接在本机物理屏弹出并由 Android 原生路由到那个 `VirtualDisplay`，中英文/联想/选词/光标回删 100% 原生零损耗！）。
   - **架构优先顺序建议**：
     - **首选**：实机优先验证「外接屏点击目标 `VirtualDisplay` → 本机屏幕 `HostImeLayer` 弹出原生系统输入法直接输入目标 `VirtualDisplay`」（因为 `VirtualDisplay` 的 fallback IME 目标本来就是 `display 0`！如果本机屏幕就在 `display 0`，这天然就是全原生中文输入体验！）；
     - **兜底**：在部分走本地 IME 回退的设备（如荣耀 API 37、联想 TB710FU API 35、小米 7S Pro API 37 等 `LiveCanvasPolicy.stableCanvasAllowed == false` 机型），或用户手动点「软键盘遥控」按钮时，启用 `TrackpadImeBridge`（ASCII 直注 + Unicode 文本安全提交轨）兜底，保证 100% 机型可用！

### 4.4 子系统 D：实体外接键鼠与全局快捷键

当用户外接蓝牙/USB-C Hub 键鼠时，体验必须对标真桌面 OS：
1. **实体鼠标与本机触控板无缝接力**：
   - 监听 `View.OnGenericMotionListener` 与 `InputManager.InputDeviceListener`：
     - 本机触控板操作时，显示外接屏软件光标 `DesktopCursorView`；
     - 实体鼠标移动时，若系统将硬件光标路由到外接屏，自动隐藏软件光标；若系统仍把鼠标留在主屏（镜像 ROM 常见行为），则本机宿主提供「指针捕获模式（`requestPointerCapture()`）」接管鼠标相对位移（`dx, dy`）驱动外接屏软件光标！——**这一招非常关键：即使在不支持真双屏鼠标跨越的镜像 ROM 上，插 USB/蓝牙鼠标照样能 100% 丝滑控制外接大屏桌面！**
2. **输入事件完整透传**（改造 [InputPolicy.java](../app/src/main/java/cn/paperfly/workbench/InputPolicy.java) 与 [LiveWindowEngine.java:196-223](../app/src/main/java/cn/paperfly/workbench/LiveWindowEngine.java#L196-L223)）：
   - 放行 `ACTION_HOVER_ENTER` / `ACTION_HOVER_MOVE` / `ACTION_HOVER_EXIT`、`ACTION_SCROLL`、`ACTION_BUTTON_PRESS` / `ACTION_BUTTON_RELEASE`；
   - 扩展 `InputPolicy.allowedKey` 覆盖桌面常用功能键（`F1–F12`、`ESC`、`HOME/END/PGUP/PGDN`、`INSERT/FORWARD_DEL`、媒体键、修饰键 `CTRL/ALT/META/SHIFT` 组合），保持原有安全白名单机制，严禁放行 `POWER`/`SYSRQ`/`APP_SWITCH` 等破坏系统边界的键码。
3. **全局桌面快捷键**（扩展 `StageKeyboard` 或新建 `DesktopShortcuts`）：
   - `Alt + Tab` / `Alt + Shift + Tab`：打开液态玻璃居中窗口切换器，松开 `Alt` 切至选中窗；
   - `Meta(Win) + ← / →`：当前聚焦窗左/右半屏磁吸；
   - `Meta + ↑ / ↓`：最大化 / 还原 / 最小化；
   - `Meta + Space` 或 `Alt + Space`：呼出居中 Spotlight 式 `AppPanel` 启动器（直接打拼音搜应用、回车启动）；
   - `Meta + D`：全部最小化显示桌面 / 再次按下还原；
   - `Meta + 1..9`：快速切换台前调度工作组；
   - `Ctrl + Alt + W`：关闭当前聚焦窗口；
   - `Ctrl + Alt + Enter`：本机与外接屏之间抛送当前焦点窗口（Phase 3）。

---

## 5. 代码架构边界与模块改造清单

严格遵守 [AGENTS.md](../AGENTS.md) 与 [scripts/check-architecture.py](../scripts/check-architecture.py) 的分层约束：

```mermaid
flowchart TD
    subgraph UI["UI / 宿主层 (Android View / Activity / Presentation)"]
        MAIN["MainActivity / StageActivity"]
        HOST["LiveWindowHost\n(从 StageActivity 抽离的共享窗口生命周期池)"]
        EXT["ExternalDesktopPresentation\n(外接屏全屏桌面渲染 + DesktopChrome + Taskbar + Cursor)"]
        PAD["HostControllerSurface\n(本机超级触控板 + ImeProxy + 模式切换)"]
        MON["ExternalDisplayMonitor\n(外接物理屏监听与过滤)"]
    end

    subgraph PURE["纯 Java 领域与几何层 (零 android.* 依赖)"]
        MODEL["model/\nWorkspaceOptions / DesktopOptions / WindowProfile"]
        DLOGIC["desktop/\nDesktopLayout / DesktopSnap / DesktopSession\nTrackpadGesture / DesktopShortcuts"]
        EXISTING["StageLayout / CardSession / PaneLayout / ParallelLayout"]
    end

    subgraph DATA["data/ (唯一配置读写入口)"]
        REPO["WorkspacePersistence / WorkspaceRepository / WorkspaceCodec"]
    end

    subgraph SVC["特权辅助服务层 (WorkbenchService / LiveWindowEngine)"]
        AIDL["IWorkbenchService.aidl"]
        ENGINE["LiveWindowEngine / LiveCanvasArea / LiveDisplay / InputPolicy"]
    end

    MAIN --> HOST
    EXT --> HOST
    MAIN --> PAD
    MAIN --> MON
    HOST --> DLOGIC
    EXT --> DLOGIC
    PAD --> DLOGIC
    DLOGIC --> MODEL
    HOST --> REPO
    REPO --> MODEL
    HOST --> AIDL
    AIDL --> ENGINE
```

### 5.1 各层精确改造清单

| 层级 | 文件 / 模块 | 改造内容与边界红线 |
| --- | --- | --- |
| **架构守卫** | [scripts/check-architecture.py](../scripts/check-architecture.py) | 新增 `desktop/` 目录纯 Java 检查规则（仅允许 `java.*`、`cn.paperfly.workbench.model.*`、`cn.paperfly.workbench.desktop.*`）。 |
| **纯 Java 模型** | `model/DesktopOptions.java`（新增）<br>`model/DesktopWindowProfile.java`（新增）<br>[model/WorkspaceOptions.java](../app/src/main/java/cn/paperfly/workbench/model/WorkspaceOptions.java) | 持久化外接桌面偏好（自动进入开关、台前调度模式、任务栏自动隐藏、全局缩放档位、过扫描边距、按包名记住的形态/DPI/Zoom/强制大屏覆盖）。**不保存任何 `displayId`、Surface、像素坐标或运行时光标态。** |
| **持久层** | [data/WorkspaceCodec.java](../app/src/main/java/cn/paperfly/workbench/data/WorkspaceCodec.java) | 升至 **schema 11**：从 schema 1–10 迁移时补全 `DesktopOptions.DEFAULT`；保持损坏文件保护、未来版本拒绝覆盖、`current` 与 `saved` 隔离及原子写入测试。 |
| **纯 Java 桌面引擎** | `desktop/DesktopLayout.java`<br>`desktop/DesktopSnap.java`<br>`desktop/DesktopSession.java`<br>`desktop/TrackpadGesture.java`<br>`desktop/DesktopShortcuts.java` | 全部纯 Java、100% JVM 单测覆盖：八向缩放、磁吸热区、Snap Layouts 映射（对接 `ParallelLayout`）、Z-order 与置顶管理、触控板加速度与多指手势状态机、快捷键解析。 |
| **服务接口与引擎** | [IWorkbenchService.aidl](../app/src/main/aidl/cn/paperfly/workbench/IWorkbenchService.aidl)<br>[WorkbenchService.java](../app/src/main/java/cn/paperfly/workbench/WorkbenchService.java)<br>[LiveWindowEngine.java](../app/src/main/java/cn/paperfly/workbench/LiveWindowEngine.java)<br>[LiveDisplay.java](../app/src/main/java/cn/paperfly/workbench/LiveDisplay.java)<br>[InputPolicy.java](../app/src/main/java/cn/paperfly/workbench/InputPolicy.java)<br>[CanvasSize.java](../app/src/main/java/cn/paperfly/workbench/CanvasSize.java) | 1. **解除宿主校验限制**（`LiveWindowEngine.java:76-83`）：校验宿主 task 属于 `ownerUser`、位于允许的物理显示器且 `topActivity` 属于白名单（`StageActivity`），并兼容 `Presentation` 宿主在 `display 0` 活跃但承载外接屏窗口的场景。<br>2. **放宽尺寸上限**（`LiveWindowEngine.java:64,367`）：允许至 `3840×2160`（且 `width*height <= 3840*2160`）；大于 `LiveCanvasArea.BUFFER_EDGE(1920)` 的大画布自动走普通 `VirtualDisplay`。<br>3. **完整桌面输入透传**（`InputPolicy` + `LiveWindowEngine.touch/keyEvent`）：支持 `HOVER`、`SCROLL`、`BUTTON_PRESS/RELEASE`、桌面功能键与组合修饰键。<br>4. **可选单窗口强制大屏参数**：新增带 `Bundle options` 的 `openLiveInstanceEx(...)`（保留旧 AIDL 编号向后兼容！），支持显式 `ignoreSizeRestrictions` 布尔位，仍严格校验 `ownerUid` 与 `session`。<br>5. **可选中文文本安全提交**：视 M2 实机 IME 探测结果按需新增 `liveCommitText(displayId, text, session)`（严格限定长度上限、仅作用自有活跃 display、不暴露剪贴板读取给 App）。 |
| **共享窗口池抽离** | `LiveWindowHost.java`（新增）<br>[StageActivity.java](../app/src/main/java/cn/paperfly/workbench/StageActivity.java) | **最关键的前置重构**：把 `TextureView`/Surface 绑定、`WindowLoadQueue`、`CanvasCommitQueue`、`resizeSurface`、`rebindInstanceSurface`、焦点管理与暂停策略从 `StageActivity` 抽出到 `LiveWindowHost`，让本机场景与 `ExternalDesktopPresentation` 共用同一份运行中窗口池，实现拔插无缝迁移。 |
| **外接桌面 UI** | `ExternalDisplayMonitor.java`<br>`ExternalDesktopPresentation.java`<br>`DesktopScene.java`<br>`DesktopWindowChrome.java`<br>`DesktopTaskbar.java`<br>`DesktopCursorView.java`<br>`DesktopSnapOverlay.java` | 承载外接屏全屏桌面、八角缩放热区、液态玻璃标题栏与悬浮任务栏、左侧台前调度栏复用、软件光标层与磁吸毛玻璃预览。 |
| **本机输入源 UI** | `HostControllerSurface.java`<br>`VirtualTrackpadView.java`<br>`TrackpadImeBridge.java` | 本机屏幕切换为超级触控板 + 快捷键条 + 软键盘输入中心，支持一键切换「副屏工作台 / 息屏防烧屏」与鼠标指针捕获。 |

### 5.2 AIDL 兼容与安全红线（所有实现 Agent 必须遵守）

1. **只追加 AIDL 事务号**：绝对不修改 `IWorkbenchService.aidl` 中 `1..20` 与 `16777114` 的已有方法签名和编号；新方法从 `= 21` 起顺延，保证旧 helper 与诊断兼容。
2. **禁止服务层越权**：不向 `WorkbenchService` 添加通用 shell 命令、文件读写、配置存储、壁纸或外接屏分辨率强制修改（`wm size` 等会污染用户系统设置的危险指令严禁进入默认路径）。
3. **不破坏既有本机工作台**：未连接外接屏时，本机 `StageActivity` 的所有交互、动画、三档侧栏、菜单精简约定、全屏规则、Home 暂留语义必须 100% 保持原样，现有 458+ 项单测与架构检查零退化。
4. **保持 `FLAG_ALT_FOCUSABLE_IM` 与非 `OWN_FOCUS` 策略**：遵守 [AGENTS.md](../AGENTS.md) 焦点和 IME 兼容红线，绝不把第三方任务迁到物理屏 `display 0` 来绕路解决输入法问题。

---

## 6. 分阶段实施路线（可直接派发给其他 Agent）

为了控制复杂度、保证每一步都能在真机上可测可验收，拆分为 **5 个渐进式里程碑（M0–M4）**。每完成一个里程碑必须先跑通全套检查（`python3 scripts/check-architecture.py`、`:app:testDebugUnitTest`、`:app:assembleDebug`、`:app:lintDebug`）再推进下一个。

### M0：前置抽离与服务层解锁（纯重构 + 底层准备，零 UI 破坏）
- **目标**：为双屏与高分辨率桌面扫清架构障碍，本机体验 100% 不变。
- **任务清单**：
  1. 抽离 `LiveWindowHost`（先覆盖窗口表、Surface 绑定/重绑、loadQueue、resize 代次、`CanvasCommitQueue` 协调），让 `StageActivity` 委托给它。
  2. 更新 `LiveWindowEngine` 画布上限至 `3840×2160`（>1920 自动跳过 `LiveCanvasArea` 走普通 `VirtualDisplay`），补充 `CanvasSize.desktop(...)`。
  3. 扩展 `InputPolicy` 与 `LiveWindowEngine.touch/keyEvent` 支持 `HOVER`/`SCROLL`/`BUTTON_PRESS/RELEASE` 与完整桌面功能键，补充 JVM 单测。
  4. 在 `IWorkbenchService.aidl` 尾部追加 `openLiveInstanceEx`（支持单窗 `ignoreSizeRestrictions` 选项）并更新 `WorkbenchService`。
  5. 新增 `ExternalDisplayMonitor`（含严格的“排除自有 VirtualDisplay”纯逻辑过滤器与单测）。
- **验收标准**：原有全部单测通过 + 新增 `InputPolicy` / `CanvasSize` / `ExternalDisplayMonitor` 单测通过；本机实机回归（换卡、分屏、全屏、IME、Home 暂离）零退化。

### M1：外接屏全屏 Presentation + 自由窗口桌面 MVP
- **目标**：插上 USB-C DP/HDMI 线，外接屏立刻全屏弹出高颜值液态玻璃自由桌面，支持多应用同时打开、拖动、八角缩放、最大化/最小化/关闭和悬浮任务栏。
- **任务清单**：
  1. 新增 `model/DesktopOptions`、`model/DesktopWindowProfile`，`WorkspaceCodec` 升 schema 11（带 schema 1–10 迁移、损坏与未来版本保护单测）。
  2. 新建 `desktop/` 纯 Java 包：`DesktopLayout`、`DesktopSession`、`DesktopWindowState`，并加入 `scripts/check-architecture.py`。
  3. 实现 `ExternalDesktopPresentation` + `DesktopScene` + `DesktopWindowChrome` + `DesktopTaskbar`（复用 `AppPanel` 启动器与 `WorkspaceBackground` 全屏壁纸）。
  4. 打通插线自动提示/进入、拔线 `rebindInstanceSurface` 零重启回落本机 `StageActivity`。
- **验收标准**：真机插有线显示器全屏占满无黑边；同时打开 3 个以上真实 App 自由拖动、八角缩放、置顶、最小化/恢复、关闭后台交还；拔线后所有 App 完好回到本机工作台不重载。

### M2：本机超级触控板 + 键盘输入中心 + 鼠标指针捕获
- **目标**：无需外接任何键鼠，拿起手机/平板本体就能像 MacBook 触控板 + 键盘一样丝滑操控外接大屏。
- **任务清单**：
  1. 纯 Java `desktop/TrackpadGesture`（加速度曲线、单指点/双击拖、双指右键/惯性滚轮、双指缩放、三指手势）及完整单测。
  2. 实现 `HostControllerSurface`、`VirtualTrackpadView` 与外接屏高帧率软件光标 `DesktopCursorView`（含悬停态与八向缩放光标变形）。
  3. 实现本机键盘输入直通：优先验证本机物理屏 `HostImeLayer` 原生中文输入直通目标 `VirtualDisplay`；并实现 `TrackpadImeBridge` + 快捷工具栏（Esc/Tab/Ctrl/Alt/Win/方向键）兜底，覆盖荣耀/小米/联想等回退机型。
  4. 实现本机顶部模式切换：「触控板+键盘 / 护眼息屏防烧屏」（以及镜像 ROM 下外接实体鼠标的 `requestPointerCapture` 捕获支持）。
- **验收标准**：不接外设，仅用平板/手机本体完成外接屏打开应用、拖拽缩放窗口、双指滚网页、双指右键菜单、中文搜狗/系统输入法在 B站/浏览器/微信中真实打字并发送。

### M3：台前调度融合 + 磁吸/FancyZones 平铺 + 每窗口独立形态/DPI/缩放
- **目标**：交付真正“比 DeX 更强”的核心生产力体验。
- **任务清单**：
  1. 纯 Java `desktop/DesktopSnap`（边缘磁吸半屏/四分屏/最大化 + 顶部 Snap Layouts 复用 `ParallelLayout` 预设）与外接屏 `DesktopSnapOverlay` 毛玻璃预览。
  2. 在外接桌面接入 **左侧 3D 透视台前调度栏**（常驻 / 智能避让 / 隐藏三档），并与现有 `CardSession` / 应用组合打通；切离工作组自动联动 `setLiveWindowsActive(false)` 暂停省电、保留最后帧。
  3. 落地标题栏「形态与缩放」轻菜单：`桌面 / 平板 / 手机` 形态切换、独立 DPI 档位、纯 View 无损缩放（75%–150%）、Android 16+ 单应用强制大屏重排开关，并按包名持久化记忆。
- **验收标准**：普通 B站 / 微信 / 小红书在同一张外接大屏上分别以“桌面宽屏 / 手机竖屏 125% 无损放大 / 平板双栏”优雅共存；拖窗磁吸丝滑无闪烁；切换左侧台前工作组时后台组成功暂停且切回瞬时恢复。

### M4：实体键鼠完备性、双屏副屏协同与跨屏抛送
- **目标**：达成完整桌面 OS 体验与终极双屏协同。
- **任务清单**：
  1. 完善 `desktop/DesktopShortcuts`：`Alt+Tab` 液态玻璃切换浮层、`Win+方向键` 磁吸、`Meta/Alt+Space` Spotlight 搜索、`Meta+D`、`Meta+1..9`。
  2. 本机模式切换补充「**副屏独立工作台**」：本机与外接屏同时显示不同应用，窗口标题栏/Dock 菜单与快捷键支持「抛送到大屏 / 拉回本机」（基于 `rebindInstanceSurface` 零重启迁移）。
  3. 视觉与性能终审：2K/4K 下连续 30 分钟多窗稳定性、热插拔压力测试、息屏省电防断连复验、全设备配置字节一致性校验。

---

## 7. 已知系统坑点与厂商兼容备忘（给实现 Agent 的预警）

1. **厂商自带桌面模式抢占外接屏**（小米 HyperOS 桌面扩展 / 荣耀电脑模式 / 三星 DeX）：
   - 插线时若系统弹出自带桌面模式，可能把外接屏配置为系统桌面或隐藏 `Presentation` 入口。
   - 对策：在首次检测到外接屏或帮助指引中给出对应厂商的简明提示（如关闭系统自带“自动进入电脑模式”，保持标准投屏/镜像即可由开放工作台 `Presentation` 零配置接管）。
2. **`Presentation` 生命周期与本机息屏**：
   - 本机物理息屏（按电源键锁屏）会导致 `StageActivity` 进入 `onStop`，进而系统可能关闭附着于它的 `Presentation`。
   - 对策：「护眼息屏防烧屏」模式绝不调用锁屏，而是保持 `FLAG_KEEP_SCREEN_ON` + 将本机屏幕渲染为纯黑覆盖层并将本机窗口亮度降至 `0.01f`（`WindowManager.LayoutParams.screenBrightness`），同时防误触（双击解锁）。这样既达到接近 OLED 息屏的极低功耗和零烧屏，又保证外接屏 `Presentation` 100% 持续高帧率运行！
3. **2K / 4K 显存与帧率控制**：
   - 外接 4K 显示器若同时活跃 5 个 4K `VirtualDisplay`，中端 SoC 显存带宽会迅速吃紧。
   - 对策：默认桌面逻辑画布随全局缩放自动上限约束（例如 4K@150% → 有效画布基准 `2560×1440`，单窗按实际占比分配），配合台前调度后台工作组自动 `setLiveWindowsActive(false)`，以及仅在用户打开内存面板时按需采样 PSS。
4. **音频焦点与 HDMI 音频输出**：
   - 本方案不劫持系统音频路由，HDMI/DP 音频自动由 Android `AudioService` 输出至外接显示器或蓝牙耳机；不要在服务层修改系统音频策略。
5. **荣耀微信原生画布特例**：
   - 沿用 [WindowCanvasPolicy.java](../app/src/main/java/cn/paperfly/workbench/WindowCanvasPolicy.java) 兼容策略，外接桌面打开荣耀微信时默认推荐 `NATIVE_COMPAT` + 纯 View 缩放展示，避免触发进程自杀或平行视界残影。

---

## 8. 给后续实现 Agent 的交接启动指令建议

后续启动实施 Agent 时，直接要求其按以下顺序开展工作：
1. 先读 [AGENTS.md](../AGENTS.md)、[docs/agent-handoff.md](agent-handoff.md)、[docs/architecture.md](architecture.md) 及本文档；
2. 每次只推进**一个里程碑**（从 **M0** 开始），严禁跳过 M0 直接往 `StageActivity` 堆叠上千行外接桌面代码；
3. 每个里程碑结束必须执行：
   - `python3 scripts/check-architecture.py`
   - `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug`
   - 在真机验收前遵循现场快照与恢复红线，验收记录写入独立 `docs/external-desktop-mX-validation.md`。
