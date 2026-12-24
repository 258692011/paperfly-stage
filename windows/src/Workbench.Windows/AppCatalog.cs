using System.Collections.Concurrent;
using System.ComponentModel;
using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Text;
using Microsoft.CSharp.RuntimeBinder;
using Workbench.Data;

namespace Workbench.Windows;

public sealed record LaunchableApp(string Name, AppLaunchTarget Target, DateTimeOffset? AddedAt = null);

public sealed class AppCatalog(WindowSystem windows)
{
    private static readonly StringComparer IdentityComparer = StringComparer.OrdinalIgnoreCase;
    private readonly ConcurrentDictionary<string, WindowAppIdentity> shortcutIdentities = new(IdentityComparer);
    private readonly ConcurrentDictionary<string, string> packageNames = new(IdentityComparer);
    private readonly string? ownApplicationId = ReadOwnApplicationId();

    public Task<IReadOnlyList<LaunchableApp>> DiscoverAsync(CancellationToken cancellationToken = default) =>
        ShellApartment.RunAsync(() => Discover(cancellationToken), cancellationToken);

    public Task PrepareAsync(IEnumerable<AppLaunchTarget> targets, CancellationToken cancellationToken = default)
    {
        string[] links = targets.Where(target => target.Kind == AppLaunchKind.StartMenuShortcut)
            .Select(target => target.Value).Distinct(IdentityComparer).ToArray();
        return links.Length == 0 ? Task.CompletedTask : ShellApartment.RunAsync(() =>
        {
            foreach (string link in links)
            {
                cancellationToken.ThrowIfCancellationRequested();
                ResolveShortcut(link);
            }
            return true;
        }, cancellationToken);
    }

    public LaunchableApp? FromWindow(WindowKey key)
    {
        if (windows.ReadAppIdentity(key) is not WindowAppIdentity identity)
            return null;
        if (IsPackagedId(identity.ApplicationId))
        {
            string id = identity.ApplicationId!;
            string defaultName = id[..id.IndexOf('_')];
            return new LaunchableApp(packageNames.GetValueOrDefault(id, defaultName), new(AppLaunchKind.PackagedApp, id));
        }
        if (TryLocalPath(identity.Executable, ".exe", out string executable))
            return new LaunchableApp(Path.GetFileNameWithoutExtension(executable), new(AppLaunchKind.Executable, executable));
        return null;
    }

    public bool Matches(AppLaunchTarget target, WindowKey key) =>
        GetIdentity(target) is WindowAppIdentity expected
        && windows.ReadAppIdentity(key) is WindowAppIdentity current
        && Matches(expected, current);

    public bool SameApplication(AppLaunchTarget first, AppLaunchTarget second) =>
        (first.Kind == second.Kind && IdentityComparer.Equals(first.Value, second.Value))
        || (GetIdentity(first) is WindowAppIdentity left && GetIdentity(second) is WindowAppIdentity right && Matches(left, right));

    public Task<bool> LaunchAsync(AppLaunchTarget target, CancellationToken cancellationToken = default) =>
        ShellApartment.RunAsync(() => Launch(target), cancellationToken);

    public Task<WindowIcon?> TryGetIconAsync(AppLaunchTarget target, CancellationToken cancellationToken = default) =>
        ShellApartment.RunAsync(() => target.Kind switch
        {
            AppLaunchKind.Executable when TryLocalPath(target.Value, ".exe", out string executable) => ShellInterop.ReadFileIcon(executable),
            AppLaunchKind.StartMenuShortcut when TryStartMenuLink(target.Value, out string link) => ShellInterop.ReadFileIcon(link),
            AppLaunchKind.PackagedApp when IsPackagedId(target.Value) => ShellInterop.ReadPackagedIcon(target.Value),
            _ => null
        }, cancellationToken);

