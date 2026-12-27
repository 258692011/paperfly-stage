<div align="center">

# 纸飞工作台 · PaperFly Stage

<p><strong>简体中文</strong> &nbsp;·&nbsp; <a href="README_EN.md">English</a></p>

**手机、平板和外接显示器上的 Android 多任务工作台**

把网课钉在笔记上方，把网页里的一段话拖进文档，或把几扇窗口移到外接大屏上。

<p>
  <a href="https://github.com/businiaoyo/paperfly-stage/releases/latest">
    <img src="https://img.shields.io/github/v/release/businiaoyo/paperfly-stage?style=flat-square&label=%E6%9C%80%E6%96%B0%E7%89%88%E6%9C%AC&color=1b2029" alt="最新版本" />
  </a>
  <img src="https://img.shields.io/badge/Android-10%2B-3ddc84?style=flat-square&logo=android&logoColor=white" alt="Android 10+" />
  <img src="https://img.shields.io/badge/%E6%97%A0%E9%9C%80_Root-%E6%97%A0%E7%BA%BF_ADB_%2F_Shizuku-4b5563?style=flat-square" alt="无需 Root" />
  <a href="https://github.com/businiaoyo/paperfly-stage/releases/latest">
    <img src="https://img.shields.io/github/downloads/businiaoyo/paperfly-stage/total?style=flat-square&label=%E7%B4%AF%E8%AE%A1%E4%B8%8B%E8%BD%BD&color=2563eb" alt="累计下载" />
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MITNC--1.0-dc2626?style=flat-square" alt="License: MITNC-1.0" />
  </a>
</p>

<p>
  <strong><a href="https://github.com/businiaoyo/paperfly-stage/releases/latest">下载最新 Android 安装包</a></strong>
  &nbsp;·&nbsp;
  <a href="#手机竖屏模式">手机竖屏模式</a>
  &nbsp;·&nbsp;
  <a href="#多任务布局">12 种多任务布局</a>
  &nbsp;·&nbsp;
  <a href="#3-步快速上手">3 步快速上手</a>
  &nbsp;·&nbsp;
  <a href="#兼容性与更新">兼容性</a>
</p>

<br />

<img src="docs/screens/default.webp" alt="纸飞工作台默认界面" width="92%" />

<sub>1.x 布局示例 · 小米平板 7S Pro · 左侧实时卡片栏，右侧全尺寸主应用，底部 Dock 快速切换与添加应用</sub>

</div>

<br />

## 从 1.x / 2.0.3 升级到 2.1.0

