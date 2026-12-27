# 每日自动查新服务

独立 Worker 只提供 `GET /v1/latest`，返回项目的 GitHub 最新正式发行版和码云镜像清单及附件列表。它不代理下载，不读取反馈数据，不绑定数据库，不使用定时任务。Worker 不写访问日志，部署配置关闭 Workers Logs。Cloudflare 等网络服务仍会处理连接信息。代码不读取或持久化客户端 IP，不向上游复制入站请求头。

## 部署和维护

1. 从仓库根目录运行 `node --test updates/worker.test.mjs`。切换到 `updates/`，确认当前 Wrangler 账号和 `wrangler.jsonc` 中的独立服务名，避免覆盖其他 Worker。
2. 在已登录的开发机执行 `npx wrangler@4 deploy`。请求部署输出的 HTTPS 源站加上 `/v1/latest`，核对两个平台的 `tag_name` 及 APK 信息。两站都不可用时返回 503。仅一站可用时另一侧为 null。
3. 仅把源站写入主工作区的 `.local/updates/origin`。运行[官方打包脚本](../docs/github-update.md#本机官方打包)，脚本注入 `workbenchReminderOrigin` 并校验 APK。普通 Gradle 构建需显式提供该属性才使用服务，私有 NAS 构建忽略该属性。
4. 日常发布仍只更新 GitHub 与码云，Worker 自动取最新清单。边缘缓存双源结果 10 分钟、单源结果 2 分钟。发布后需要马上查新时，可在应用内手动检查。修改 Worker 代码才需重新部署。

## 查看趋势

在 [Cloudflare 控制台](https://dash.cloudflare.com/) 打开 Workers & Pages → paperfly-updates → Metrics → Requests。选择完整日期，按同一时区比较，建议过滤 `httpResponseStatus = 200`，排除错误和其他路径的请求。查看 [Workers 指标说明](https://developers.cloudflare.com/workers/observability/metrics-and-analytics/)。不要把发往上游的 Subrequests、反馈服务或下载次数加进来。

这里统计的是请求量。关闭自动检查、旧客户端、网络故障和直连回退会漏计，测试、爬虫、重装和多设备可能多计。部署和测试当天也会有检验流量。适合观察覆盖趋势，不能换算成去重用户、留存或月活。服务与反馈虽分开统计，仍共享账户资源。
