# 开放工作台 · 鸿蒙启动原型

0.1.0 和 0.2.0 是应用启动原型。点选后，系统把目标应用带到前台，工作台卡片没有接管目标的画面或输入。现有 Android 工作台的移植验收要求应用留在卡片内持续渲染，直接响应触控和键盘，主次交换保留原任务和渲染目标，并能让同一张卡片的多个成员一起显示和操作。 [Android 窗口架构](../docs/architecture.md#卡片与真实窗口)

HarmonyOS 7 的 `EmbeddedComponent` 承载目标应用专门提供的 `EmbeddedUIExtensionAbility`。跨应用承载还要求企业权限和目标应用明确授权，华为文档将该企业权限的支持设备列为 PC/2in1。虚拟屏 API 需要 `ACCESS_VIRTUAL_SCREEN` 授权，常规窗口触控注入 API 仅限本进程。MatePad 上的普通调试包缺少承载任意第三方窗口和转发输入所需的能力。 [嵌入式组件](https://developer.huawei.com/consumer/cn/doc/harmonyos-references/ts-container-embedded-component/) · [企业权限](https://developer.huawei.com/consumer/cn/doc/harmonyos-guides/permissions-for-enterprise-apps/#ohospermissionsupport_cross_app_embed_for_oa) · [虚拟屏](https://developer.huawei.com/consumer/cn/doc/harmonyos-references/js-apis-display) · [触控注入](https://developer.huawei.com/consumer/cn/doc/harmonyos-references/capi-oh-window-h/)

原型使用 ArkTS、ArkUI 和 Stage 模型。`entry/` 是手机与平板的应用模块，包名为 `cn.paperfly.workbench.harmony`。构建目标是 HarmonyOS 6.1.1（API 24），配置的最低版本为 HarmonyOS 5.0.0（API 12）。

## 使用

- 点侧栏末尾的加号，在选择面板按名称搜索并点选应用。面板关闭，所选应用的入口移到主卡，系统将目标应用带到前台。主卡的「打开」可再次发起跳转，侧卡点按后与主卡交换入口。
- 首页可新建、编辑、删除应用组合。组合编辑可选多个应用，调整顺序和默认主卡，保存时保持当前工作台。首页的「进入组合」载入整组入口。工作台菜单也可把当前配置另存为组合。
- 工作台菜单可调整默认、紧凑、仅图标三档侧栏，选择背景色和切换全屏。冷启动恢复非空草稿，显式返回首页后可继续编辑组合。

选择面板展示已适配的应用。华为系统应用通过包名限定的主页请求启动，第三方应用只在系统找到匹配入口时出现，由鸿蒙决定是否展示跳转确认。普通应用获取设备完整安装目录受权限限制，鸿蒙的通用应用选择页要求屏幕时间管理用途的专门权限。 [包信息查询](https://developer.huawei.com/consumer/cn/doc/harmonyos-faqs/faqs-ability-162/) · [系统应用选择页](https://developer.huawei.com/consumer/cn/doc/HarmonyOS-references/screentimeguard-app-picker/)

## 开发边界

`model/` 定义工作台、卡片及入口的稳定身份，卡片支持多个入口成员。新增应用以独立卡片加入，原生应用按包名去重，历史链接按链接去重。`data/` 维护鸿蒙独立 schema 2、当前草稿及保存组合的隔离和异步串行写入。schema 1 中的链接与卡片结构继续可用，首次保存实际改动时原子升级。配置保存在应用沙箱，读取损坏或未来版本时保留原文件。

`platform/AppCatalog` 维护包名、支持的系统入口与可用性检测，`WorkbenchPlatform` 负责通过系统启动应用和调整工作台自身窗口。`pages/` 编排导航和保存时机，`ui/` 管理选择器、组合编辑和主题。

## 构建

在 macOS 上从本目录运行 `./build.sh`。脚本会在纯英文路径下构建，再将 HAP 复制回本目录。DevEco Studio 装在其他位置时，将 `DEVECO_APP` 指向应用包的 `Contents` 目录。

Hvigor 要求项目的完整路径不含中文。用 IDE 调试时，将本目录复制到纯英文路径，再用 DevEco Studio 6.1.1 打开。纯英文路径下也可直接运行下列命令。

```sh
DEVECO_APP=/Applications/DevEco-Studio.app/Contents
export DEVECO_SDK_HOME="$DEVECO_APP/sdk"
export NODE_HOME="$DEVECO_APP/tools/node"
export JAVA_HOME="$DEVECO_APP/jbr/Contents/Home"
export PATH="$NODE_HOME/bin:$DEVECO_APP/tools/ohpm/bin:$PATH"
"$DEVECO_APP/tools/hvigor/bin/hvigorw" assembleHap --mode module \
  -p product=default -p module=entry@default -p buildMode=debug --no-daemon
```

默认输出 `entry/build/default/outputs/default/entry-default-unsigned.hap`。连接目标真机后，在 DevEco Studio 的 **Project Structure → Signing Configs** 配置调试签名，再通过 **Run** 构建、签名和安装。签名材料与本机签名配置留在开发机。 [华为调试签名文档](https://developer.huawei.com/consumer/cn/doc/harmonyos-guides/ide-signing-auto/)

## 启动原型验证

2026-11-24，0.2.0 已签名覆盖安装到 MatePad Mini。在横屏验证侧栏加号弹出搜索面板、取消无副作用、点选计算器或哔哩哔哩后升为主卡并实际进入目标应用。通过同一普通应用入口核对华为浏览器、备忘录、日历、微信、淘宝和闲鱼的启动。部分第三方应用会显示鸿蒙的跳转确认。

实测组合多选两项后生成两张独立卡片，保存时当前草稿及其顺序保持。普通和全屏模式均可打开或关闭选择器，换卡后的顺序、卡片 ID 和保存组合在冷启动后恢复。鸿蒙 10 项配置与迁移测试，以及 Android 架构检查、384 项单测、Debug 构建和 Lint 通过，Lint 0 错误、40 条警告。本轮在这台平板上验证横屏路径。

2026-11-22 使用本机 DevEco SDK 6.1.1 完成 ArkTS 编译及 HAP 打包，并检查包内的手机和平板目标及桌面入口。用 Node.js 22.15 及以上版本执行 `node --test tests/workspace.test.mjs`，本轮 7 项通过，覆盖稳定身份、主次交换、多入口卡片保存、保存组合隔离、排队写入、写入失败重试和损坏文件保留。仓库的 Android 架构检查、370 项单测、Debug 构建及 Lint 通过，Lint 保留既有 44 条警告。

2026-11-24，0.1.0 已在华为 MatePad Mini（MLR-AL10、HarmonyOS 7.0.0.111、API 26）完成调试签名、首次安装、启动和同版本覆盖安装。DevEco 生成签名后，构建使用本机工程副本中的 `app.products[].signingConfig` 关联签名配置。

在 2560 × 1600 横屏上验证了侧栏三档、末尾加号、换卡、进入和退出全屏。全屏主卡的外侧贴齐屏幕，主卡和侧栏之间保持 8 vp，普通模式两侧仍留边。修正后以实际截屏的右侧像素复核。

使用两条测试链接新建组合，保存时当前工作台保持为空。启用组合、换卡并添加第三条链接后，系统浏览器进入前台。回到工作台并强停重启后，主卡、侧栏顺序和样式恢复，已保存组合仍保留原顺序。覆盖安装前后的配置逐字节一致。测试结束后清理测试链接和组合，应用保留在平板上。

0.1.0 当时的验收范围为横屏与 HTTPS 浏览器跳转。该轮鸿蒙 7 项单测及 Android 架构、384 项单测、Debug 构建和 Lint 通过，Lint 0 错误、40 条警告。
