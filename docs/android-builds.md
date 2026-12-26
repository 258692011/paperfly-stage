# Android 工作台版本对照

2026-11-24。日常讨论中的「普通版」指沿用实时侧卡、点卡换主和分屏的工作台。「NAS 发布版」指 App 内软件更新的 `stable` 渠道所提供的包。

| 版本 | Android 包名 | 功能与来源 |
| --- | --- | --- |
| 普通版 `0.18.0-test.22 / 70` | `cn.paperfly.workbench` | 荣耀 WIN 小平板本轮对照前的版本。支持原有侧卡、分屏和整个工作台全屏。 历史验证 |
| 普通版 `0.18.0-test.42 / 90`，11 月 23 日构建 | `cn.paperfly.workbench` | 多任务实验从这一阶段的普通版分出。11 月 23 日的修正让全屏换卡先完成动画，再适配最终主卡的画布。 全屏换卡修正 |
| 普通版 `0.18.0-test.44 / 92` | `cn.paperfly.workbench` | 普通版入口修正。自动恢复和跳转时显示「正在进入工作台」，随后接到原应用加载卡片。 荣耀 WIN 入口复验 |
| 普通版 `0.18.0-test.44 / 92`，顶部控制条构建 | `cn.paperfly.workbench` | 保留入口修正并加入返回、置灰的模式切换位和菜单。初版 APK 哈希为 `510eeae8…`，小圆角构建为 `087a5bf0…`，小圆角玻璃构建为 `cf2f9a15…`。荣耀 WIN 小平板已安装并激活小圆角玻璃构建。 顶部控制条实测 |
| 普通版 `0.18.0-test.44 / 92`，Dock 真机复验构建 | `cn.paperfly.workbench` | Dock 轻菜单、文件夹、居中选择器和首格点选修复，schema 10。最终 APK 哈希 `05bc9eb8…f5942`，已安装在小米平板 7。 Dock 真机复验 |
| 多任务实验 `0.18.0-test.43 / 91` | `cn.paperfly.workbench` | 荣耀 MagicPad3 Pro 13.3 实验包。开启后直接操作侧卡中的应用，点独立顶栏才换主，可拖动调节侧栏和主区宽度。分支 `codex/multitasking-rail-experiment` 的 `docs/multitasking-rail-validation.md` 保存验证记录。 |
| 横排测试 `0.18.0-playerpreview.5 / 95` | `cn.paperfly.workbench.playerpreview` | 独立 App，使用自己的配置和激活入口。播放器进入全屏时将侧卡与加号移到上方，退出后恢复原侧栏。工作树「开放工作台-横排测试」内的 `docs/player-fullscreen-preview-validation.md` 保存验证记录。 |
| NAS 发布版 `0.17.1 / 51` | `cn.paperfly.workbench` | 11 月 15 日发布，仍是 11 月 24 日核对时 `stable` 渠道提供的版本。已有实时侧卡和分屏，使用配置 schema 8。 发布记录 |

普通版和多任务实验包共用包名，安装时占用同一个 App 位置。横排测试可以并装。设备已有较新配置时，切换到旧包前应核对配置格式和恢复路径。 [实机操作与现场保全](agent-handoff.md#7-实机操作与现场保全)

## 如何确认是同一个 APK

记录版本名、`versionCode`、包名和 APK 的 SHA-256。`0.18.0-test.42 / 90` 至少有 11 月 18 日联想输入法验证包和 11 月 23 日普通版构建。11 月 18 日包的 SHA-256 是 `71644179c29e1ed1b46e87b18ae74be709abd0a1aaa6a559341465238150905c`。做全屏切换对照时，以对应验证记录中的构建和指纹为准。 联想验证 · [发布流程](software-update-publishing.md)

11 月 23 日普通版 APK 归档在 `dist/ordinary-android-20261123/open-workbench-0.18.0-test.42-20261123-ff457d65.apk`，SHA-256 为 `ff457d6576ec703ee13cdb479f33a69477723fbdb7e4ceeeee8962996c6ac204`。同目录保留校验文件。

11 月 24 日，荣耀 WIN 小平板已用该 APK 从 `test.22` 覆盖升级并完成播放与换卡复验。 小平板实测记录
