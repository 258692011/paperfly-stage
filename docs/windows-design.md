# 开放工作台 Windows 版设计方案

首轮以 Windows 11 25H2 x64、普通用户、单个选定显示器为验证基线。保留一个主卡、可滚动侧栏和一键打开应用组合。**主区直接摆放 Windows 原生应用窗口，侧栏展示对应窗口的预览。** 打字、拖文件、右键和应用弹窗继续由原应用处理。应用暂时无法提供预览时，侧卡用图标保留切换入口。 [Windows 11 生命周期](https://learn.microsoft.com/en-us/lifecycle/products/windows-11-home-and-pro) · [原生窗口布局](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-setwindowpos) · [DWM 窗口缩略图](https://learn.microsoft.com/en-us/windows/win32/dwm/thumbnail-ovw)

## 界面与交互

```text
┌──────────────────┬─────────────────────────────────────┐
│ 返回首页   菜单  │  原生主窗口                          │
│                  │  保留应用自己的标题栏、菜单和输入    │
│   浏览器预览     │                                     │
│   文件窗口预览   │  分屏阶段可在这里并排两个真实窗口    │
│   ＋ 添加应用    │                                     │
└──────────────────┴─────────────────────────────────────┘
  Windows 任务栏
```

- **进入工作台。** 空草稿进入管理首页，可新建组合或开始空白工作台。桌面图标恢复非空草稿，有保留会话时续接原窗口。左上角返回和菜单里的「返回首页」交还窗口，停留在管理首页。从任务栏或 Alt+Tab 暂离保留会话。
- **添加与交换。** 侧栏末尾加号打开选择器，分为「已打开的窗口」和「已安装的应用」。选中后立即收起面板，目标成为主卡，原主卡退到被选侧卡的位置。已在工作台中的窗口直接切换。原生主窗获得直接输入，侧卡用整卡点击切换。两个已打开的同名窗口由用户指定，选择器可显示窗口标题和位置供区分。
- **应用组合。** 管理首页展示可一键打开的已保存组合。新建、编辑使用多选，每个新目标各自建卡，保存操作只写组合。打开时复制为当前草稿，再接续或启动目标。配置从首版保留分组结构，分屏阶段开放分组编辑与实窗还原。桌面快捷方式传保存组合 ID，删除组合后给出明确提示。 应用组合验证 · [交接手册](agent-handoff.md)
- **侧栏外观。** 默认左栏，保留默认、紧凑、仅图标三档和 12 DIP 卡间距。紧凑档宽度为默认的 82%，仅图标档进一步让出主区。窄栏优先保留完整菜单图标。角标沿用深色半透明底和原生应用图标，滚动在上下边缘直接截断。侧栏开关在 Windows 版命名为「实时预览」，关闭时改用图标，应用继续由 Windows 管理。 三档外观验证 · 侧栏边缘验证
- **移出与关闭。** 卡片菜单提供「移出工作台」，把窗口交还桌面。应用原生关闭按钮和 Alt+F4 遵循 Windows 行为。应用自行退出时，卡片保留并显示「重新打开」，主区可接续下一张可用卡。

## 真窗口与预览

工作台在选定显示器的工作区内占一条独立侧栏，主区为已绑定的外部顶层窗口设置可见边界。工作台控制条持有自己的窗口，避免全屏覆盖层挡住真实窗口和应用对话框。窗口位置只在几何确实变化时提交。换主继续使用同一个 `HWND`，升主后允许应用按真实尺寸重排。分屏阶段可以试用 `DeferWindowPos` 合并同批移动，并按实际结果确认每个成员。 [SetWindowPos](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-setwindowpos) · [DeferWindowPos](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-deferwindowpos)

侧栏的 DWM 缩略图链接到外部顶层窗口，在工作台自己拥有的顶层窗口内渲染二维预览。只为可见预览注册，暂离、滚出视口或切到仅图标时释放。原型要实测窗口被遮挡、最小化、视频播放和受保护内容这几类状态。已知不可用的来源直接显示图标，并提供手动切换图标入口。DWM 注册成功只代表关系建立，画面是否持续变化用实机观察确认。透视或需要掌控帧内容的过渡可在后期试验 Windows Graphics Capture。 [DWM 注册要求](https://learn.microsoft.com/en-us/windows/win32/api/dwmapi/nf-dwmapi-dwmregisterthumbnail) · [Windows Graphics Capture](https://learn.microsoft.com/en-us/windows/uwp/audio-video-camera/screen-capture)

**原型优先验证旧主窗退场。** 先试让本次已摆放的旧主窗保留在原区域后方，同时让新主窗正常激活。用实机检查侧栏可点、其他应用能正常盖过工作台、应用弹窗留在正确层级、旧主窗也能从任务栏再次打开。如果旧窗露出边缘或层级不稳定，就把旧主窗恢复到入场位置，预览按可用性显示。两条路径都保持原窗可通过 Windows 找回。前台激活只跟随用户操作。系统拒绝时，保留已完成的排布，提示直接点应用窗口。 [Windows 前台激活规则](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-setforegroundwindow)

## 模块与数据

在同仓库建立独立 `windows/` 工程，采用 C#、.NET 10 LTS、WPF 和公开 Win32/DWM 接口。沿用 Android 工作台的产品语义及测试场景，Windows 实现自己的窗口层和配置格式。工程组织参考独立的鸿蒙模块。 [WPF 与 Win32 互操作](https://learn.microsoft.com/en-us/dotnet/desktop/wpf/advanced/wpf-and-win32-interoperation) · [.NET 支持周期](https://learn.microsoft.com/en-us/dotnet/core/releases-and-support) · [鸿蒙工程](../harmony/README.md)

| 模块 | 职责 |
| --- | --- |
| `Core` | 工作台、卡片、多成员、稳定 UUID、主次顺序和布局计算。以 `CardSession`、`StageLayout`、`PaneLayout`、`SplitWeights` 的可移植规则做用例。几何统一用 DIP，比例按稳定成员 ID 保存。 |
| `Data` | 独立 schema 1，保存到 `%LOCALAPPDATA%` 下的应用配置目录。用异步、串行、原子写入维护 `current` 与 `saved`。显式保存或覆盖才改组合。损坏及未来版本保留原文件，写入失败保留最近一次成功快照并允许重试。缺失目标保留给用户处理。 |
| `Platform.Windows` | 发现、启动并校验窗口，处理前台、摆位、显示器变化和 DWM 预览。启动目标使用开始菜单入口或打包应用 AUMID。启动结果用实际顶层窗口确认，返回的进程 ID 只作为辅助信号。 |
| `Desktop` | 管理首页、侧栏、菜单、选择器和单实例入口。会话协调器管理当前窗口绑定及交还，UI 通过明确命令调用核心层，不在输入路径进行磁盘写入或等候外部进程。 |

配置层保存成员 UUID、应用启动目标、布局、顺序、样式和组合 ID。窗口句柄、进程创建时间、屏幕像素和预览资源只存在会话内。同一应用的多个运行窗口可以绑定为不同成员，重启后如有多个候选，交给用户重选。 [仓库架构](architecture.md) · [AUMID](https://learn.microsoft.com/en-us/windows/configuration/store/find-aumid) · [ShellExecuteEx 启动结果](https://learn.microsoft.com/en-us/windows/win32/api/shellapi/ns-shellapi-shellexecuteinfow)

## 窗口归属与交还

1. **绑定。** 候选限于当前用户会话和当前虚拟桌面的可管理顶层窗口，来源为用户明确选择或可唯一确认的启动结果。系统窗口、管理员权限窗口和应用附属弹窗交给 Windows。重新摆位前核对句柄、进程身份、窗口类型和会话代次。窗口事件用进程外 `SetWinEventHook` 监听，事件仅用于提示回读，处理迟到事件时再次检查绑定。 [虚拟桌面归属](https://learn.microsoft.com/en-us/windows/win32/api/shobjidl_core/nf-shobjidl_core-ivirtualdesktopmanager-iswindowoncurrentvirtualdesktop) · [窗口句柄复用](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-iswindow) · [WinEvent](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-setwineventhook)
2. **暂离。** 侧栏、原生主窗或其所属对话框有前台焦点时，会话继续。前台切去工作台以外时，暂停主动布局及激活。通过工作台入口回来复用原绑定。用户拖动原生标题栏、使用系统贴靠或改变窗口状态时，工作台接受用户操作，可提示「返回主区」供用户主动重新排布。
3. **交还。** 首次移动前记录 `GetWindowPlacement`，并跟踪最近一次由工作台确认的实际摆位。移出、回首页、关闭工作台或更换组合时，只为仍属于该会话且位置未被外部改变的窗口恢复 `SetWindowPlacement`。显示器断开时，用现有工作区内的可见位置兜底。部分窗口恢复失败时，其余窗口照常交还。工作台异常退出时，原生窗口仍可通过桌面或任务栏访问，重启用草稿重新确认绑定。恢复原坐标属于正常交还流程。 [窗口摆位坐标](https://learn.microsoft.com/en-us/windows/win32/api/winuser/ns-winuser-windowplacement)
4. **DPI 与实际边界。** 启用 Per-Monitor V2。布局先用 DIP 计算，在 Windows 适配层换算为目标显示器像素，按 DWM 可见边界回读。显示器切换、缩放变化和窗口最小尺寸都由布局层处理，应用尺寸不足时提示并保持窗口可用。 [Windows 高 DPI 开发](https://learn.microsoft.com/en-us/windows/win32/hidpi/high-dpi-desktop-application-development-on-windows) · [DWM 可见边界](https://learn.microsoft.com/en-us/windows/win32/api/dwmapi/ne-dwmapi-dwmwindowattribute)

## 开发顺序

| 阶段 | 交付与通过条件 |
| --- | --- |
| **P0 窗口原型** | 一个侧栏加三个真实应用，完成原窗绑定、主次交换、缩略图、暂离和交还。加一个双窗贴位测试，尽早验证分隔拖动对真实窗口的影响。先通过下面的焦点、预览和归还验收，再做完整 UI。 |
| **P1 可试用版** | 管理首页、保存组合和一键打开、草稿恢复、三档侧栏、末尾加号、窗口切换和移出。交付 Windows x64 测试包。窗口摆放及预览能力以 P0 支持表为准。 |
| **P2 分屏与显示** | 先做双成员分屏，拖动分隔条时相邻两个原窗同步调整，松手后存权重，取消恢复原几何。分隔条菜单提供移出相邻窗口，保留真实内容和剩余比例。随后扩展多成员、侧卡直接拖入、Dock、左右栏、背景及比例。工作台全屏在选定屏幕保留侧栏和退出菜单、收起工作台 Dock 和顶部控件，窗口层级稳定后再验证是否能覆盖任务栏区域并正常退出。 |
| **P3 进一步扩展** | 自由布局、网格与层叠、侧栏透视过渡、多显示器工作台和 ARM64。全屏与普通模式沿用同一套布局规则，正式签名安装包和更新接入随发布范围确定。 |

## 实机验收

| 场景 | 验收方法 |
| --- | --- |
| 换卡与输入 | 使用记事本、Edge、资源管理器或一个 Electron 应用。连续切换 100 次，核对窗口身份、未保存文本和应用状态。实际输入中文，用键盘和鼠标操作文件选择对话框，验证 Alt+Tab、Win+D、重新进入以及原生应用弹窗的焦点。 |
| 预览与退场 | 用受控动画或测试视频验证旧主窗遮挡后的预览是否持续变化，单独记录最小化、不可预览和图标回退。录制窗口交接，检查是否露出旧窗口、预览盖住菜单或新主窗出现黑屏。 |
| 拔屏与分屏 | 单屏 100% 和 150%，再接混合 DPI 的第二屏，覆盖横屏、竖屏工作区和拔屏。核对真实可见边界、任务栏、窗口最小尺寸及正常交还后的可见位置。双窗分屏拖动时用录屏和边界采样检查过程，应用拒绝尺寸时保持可继续操作。 |
| 生命周期与归属 | 加入两个同应用窗口，测试主动关闭、句柄失效、手动移动、切到另一个虚拟桌面和组合切换。正常退出核对原窗摆位与显示状态，强制结束宿主后验证窗口仍可访问。检查非目标窗口的摆位、运行状态和焦点。 |
| 配置与入口 | 进程重启后核对草稿、顺序、稳定 ID 和分组。验证组合多选保存不启动应用、当前与已保存组合隔离、快捷方式按 ID 打开、缺失应用保留，以及损坏、未来 schema、写入失败重试。 |

原型报告需记录 Windows 版本、应用版本、显示器 DPI、窗口身份、实际可见边界和关键操作录屏。Android 的历史验证说明了为什么换卡、拖动和焦点要分别观察过程与最终状态。 分屏拖动验证 · 侧卡拖入回归 · 双机全量回归

进入 P1 前，至少用一个持续变化的应用验证完整的实时侧栏路径，再用一个预览不可用的应用验证图标回退。误移动其他窗口、劫持外部焦点或正常退出后无法访问原窗，都应先在 P0 解决。分屏拖动单独验收，结果决定 P2 是否能使用实时窗口调整。