**请保留原有应用，直接覆盖安装。** 从 [码云发行版](https://gitee.com/judydragon/paperfly-stage/releases/latest) 或 [GitHub Releases](https://github.com/businiaoyo/paperfly-stage/releases/latest) 下载新版 APK，打开后选「更新」，按提示重新激活。原有的应用组合和设置会自动迁移。后续只维护 2.x。

> [!WARNING]
> 2.0 初期可能不够稳定，部分设备上可能出现闪退、显示或输入异常、激活失败等问题。请先保存手头的工作。若每天依赖工作台办公或上课，建议暂缓升级。1.x 无法读取升级后的配置。早期独立测试包（包名以 `.v2` 结尾）的数据不会自动合并。

## 2.0 的七种工作台模式

打开工作台主菜单，点「切换模式」，就能用不同的方式摆放窗口。

| 模式 | 可以这样用 |
| --- | --- |
| 台前调度 | 轻点侧卡切换主窗，把卡片拖入主区组成分屏。默认布局下，拖动主窗左下角的浅色圆弧可调节应用栏宽度。 |
| 多任务平铺 | 同时操作两到四个应用，拖动分隔条调整大小。 |
| 连排分屏 | 左右滑动浏览一排窗口，横屏时还可以切换为上下连排。 |
| 全景屏 | 把三个应用放在一张大画布上，按需切换视野。 |
| PC 多窗口 | 自由缩放和置顶窗口，在桌面添加快捷方式，把常用应用固定到任务栏。 |
| 无限屏 | 从窗口菜单点「拼装」，框选每个应用里想保留的画面。点「还原窗」恢复完整窗口。 |
| 怀旧服 | 点「钉视频」把网课留在上方，在下方写笔记或查资料。 |

**跨窗拖放**　长按可拖动的文字或图片，拖给支持接收的应用。想分几次收集内容，可以先放进「暂存架」。退出工作台时暂存架会清空。

**外接显示器**　设备支持时，连接显示器后选择「扩展大屏」，就可以用手机或平板当触控板和键盘。可选分辨率和刷新率取决于设备、线材和显示器。

**2.1.0 新增能力**　PC 桌面设置与窗口比例/大小/形态记忆、单应用横向窗口和长按保护、横向胶囊、应用栏精简、无限屏三列重排、分屏定向切换与顶部三点单窗管理、码云/GitHub 双源与每日更新提醒以及应用内文字反馈，详见[操作指南的 2.1.0 新增操作](docs/workspace-guide.md#210-新增操作)。

[查看 2.0 操作指南](docs/workspace-guide.md) · 下方截图沿用 1.x 的布局示例，2.0 的部分控件位置有所调整。

**怀旧服主题**　在怀旧服设置中选择经典胡桃木、一步经典绿或 T1 经典黑。下次进入会沿用上次选的主题，启动时加载哪些应用仍按原设置执行。

**怀旧服手机横屏**　普通模式保留状态栏，画面延伸到摄像头一侧和屏幕底边。使用手势导航时自动收起底部提示条，系统导航手势仍可用。三键导航仍保留按钮空间。

## 平板工作台

默认侧栏方便随时预览后台应用动态；横屏写作、阅读或追剧时，可将侧栏收紧为**紧凑**或**仅图标**，把更多宽度释放给主应用。

<table>
  <tr>
    <td align="center" width="50%">
      <a href="docs/screens/compact.webp"><img src="docs/screens/compact.webp" alt="紧凑侧栏" /></a><br />
      <sub><strong>紧凑侧栏</strong> · 缩小预览宽度，释放主区空间</sub>
    </td>
    <td align="center" width="50%">
      <a href="docs/screens/icons.webp"><img src="docs/screens/icons.webp" alt="仅图标侧栏" /></a><br />
      <sub><strong>仅图标侧栏</strong> · 仅保留快捷图标入口，视野最大化</sub>
    </td>
  </tr>
</table>

Dock 可按需隐藏或自动收起，所有常用开关（「侧栏保持活跃」「工作台全屏」「多任务」「多指手势」）均全局持久化记忆。关闭「侧栏保持活跃」后，侧卡会暂停后台活动并保留最后一帧画面，再次点按瞬间恢复。

<div align="center">
  <a href="docs/screens/hide-dock.webp"><img src="docs/screens/hide-dock.webp" alt="隐藏 Dock" width="90%" /></a><br />
  <sub>隐藏 Dock 后的沉浸主区体验</sub>
</div>

---

## 手机竖屏模式

在手机竖屏等窄屏场景下，工作台默认自动启用**顶部横向卡片栏**，彻底告别左右挤压：

- **全宽 1:1 主视野**：主应用占满屏幕宽度，隐藏 Dock 后纵向直达底部，几乎零多余留白。
- **直觉单手手势**：顶部卡片栏左右滑动切换、**轻点无感换主**、**向下拖入主区直接上下分屏**、**向上滑出移除卡片**；主卡顶缘正中提供紧凑的 `···` 菜单胶囊。
- **手动切换位置**　进入台前调度，在工作台主菜单的「应用栏 → 方向」里选择顶部、底部、左侧或右侧。

<div align="center">
<table>
  <tr>
    <td align="center" width="50%">
      <a href="docs/screens/phone-top-rail-full.webp"><img src="docs/screens/phone-top-rail-full.webp" alt="手机竖屏隐藏 Dock 满屏形态" width="300" /></a><br />
      <sub><strong>隐藏 Dock · 纵向满屏</strong></sub>
    </td>
    <td align="center" width="50%">
      <a href="docs/screens/phone-top-rail-dock.webp"><img src="docs/screens/phone-top-rail-dock.webp" alt="手机竖屏带 Dock 完整形态" width="300" /></a><br />
      <sub><strong>带 Dock · 多卡实时预览</strong></sub>
    </td>
  </tr>
</table>
</div>

---

## 在主区同时用几个应用

- **拖拽即分屏**：把侧卡或顶部卡片直接拖进主区即可合成分屏，拖动中间分隔条实时重分配宽度；切换其他应用时，整组分屏会一起退回卡片栏。
- **自由窗口**：切换到自由布局后，可像桌面系统一样分别移动、缩放与层叠多个应用窗口。
- **锁竖屏应用无黑边适配**：横屏下自动以 `9:16` / `3:4` 圆角竖窗居中呈现；长按 Dock 应用图标可随时调节四档窗口比例与三档内容大小。
- **跨应用跳转自动归位**：在一个应用里点击链接拉起工作台中的另一张卡片时，目标任务会自动归位并切为主窗口，原应用优雅退回侧栏。

<table>
  <tr>
    <td align="center" width="50%">
      <a href="docs/screens/split.webp"><img src="docs/screens/split.webp" alt="并排分屏" /></a><br />
      <sub><strong>并排分屏</strong> · 拖入主区即合为一组</sub>
    </td>
    <td align="center" width="50%">
      <a href="docs/screens/split-resized.webp"><img src="docs/screens/split-resized.webp" alt="拖动后重新分配宽度" /></a><br />
      <sub><strong>实时调比例</strong> · 拖动分隔条画面即时跟随</sub>
    </td>
  </tr>
</table>

<div align="center">
  <a href="docs/screens/freeform.webp"><img src="docs/screens/freeform.webp" alt="自由窗口布局" width="90%" /></a><br />
  <sub>自由窗口模式 · 多个应用独立移动与缩放</sub>
</div>

---

## 多任务布局

在工作台菜单中选择「切换模式 → 多任务平铺」。用布局按钮切换两窗、三窗或四窗的 **12 种网格布局**。

<table>
  <tr>
    <td align="center" width="33%"><a href="docs/screens/two-columns.webp"><img src="docs/screens/two-columns.webp" alt="左右双分" /></a><br /><sub>左右双分</sub></td>
    <td align="center" width="33%"><a href="docs/screens/three-left.webp"><img src="docs/screens/three-left.webp" alt="左一右二" /></a><br /><sub>左一右二</sub></td>
    <td align="center" width="33%"><a href="docs/screens/four-grid.webp"><img src="docs/screens/four-grid.webp" alt="四宫格" /></a><br /><sub>四宫格</sub></td>
  </tr>
</table>

<details>
<summary><strong>展开查看全部 12 种多任务布局预览</strong>（点击图片可放大）</summary>

<br />

| 左右双分 | 上下双分 |
| :---: | :---: |
| [![左右双分](docs/screens/two-columns.webp)](docs/screens/two-columns.webp) | [![上下双分](docs/screens/two-rows.webp)](docs/screens/two-rows.webp) |

| 左一右二 | 左二右一 | 三列并排 |
| :---: | :---: | :---: |
| [![左一右二](docs/screens/three-left.webp)](docs/screens/three-left.webp) | [![左二右一](docs/screens/three-right.webp)](docs/screens/three-right.webp) | [![三列并排](docs/screens/three-columns.webp)](docs/screens/three-columns.webp) |

| 上一下二 | 上二下一 | 四宫格 |
| :---: | :---: | :---: |
| [![上一下二](docs/screens/three-top.webp)](docs/screens/three-top.webp) | [![上二下一](docs/screens/three-bottom.webp)](docs/screens/three-bottom.webp) | [![四宫格](docs/screens/four-grid.webp)](docs/screens/four-grid.webp) |

| 上三下一 | 上一下三 | 左一右三 | 左三右一 |
| :---: | :---: | :---: | :---: |
| [![上三下一](docs/screens/four-top-three.webp)](docs/screens/four-top-three.webp) | [![上一下三](docs/screens/four-bottom-three.webp)](docs/screens/four-bottom-three.webp) | [![左一右三](docs/screens/four-right-three.webp)](docs/screens/four-right-three.webp) | [![左三右一](docs/screens/four-left-three.webp)](docs/screens/four-left-three.webp) |

</details>

---

## 应用组合与桌面快捷方式

把经常配合使用的应用（例如视频 + 笔记 + 聊天）保存为组合。下次在启动页点一下就能同时拉起整套工作区，还可以把常用组合固定到系统桌面快捷方式。

<div align="center">
  <a href="docs/screens/combinations.webp"><img src="docs/screens/combinations.webp" alt="应用组合与启动页" width="90%" /></a><br />
  <sub>启动页直接展示上次工作台与已保存的应用组合</sub>
</div>

---

## 3 步快速上手

1. 在 [码云发行版](https://gitee.com/judydragon/paperfly-stage/releases/latest) 的附件或 [GitHub Releases](https://github.com/businiaoyo/paperfly-stage/releases/latest) 的 Assets 中，选择 `OpenWorkbench-*-public-debug.apk`。2.1.0 的文件名是 `OpenWorkbench-2.1.0-public-debug.apk`。
2. **Android 11 及以上**可在激活页点「开始首次配对」，进入「开发者选项 → 无线调试 → 使用配对码配对设备」，在配对通知中输入 6 位配对码。**Android 10** 请使用 USB 或 Shizuku。
3. 连接成功后，添加应用或打开已保存的组合。更新应用、重启设备后，按提示重新激活。

**找不到 APK 或提示解析失败**

- 下载页的 Source code（ZIP、tar.gz）是源码，不能直接安装。若下载页返回 404、文件不完整或下载到网页，请从上方另一个发布页重新下载。不要把压缩包直接改名为 APK。
- 需要 Android 10 及以上的 Android 应用环境。无法运行 Android 应用的系统不能直接安装。更新时请保留原应用，避免丢失本地组合。签名冲突时先核对安装来源和包名，别急着卸载。

**无线配对不方便分屏**

保持系统配对码弹窗打开，下拉通知栏，直接回复工作台的配对通知。若发现不了端口，输入弹窗内的配对端口、一个空格和六位配对码。无线调试主页显示的是连接端口。部分系统没有无线调试入口，可用下面的 USB 方式。成功激活后一般可以断开 Wi-Fi，重启、更新或服务被系统终止后再连接。

**其他激活方式**　电脑安装 ADB 后，可运行 [macOS 脚本](scripts/activate-usb.command)。Windows 请把 [启动脚本](scripts/activate-usb.bat) 和 [PowerShell 脚本](scripts/activate-usb.ps1) 放在同一目录。主用户也可以用 ADB 启动的 Shizuku 13+ 激活。已有 Root 管理器的 Android 14 及以上设备还可在主用户下选择 Root 激活。

Windows 也可以在解压后的 `platform-tools` 文件夹内打开 PowerShell，使用激活页的「复制 Windows PowerShell 命令」。命令以 `.\adb.exe` 开头。请只连接要激活的设备，并在设备上核对调试授权。

小米或 Redmi 设备上若能显示但无法触摸，请检查「USB 调试（安全设置）」。荣耀或华为设备可检查「仅充电模式下允许 ADB 调试」。

## 兼容性与更新

不同系统和应用对输入法、旋转和窗口尺寸的支持有差异，受保护的画面可能无法显示。支持应用内更新的版本可以在「帮助与设置 → 软件更新」查新。[反馈问题](https://github.com/businiaoyo/paperfly-stage/issues/new/choose)时请附上设备型号、系统版本、工作台模式和复现步骤。

支持每日提醒的官方版可在「帮助与设置 → 软件更新」关闭自动检查。自动查新通过 Cloudflare 获取公开版本信息，失败时直连更新源。项目仅查看汇总请求量，不为统计生成设备标识、保存 IP 或另发统计请求。详见[自动查新与隐私](docs/github-update.md#自动查新与隐私)。

## 从源码构建与项目结构

正式版从 `main` 打标签，日常开发在 `dev` 集成。参阅[架构设计](docs/architecture.md)、[开发约定](AGENTS.md)和[更新说明](docs/github-update.md)。

准备 **JDK 17** 与 **Android SDK Platform 34**，将 `ANDROID_HOME` 指向 SDK 目录，在项目根目录执行：

```sh
python3 scripts/check-architecture.py
./gradlew :app:testDebugUnitTest :wireless-adb:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

构建产物位于 `app/build/outputs/apk/debug/app-debug.apk`。

| 核心入口 | 职责说明 |
| --- | --- |
| [`model`](app/src/main/java/cn/paperfly/workbench/model) · [`data`](app/src/main/java/cn/paperfly/workbench/data) | 纯 Java 配置模型、稳定身份、草稿与保存组合的持久化及 schema 迁移 |
| [`StageLayout.java`](app/src/main/java/cn/paperfly/workbench/StageLayout.java) · [`CardSession.java`](app/src/main/java/cn/paperfly/workbench/CardSession.java) | 工作台几何规则（侧栏 / 手机顶部栏 / 分屏）、卡片归属、焦点与合并拆分 |
| [`WorkbenchService.java`](app/src/main/java/cn/paperfly/workbench/WorkbenchService.java) | 自有虚拟显示器生命周期管理、任务归属校验与有序输入投递 |
| [`third_party/libadb-android-bc`](third_party/libadb-android-bc/UPSTREAM.md) | 本机无线 ADB 配对、连接与协议单测（含上游版本与许可说明） |

---

## 许可协议

本项目自有源码与文档采用 **[MIT + NO CLAUDE License (MITNC-1.0)](LICENSE)**（`SPDX-License-Identifier: LicenseRef-MITNC-1.0`），属于 Source-Available 协议（非 OSI 开源定义）。除协议中定义的 Excluded Party（Anthropic 及其关联实体与自动化系统）外，其他个人与组织可按 MIT 条款自由使用、修改、分发与商用。

`third_party/` 与 `app/src/main/assets/` 中的第三方开源组件继续保留并遵循其各自的原始开源许可协议（如 Apache-2.0、BSD-3-Clause、MIT）。
