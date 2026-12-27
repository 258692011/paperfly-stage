# 码云与 GitHub 应用内更新

2.0.3（145）沿用 1.x 的包名 `cn.paperfly.workbench` 和签名，可直接覆盖 1.0.0（110）至 1.4.19（144）。后续只维护 2.x，正式发布使用原仓库的 GitHub Latest。支持 GitHub 更新的旧版可在应用内更新，也可手动下载 APK 覆盖安装。不要先卸载。

更新说明须提示大版本初期的稳定性风险。首次打开会迁移组合与设置，按提示重新激活。1.x 无法读取升级后的配置。早期独立测试包 `cn.paperfly.workbench.v2` 的数据不在本次迁移范围内。自建更新中心沿用 `open-workbench / stable`。

进入「管理首页 → 帮助与设置 → 软件更新」即可查新。已发布的 2.0.3 及之前版本仍使用 GitHub。装有双源功能的公开版每次进入默认选择「自动」，也可在本页单独选择码云或 GitHub。选择后立即查新，只在本次页面内有效。私有 NAS 构建只连接配置的更新中心。

自动模式按顺序检查码云、GitHub 的正式版，取版本号较高的可用更新。单个源不可用时显示另一个源的检查结果。若两边提供相同的新版本，大小和 SHA-256 必须一致，优先从码云下载。下载出现网络故障时会从另一个源重新下载一次，版本、文件大小和摘要保持不变。手选更新源时不切换。退出页面会取消操作。也可以点对应的发布页按钮自行下载。

码云从指定仓库的 Latest 和发行版附件列表读取文件名、地址和大小，从同步工作流写入发行说明末尾的 APK SHA-256 段读取摘要。仅允许项目的 HTTPS 附件地址和对应的 foruda.gitee.com 下载路径，最多两次跳转。GitHub 使用附件 digest 和 size，允许一次跳转至其 Release CDN。公开查询不需要令牌。安装前重新验证大小、摘要、包名、版本、最低 Android 版本和签名，只有系统安装器可执行安装。

## 发布格式

1. 提升 `app/build.gradle` 的 `versionName` 和 `versionCode`，保持 1.x 的签名和包名。核对实际 APK 的版本码高于已发布版本。
2. 在 `businiaoyo/paperfly-stage` 创建正式 Release，标签和 `versionName` 对应，例如 `v2.0.3`。
3. 上传通用 APK，文件名遵循 `OpenWorkbench-2.0.3-public-debug.apk` 格式，并填写更新说明。GitHub Releases API 必须能从附件返回 `sha256:` 摘要。
4. 发布后从 1.4.19 公开版检查更新、下载并确认系统安装，复核签名、版本、原有组合和重新激活。另用 1.0.0 验证手动覆盖安装，并确认新版本不会重复提示更新。

应用按正式版标签数值比较版本，并在安装前对 APK 内的 `versionCode` 再做递增校验。草稿、预发布及较旧版本不进入安装流程。

## 验证记录

2026-12-03，Android 16 / API 36 模拟器。公开版 1.0.0 显示「已是最新版本」。把同一更新实现打包为测试版 0.99.0 / 109 后，应用从 GitHub 正式发布发现 1.0.0，下载并验证 APK，经系统授权与安装确认后升级到 110。已安装 APK 的 SHA-256 与 GitHub Release 摘要一致，主页面可重新打开。

公开版架构检查、Debug 构建、470 项单测和 Lint 通过。本次未逐台验证厂商安装器。

## 码云正式版同步

GitHub 发布正式版后，工作流 [Mirror Android release to Gitee](https://github.com/businiaoyo/paperfly-stage/actions/workflows/gitee-release.yml) 将 GitHub Latest 的源码快照、发行说明和原始 APK 同步到[码云发行版](https://gitee.com/judydragon/paperfly-stage/releases/latest)。请先在草稿中上传完整附件，再发布为最新正式版。单独推送代码、标签或发布预览版不会触发。应用内双源查新依赖这两处公开发行信息。

工作流只处理主分支已有的正式标签，保留码云独立提交历史。镜像补充中英文下载入口，通过公开仓检查后才推送。上传附件后会匿名回下载，核对大小和 SHA-256，验证通过后才将新建的码云预览版转为正式版。已存在的同名标签或附件如果内容不符会停止，不能强推或覆盖。

手动补发时，从上述工作流选择 Run workflow 和 main。它只处理当前 GitHub Latest。若发布工具使用 GitHub Actions 自带的 GITHUB_TOKEN 创建发行版，请在发布后手动运行该工作流。可在有 GitHub CLI 的完整检出中运行 `python3 scripts/gitee_release.py` 进行只读试跑。

发布凭据由 GitHub 的 `gitee-release` 环境密钥 `GITEE_TOKEN` 提供。环境只允许 main 分支和 v*.*.* 标签。轮换时在码云创建只对 judydragon/paperfly-stage 生效的仓库级令牌，勾选 projects，保留平台必选项。不得把令牌写入代码、命令行参数或日志。
