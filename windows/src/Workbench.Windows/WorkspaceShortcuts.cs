namespace Workbench.Windows;

public static class WorkspaceShortcuts
{
    public static Task<string?> CreateAsync(Guid workspaceId, string name, CancellationToken cancellationToken = default) =>
        ShellApartment.RunAsync(() => Create(workspaceId, name, cancellationToken), cancellationToken);

    private static string? Create(Guid workspaceId, string name, CancellationToken cancellationToken)
    {
        string? executable = Environment.ProcessPath;
        if (workspaceId == Guid.Empty || string.IsNullOrEmpty(executable)
            || !string.Equals(Path.GetFileName(executable), "Workbench.Desktop.exe", StringComparison.OrdinalIgnoreCase))
            return null;

        if (ShellInterop.CurrentPackageFamily() is not null)
        {
            // Package install paths change on upgrade. Its published per-user execution alias is stable.
            executable = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "Microsoft", "WindowsApps", "OpenWorkbench.Desktop.exe");
            if (!File.Exists(executable))
                return null;
        }

        string desktop = Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory);
        if (string.IsNullOrEmpty(desktop) || !Directory.Exists(desktop))
            return null;

        char[] invalid = Path.GetInvalidFileNameChars();
        string title = new string(name.Trim().Where(value => !char.IsControl(value) && !invalid.Contains(value))
            .Take(64).ToArray()).TrimEnd(' ', '.');
        if (title.Length == 0)
            title = "应用组合";

        string id = workspaceId.ToString("N");
        string file = Path.Combine(desktop, $"开放工作台 - {title} ({id[..8]}).lnk");
        string temporary = Path.Combine(desktop, $".open-workbench-{Guid.NewGuid():N}.lnk");
        string arguments = $"--workspace {workspaceId:D}";
        try
        {
            cancellationToken.ThrowIfCancellationRequested();
            if (File.Exists(file))
            {
                ShellInterop.LinkIdentity original = ShellInterop.ReadLink(file, forExistingShortcut: true);
                return string.Equals(original.Executable, executable, StringComparison.OrdinalIgnoreCase)
                    && string.Equals(original.Arguments, arguments, StringComparison.Ordinal) ? file : null;
            }
            if (!ShellInterop.WriteLink(temporary, executable, arguments, title))
                return null;

            cancellationToken.ThrowIfCancellationRequested();
            File.Move(temporary, file, overwrite: false);
            return file;
        }
        catch (Exception error) when (error is IOException or UnauthorizedAccessException or ArgumentException)
        {
            return null;
        }
        finally
        {
            try { File.Delete(temporary); }
            catch (Exception error) when (error is IOException or UnauthorizedAccessException) { }
        }
    }
}
