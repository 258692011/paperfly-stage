# Android 10（API 29）Shizuku 激活修复验证

日期：2026-12-24
分支：`fix/v2-android10-shizuku`（基于 `dev-2.0` `b077861`）
构建产物：`app/build/outputs/apk/debug/app-debug.apk`（SHA-256 `8c9b7cb20ce4328bb20720783c8fe5170b3db754dd7b35a2d0de624d7be55d02`）

## 问题与改动

- **根因**：`ShizukuAccess.supported` 沿用了旧 `minSdk 30` 时的门槛（`uid == 2000 && androidSdk >= 30`），导致 Android 10（API 29）设备通过电脑 ADB 启动 Shizuku 13+ 后仍被判定为 `State.UNSUPPORTED`（提示“当前服务不受支持”）。
- **代码修正**：
  - `app/src/main/java/cn/paperfly/workbench/activation/ShizukuAccess.java`：将 ADB shell（`uid == 2000`）下限放开至 API 29（`androidSdk >= 29`）；主用户、Shizuku 13+、Root（`uid == 0`）和 Sui 均维持原有约束（Root/Sui 仍严格要求 API 34+）。
  - `app/src/main/java/cn/paperfly/workbench/activation/WirelessActivationActivity.java` 与 `app/src/main/res/values/activation.xml`：新增 Android 10（`!wirelessPairingSupported`）下两类不支持状态的专属文案，移除“无线调试”误导，改为引导检查 Shizuku 13+ / 电脑 ADB 启动或使用电脑 USB 脚本激活；Android 11+ 文案与行为不变。
  - `app/src/test/java/cn/paperfly/workbench/activation/ShizukuAccessTest.java`：覆盖 API 29（UID 2000 通过、Shizuku 12 拒绝、API 28 拒绝、UID 0 拒绝）边界。

## 自动检查

- `python3 scripts/check-architecture.py`：通过（含纯 Java 架构边界与公开仓库卫生检查）。
- `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug`：通过（App 160 套件 / 1499 项单测 0 失败 0 跳过；Debug APK 构建成功；Lint 0 错误）。

## 跨模型交叉审阅

- 审阅模型：`codex` / `gpt-6.3-astra`（`reasoningEffort: medium`），只读审阅。
- 结论：**PASS**，未发现实质性问题（P0 / P1 / P2 均无）。

## 拟真测试

- **设备与环境**：AOSP Android 10（API 29）ARM64 平板模拟器 `WorkbenchCompat29`（2560×1800 @ 320 dpi），安装官方 Shizuku 13.6.0 并通过 ADB shell（`uid=2000`）启动 `shizuku_server`；过程截图保存在本机 `.runtime/android10-shizuku-validation/`（不入库）。
- **操作路径与观察结果**：
  1. 正常打开首页，点击「连接并开始使用」进入激活页：Shizuku 卡片正常显示「请在授权弹窗中允许纸飞工作台2.0连接。」与「授权并激活」按钮，不再误报“当前服务不受支持”；Android 10 说明卡片布局清晰，无文字裁切。
  2. 点击「授权并激活」，Shizuku 弹出系统授权框；点击「Allow all the time」后，`cn.paperfly.workbench.v2:shizuku_workbench`（`uid=2000`）附着成功（`wireless_activation.xml` 记录 `method=shizuku`、`service_uid=2000`），并自动进入 `StageActivity` 展示应用选择器。
  3. 点选 `Settings` 后自动创建自有虚拟屏 `Display #1`（`2160×1484 @ 320 dpi`，`owner com.android.shell (uid 2000)`）并显示实时画面；点按 `Network & internet` 触控注入正常跳转进入子页面。
  4. 点按左上角返回按钮回到首页：`Display #1` 释放归零，首页顶部状态胶囊更新为「已连接」；点击状态胶囊进入激活页可见「连接已就绪 / 激活方式：Shizuku」及「断开连接」按钮。
  5. 强杀应用（`am force-stop`）后，`shizuku_workbench` UserService 进程随之干净退出；重新从入口打开应用，静默自动重连 Shizuku 并直接恢复 `StageActivity` 与 `Settings`（`Network & internet`）窗口，全程无崩溃或闪烁卡死。
- **未验证范围**：
  - 静态逐步截屏未覆盖高速连续帧动画细节；
  - 真实厂商 Android 10 / 早期鸿蒙 2.0 实机上的 Shizuku 兼容及厂商后台保活行为尚待实机反馈；
  - Android 10 下 Root 启动 Shizuku、Shizuku < 13 或非主用户的 `UNSUPPORTED` 降级文案分支仅完成代码与单测核验，未在模拟器切换至 Root / 旧版 Shizuku 实测。
