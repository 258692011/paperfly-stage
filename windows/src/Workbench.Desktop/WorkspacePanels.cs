using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using Workbench.Windows;

namespace Workbench.Desktop;

internal sealed record ApplicationSelection(WindowCandidate? Running, LaunchableApp? Installed);

internal static partial class WorkspacePanels
{
    private sealed record PickerRow(string Caption, ApplicationSelection Selection);

    public static ApplicationSelection? PickApplication(Window owner, IReadOnlyList<WindowCandidate> running,
        Func<Task<IReadOnlyList<LaunchableApp>>> catalog, Func<WindowCandidate, long>? recentWindow = null,
        Func<LaunchableApp, long>? recentApplication = null, AppCatalog? iconCatalog = null,
        WindowSystem? windows = null)
    {
        var dialog = WorkspacePanelControls.Dialog(owner, "添加应用", 620, 535);
        var root = new DockPanel { Margin = new Thickness(18) };
        bool installedSelected = running.Count == 0;
        bool closed = false;
        bool catalogReady = false;
        string? catalogError = null;
        IReadOnlyList<LaunchableApp> apps = [];
        using var lifetime = new CancellationTokenSource();
        var duplicates = running.GroupBy(window => (window.Title, window.Application))
            .Where(group => group.Skip(1).Any()).Select(group => group.Key).ToHashSet();

        var header = new StackPanel { Margin = new Thickness(0, 0, 0, 9) };
        var switcher = new StackPanel { Orientation = Orientation.Horizontal };
        var runningTab = new RadioButton
        {
            Content = "已打开的窗口",
            Foreground = RailTheme.Text,
            Padding = new Thickness(4, 3, 4, 3),
            GroupName = "PickerTargetType",
            IsChecked = !installedSelected
        };
        var installedTab = new RadioButton
        {
            Content = "已安装的应用",
            Foreground = RailTheme.Text,
            Padding = new Thickness(4, 3, 4, 3),
            Margin = new Thickness(14, 0, 0, 0),
            GroupName = "PickerTargetType",
            IsChecked = installedSelected
        };
        switcher.Children.Add(runningTab);
        switcher.Children.Add(installedTab);
        header.Children.Add(switcher);

        var filters = new DockPanel { Margin = new Thickness(0, 12, 0, 0) };
        string[] runningOrders = ["最近使用", "名称"];
        string[] installedOrders = ["最近使用", "名称", "最近安装"];
        ComboBox sort = WorkspacePanelControls.Combo("排序", installedSelected ? installedOrders : runningOrders);
        sort.Width = 125;
        sort.Margin = new Thickness(10, 0, 0, 0);
        DockPanel.SetDock(sort, Dock.Right);
        filters.Children.Add(sort);
        TextBox search = WorkspacePanelControls.TextBox("搜索窗口或应用");
        search.ToolTip = "搜索窗口或应用名称";
        filters.Children.Add(search);
        header.Children.Add(filters);
        DockPanel.SetDock(header, Dock.Top);
        root.Children.Add(header);

        ListBox list = WorkspacePanelControls.List("可添加的窗口或应用", nameof(PickerRow.Caption));
        if (iconCatalog is not null || windows is not null)
            WorkspacePanelControls.UseIcons<PickerRow>(list, (row, token) => LoadPickerIcon(row, token), lifetime.Token);
        TextBlock status = WorkspacePanelControls.Status();
        var footer = new DockPanel { Margin = new Thickness(0, 12, 0, 0) };
        var actions = new StackPanel { Orientation = Orientation.Horizontal };
        DockPanel.SetDock(actions, Dock.Right);
        footer.Children.Add(actions);
        footer.Children.Add(status);
        Button cancel = WorkspacePanelControls.Button("取消", (_, _) => dialog.DialogResult = false);
        cancel.IsCancel = true;
        WorkspacePanelControls.AddRight(actions, cancel);
        Button select = WorkspacePanelControls.Button("添加", (_, _) => Accept(), accent: true);
        select.IsEnabled = false;
        select.IsDefault = true;
        WorkspacePanelControls.AddRight(actions, select);
        DockPanel.SetDock(footer, Dock.Bottom);
        root.Children.Add(footer);
        root.Children.Add(list);
        dialog.Content = root;

        ApplicationSelection? result = null;
        runningTab.Checked += (_, _) => ChooseSource(false);
        installedTab.Checked += (_, _) => ChooseSource(true);
        sort.SelectionChanged += (_, _) => Render();
        search.TextChanged += (_, _) => Render();
        list.SelectionChanged += (_, _) => select.IsEnabled = list.SelectedItem is PickerRow;
        list.PreviewMouseLeftButtonUp += (_, e) =>
        {
            if (e.OriginalSource is DependencyObject source
                && ItemsControl.ContainerFromElement(list, source) is ListBoxItem { Content: PickerRow row })
            {
                list.SelectedItem = row;
                e.Handled = true;
                Accept();
            }
        };
        list.PreviewKeyDown += (_, e) =>
        {
            if (e.Key != Key.Enter)
                return;
            e.Handled = true;
            Accept();
        };

        dialog.Closed += (_, _) => { closed = true; lifetime.Cancel(); };
        dialog.Loaded += async (_, _) =>
        {
            Keyboard.Focus(search);
            try
            {
                apps = await catalog();
            }
            catch (Exception error)
            {
                catalogError = error.Message;
            }
            catalogReady = true;
            if (!closed)
                Render();
        };
        Render();
        return dialog.ShowDialog() == true ? result : null;

        ValueTask<WindowIcon?> LoadPickerIcon(PickerRow row, CancellationToken token)
        {
            if (row.Selection.Running is WindowCandidate active && windows is not null)
                return new ValueTask<WindowIcon?>(windows.TryGetIcon(active.Key));
            if (row.Selection.Installed is LaunchableApp app && iconCatalog is not null)
                return new ValueTask<WindowIcon?>(iconCatalog.TryGetIconAsync(app.Target, token));
            return ValueTask.FromResult<WindowIcon?>(null);
        }

        void ChooseSource(bool showInstalled)
        {
            installedSelected = showInstalled;
            int order = sort.SelectedIndex;
            sort.ItemsSource = showInstalled ? installedOrders : runningOrders;
            sort.SelectedIndex = order == 1 ? 1 : 0;
            Render();
        }

        void Accept()
        {
            if (list.SelectedItem is not PickerRow row)
                return;
            result = row.Selection;
            dialog.DialogResult = true;
        }

        void Render()
        {
            string term = search.Text.Trim();
            PickerRow[] rows = installedSelected ? InstalledRows() : RunningRows();
            list.ItemsSource = rows.Where(row => row.Caption.Contains(term, StringComparison.CurrentCultureIgnoreCase)).ToArray();
            status.Text = installedSelected && !catalogReady ? "正在读取应用目录…"
                : installedSelected && catalogError is not null ? catalogError
                : list.Items.Count == 0 ? "没有匹配的项目" : string.Empty;
        }

        PickerRow[] InstalledRows()
        {
            IEnumerable<LaunchableApp> sorted = sort.SelectedIndex switch
            {
                1 => apps.OrderBy(app => app.Name, StringComparer.CurrentCultureIgnoreCase),
                2 => apps.OrderByDescending(app => app.AddedAt).ThenBy(app => app.Name, StringComparer.CurrentCultureIgnoreCase),
                _ => apps.OrderByDescending(app => recentApplication?.Invoke(app) ?? 0)
                    .ThenBy(app => app.Name, StringComparer.CurrentCultureIgnoreCase)
            };
            return sorted.Select(app => new PickerRow(app.Name, new ApplicationSelection(null, app))).ToArray();
        }

        PickerRow[] RunningRows()
        {
            IEnumerable<WindowCandidate> sorted = sort.SelectedIndex == 1
                ? running.OrderBy(window => window.Title, StringComparer.CurrentCultureIgnoreCase)
                : running.OrderByDescending(window => recentWindow?.Invoke(window) ?? 0);
            return sorted.Select(window =>
            {
                string caption = $"{window.Title}  ·  {window.Application}";
                if (duplicates.Contains((window.Title, window.Application)))
                    caption += $"  ·  0x{window.Key.Handle:X}";
                return new PickerRow(caption, new ApplicationSelection(window, null));
            }).ToArray();
        }
    }
}
