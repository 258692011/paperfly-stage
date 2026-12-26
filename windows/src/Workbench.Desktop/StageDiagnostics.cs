using System.Diagnostics;
using System.Reflection;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Threading;
using Workbench.Windows;

namespace Workbench.Desktop;

internal static class StageDiagnostics
{
    public static WindowsUpdateClient? Updates() => WindowsUpdateClient.FromEnvironment(
        Assembly.GetExecutingAssembly().GetName().Version ?? new Version(1, 0, 0, 0));

    public static string Format(WindowSession session, MonitorInfo? monitor)
    {
        var lines = new List<string> { $"开放工作台 | {Environment.OSVersion} | .NET {Environment.Version}" };
        if (monitor is MonitorInfo display)
            lines.Add($"DPI={display.Dpi} 桌面={display.Bounds} 工作区={display.WorkArea}");
        lines.AddRange(session.Diagnostics);
        return string.Join(Environment.NewLine, lines);
    }

    public static void ShowMemory(Window owner, WindowSession session, Func<IEnumerable<uint>> processIds)
    {
        var modal = new Window
        {
            Owner = owner, Title = "工作台内存", Width = 430, SizeToContent = SizeToContent.Height,
            WindowStartupLocation = WindowStartupLocation.CenterOwner, ResizeMode = ResizeMode.NoResize,
            ShowInTaskbar = false, Background = RailTheme.Background
        };
        var content = new StackPanel { Margin = new Thickness(18) };
        TextBlock host = RailTheme.Label("采样中…");
        TextBlock apps = RailTheme.Label(string.Empty, 13, RailTheme.Muted);
        apps.TextWrapping = TextWrapping.Wrap;
        apps.Margin = new Thickness(0, 8, 0, 12);
        content.Children.Add(host);
        content.Children.Add(apps);
        content.Children.Add(RailTheme.Button("复制摆位诊断", (_, _) =>
        {
            try { Clipboard.SetText(Format(session, null)); }
            catch (System.Runtime.InteropServices.ExternalException) { }
        }));
        modal.Content = content;
        var timer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(4) };
        bool busy = false;
        async Task SampleAsync()
        {
            if (busy)
                return;
            busy = true;
            try
            {
                uint[] ids = processIds().Where(id => id != (uint)Environment.ProcessId).Distinct().ToArray();
                var values = await Task.Run(() => (Host: Measure([(uint)Environment.ProcessId]), Apps: Measure(ids)));
                if (!modal.IsVisible)
                    return;
                host.Text = $"工作台进程 · 工作集 {Mb(values.Host.Working)} MB · 专用 {Mb(values.Host.Private)} MB";
                apps.Text = $"成员进程（{values.Apps.Count}） · 工作集合计 {Mb(values.Apps.Working)} MB · 专用合计 {Mb(values.Apps.Private)} MB";
            }
            finally { busy = false; }
        }
        timer.Tick += async (_, _) => await SampleAsync();
        modal.Loaded += async (_, _) => { timer.Start(); await SampleAsync(); };
        modal.Closed += (_, _) => timer.Stop();
        modal.ShowDialog();
    }

    private static (long Working, long Private, int Count) Measure(IEnumerable<uint> ids)
    {
        long working = 0, memory = 0;
        int count = 0;
        foreach (uint id in ids)
        {
            try
            {
                using Process process = Process.GetProcessById((int)id);
                working += process.WorkingSet64;
                memory += process.PrivateMemorySize64;
                count++;
            }
            catch (Exception error) when (error is ArgumentException or InvalidOperationException or System.ComponentModel.Win32Exception)
            {
            }
        }
        return (working, memory, count);
    }

    private static string Mb(long bytes) => (bytes / (1024d * 1024d)).ToString("0.0");
}
