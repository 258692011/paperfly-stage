# 私有更新中心（NAS / 自建）发布说明

纸飞工作台 2.0（包名 `cn.paperfly.workbench.v2`）在自建更新中心使用独立应用 ID `open-workbench-v2`、渠道 `stable`，与 1.x（`open-workbench` / `cn.paperfly.workbench`）完全隔离，互不跨大版本推送或校验。App 只调用公共检查与下载 API；管理令牌与内网更新中心地址仅保存在开发机本地配置中，不进源码、APK（公开构建）或日志。

## App 内更新

工作台左上角返回首页 → 帮助与设置 → 软件更新。页面检查新版本、展示说明，下载并验证后打开系统安装器。首次使用按提示允许纸飞工作台安装应用。安装完成重新打开 App，使用已配对的无线激活；组合和设置保留。未发现更高版本、更新源不可达、安装取消和校验失败均有状态及重试入口。

公开构建默认使用 [GitHub 应用内更新](github-update.md)（`workbenchUpdateOrigin` 为空，仅允许 HTTPS）。构建私有/内网更新包时，在命令行显式传入更新中心地址：

```sh
./gradlew :app:assembleDebug -PworkbenchUpdateOrigin=<UPDATE_CENTER_URL>
```

当 `<UPDATE_CENTER_URL>` 为 `http://` 地址时，构建脚本会仅在本次 `build/generated/` 产物中为该单个主机生成本地 `network_security_config_local.xml` 例外，不修改源码中的默认纯 HTTPS `network_security_config.xml`。

## 发布步骤

1. 提升 `app/build.gradle` 的 `versionCode` 与稳定版 `versionName`，传入 `-PworkbenchUpdateOrigin=<UPDATE_CENTER_URL>` 构建更新包，完成架构检查、单元测试、Lint 及目标设备验证。保留与已安装版本相同的签名密钥；切换正式签名须另行迁移。
2. 将 APK 复制到 `dist/`，单独保存 UTF-8 更新说明。
3. 在 JDK 17 / Node 22+ 环境运行：

```sh
node scripts/publish-update.mjs dist/paperfly-workbench-v2-2.0.0-nas-debug.apk dist/paperfly-workbench-v2-2.0.0-notes.txt --draft-only
node scripts/publish-update.mjs dist/paperfly-workbench-v2-2.0.0-nas-debug.apk dist/paperfly-workbench-v2-2.0.0-notes.txt
```

脚本默认以 Node 的 env 文件解析器读取项目根目录 `.env.deploy.local`（已被 Git 忽略）。首次配置可复制 `.env.example` 为 `.env.deploy.local`，填写 `UPDATE_CENTER_URL`、`PUBLISH_TOKEN`（及可选 `EXPECTED_APK_SIGNER_SHA256`）并执行 `chmod 600 .env.deploy.local`。也可用 `PAPERFLY_UPDATE_CONFIG` 显式指定其他本地配置路径，或在进程环境提供 `PUBLISH_TOKEN` 与 `UPDATE_CENTER_URL`。不把配置文件当 shell 执行，不输出令牌。SDK 默认优先读 `ANDROID_HOME`，build-tools 可通过 `ANDROID_BUILD_TOOLS` 指定。

脚本在访问管理 API 前会先验证签名、`EXPECTED_APK_SIGNER_SHA256`（若配置）、APK 包名（`cn.paperfly.workbench.v2`）、清单中的 `cn.paperfly.workbench.update_origin`（拒绝默认 GitHub 构建或指向错误源的包）以及正式版本号格式，拒绝预览版本进入 `stable`；上传后比较服务器与本地的大小、SHA-256，再发布。相同已发布版本与同一文件重复调用不重复发布；同版本不同内容拒绝覆盖。`--draft-only` 只准备可核对的草稿，公共检查接口看不到草稿。

## 客户端边界

`SoftwareUpdateActivity` 独立于工作台 UI 和 shell 服务，检查、下载、校验均在工作线程进行；页面销毁会取消网络。`update/UpdateRelease` 与 `UpdateIntegrity` 是可测试的清单与完整性规则，`UpdateClient` 负责 App UID 下的网络和 Android 包身份检查。

仅接受递增版本、Android universal APK、同源 artifact 地址；禁止重定向，限制超时和文件大小。下载到私有 cache，核对大小、SHA-256、包名、实际版本、最低系统及当前签名（含签名轮换历史），安装前再次核对。非导出的 `UpdateApkProvider` 只共享一个已验证文件，使用系统安装器的只读 URI 授权。

公开默认配置禁止明文 HTTP；仅在显式传入 `http://` 更新源构建私有更新包时，才为该目标主机放行明文流量。Windows 端更新客户端默认同样仅允许 HTTPS 与回环地址，如需连接私有 HTTP 更新中心，可在本机通过环境变量 `OPENWORKBENCH_ALLOW_INSECURE_UPDATE_HOST=<host>:<port>` 显式放行单个目标。传输哈希检测完整性，APK 签名和系统安装器负责安装身份验证。没有远程命令、任意下载地址、后台静默安装或 shell 安装接口。
