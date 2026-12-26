# 开放工作台 Windows 版

工作台在选定显示器排列应用的真实顶层窗口。键鼠、中文输入法和应用弹窗由 Windows 原生处理。侧栏使用 DWM 二维实时预览，预览不可用时仍可从图标卡操作。应用窗口保留原生标题栏和任务栏入口。 [Windows 版设计](../docs/windows-design.md)

## 启动和调试

使用普通用户登录 Windows 11。自包含测试包按 Windows 的 x64 或 ARM64 架构选择，解压整个 `OpenWorkbench` 目录，双击 `Workbench.Desktop.exe`。签名 MSIX 和更新源由发布机准备。 [打包、签名和更新](packaging/README.md)

从源码调试时，在 Windows 本机检出与 Mac 一致的提交，安装 .NET 10 SDK，从仓库根目录运行 PowerShell 命令。NAS 自动同步只覆盖 `main`，开发分支按授权 Git 远端显式推送和拉取。 [源码同步说明](../docs/nas-code-sync.md) · [安装 .NET SDK](https://learn.microsoft.com/en-us/dotnet/core/install/windows)

```powershell
git rev-parse HEAD
dotnet --info
cd windows
dotnet build .\OpenWorkbench.sln -c Debug
dotnet run --project .\src\Workbench.Desktop -c Debug
```

Visual Studio 安装「.NET 桌面开发」工作负载，打开 `OpenWorkbench.sln`，将 `Workbench.Desktop` 设为启动项目。F5 用于断点调试，Ctrl+F5 或直接打开 EXE 用于焦点验收。Windows 会将调试器状态纳入前台激活判定。日常可从 Mac 远程操作，分辨率、混合 DPI、拔屏和焦点在 Windows 本地登录桌面复验。 [前台激活规则](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-setforegroundwindow) · [远程显示设置](https://learn.microsoft.com/en-us/windows-app/display-settings?tabs=macos)

## 工作台操作

- **应用组合和草稿。** 首页可新建、编辑、打开和删除保存组合。编辑时多选目录里的应用，添加后各占独立卡片，可改顺序和默认主卡。打开已有分组的组合会保留组内配置。保存编辑时不启动应用。运行时的主次交换、布局、Dock 及外观自动写入当前草稿。用工作台菜单「保存为应用组合」建立独立快照，也可从首页为保存组合创建桌面快捷方式。
- **侧栏和窗口。** 侧栏末尾加号、Dock 加号和工作台内的 Ctrl+Alt+N 共用添加入口。可在已打开的窗口和已安装的应用之间切换，单选后升为主卡。点击侧卡交换主次。打不开的成员保留在配置里，用户可以重新接入。右键侧卡可单独切到图标预览、固定到 Dock、合并到主区或移出卡片。
- **分屏和自由布局。** 向主区拖入侧卡或使用卡片菜单合组。平铺组可选自动、左右、上下分屏，拖动分隔条调整相邻窗口。轻点分隔条可管理两侧成员。在有多个成员时可切到自由布局，使用原生标题栏与边缘移动和缩放，或者整理为网格、层叠。成员可拆回独立卡或移出工作台。
- **外观、显示器和 Dock。** 「外观比例与 Dock」提供默认、紧凑、仅图标、左右栏、背景色或图片、主区比例和 Dock 设置。工作台通过调整真实窗口占用区域应用比例。Dock 支持滚动、应用切换、固定、文件夹和自动隐藏。右键或长按打开同一菜单，持按后向上拖运行成员进入主区可参与分屏。存在多个显示器时，菜单可更换工作台所在显示器。
- **全屏、暂离与交还。** 「整个工作台全屏」收起 Dock 与顶部控制，保留侧栏和退出菜单。Alt+Tab、任务栏和 Win+D 暂离由 Windows 处理，工作台保留会话。显式返回首页、移出和退出时交还已确认的摆位。用户自己移动、贴靠或调整过显示状态的窗口保留其桌面状态，窗口继续由 Windows 管理。
- **诊断和更新。** 内存详情在打开期间采样工作集和专用内存。摆位诊断记录窗口标识、几何和 DPI。更新入口从显式配置的 Windows 清单检查版本与包身份，下载并校验后由用户打开系统安装器。 [更新源与证书设置](packaging/README.md#windows-软件更新)

## 编译与自动检查

从仓库根目录运行。测试验证布局、配置和更新清单，可在装有 .NET 10 SDK 的 Mac 或 Windows 上执行。最后一条在 Mac 上交叉检验 Windows 工程编译。

```sh
dotnet run --project windows/tests/Workbench.Core.Tests -c Release
dotnet run --project windows/tests/Workbench.Data.Tests -c Release
dotnet run --project windows/tests/Workbench.Windows.Tests -c Release -p:EnableWindowsTargeting=true
dotnet build windows/OpenWorkbench.sln -c Release -p:EnableWindowsTargeting=true -warnaserror
```

Windows 图形接口、键鼠、DWM 和焦点在真实交互桌面上执行。配置默认存于 `%LOCALAPPDATA%\OpenWorkbench\workspaces.json`，不同安装形式的数据重定向和升级路径需要分别验证。 [Windows 目标编译](https://learn.microsoft.com/en-us/dotnet/core/project-sdk/msbuild-props#enablewindowstargeting) · [Windows 打包数据规则](https://learn.microsoft.com/windows/msix/desktop/desktop-to-uwp-behind-the-scenes)

当前构建、自动测试与测试包校验结果见 [Windows 1.0.0.1 验证记录](validation-2026-11-24.md)。

## Windows 实机验收

记录 Windows 版本、设备架构、构建提交或包 SHA-256、程序是否安装、各显示器分辨率与缩放和使用远程或本地桌面。测试前记录当前应用、窗口位置、任务栏、设备显示配置和现有草稿。使用测试窗口及无敏感内容的数据，配置损坏和安装升级试验使用隔离的测试用户或路径。

| 场景 | 验收内容 |
| --- | --- |
| 组合、入口与持久化 | 新建多选组合，确认新建和保存期间没有启动成员。编辑顺序、默认主卡和名称，验证一键打开。交换主次、调整分组和 Dock 后核对保存组合不变，返回首页和重启进程后核对非空草稿。创建桌面快捷方式，测试冷启动、已运行实例、组合重命名和删除后的入口。 |
| 上屏、输入与焦点 | 用记事本、资源管理器、浏览器和可用的打包应用覆盖已有窗口与目录启动。用两个同应用窗口确认选中的是目标实例，至少做一轮连续换卡并保持未保存测试文本。真实提交中文候选、测试原生文件对话框和剪贴板，通过 Alt+Tab、Win+D、锁屏及唤醒复测焦点。 |
| DWM 与侧栏 | 用持续变化的内容验证正常侧卡更新，覆盖滚动边缘、遮挡、最小化、退出侧栏和图标回退。切换默认、紧凑、仅图标及左右侧，在每档核对侧栏末尾加号、主次交换和点击边界。 |
| 分屏与自由布局 | 录制侧卡直接拖入、投放取消，以及两窗与三窗分隔线。核对横向和纵向、拖动时两侧几何、取消回位、第三窗份额、成员拆分或移出后的补位。切换自由布局后移动及缩放单个目标，测试网格、层叠，再切回分屏核对原比例。 |
| Dock 与全屏 | 验证普通、自动隐藏、文件夹固定和解散、展开时滚动、加号和运行切换。验证右键、长按、上拖投放与取消。进出工作台全屏，检查侧栏、菜单、主区顶底和远侧边缘、Dock 恢复及 Windows 任务栏行为。 |
| 显示器、比例与样式 | 笔记本屏或外接屏按 100%、150% 和可用时的 200% 验证。覆盖横屏、竖屏、混合 DPI、负坐标显示器、换屏与拔屏。调整背景、宽高比及主区比例，核对像素边界、最小尺寸拒绝和输入位置。 |
| 退出、恢复与异常 | 逐项验证移出、显式回首页、组合切换、退出后原应用仍可从任务栏访问，已确认的摆位回到入场位置。手动移动或贴靠原应用后退出，核对该操作未被覆盖。仅结束工作台进程，检查应用仍可找回。另测缺失成员、损坏或未来 schema、读写失败及恢复重试。 |
| 安装和更新 | 先验证 ZIP 启动。具备签名证书和配置的 Windows 源后，再用两个递增的同身份 MSIX 版本验证安装、覆盖、草稿和快捷方式保留，并核对错误架构、签名或哈希被拒绝。 |

使用「复制摆位诊断」记录 HWND、PID 和实测几何，保留关键操作过程和最终结果。结束时恢复测试前的窗口和显示设置，关闭本轮临时应用并清理临时组合。各项结果按实际 Windows 环境记录。

接入范围是可调整大小的普通顶层窗口。应用如果记住了最大化状态或被 Windows 贴靠，先用原生控件还原，再通过卡片重新接入。侧栏使用二维 DWM 缩略图。整个工作台全屏按当前显示器计算主区，侧栏菜单保留在安全工作区，任务栏层级仍由 Windows 决定。
