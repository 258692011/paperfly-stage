#Requires -Version 5.1
[CmdletBinding()]
param(
    [ValidateSet('x64', 'arm64', 'all')]
    [string]$Architecture = 'x64',

    [ValidateSet('Zip', 'Msix', 'All')]
    [string]$Format = 'Zip',

    [ValidatePattern('^\d{1,4}(\.\d{1,4}){3}$')]
    [string]$Version = '1.0.0.0',

    [ValidatePattern('^[A-Za-z0-9.-]{3,50}$')]
    [string]$IdentityName = 'OpenWorkbench',

    [string]$Publisher,
    [string]$PublisherDisplayName = 'OpenWorkbench',

    [ValidatePattern('^[A-Fa-f0-9]{40}$')]
    [string]$CertificateThumbprint,

    [ValidateSet('CurrentUser', 'LocalMachine')]
    [string]$CertificateStore = 'CurrentUser',

    [string]$TimestampUrl,
    [string]$OutputDirectory
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Invoke-Tool {
    param([string]$Path, [string[]]$Arguments)
    & $Path @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw ('{0} returned exit code {1}.' -f [IO.Path]::GetFileName($Path), $LASTEXITCODE)
    }
}

function Get-PackagingTools {
    $pack = Get-Command -Name makeappx.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    $sign = Get-Command -Name signtool.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($pack -and $sign) {
        return @{ Pack = $pack.Source; Sign = $sign.Source }
    }

    $kits = Get-ItemPropertyValue -Path 'HKLM:\SOFTWARE\Microsoft\Windows Kits\Installed Roots' -Name KitsRoot10 -ErrorAction SilentlyContinue
    if (-not $kits -and ${env:ProgramFiles(x86)}) {
        $kits = Join-Path ${env:ProgramFiles(x86)} 'Windows Kits\10'
    }
    if ($kits) {
        $sdkVersions = Get-ChildItem -LiteralPath (Join-Path $kits 'bin') -Directory -ErrorAction SilentlyContinue |
            Where-Object Name -match '^\d+(\.\d+){3}$' | Sort-Object { [version]$_.Name } -Descending
        $toolArchitectures = if ($env:PROCESSOR_ARCHITECTURE -eq 'ARM64') { @('arm64', 'x64', 'x86') } else { @('x64', 'x86') }
        foreach ($sdk in $sdkVersions) {
            foreach ($toolArch in $toolArchitectures) {
                $toolDirectory = Join-Path $sdk.FullName $toolArch
                $packPath = Join-Path $toolDirectory 'makeappx.exe'
                $signPath = Join-Path $toolDirectory 'signtool.exe'
                if ((Test-Path -LiteralPath $packPath -PathType Leaf) -and (Test-Path -LiteralPath $signPath -PathType Leaf)) {
                    return @{ Pack = $packPath; Sign = $signPath }
                }
            }
        }
    }
    throw 'MakeAppx.exe and SignTool.exe were not found. Install the Windows 11 SDK or use its Developer PowerShell.'
}

function Assert-WindowsExecutable {
    param([string]$Path, [string]$PlatformArch)
    $stream = [IO.File]::OpenRead($Path)
    try {
        $reader = [IO.BinaryReader]::new($stream)
        if ($reader.ReadUInt16() -ne 0x5A4D) { throw 'The app host is not a PE executable.' }
        $stream.Position = 0x3C
        $header = $reader.ReadUInt32()
        $stream.Position = $header
        $machine = if ($PlatformArch -eq 'arm64') { 0xAA64 } else { 0x8664 }
        if ($reader.ReadUInt32() -ne 0x4550 -or $reader.ReadUInt16() -ne $machine) {
            throw "The app host does not match Windows $PlatformArch."
        }
        $stream.Position = $header + 24 + 68
        if ($reader.ReadUInt16() -ne 2) { throw 'The app host must use the Windows GUI subsystem.' }
    }
    finally {
        $stream.Dispose()
    }
}