    private IReadOnlyList<LaunchableApp> Discover(CancellationToken cancellationToken)
    {
        var apps = new List<LaunchableApp>();
        var packaged = new HashSet<string>(IdentityComparer);
        ReadAppsFolder(apps, packaged, cancellationToken);

        var options = new EnumerationOptions
        {
            RecurseSubdirectories = true,
            IgnoreInaccessible = true,
            AttributesToSkip = FileAttributes.ReparsePoint,
            MatchCasing = MatchCasing.CaseInsensitive
        };
        foreach (string root in ShortcutRoots())
        {
            try
            {
                foreach (string file in Directory.EnumerateFiles(root, "*.lnk", options))
                {
                    cancellationToken.ThrowIfCancellationRequested();
                    WindowAppIdentity identity = ResolveShortcut(file);
                    if (!IsLaunchableShortcut(identity) || IsOwnTarget(identity))
                        continue;
                    if (identity.ApplicationId is string id && packaged.Contains(id))
                        continue;
                    DateTimeOffset? addedAt = null;
                    try
                    {
                        DateTime timestamp = File.GetCreationTimeUtc(file);
                        if (timestamp.Year > 1980)
                            addedAt = timestamp;
                    }
                    catch (Exception error) when (error is UnauthorizedAccessException or IOException) { }
                    apps.Add(new LaunchableApp(Path.GetFileNameWithoutExtension(file), new(AppLaunchKind.StartMenuShortcut, file), addedAt));
                }
            }
            catch (Exception error) when (error is UnauthorizedAccessException or IOException)
            {
                // One unavailable Start menu does not prevent listing other sources.
            }
        }

        return apps.OrderBy(app => app.Name, StringComparer.CurrentCultureIgnoreCase).ToArray();
    }

    private void ReadAppsFolder(List<LaunchableApp> apps, HashSet<string> unique, CancellationToken cancellationToken)
    {
        object? shell = null;
        object? folder = null;
        object? items = null;
        try
        {
            Type? shellType = Type.GetTypeFromProgID("Shell.Application");
            shell = shellType is null ? null : Activator.CreateInstance(shellType);
            if (shell is null)
                return;
            folder = ((dynamic)shell).NameSpace("shell:AppsFolder");
            if (folder is null)
                return;
            items = ((dynamic)folder).Items();
            if (items is null)
                return;

            int count = (int)((dynamic)items).Count;
            for (int index = 0; index < count; index++)
            {
                cancellationToken.ThrowIfCancellationRequested();
                object? item = null;
                try
                {
                    item = ((dynamic)items).Item(index);
                    if (item is null)
                        continue;
                    dynamic entry = item;
                    string? id = entry.Path as string;
                    if (!IsPackagedId(id))
                        id = entry.ExtendedProperty("System.AppUserModel.ID") as string;
                    string? name = entry.Name as string;
                    if (!IsPackagedId(id) || IdentityComparer.Equals(id, ownApplicationId)
                        || string.IsNullOrWhiteSpace(name) || !unique.Add(id!))
                        continue;
                    packageNames[id!] = name;
                    apps.Add(new LaunchableApp(name, new(AppLaunchKind.PackagedApp, id!)));
                }
                catch (Exception error) when (error is COMException or RuntimeBinderException)
                {
                    // The shell can invalidate an item while apps are installed or removed.
                }
                finally
                {
                    ShellInterop.Release(item);
                }
            }
        }
        catch (Exception error) when (error is COMException or RuntimeBinderException or InvalidCastException)
        {
            // The ordinary Start menu links remain available if the Apps folder is unavailable.
        }
        finally
        {
            ShellInterop.Release(items);
            ShellInterop.Release(folder);
            ShellInterop.Release(shell);
        }
    }

    private bool Launch(AppLaunchTarget target)
    {
        try
        {
            if (target.Kind == AppLaunchKind.PackagedApp)
                return IsPackagedId(target.Value) && !IdentityComparer.Equals(target.Value, ownApplicationId)
                    && ShellInterop.ActivatePackaged(target.Value);

            string file = string.Empty;
            bool allowed = target.Kind switch
            {
                AppLaunchKind.Executable => TryLocalPath(target.Value, ".exe", out file),
                AppLaunchKind.StartMenuShortcut => TryStartMenuLink(target.Value, out file) && CanLaunchShortcut(file),
                _ => false
            };
            if (!allowed || IsOwnExecutable(file) || !File.Exists(file))
                return false;

            using Process? process = Process.Start(new ProcessStartInfo(file) { UseShellExecute = true, Verb = "open" });
            // Existing single-instance apps can accept the Shell request without returning a process.
            return true;
        }
        catch (Exception error) when (error is Win32Exception or InvalidOperationException or UnauthorizedAccessException or IOException)
        {
            return false;
        }
    }

