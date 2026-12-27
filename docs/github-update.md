# 码云与 GitHub 应用内更新

2.0.3（145）沿用 1.x 的包名 `cn.paperfly.workbench` 和签名，可直接覆盖 1.0.0（110）至 1.4.19（144）。后续只维护 2.x，正式发布使用原仓库的 GitHub Latest。支持 GitHub 更新的旧版可在应用内更新，也可手动下载 APK 覆盖安装。不要先卸载。

更新说明须提示大版本初期的稳定性风险。首次打开会迁移组合与设置，按提示重新激活。1.x 无法读取升级后的配置。早期独立测试包 `cn.paperfly.workbench.v2` 的数据不在本次迁移范围内。自建更新中心沿用 `open-workbench / stable`。

进入「管理首页 → 帮助与设置 → 软件更新」即可查新。已发布的 2.0.3 及之前版本仍使用 GitHub。装有双源功能的公开版每次进入默认选择「自动」，也可在本页单独选择码云或 GitHub。选择后立即查新，只在本次页面内有效。私有 NAS 构建只连接配置的更新中心。

软件更新页面的「自动」模式按顺序检查码云、GitHub 的正式版，取版本号较高的可用更新。单个源不可用时显示另一个源的检查结果。若两边提供相同的新版本，大小和 SHA-256 必须一致，优先从码云下载。下载出现网络故障时会从另一个源重新下载一次，版本、文件大小和摘要保持不变。手选更新源时不切换。退出页面会取消操作。也可以点对应的发布页按钮自行下载。

码云从指定仓库的 Latest 和发行版附件列表读取文件名、地址和大小，从同步工作流写入发行说明末尾的 APK SHA-256 段读取摘要。仅允许项目的 HTTPS 附件地址和对应的 foruda.gitee.com 下载路径，最多两次跳转。GitHub 使用附件 digest 和 size，允许一次跳转至其 Release CDN。公开查询不需要令牌。安装前重新验证大小、摘要、包名、版本、最低 Android 版本和签名，只有系统安装器可执行安装。

## 本机官方打包

使用项目的 [本地打包脚本](../scripts/build_official.py)。它通过 Git 公共目录定位主工作区，关联的工作区共用主工作区下的三项本地配置。独立克隆要单独配置。在可信源码上运行。脚本不加载反馈后台密钥、Wrangler 令牌或 GitHub 发布令牌。

- `.local/feedback/origin` 只放反馈 HTTPS 源站，例如 `https://feedback.example.org`。地址在 APK 中可见。正式环境建议保持域名稳定，换域名会影响历史反馈查询。
- `.local/updates/origin` 只放自动查新 Worker 的独立 HTTPS 源站，例如 `https://updates.example.org`。不含路径、查询参数或令牌。地址随正式 APK 公开，部署见[查新服务](../updates/README.md)。
- `.local/official-build.json` 保存本机工具位置与受信任的历史签名证书指纹。必填字段 `java_home` 和 `android_home` 分别指向本机 JDK 17 与 Android SDK 的绝对路径，`build_tools` 填已安装的版本号，另需安装 cmdline-tools/latest。`signer_sha256` 是受信任正式 APK 上 `apksigner verify --print-certs` 报告的签名证书 SHA-256，填 64 位十六进制字符串，不能用 APK 文件的摘要代替。
- 换电脑时从安全备份恢复原签名密钥和上述配置，更新工具路径。签名密钥仍由 Android 构建工具管理。不要把私钥放入 JSON 或传给 Git。部署和管理反馈服务的凭据单独保管。新机器先做预检，不能拿新生成的证书重新设定信任基准。

在当前工作区根目录运行以下命令。三种操作均不上传、不打标签、不修改版本。

| 命令 | 用途 |
| --- | --- |
| `python3 scripts/build_official.py check` | 校验本机配置与工具，比较 Gradle 的实际 debug 签名证书和历史证书。 |
| `python3 scripts/build_official.py candidate` | 任意开发分支联调。自动注入地址并指定公开更新源，校验成品后导出到当前工作区的 `.runtime/official-candidates/`。 |
| `python3 scripts/build_official.py package` | 仅在干净的 main 上导出正式命名的 APK 及文件摘要到当前工作区的 `dist/v版本号/`。拒绝覆盖已有产物。 |

后两项都会先做预检，随后用 Android SDK 检查已签名 APK 的包名、版本格式、版本码下限、实际签名和 DEX 中的反馈地址、自动查新地址及公开更新源。正式导出前再次检查分支、提交和全部未忽略的本地改动。产物目录需支持硬链接，先放置完整 APK，最后放置摘要，两者齐全才可上传。仍需按下方流程比对线上最新版本并检查实际访问。缺少正式配置的开源构建可直接使用普通 Gradle 任务，反馈默认指向 GitHub Issues。私有 NAS 发布另走[原有流程](software-update-publishing.md)。

## 发布格式

1. 提升 `app/build.gradle` 的 `versionName` 和 `versionCode`，保持 1.x 的签名和包名。核对实际 APK 的版本码高于已发布版本。
2. 在干净的 `main` 运行 `python3 scripts/build_official.py package`，复核导出的包和校验和。在 `businiaoyo/paperfly-stage` 创建正式 Release，标签和 `versionName` 对应，例如 `v2.0.3`。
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

## 管理首页的自动更新提醒

包含提醒功能的公开构建默认在管理入口启动时异步检查正式版，每个本地自然日最多自动检查一次。网络失败时保持安静，用户仍可从「帮助与设置 → 软件更新」手动重试。该页可关闭「每天自动检查更新」。私有 NAS 构建保持手动检查。

直接进入工作台时不弹窗。返回管理首页后，如有更新，显示版本、说明和更新操作。稍后提醒保留红点，当天不再弹出。跳过仅针对对应版本，手动检查仍可查看并安装。点击立即更新进入现有软件更新页重新校验，下载与系统安装继续由用户确认。提醒缓存独立于工作台配置和[文字反馈](../feedback/README.md)。

### 自动查新与隐私

配置了独立查新服务的公开版，每天第一次自动检查时向 Cloudflare Worker 请求一次公开版本清单。请求使用固定地址和固定的应用名称，不附带当前版本、账号、设备标识、已安装应用或反馈凭据。Cloudflare 处理网络连接时能看到来源 IP。项目不为此记录 IP、生成标识或保存个人访问记录，仅查看该 Worker 的汇总请求量来观察趋势。关闭开关后不会再发起新的自动检查，已经发出的请求无法撤回。

客户端沿用双源清单校验。服务不可用时直接检查码云与 GitHub，单侧清单缺失或解析失败时直连对应平台。手动检查和下载始终直连原更新源，直连请求会像以往一样携带应用版本。打开「软件更新」页面即触发手动检查。未配置 Worker 的开源构建继续直连双源。自动提醒不会直接下载安装包。