function Write-PackageManifest {
    param([string]$Payload, [string]$PlatformArch)
    [xml]$manifest = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'AppxManifest.xml') -Raw -Encoding UTF8
    $namespaces = [Xml.XmlNamespaceManager]::new($manifest.NameTable)
    $namespaces.AddNamespace('p', 'http://schemas.microsoft.com/appx/manifest/foundation/windows10')
    $identity = $manifest.SelectSingleNode('/p:Package/p:Identity', $namespaces)
    $identity.SetAttribute('Name', $IdentityName)
    $identity.SetAttribute('Publisher', $Publisher)
    $identity.SetAttribute('Version', $packageVersion.ToString(4))
    $identity.SetAttribute('ProcessorArchitecture', $PlatformArch)
    $manifest.SelectSingleNode('/p:Package/p:Properties/p:PublisherDisplayName', $namespaces).InnerText = $PublisherDisplayName
    $manifest.Save((Join-Path $Payload 'AppxManifest.xml'))
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'Assets') -Destination $Payload -Recurse
}

function Write-ArtifactReceipt {
    param([string]$Path, [string]$PlatformArch, [string]$Kind)
    $file = Get-Item -LiteralPath $Path
    $receipt = [ordered]@{
        version = $packageVersion.ToString(4)
        versionCode = $versionCode
        file = $file.Name
        size = $file.Length
        sha256 = (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
        platform = 'windows'
        arch = $PlatformArch
        kind = $Kind
    }
    if ($Kind -eq 'msix') {
        $receipt.identityName = $IdentityName
        $receipt.publisher = $Publisher
        $receipt.signerSha256 = $signerSha256
    }
    $json = ($receipt | ConvertTo-Json) + [Environment]::NewLine
    [IO.File]::WriteAllText($Path + '.json', $json, [Text.UTF8Encoding]::new($false))
}

$windowsHost = [Environment]::OSVersion.Platform -eq [PlatformID]::Win32NT
$makeZip = $Format -in @('Zip', 'All')
$makeMsix = $Format -in @('Msix', 'All')
$arches = if ($Architecture -eq 'all') { @('x64', 'arm64') } else { @($Architecture.ToLowerInvariant()) }
[version]$packageVersion = $Version
[long]$versionCode = 0
foreach ($part in @($packageVersion.Major, $packageVersion.Minor, $packageVersion.Build, $packageVersion.Revision)) {
    if ($part -gt 4095) { throw 'Each version component must be between 0 and 4095 for Windows update metadata.' }
    $versionCode = $versionCode * 4096 + $part
}

$dotnet = Get-Command -Name dotnet -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $dotnet) { throw 'Install the .NET 10 SDK and make dotnet available on PATH.' }
$sdkVersion = & $dotnet.Source --version
if ($LASTEXITCODE -ne 0 -or $sdkVersion -notmatch '^(\d+)\.' -or [int]$Matches[1] -lt 10) {
    throw 'The .NET 10 SDK or a later compatible SDK is required.'
}

if ($makeMsix) {
    if (-not $windowsHost) { throw 'Signed MSIX builds require Windows and the Windows SDK. Use -Format Zip on macOS.' }
    if ([string]::IsNullOrWhiteSpace($Publisher) -or [string]::IsNullOrWhiteSpace($CertificateThumbprint)) {
        throw 'MSIX signing requires -Publisher and -CertificateThumbprint.'
    }
    $tools = Get-PackagingTools
    $certificate = Get-Item -LiteralPath "Cert:\$CertificateStore\My\$CertificateThumbprint"
    if (-not $certificate.HasPrivateKey -or $certificate.Subject -cne $Publisher) {
        throw 'The certificate must have a private key and its Subject must exactly match -Publisher.'
    }
    $sha256 = [Security.Cryptography.SHA256]::Create()
    try {
        $signerSha256 = [BitConverter]::ToString($sha256.ComputeHash($certificate.RawData)).Replace('-', '').ToLowerInvariant()
    }
    finally {
        $sha256.Dispose()
    }
}