    private WindowAppIdentity ResolveShortcut(string path)
    {
        if (!TryStartMenuLink(path, out string file) || !File.Exists(file))
        {
            shortcutIdentities.TryRemove(path, out _);
            return default;
        }
        ShellInterop.LinkIdentity identity = ShellInterop.ReadLink(file);
        TryLocalPath(identity.Executable, ".exe", out string executable);
        var resolved = new WindowAppIdentity(identity.ApplicationId, executable.Length > 0 ? executable : null);
        shortcutIdentities[path] = resolved;
        return resolved;
    }

    private WindowAppIdentity? GetIdentity(AppLaunchTarget target) => target.Kind switch
    {
        AppLaunchKind.Executable when TryLocalPath(target.Value, ".exe", out string file) => new WindowAppIdentity(null, file),
        AppLaunchKind.PackagedApp when IsPackagedId(target.Value) => new WindowAppIdentity(target.Value, null),
        AppLaunchKind.StartMenuShortcut when shortcutIdentities.TryGetValue(target.Value, out WindowAppIdentity identity) => identity,
        _ => null
    };

    private static bool Matches(WindowAppIdentity first, WindowAppIdentity second)
    {
        if (!string.IsNullOrEmpty(first.ApplicationId) && !string.IsNullOrEmpty(second.ApplicationId))
            return IdentityComparer.Equals(first.ApplicationId, second.ApplicationId);
        return !string.IsNullOrEmpty(first.Executable) && IdentityComparer.Equals(first.Executable, second.Executable);
    }

    private static bool IsLaunchableShortcut(WindowAppIdentity target) => target.Executable is not null || IsPackagedId(target.ApplicationId);

    private static bool IsOwnExecutable(string? file) => file is not null && IdentityComparer.Equals(file, Environment.ProcessPath);

    private bool CanLaunchShortcut(string file)
    {
        WindowAppIdentity resolved = ResolveShortcut(file);
        return IsLaunchableShortcut(resolved) && !IsOwnTarget(resolved);
    }

    private bool IsOwnTarget(WindowAppIdentity target) => IsOwnExecutable(target.Executable)
        || (target.ApplicationId is not null && IdentityComparer.Equals(target.ApplicationId, ownApplicationId));

    private static string? ReadOwnApplicationId()
    {
        uint length = 0;
        const int insufficientBuffer = 122;
        if (NativeMethods.GetCurrentApplicationUserModelId(ref length, null) != insufficientBuffer || length is 0 or > 1024)
            return null;

        var id = new StringBuilder((int)length);
        return NativeMethods.GetCurrentApplicationUserModelId(ref length, id) == 0 ? id.ToString() : null;
    }

    private static bool TryStartMenuLink(string value, out string path)
    {
        if (!TryLocalPath(value, ".lnk", out path))
            return false;
        foreach (string root in ShortcutRoots())
        {
            if (path.StartsWith(Path.TrimEndingDirectorySeparator(root) + Path.DirectorySeparatorChar, StringComparison.OrdinalIgnoreCase))
                return true;
        }
        return false;
    }

    private static IEnumerable<string> ShortcutRoots() => new[]
    {
        Environment.GetFolderPath(Environment.SpecialFolder.Programs),
        Environment.GetFolderPath(Environment.SpecialFolder.CommonPrograms)
    }.Where(path => path.Length >= 3 && path[1] == ':').Distinct(IdentityComparer);

    private static bool TryLocalPath(string? value, string extension, out string file)
    {
        file = string.Empty;
        if (value is null || value.Length < 4 || !char.IsAsciiLetter(value[0]) || value[1] != ':'
            || !Path.IsPathFullyQualified(value) || value.IndexOf(':', 2) >= 0
            || !string.Equals(Path.GetExtension(value), extension, StringComparison.OrdinalIgnoreCase))
            return false;

        try
        {
            file = Path.GetFullPath(value);
            return true;
        }
        catch (Exception error) when (error is ArgumentException or NotSupportedException or PathTooLongException)
        {
            return false;
        }
    }

    private static bool IsPackagedId(string? id)
    {
        if (string.IsNullOrWhiteSpace(id) || id.Length > 260)
            return false;
        int separator = id.IndexOf('!');
        int publisher = id.IndexOf('_');
        if (publisher <= 0 || separator - publisher != 14 || separator == id.Length - 1)
            return false;
        return id[..publisher].All(character => char.IsAsciiLetterOrDigit(character) || character is '.' or '-')
            && id[(publisher + 1)..separator].All(char.IsAsciiLetterOrDigit)
            && id[(separator + 1)..].All(character => char.IsAsciiLetterOrDigit(character) || character is '.' or '-');
    }
}
