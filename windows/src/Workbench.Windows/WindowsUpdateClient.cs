using System.Diagnostics;
using System.Net;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text.Json;

namespace Workbench.Windows;

public sealed class WindowsUpdateRelease
{
    internal WindowsUpdateRelease(Version version, string notes, long size, Uri download, byte[] hash, WindowsUpdateClient owner)
    {
        Version = version;
        Notes = notes;
        Size = size;
        Download = download;
        Hash = hash;
        Owner = owner;
    }

    public Version Version { get; }
    public string Notes { get; }
    public long Size { get; }
    internal Uri Download { get; }
    internal byte[] Hash { get; }
    internal WindowsUpdateClient Owner { get; }
}

public sealed class VerifiedWindowsUpdate
{
    internal VerifiedWindowsUpdate(string localFile, WindowsUpdateRelease release)
    {
        LocalFile = localFile;
        Release = release;
    }

    public Version Version => Release.Version;
    internal string LocalFile { get; }
    internal WindowsUpdateRelease Release { get; }
}

public sealed class WindowsUpdateClient : IDisposable
{
    private const int MaxManifestBytes = 128 * 1024;
    private const long MaxPackageBytes = 256L * 1024 * 1024;
    private readonly HttpClient http = new(new HttpClientHandler { AllowAutoRedirect = false, UseCookies = false });
    private readonly Uri feed;
    private readonly Version installed;
    private readonly string architecture;
    private readonly string identity;
    private readonly string publisher;
    private readonly byte[] signerHash;

    private WindowsUpdateClient(Uri feed, Version installed, string architecture, string identity, string publisher, byte[] signerHash)
    {
        this.feed = feed;
        this.installed = installed;
        this.architecture = architecture;
        this.identity = identity;
        this.publisher = publisher;
        this.signerHash = signerHash;
    }

    public static WindowsUpdateClient? FromEnvironment(Version currentVersion)
    {
        string? url = Environment.GetEnvironmentVariable("OPENWORKBENCH_UPDATE_URL");
        string? publisher = Environment.GetEnvironmentVariable("OPENWORKBENCH_UPDATE_PUBLISHER");
        string? signer = Environment.GetEnvironmentVariable("OPENWORKBENCH_UPDATE_SIGNER_SHA256");
        string identity = Environment.GetEnvironmentVariable("OPENWORKBENCH_UPDATE_IDENTITY") ?? "OpenWorkbench";
        string? architecture = RuntimeInformation.ProcessArchitecture switch
        {
            Architecture.X64 => "x64",
            Architecture.Arm64 => "arm64",
            _ => null
        };

        if (architecture is null || string.IsNullOrWhiteSpace(publisher) || publisher.Length > 512
            || !TryHash(signer, out byte[] digest) || identity.Length is < 3 or > 50
            || !identity.All(value => char.IsAsciiLetterOrDigit(value) || value is '.' or '-')
            || !Uri.TryCreate(url, UriKind.Absolute, out Uri? feed) || !AllowedFeed(feed))
            return null;

        return new WindowsUpdateClient(feed, Normalize(currentVersion), architecture, identity, publisher, digest);
    }

    public async Task<WindowsUpdateRelease?> CheckAsync(CancellationToken cancellationToken = default)
    {
        using var request = new HttpRequestMessage(HttpMethod.Get, feed);
        request.Headers.Accept.ParseAdd("application/json");
        using var deadline = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
        deadline.CancelAfter(TimeSpan.FromSeconds(15));
        using HttpResponseMessage response = await http.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, deadline.Token)
            .ConfigureAwait(false);
        if (response.StatusCode == HttpStatusCode.NoContent)
            return null;
        if (response.StatusCode != HttpStatusCode.OK || response.Content.Headers.ContentLength > MaxManifestBytes)
            throw new IOException("Windows 更新清单暂不可用。");