if ($makeZip -and $PSEdition -eq 'Desktop') { Add-Type -AssemblyName System.IO.Compression.FileSystem }

$repository = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$project = Join-Path $repository 'windows/src/Workbench.Desktop/Workbench.Desktop.csproj'
if (-not $OutputDirectory) { $OutputDirectory = Join-Path $repository 'dist/windows' }
$releaseDirectory = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputDirectory)
$null = New-Item -ItemType Directory -Path $releaseDirectory -Force

$artifactNames = [Collections.Generic.List[string]]::new()
foreach ($arch in $arches) {
    $stem = "$IdentityName-$($packageVersion.ToString(4))-win-$arch"
    if ($makeZip) { $artifactNames.Add($stem + '.zip') }
    if ($makeMsix) { $artifactNames.Add($stem + '.msix') }
}
foreach ($name in $artifactNames) {
    if ((Test-Path -LiteralPath (Join-Path $releaseDirectory $name)) -or
        (Test-Path -LiteralPath (Join-Path $releaseDirectory ($name + '.json')))) {
        throw "Artifact $name already exists. Use another version or output directory."
    }
}

$staging = Join-Path $releaseDirectory ('.openworkbench-' + [Guid]::NewGuid().ToString('N'))
try {
    $null = New-Item -ItemType Directory -Path $staging
    foreach ($arch in $arches) {
        $stem = "$IdentityName-$($packageVersion.ToString(4))-win-$arch"
        $archStaging = Join-Path $staging $arch
        $payload = Join-Path $archStaging 'OpenWorkbench'
        $arguments = @('publish', $project, '-c', 'Release', '-r', "win-$arch", '--self-contained', 'true', '-o', $payload,
            '--disable-build-servers', '-m:1',
            '--artifacts-path', (Join-Path $archStaging 'build'),
            '-p:EnableWindowsTargeting=true', "-p:Version=$($packageVersion.ToString(4))",
            "-p:AssemblyVersion=$($packageVersion.ToString(4))", "-p:FileVersion=$($packageVersion.ToString(4))")
        Invoke-Tool $dotnet.Source $arguments
        Assert-WindowsExecutable (Join-Path $payload 'Workbench.Desktop.exe') $arch
        if (-not (Test-Path -LiteralPath (Join-Path $payload 'coreclr.dll') -PathType Leaf)) {
            throw 'The Windows runtime was not included in the published application.'
        }

        if ($makeZip) {
            $zip = Join-Path $staging ($stem + '.zip')
            [IO.Compression.ZipFile]::CreateFromDirectory($payload, $zip, [IO.Compression.CompressionLevel]::Optimal, $true)
            Write-ArtifactReceipt $zip $arch 'zip'
        }

        if ($makeMsix) {
            Write-PackageManifest $payload $arch
            $msix = Join-Path $staging ($stem + '.msix')
            Invoke-Tool $tools.Pack @('pack', '/d', $payload, '/p', $msix, '/h', 'SHA256')
            $signArguments = @('sign', '/fd', 'SHA256', '/s', 'My', '/sha1', $CertificateThumbprint)
            if ($CertificateStore -eq 'LocalMachine') { $signArguments += '/sm' }
            if ($TimestampUrl) { $signArguments += @('/tr', $TimestampUrl, '/td', 'SHA256') }
            Invoke-Tool $tools.Sign ($signArguments + $msix)
            Invoke-Tool $tools.Sign @('verify', '/pa', $msix)
            Write-ArtifactReceipt $msix $arch 'msix'
        }
    }

    foreach ($name in $artifactNames) {
        $artifact = Join-Path $releaseDirectory $name
        [IO.File]::Move((Join-Path $staging $name), $artifact)
        [IO.File]::Move((Join-Path $staging ($name + '.json')), ($artifact + '.json'))
        Write-Output $artifact
    }
}
finally {
    if (Test-Path -LiteralPath $staging) { Remove-Item -LiteralPath $staging -Recurse -Force }
}
