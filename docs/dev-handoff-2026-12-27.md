# 2026-12-27 开发接力清单

本轮处理[纸飞工作台 2.0 发布视频](https://www.bilibili.com/video/BV1kn2GzgECa/)的评论反馈，以 `dev` 的 `9768a41` 为基线，功能提交为 `5cd3186`。分支中的应用版本仍为 2.0.3（145），配置版本升至 48。已发布的 2.0.3 不含本轮功能。接手时以 Git 提交和配置版本为准。

## 在另一台电脑上接手

已有仓库时先运行 `git status --short --branch`。妥善保留已有工作，再在干净工作树执行以下命令。若存在分歧，先核对本地独有提交，保留未推送的工作。

```sh
git fetch origin dev
git switch dev
git pull --ff-only origin dev
git rev-list --left-right --count HEAD...origin/dev
git merge-base --is-ancestor 5cd3186 HEAD
```

同步后计数应为两个 0，最后一条命令退出码应为 0。没有本地仓库时使用 `git clone --branch dev https://github.com/businiaoyo/paperfly-stage.git`。新任务从更新后的 `dev` 切独立分支，正式发布使用 `main`。

先读 [开发约定](../AGENTS.md)、[交接手册](agent-handoff.md) 和 [架构说明](architecture.md)。准备 JDK 17、Android SDK 34、Python 3 和可在命令行运行的 Node.js。Gradle 使用仓库自带的 Wrapper。手机清单、调试签名、测试录屏和发布凭据均不随 Git 同步。换机调试时先核对签名，避免为了覆盖安装而卸载有数据的应用。配置 48 不宜直接交给旧版读写。

## 已合入的功能

实际操作路径见 [开发版操作指南](workspace-guide.md#开发版新增操作)。主要源码位于 [应用主包](../app/src/main/java/cn/paperfly/workbench/)，激活脚本位于 [assets](../app/src/main/assets/activate.sh)。

| 完成项 | 使用效果和边界 | 主要入口 |
| --- | --- | --- |
| 激活与下载 | USB 激活时可识别助手提前退出，提供 PowerShell 命令、无线通知手填说明及双源 APK 指引 | `activate.sh`、`activation/WirelessActivationActivity`、`SoftwareUpdateActivity` |
| 启动与断连 | 读取后台应用和等待场景分别设 5 秒上限，超时回首页，旧读取不覆盖草稿，仍阻塞时重试会提示 | `MainActivity`、`RecentEntry`、`StageActivity`、`StageEntryStatus` |
| PC 比例与输入 | 按包名和用户记住比例及锁定，临时排列保留记忆，自由改尺寸可清除。真实画布等比居中，留边拦截点击 | `DesktopSession`、`DesktopWindowMenu`、`DesktopModeController` |
| PC 桌面 | 开始面板、图标大小、隐藏加号、紧凑标题栏、壁纸亮度、任务栏固定入口、系统桌面直达。加载中的窗口操作暂时禁用，位置保持稳定 | `DesktopPanels`、`DesktopShortcutLayer`、`WorkspaceShortcuts`、`StageMenuPresentation` |
| 横屏与长按 | 单应用可选横向 16∶9。按应用保留单指长按时，双指和原生拖放继续可用 | `ViewportPlanner`、`ContentGrabPolicy`、`TransferTouchSource` |
| 侧栏与胶囊 | 暂停失败按卡片隔离。末尾加号与预览角标可选，必要时保留添加入口。胶囊可横向展开，窄屏回退 | `RailActivityPolicy`、`StageLayout`、`WorkbenchFloatingHub` |
| 无限屏与怀旧服 | 三列重排后进入鸟瞰，可切回台前调度。怀旧服记住方位，旋转后保留侧窗完整画面及整格点击范围 | `SpatialCanvasSession`、`SpatialDisplayPanel`、`OneStepLayout` |
| 配置迁移 | 新偏好写入 `menuPreferences.windows`，按用户区分比例和长按。旧组件名不适合作偏好键时仍保留成员，已保存组合保持独立 | `model/WindowPreferences`、`data/WorkspaceCodec`、`WorkspaceRepositoryTest` |

## 反馈中的已有能力和范围

- 台前调度点侧卡可交换主次，双击分隔条可交换相邻分屏。桌面快捷手势、URL 调用和快捷开关的入口在首页「帮助与设置」。
- PC 直达使用系统快捷方式，保留原默认桌面。工作台全屏下沿用现有交互，未增加 Dock 唤回、窗口总览或常驻关闭叉号。
- 跨设备远控和跨系统移植未纳入本次开发。用户评论原文、截图和设备日志均未随仓库上传。

## 待接力验证

以下顺序按复现影响安排。外屏鼠标和高刷策略沿用前一批开发任务的待验收项。实机前按 [设备规则](rules/devices.md) 保全现场，交互按 [拟真测试流程](realistic-use-validation.md) 回看连续帧。

- [ ] **先查五窗 PC 卡顿。** Android 16 模拟器曾在打开左下角菜单时记录跳过 208 帧，复测未稳定重现。用相同设备、应用、刷新率和预热步骤对照 `9768a41` 与本轮版本的 `dumpsys gfxinfo framestats`，区分首次加载和稳定运行。对照使用独立测试数据，避免降级读写配置。重点对照 vivo Pad3 Pro、Redmi SE 等反馈设备的耗电和温升。模拟器结果不足以判断真机性能。
- [ ] **折叠屏和激活。** 在 Fold8 或同类设备验证配对通知、助手断连与恢复。在 Windows 的 platform-tools 目录实际执行复制的命令。另验 Root 和 Shizuku。确认超时后首页能操作，立即重试不会重复等待，助手恢复后不会自动跳走。
- [ ] **厂商侧栏行为。** 优先在 iQOO Neo9s Pro（OriginOS 15）或同类设备上切换视频主次，核对暂停失败提示是否合并、其他卡片是否继续暂停、原卡唤醒后能否正常触控。记录设备型号、系统版本、温升和可复现路径。
- [ ] **比例、输入法与拖放。** 在荣耀设备复测微信竖窗、键盘宽度与边角触控。核对按住说话、视频加速、双指拖移。OPPO 通知小窗、微信图片异常和音质变化仍需对应应用与系统的复现证据。
- [ ] **实体外屏。** 复验画面比例、触控板及手机息屏后的焦点、实体鼠标跨窗和同分辨率高刷。确认默认策略前分别记录屏幕实际刷新率及功耗。车机适配还需具体机型及复现路径。

## 已验证范围

Android 16 隔离平板模拟器回看了横竖屏、普通与工作台全屏、主次交换、侧栏加号、五窗重排、桌面入口及确认框、PC 窗口比例、怀旧服重启和旋转。故障模拟验证了助手延迟、重试和场景未就绪时返回首页，场景等待时后台队列被占用 15 秒，约 5 秒可操作首页。系统过渡仍可能短暂显示旧任务缩略图或背景。打开菜单期间待加载窗口可能暂显深色，关闭后继续加载。强制终止助手时系统可能把成员任务带到前台。

两轮独立审阅后，旧组件名兼容、场景超时退出和立即重试三项均已修正并通过复审。本轮应用单测 2,039 项，无线模块 26 项，脚本测试 52 项。Debug 构建及 Lint 通过，Lint 报告 68 条警告。可在仓库根目录复跑以下检查。

```sh
python3 scripts/check-architecture.py
python3 -m unittest discover -s scripts -p 'test_*.py'
./gradlew :app:testDebugUnitTest :wireless-adb:testDebugUnitTest :app:assembleDebug :app:lintDebug
```
