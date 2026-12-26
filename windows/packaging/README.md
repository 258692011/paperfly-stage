# Windows 打包与签名

从仓库根目录运行。安装 .NET 10 SDK，Windows 机器上用 PowerShell。ZIP 也可在带 PowerShell 7 的 Mac 上交叉生成。MSIX 签名在安装 Windows 11 SDK 的 Windows 机器上完成。

## 自包含测试包

```powershell
pwsh -File ./windows/packaging/build.ps1 -Architecture x64 -Format Zip -Version 1.0.0.0
pwsh -File ./windows/packaging/build.ps1 -Architecture arm64 -Format Zip -Version 1.0.0.0
```

`-Architecture all` 可一次生成两份。默认输出 `dist/windows`。解压整个 `OpenWorkbench` 目录后双击 `Workbench.Desktop.exe`。两种架构的包都自带对应的 .NET 桌面运行时。每个包旁的 `.json` 记录版本、架构、大小和 SHA-256。

## 签名 MSIX

发布机需有可用的代码签名证书、私钥及信任链。先在 Windows 的证书管理器确认 `My` 证书存储区中的公开指纹和证书 Subject。传入已有证书的参数即可打包，目标 Windows 机器需要信任签名链。 [Windows 手工 MSIX 打包](https://learn.microsoft.com/windows/msix/desktop/desktop-to-uwp-manual-conversion) · [SignTool 签名](https://learn.microsoft.com/en-us/windows/msix/package/sign-app-package-using-signtool)

```powershell
$publisher = 'CN=Example Publisher, O=Example Publisher, C=CN'
$thumbprint = '0123456789ABCDEF0123456789ABCDEF01234567'
pwsh -File ./windows/packaging/build.ps1 -Architecture all -Format Msix -Version 1.0.0.0 `
  -IdentityName OpenWorkbench -Publisher $publisher -PublisherDisplayName 'Example Publisher' `
  -CertificateThumbprint $thumbprint
```

如果证书位于 `LocalMachine\My`，加 `-CertificateStore LocalMachine`。可通过 `-TimestampUrl` 使用已获准的时间戳服务。脚本检验证书 Subject 与 `Publisher` 完全一致，用 SignTool 做 SHA-256 签名并核验，再输出包和校验记录。证书、私钥、密码和发布服务凭据留在开发机。

安装时打开 `.msix` 使用 Windows 系统安装器。升级沿用同一个包身份和兼容的签名身份，提高版本号并保持目标架构。MSIX 桌面快捷方式通过已注册的 `OpenWorkbench.Desktop.exe` 执行别名打开原组合 ID，升级验收应复测旧快捷方式和原有草稿。未打包 ZIP 迁移到 MSIX 时，Windows 可能为包重定向本地应用数据，保留原配置并在实际安装环境确认导入或迁移路径。 [应用包升级](https://learn.microsoft.com/windows/msix/app-package-updates) · [打包桌面应用的数据路径](https://learn.microsoft.com/windows/msix/desktop/desktop-to-uwp-behind-the-scenes)

## Windows 软件更新

更新入口使用 `OPENWORKBENCH_UPDATE_URL` 指定完整的 Windows 清单地址，使用 `OPENWORKBENCH_UPDATE_PUBLISHER` 和 `OPENWORKBENCH_UPDATE_SIGNER_SHA256` 指定安装包身份与证书。自定义包名时同步设置 `OPENWORKBENCH_UPDATE_IDENTITY`。现有 NAS Android 发布路径需支持 Windows 包后才能接入，Windows 清单也可由显式配置的 HTTPS 站点提供。

构建收据中的 `sha256` 是完整 MSIX 的哈希，用于下载校验。`signerSha256` 是签名证书 DER 的哈希，用于签名身份校验。Windows 清单保留 `schemaVersion=1`、`appId=open-workbench`、`channel=stable`，使用收据中的 `version`、`versionCode` 和产物大小与哈希。`artifact` 的 `platform` 为 `windows`，`arch` 为 `x64` 或 `arm64`，`kind` 为 `msix`，`contentType` 为 `application/msix`。`artifact.url` 与清单同源。每种架构配置对应的完整清单地址，客户端读取该地址后检查架构和版本，安装操作交给系统安装器。

软件更新验收使用同一身份的两个递增版本。旧版检查清单、下载及校验后，通过系统安装器升至新版，确认应用组合、草稿、已创建的桌面快捷方式仍可用，并验证错误架构、哈希及签名被拒绝。