        await using Stream source = await response.Content.ReadAsStreamAsync(deadline.Token).ConfigureAwait(false);
        using var body = new MemoryStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = await source.ReadAsync(buffer, deadline.Token).ConfigureAwait(false)) > 0)
        {
            if (body.Length + read > MaxManifestBytes)
                throw new InvalidDataException("Windows 更新清单过大。");
            body.Write(buffer, 0, read);
        }
        try
        {
            body.Position = 0;
            using JsonDocument document = JsonDocument.Parse(body, new JsonDocumentOptions { MaxDepth = 16 });
            return Parse(document.RootElement);
        }
        catch (Exception error) when (error is JsonException or InvalidOperationException or KeyNotFoundException or FormatException)
        {
            throw new InvalidDataException("Windows 更新清单无效。", error);
        }
    }

    public async Task<VerifiedWindowsUpdate> DownloadAsync(WindowsUpdateRelease release, IProgress<double>? progress = null,
        CancellationToken cancellationToken = default)
    {
        RequireRelease(release);
        string local = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
        string directory = ShellInterop.CurrentPackageFamily() is string package
            ? Path.Combine(local, "Packages", package, "LocalState", "Updates")
            : Path.Combine(local, "OpenWorkbench", "Updates");
        string file = Path.Combine(directory, $"OpenWorkbench-{release.Version}-{Guid.NewGuid():N}.msix");
        var keep = false;
        var ownsFile = false;
        try
        {
            using var deadline = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
            deadline.CancelAfter(TimeSpan.FromMinutes(3));
            using HttpResponseMessage response = await http.GetAsync(release.Download, HttpCompletionOption.ResponseHeadersRead, deadline.Token)
                .ConfigureAwait(false);
            if (response.StatusCode != HttpStatusCode.OK
                || (response.Content.Headers.ContentLength is long length && length != release.Size))
                throw new InvalidDataException("Windows 更新包无法下载或大小与清单不符。");

            await using Stream source = await response.Content.ReadAsStreamAsync(deadline.Token).ConfigureAwait(false);
            Directory.CreateDirectory(directory);
            await using (var output = new FileStream(file, FileMode.CreateNew, FileAccess.Write, FileShare.None, 65536, FileOptions.Asynchronous))
            {
                ownsFile = true;
                using var hash = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
                byte[] buffer = new byte[65536];
                long total = 0;
                double reported = 0;
                int read;
                while ((read = await source.ReadAsync(buffer, deadline.Token).ConfigureAwait(false)) > 0)
                {
                    total += read;
                    if (total > release.Size)
                        throw new InvalidDataException("Windows 更新包大于清单声明的大小。");
                    await output.WriteAsync(buffer.AsMemory(0, read), deadline.Token).ConfigureAwait(false);
                    hash.AppendData(buffer, 0, read);
                    double fraction = (double)total / release.Size;
                    if (fraction - reported >= 0.01 || total == release.Size)
                    {
                        reported = fraction;
                        progress?.Report(fraction);
                    }
                }
                if (total != release.Size || !CryptographicOperations.FixedTimeEquals(hash.GetHashAndReset(), release.Hash))
                    throw new InvalidDataException("Windows 更新包完整性校验失败。");
                await output.FlushAsync(deadline.Token).ConfigureAwait(false);
            }

            await Task.Run(() => VerifyPackage(file, release), deadline.Token).ConfigureAwait(false);
            deadline.Token.ThrowIfCancellationRequested();
            keep = true;
            return new VerifiedWindowsUpdate(file, release);
        }
        finally
        {
            if (ownsFile && !keep)
            {
                try { File.Delete(file); }
                catch (Exception error) when (error is IOException or UnauthorizedAccessException) { }
            }
        }
    }

    public Task OpenInstallerAsync(VerifiedWindowsUpdate update, CancellationToken cancellationToken = default) =>
        Task.Run(() => OpenVerifiedInstallerAsync(update, cancellationToken), cancellationToken);

    private async Task OpenVerifiedInstallerAsync(VerifiedWindowsUpdate update, CancellationToken cancellationToken)
    {
        RequireRelease(update.Release);
        await using var source = new FileStream(update.LocalFile, FileMode.Open, FileAccess.Read, FileShare.Read, 65536, FileOptions.Asynchronous);
        if (source.Length != update.Release.Size)
            throw new InvalidDataException("已验证的 Windows 更新包大小发生变化。");
        byte[] actual = await SHA256.HashDataAsync(source, cancellationToken).ConfigureAwait(false);
        if (!CryptographicOperations.FixedTimeEquals(actual, update.Release.Hash))
            throw new InvalidDataException("已验证的 Windows 更新包内容发生变化。");
        VerifyPackage(update.LocalFile, update.Release);
        await ShellApartment.RunAsync(() =>
        {
            using Process? installer = Process.Start(new ProcessStartInfo(update.LocalFile) { UseShellExecute = true, Verb = "open" });
            return true;
        }, cancellationToken).ConfigureAwait(false);
    }

    public void Dispose() => http.Dispose();

    internal WindowsUpdateRelease? Parse(JsonElement root)
    {
        Require(root.GetProperty("schemaVersion").GetInt32() == 1 && root.GetProperty("appId").GetString() == "open-workbench"
            && root.GetProperty("channel").GetString() == "stable", "Windows 更新清单不属于此应用。");
        if (!Version.TryParse(root.GetProperty("version").GetString(), out Version? version))
            throw new InvalidDataException("Windows 更新版本无效。");
        version = Normalize(version);
        Require(VersionCode(version) == root.GetProperty("versionCode").GetInt64(), "Windows 更新版本编号与包版本不一致。");
        if (version <= installed)
            return null;

        string notes = root.TryGetProperty("notes", out JsonElement value) ? value.GetString() ?? string.Empty : string.Empty;
        Require(notes.Length <= 16000, "Windows 更新说明过长。");
        JsonElement artifact = root.GetProperty("artifact");
        Require(artifact.GetProperty("platform").GetString() == "windows" && artifact.GetProperty("arch").GetString() == architecture
            && artifact.GetProperty("kind").GetString() == "msix"
            && (artifact.GetProperty("contentType").GetString() is "application/msix" or "application/vnd.ms-appx"),
            "Windows 更新包平台、架构或格式不匹配。");
        long size = artifact.GetProperty("size").GetInt64();
        bool hasHash = TryHash(artifact.GetProperty("sha256").GetString(), out byte[] hash);
        Require(hasHash && size is > 0 and <= MaxPackageBytes, "Windows 更新包校验信息无效。");
        if (!Uri.TryCreate(artifact.GetProperty("url").GetString(), UriKind.Absolute, out Uri? download)
            || download.Scheme != feed.Scheme || !string.Equals(download.Host, feed.Host, StringComparison.OrdinalIgnoreCase)
            || download.Port != feed.Port || download.UserInfo.Length != 0 || download.Fragment.Length != 0 || download.Query.Length != 0
            || !download.AbsolutePath.EndsWith(".msix", StringComparison.OrdinalIgnoreCase))
            throw new InvalidDataException("Windows 更新包地址不属于当前更新源。");

        return new WindowsUpdateRelease(version, notes, size, download, hash, this);
    }

    private void VerifyPackage(string file, WindowsUpdateRelease release) =>
        WindowsPackageTrust.Verify(file, identity, publisher, architecture, release.Version, signerHash);

    private void RequireRelease(WindowsUpdateRelease release) => Require(ReferenceEquals(this, release.Owner) && release.Version > installed,
        "请先通过当前更新源重新检查 Windows 更新。");

    private static bool AllowedFeed(Uri uri) => uri.UserInfo.Length == 0 && uri.Fragment.Length == 0 && uri.Host.Length > 0
        && (uri.Scheme == Uri.UriSchemeHttps || (uri.Scheme == Uri.UriSchemeHttp
            && (uri.IsLoopback || MatchesConfiguredHttpHost(uri))));

    private static bool MatchesConfiguredHttpHost(Uri uri)
    {
        string? allowed = Environment.GetEnvironmentVariable("OPENWORKBENCH_ALLOW_INSECURE_UPDATE_HOST");
        if (string.IsNullOrWhiteSpace(allowed))
            return false;
        int colon = allowed.LastIndexOf(':');
        if (colon <= 0 || colon == allowed.Length - 1)
            return false;
        string host = allowed[..colon].Trim();
        if (!int.TryParse(allowed[(colon + 1)..].Trim(), System.Globalization.NumberStyles.None,
                System.Globalization.CultureInfo.InvariantCulture, out int port) || port is <= 0 or > 65535)
            return false;
        return string.Equals(uri.Host, host, StringComparison.OrdinalIgnoreCase) && uri.Port == port;
    }

    private static Version Normalize(Version version) => new(version.Major, version.Minor, Math.Max(0, version.Build), Math.Max(0, version.Revision));

    private static long VersionCode(Version version)
    {
        Require(version.Major <= 4095 && version.Minor <= 4095 && version.Build <= 4095 && version.Revision <= 4095,
            "Windows 更新版本编号越界。");
        return (((long)version.Major * 4096 + version.Minor) * 4096 + version.Build) * 4096 + version.Revision;
    }

    private static bool TryHash(string? text, out byte[] hash)
    {
        hash = [];
        if (text?.Length != 64 || !text.All(Uri.IsHexDigit))
            return false;
        hash = Convert.FromHexString(text);
        return true;
    }

    private static void Require(bool allowed, string message)
    {
        if (!allowed)
            throw new InvalidDataException(message);
    }
}
