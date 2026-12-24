using System.Windows;
using System.Windows.Controls;
using Workbench.Windows;

namespace Workbench.Desktop;

internal static partial class WorkspacePanels
{
    public static void CheckUpdates(Window owner, WindowsUpdateClient? updater)
    {
        using WindowsUpdateClient? client = updater;
        var dialog = WorkspacePanelControls.Dialog(owner, "软件更新", 570, 430);
        var root = new DockPanel { Margin = new Thickness(18) };
        TextBlock status = WorkspacePanelControls.Status();
        StackPanel actions = Footer(root, status);
        Button close = WorkspacePanelControls.Button("关闭", (_, _) => dialog.Close());
        close.IsCancel = true;
        WorkspacePanelControls.AddRight(actions, close);

        using var lifetime = new CancellationTokenSource();
        CancellationToken cancellation = lifetime.Token;
        WindowsUpdateRelease? release = null;
        VerifiedWindowsUpdate? verified = null;
        bool closed = false;
        Button install = WorkspacePanelControls.Button("下载更新", accent: true);
        install.IsEnabled = false;
        WorkspacePanelControls.AddRight(actions, install);
        dialog.Closed += (_, _) => { closed = true; lifetime.Cancel(); };

        var content = new StackPanel();
        TextBlock headline = WorkspacePanelControls.Heading("正在检查更新…", 18);
        content.Children.Add(headline);
        var progress = new ProgressBar
        {
            Minimum = 0,
            Maximum = 1,
            Height = 6,
            Margin = new Thickness(0, 9, 0, 10),
            Visibility = Visibility.Collapsed
        };
        content.Children.Add(progress);
        var notes = new TextBlock
        {
            Foreground = RailTheme.Text,
            TextWrapping = TextWrapping.Wrap,
            Margin = new Thickness(0, 9, 0, 0)
        };
        content.Children.Add(notes);
        root.Children.Add(new ScrollViewer { Content = content, VerticalScrollBarVisibility = ScrollBarVisibility.Auto });
        dialog.Content = root;
        install.Click += async (_, _) => await Install();
        dialog.Loaded += async (_, _) =>
        {
            if (client is null)
            {
                headline.Text = "当前未配置更新源";
                return;
            }

            try
            {
                release = await client.CheckAsync(cancellation);
                if (closed)
                    return;
                if (release is null)
                {
                    headline.Text = "当前已是最新版本";
                    return;
                }

                headline.Text = $"可更新到 {release.Version} · {release.Size / (1024.0 * 1024):0.0} MB";
                notes.Text = release.Notes;
                install.IsEnabled = true;
            }
            catch (OperationCanceledException) when (closed)
            {
            }
            catch (Exception error)
            {
                if (!closed)
                {
                    headline.Text = "检查更新失败";
                    status.Text = error.Message;
                }
            }
        };
        dialog.ShowDialog();

        async Task Install()
        {
            if (client is null || release is null)
                return;
            install.IsEnabled = false;
            status.Text = string.Empty;
            try
            {
                if (verified is not null)
                {
                    await client.OpenInstallerAsync(verified, cancellation);
                    if (!closed)
                        status.Text = "已交给 Windows 安装程序。";
                    return;
                }

                progress.Value = 0;
                progress.Visibility = Visibility.Visible;
                verified = await client.DownloadAsync(release, new Progress<double>(value =>
                {
                    if (!closed)
                        progress.Value = Math.Clamp(value, 0, 1);
                }), cancellation);
                if (closed)
                    return;
                progress.Value = 1;
                status.Text = "已下载并校验。";
                install.Content = "打开安装程序";
            }
            catch (OperationCanceledException) when (closed)
            {
            }
            catch (Exception error)
            {
                if (!closed)
                {
                    progress.Visibility = Visibility.Collapsed;
                    status.Text = error.Message;
                }
            }
            finally
            {
                if (!closed)
                    install.IsEnabled = true;
            }
        }
    }
}
