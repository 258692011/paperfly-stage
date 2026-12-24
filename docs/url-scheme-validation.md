# 外部手势与 URL Scheme 快捷调用验证（`feat/v2-url-scheme`）

日期：2026-12-24  
基线：`dev-2.0`（2.0.2 / schema 31），无 AIDL 及持久化 schema 变更，零常驻性能开销。

## 1. 功能与安全设计

- **纯 Java 协议解析与白名单校验**（`WorkbenchUriPolicy.java`，纳入 `scripts/check-architecture.py` `pure_java` 白名单）：
  - 统一注册 `paperfly://` 协议，支持：
    - `paperfly://open-current`（别名 `current`）：将物理屏（display 0）当前前台应用带入工作台并置为主窗（自动过滤工作台自身、SystemUI 与发起方手势软件 `referrer`）；
    - `paperfly://fullscreen`（可选 `?state=toggle|on|off`）：工作台内直接切换整个工作台全屏；
    - `paperfly://add-app` / `paperfly://open-app?pkg=<包名>`：弹出应用选择器或按包名打开公开桌面入口；
    - `paperfly://open`、`paperfly://shelf`、`paperfly://menu`、`paperfly://mode`（可选 `?name=stage|parallel|ribbon|opencanvas|onestep|spatial|desktop`）、`paperfly://workspace?id=<组合ID>`、`paperfly://home`。
  - 严格按动作白名单校验参数，拒绝未知参数、重复参数（含 percent-encoded 重复键）、冲突别名（如 `pkg` 与 `package` 同传）、非法包名及非法组合 ID。
- **进程内一次性令牌与路由安全**（`WorkbenchUriDispatch.java`、`WorkbenchUriActivity.java`、`MainActivity.java`、`StageActivity.java`）：
  - 透明无历史入口 `WorkbenchUriActivity` 完成解析与校验后，通过进程内 `WorkbenchUriDispatch` 签发不可预测的一次性限时随机令牌（TTL 15 秒，从首次接收 URL 起算、绝不重置）。
  - 导出的 `MainActivity` 仅接受进程内已签发令牌，彻底阻断外部伪造组件或命令 extra；`OPEN_CURRENT` / `OPEN_APP` 均严格限定仅解析公开 `ACTION_MAIN / CATEGORY_LAUNCHER` 桌面入口。
  - 前台活跃态直接派发到 `StageActivity` 消费，不重启工作台；活跃态切换组合先只读校验存在性再提交并原地 `applyDefinition()`，无效组合 ID 仅提示且保留原工作台；后台暂留态触发 `open-current` 在恢复前预探测物理屏当前应用，超时不回退到 `reconcileStageTasks()` 之后的 MRU 查询以免误选旧应用。
- **入口与一键复制面板**（`UrlSchemePanel.java`）：
  - 在首页「帮助与设置」与工作台「手势与快捷键」提供「外部手势 / URL 调用」入口，列出常用指令、参数示例及已保存应用组合链接，轻点整行即可复制。

## 2. 自动检查与构建

- `python3 scripts/check-architecture.py`（含 `scripts/public_hygiene.py` 公开仓脱敏检查）：**通过**
- `./gradlew :app:testDebugUnitTest`：**通过**（共 **1,511** 项单元测试，0 failures / 0 errors / 0 skipped；新增 `WorkbenchUriPolicyTest` 与 `WorkbenchUriDispatchTest` 覆盖动作解析、参数白名单、重复/冲突键拒绝、一次性令牌防伪造与重建防重放、TTL 过期、`allowDeferredCurrentLookup` 与冷启动组合 TTL）
- `./gradlew :app:assembleDebug`：**通过**
- `./gradlew :app:lintDebug`：**通过**（0 errors）

## 3. 跨模型交叉审阅（`codex / gpt-6.3-astra`，`medium`）

- **第 1 轮审阅（`CHANGES_REQUESTED`）**：指出 1 项 P0（导出的 `MainActivity` 接收外部可伪造的组件 extra）、4 项 P1（无效组合关闭运行中工作台、冷启动 TTL 重置与重建重放、`open-current` 超时后误选 MRU 应用、异步回调缺会话代次保护）与 2 项 P2（参数严格白名单、探测执行器队列与 Activity 弱引用）——**全部 7 项均已采纳并修复**。
- **第 2 轮复审（`CHANGES_REQUESTED`）**：确认第 1 轮 P0 与核心机制已解决，另指出 3 项 P1（`StageActivity` 切组合在取消前先写盘、非 `open-current` 新命令未递增路由代次取消旧探测、冷启动组合链接绕过一次性令牌与 TTL）与 2 项 P2（`WorkbenchUriActivity` 重建守卫、补齐冷启动组合 TTL 回归测试）——**全部 5 项均已采纳并修复**，并重新通过全部本地自动检查。

## 4. 拟真测试

- **验证环境**：只读 Android API 36 平板模拟器（`WorkbenchRegression36`，`2560 × 1800 @ 320 dpi`），全程 0 崩溃 / 0 ANR，证据留存于本机 `.runtime/url-scheme-qa/`（未进 Git）。
- **已验证路径与画面观察**：
  1. **入口与复制**：管理首页「帮助与设置」→「外部手势 / URL 调用」排版清晰，点击指令行成功写入剪贴板并弹出「已复制指令链接」与系统剪贴板预览。
  2. **冷启动 `paperfly://open-current`（短录屏逐帧回看）**：物理屏打开「设置」后调用 `paperfly://open-current`，约 0.5 秒内进入工作台并无缝接续「设置」为主卡，无报错或黑屏。
  3. **前台连续切换 `paperfly://fullscreen`（短录屏逐帧回看）**：工作台前台连续触发进入全屏与退出全屏均准确生效，任务与原位保留。**观察到的问题**：进入与退出全屏的起始瞬间（各约 1 帧 / `< 250 ms`），左侧栏区域短暂透出一帧放大的主应用画面，随后立即收敛至目标全屏/普通态，内容与交互无丢失（源于透明路由 Activity 覆盖导致 `StageActivity` 经 `onPause → onResume` 首帧与全屏/直通镜像切换重叠）。
  4. **新增/直开应用与安全边界**：前台调用 `paperfly://add-app` 正常弹出选择器；`paperfly://open-app?pkg=com.android.deskclock`（未安装）给出清晰提示；`paperfly://open-app?pkg=com.google.android.deskclock` 正常打开时钟为主卡并把设置退到侧栏；`paperfly://workspace?id=nonexistent-id-404` 提示「这个工作台组合已删除」且保留运行中工作台不退出；`paperfly://shelf` 正常呼出暂存架。
  5. **后台暂留态 `paperfly://open-current` 与伪造令牌拦截**：按 Home 暂离后在物理屏打开「日历」，调用 `paperfly://open-current` 成功恢复工作台并将日历带入主卡，原设置与时钟保留在侧栏；向 `MainActivity` 直接传入伪造 `workbench_uri_token` 被静默忽略，现有工作台不受影响。
- **未验证范围**：真机实测（小米/荣耀/OPPO 等厂商 ROM）、真实第三方手势软件联动、软键盘展开态触发全屏切换、以及已保存有效应用组合的冷/热切换，待后续真机补验。
