# Android 11 兼容验证

兼容分支 `codex/android-11-compat` 从 `main` 的 `cdfbb82` 建立。阶段 1 以 API 30 为最低版本，沿用现有无线调试、配置格式、服务 UID 及显示器所有权校验。

## 系统适配

- `LiveTaskCompat` 在 API 30 读取 `StackInfo`，统一任务、窗口令牌、可见性和显示器身份。归属取实际叶任务的用户，接续仍要求独立根任务并在迁移前重新校验令牌。 [Android 11 任务接口](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-11.0.0_r48/core/java/android/app/IActivityTaskManager.aidl#189) · [StackInfo 数据来源](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-11.0.0_r48/services/core/java/com/android/server/wm/RootWindowContainer.java#2445)
- 旧版焦点接口只对当前可见的宿主或已验证的自有显示器任务生效。Android 14 及以上继续使用显示器级 `focusTopTask`。 [Android 14 任务接口](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-14.0.0_r1/core/java/android/app/IActivityTaskManager.aidl#177)
- Android 11 使用运行中可以调整尺寸的普通 VirtualDisplay。可信显示器使用 `setShouldShowIme`，平台拒绝可信标志时保留普通 VirtualDisplay 和系统的主屏键盘回退。 [显示器权限检查](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-11.0.0_r48/services/core/java/com/android/server/display/DisplayManagerService.java#2203) · [键盘显示器选择](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-11.0.0_r48/services/core/java/com/android/server/inputmethod/InputMethodManagerService.java#2573)
- 窗口事务先探测排序和可聚焦能力。缺少排序时使用普通显示器释放流程，避免先迁移再将任务显露在前台。 [Android 11 窗口事务](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-11.0.0_r48/core/java/android/window/WindowContainerTransaction.java#205)
- 无线与 USB 激活共用 APK 内的固定启动脚本。USB 从已安装 APK 读取脚本，绕开 Android 11 对 `/sdcard/Android/data` 的访问限制。无线激活继续用 App 读取同一资产并经原有本机 ADB 认证链路执行。

## 2026-12-03 验证

- AOSP Android 11 ARM64 模拟器（API 30，安全补丁 2021-08-05）完成 APK 覆盖安装和 USB 激活。系统拒绝可信标志后，Settings 与自有 Probe 在独立普通 VirtualDisplay 中接续已有任务；侧栏加号打开选择器，Clock 从冷启动直接升为主卡片。
- 全新 API 30 模拟器通过通知的内联回复首次配对，连接首次尝试成功。App 记录 `method=wireless` 与 `adb_connection_closed=true`。关闭系统无线调试后，从桌面进入工作台，原 Shell 服务仍能在自有显示器内打开 Settings。
- Probe 曾从侧栏升为主卡片，计数按钮收到触控。软键盘显示于主屏，实际点按输入 `abc`，输入法客户端属于 Probe 的自有显示器。侧卡暂停后显示“暂停”和上一帧，换主后恢复活跃。
- Settings 与 Probe 通过拖入组成分屏，并在普通竖屏、整个工作台全屏及旋转横屏后保持两个自有显示器。关闭 Settings 后日志确认任务移回主显示器后台，Probe 保留原 task/display 并扩展到主卡区。
- Home 暂离后从桌面入口恢复时，Probe 和 Clock 继续使用原任务和自有显示器。显式回管理首页时两个任务完成后台交还，自有显示器清零。
- Android 16 模拟器完成两个应用的后台接续、保留稳定画布的主次交换、触控、软键盘实际输入、暂停／恢复与退出交还。其暂停时末帧出现黑块，在基线 `cdfbb82` 的同一模拟器上也可复现。API 30 模拟器本次显示正常末帧。
- `python3 scripts/check-architecture.py`、`:app:testDebugUnitTest`、`:app:assembleDebug`、`:app:lintDebug` 和 `git diff --check` 通过。App 共 448 项单测，零失败。Lint 零错误，46 条警告。

本轮使用 AOSP Android 11 与 Android 16 模拟器。Android 11 厂商真机及 Android 12/13 系统镜像待复验。

## 合入 dev 复验

2026-12-03。在当前开发线移植 Android 11 专项适配，保留本地 REDMI K80 Ultra 后台接续后恢复任务可聚焦状态的修复，以及 Root 和 Shizuku 入口。USB 与无线 ADB 使用 APK 内同一份固定脚本，脚本继续校验 shell UID。旧 USB 启动脚本所需的副本仍由 App 写入。

- Android 11（API 30）：覆盖安装后用新 USB 启动脚本激活，Settings 和 Clock 使用普通虚拟显示器接续。普通模式、切换焦点、横竖全屏分屏、主屏软键盘实际输入 `abc` 和退出后两窗后台交还通过。复现早期 Android 11 兼容包已有的全屏旋转后 Settings 窗格底部留白，退出全屏恢复。完成后加载模拟器开测前快照。
- Android 16（API 36）：覆盖安装与 USB 激活后，Settings 和 Probe 均接续到受信任的稳定画布显示器。设置搜索能显示软键盘，Home 暂离重入后继续显示原有工作台。
- 架构检查、471 项 App 单测、26 项无线协议单测、Debug APK 和 Lint 通过，Lint 0 错误、45 警告。本轮复验使用模拟器，REDMI 修复的真机结果见独立记录。
