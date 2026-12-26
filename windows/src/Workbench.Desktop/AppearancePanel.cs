using Microsoft.Win32;
using System.Globalization;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using Workbench.Data;

namespace Workbench.Desktop;

internal static partial class WorkspacePanels
{
    private static readonly (string Label, double? Ratio)[] AspectRatios =
        [("自动", null), ("16∶9", 16.0 / 9), ("16∶10", 16.0 / 10), ("4∶3", 4.0 / 3), ("3∶2", 1.5), ("1∶1", 1), ("21∶9", 21.0 / 9)];

    public static (WorkspaceStyle Style, WorkspaceOptions Options)? EditAppearance(Window owner, WorkspaceStyle style,
        WorkspaceOptions options)
    {
        var dialog = WorkspacePanelControls.Dialog(owner, "外观比例", 550, 610);
        var root = new DockPanel { Margin = new Thickness(18) };
        var fields = new StackPanel();
        TextBlock status = WorkspacePanelControls.Status();
        StackPanel actions = Footer(root, status);

        var mode = WorkspacePanelControls.Combo("侧栏卡片样式", ["默认", "紧凑", "仅图标"], (int)style.RailMode);
        AddField(fields, "侧栏样式", mode);
        var side = WorkspacePanelControls.Combo("侧栏位置", ["左侧", "右侧"], style.RailRight ? 1 : 0);
        AddField(fields, "侧栏位置", side);

        TextBox color = WorkspacePanelControls.TextBox("背景色", style.BackgroundColor);
        color.MaxLength = 7;
        AddField(fields, "背景色 · #RRGGBB", color);

        string? imagePath = style.BackgroundImagePath;
        var imageRow = new DockPanel();
        var imageName = RailTheme.Label(FileLabel(imagePath), 13, RailTheme.Muted);
        imageName.VerticalAlignment = VerticalAlignment.Center;
        imageName.Margin = new Thickness(0, 0, 8, 0);
        var imageActions = new StackPanel { Orientation = Orientation.Horizontal };
        Button browse = WorkspacePanelControls.Button("选图");
        Button clear = WorkspacePanelControls.Button("清除");
        browse.Click += (_, _) => PickImage();
        clear.Click += (_, _) => SetImage(null);
        clear.IsEnabled = imagePath is not null;
        WorkspacePanelControls.AddRight(imageActions, browse);
        WorkspacePanelControls.AddRight(imageActions, clear);
        DockPanel.SetDock(imageActions, Dock.Right);
        imageRow.Children.Add(imageActions);
        imageRow.Children.Add(imageName);
        AddField(fields, "背景图片", imageRow);

        var scale = new Slider
        {
            Minimum = 0.6,
            Maximum = 1,
            TickFrequency = 0.05,
            IsSnapToTickEnabled = true,
            Value = style.PrimaryScale,
            VerticalAlignment = VerticalAlignment.Center
        };
        System.Windows.Automation.AutomationProperties.SetName(scale, "主区显示比例");
        var scaleRow = new DockPanel();
        TextBlock scaleValue = RailTheme.Label(ScaleLabel(scale.Value), 13, RailTheme.Text);
        scaleValue.Width = 45;
        scaleValue.TextAlignment = TextAlignment.Right;
        DockPanel.SetDock(scaleValue, Dock.Right);
        scaleRow.Children.Add(scaleValue);
        scaleRow.Children.Add(scale);
        scale.ValueChanged += (_, _) => scaleValue.Text = ScaleLabel(scale.Value);
        AddField(fields, "主区显示比例", scaleRow);

        var ratios = AspectRatios.ToList();
        int preset = ratios.FindIndex(item => item.Ratio == style.AspectRatio);
        if (preset < 0 && style.AspectRatio is double currentRatio)
        {
            preset = ratios.Count;
            ratios.Add(($"{currentRatio:0.##}∶1", currentRatio));
        }
        ComboBox aspect = WorkspacePanelControls.Combo("主区宽高比", ratios.Select(item => item.Label), Math.Max(0, preset));
        AddField(fields, "主区宽高比", aspect);

        var dock = new CheckBox { Content = "显示 Dock", Foreground = RailTheme.Text, IsChecked = options.DockVisible };
        var hide = new CheckBox
        {
            Content = "Dock 自动隐藏",
            Foreground = RailTheme.Text,
            IsChecked = options.DockAutoHide,
            IsEnabled = options.DockVisible,
            Margin = new Thickness(18, 0, 0, 0)
        };
        dock.Checked += (_, _) => hide.IsEnabled = true;
        dock.Unchecked += (_, _) => hide.IsEnabled = false;
        var dockRow = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 3, 0, 4) };
        dockRow.Children.Add(dock);
        dockRow.Children.Add(hide);
        AddField(fields, "Dock", dockRow);

        root.Children.Add(new ScrollViewer
        {
            VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
            HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled,
            Content = fields
        });
        dialog.Content = root;

        (WorkspaceStyle Style, WorkspaceOptions Options)? result = null;
        AddDialogActions(dialog, actions, "应用", () =>
        {
            string hex = color.Text.Trim();
            if (!ValidColor(hex))
            {
                status.Text = "请输入六位十六进制色值，例如 #171A21。";
                Keyboard.Focus(color);
                return false;
            }

            result = (style with
            {
                RailMode = (RailMode)Math.Max(0, mode.SelectedIndex),
                RailRight = side.SelectedIndex == 1,
                BackgroundColor = hex.ToUpperInvariant(),
                BackgroundImagePath = imagePath,
                PrimaryScale = scale.Value,
                AspectRatio = ratios[Math.Max(0, aspect.SelectedIndex)].Ratio
            }, options with { DockVisible = dock.IsChecked == true, DockAutoHide = hide.IsChecked == true });
            return true;
        });

        return dialog.ShowDialog() == true ? result : null;

        void PickImage()
        {
            var picker = new OpenFileDialog
            {
                Title = "选择背景图片",
                Filter = "图片 (*.png;*.jpg;*.jpeg;*.bmp)|*.png;*.jpg;*.jpeg;*.bmp",
                CheckFileExists = true,
                Multiselect = false
            };
            if (picker.ShowDialog(dialog) == true)
                SetImage(picker.FileName);
        }

        void SetImage(string? path)
        {
            imagePath = path;
            imageName.Text = FileLabel(path);
            imageName.ToolTip = path;
            clear.IsEnabled = path is not null;
        }
    }

    public static string? PromptName(Window owner, string title, string initial = "")
    {
        var dialog = WorkspacePanelControls.Dialog(owner, title, 490, 205);
        dialog.MinHeight = Math.Min(180, dialog.MaxHeight);
        var root = new DockPanel { Margin = new Thickness(18) };
        TextBlock status = WorkspacePanelControls.Status();
        StackPanel actions = Footer(root, status);
        TextBox name = WorkspacePanelControls.TextBox("名称", initial);
        name.MaxLength = 120;
        var fields = new StackPanel();
        AddField(fields, "名称", name);
        root.Children.Add(fields);
        dialog.Content = root;
        dialog.Loaded += (_, _) => { Keyboard.Focus(name); name.SelectAll(); };
        AddDialogActions(dialog, actions, "保存", () =>
        {
            if (!string.IsNullOrWhiteSpace(name.Text))
                return true;
            status.Text = "请输入名称。";
            return false;
        });
        return dialog.ShowDialog() == true ? name.Text.Trim() : null;
    }

    public static (string Name, IReadOnlyList<Guid> Pins)? PickDockFolder(Window owner, IReadOnlyList<DockEntry> pins)
    {
        var dialog = WorkspacePanelControls.Dialog(owner, "整理 Dock 文件夹", 510, 420);
        var root = new DockPanel { Margin = new Thickness(18) };
        TextBlock status = WorkspacePanelControls.Status();
        StackPanel actions = Footer(root, status);
        var header = new StackPanel { Margin = new Thickness(0, 0, 0, 8) };
        TextBox name = WorkspacePanelControls.TextBox("文件夹名称");
        name.MaxLength = 120;
        AddField(header, "文件夹名称", name);
        DockPanel.SetDock(header, Dock.Top);
        root.Children.Add(header);
        ListBox list = WorkspacePanelControls.List("选择固定应用，可多选", nameof(DockEntry.Name), SelectionMode.Multiple);
        list.ItemsSource = pins.Where(pin => !pin.IsFolder).ToArray();
        root.Children.Add(list);
        dialog.Content = root;
        AddDialogActions(dialog, actions, "创建文件夹", () =>
        {
            if (!string.IsNullOrWhiteSpace(name.Text) && list.SelectedItems.Count >= 2)
                return true;
            status.Text = "输入文件夹名称，并选择至少两个固定应用。";
            return false;
        });
        return dialog.ShowDialog() == true
            ? (name.Text.Trim(), list.SelectedItems.OfType<DockEntry>().Select(entry => entry.Id).ToArray()) : null;
    }

    private static bool ValidColor(string value) => value.Length == 7 && value[0] == '#'
        && uint.TryParse(value.AsSpan(1), NumberStyles.AllowHexSpecifier, CultureInfo.InvariantCulture, out _);

    private static string ScaleLabel(double value) => $"{value:P0}";

    private static string FileLabel(string? path) => path is null ? "使用背景色" : System.IO.Path.GetFileName(path);

    private static void AddField(StackPanel container, string label, FrameworkElement control)
    {
        var field = new Grid { Margin = new Thickness(0, 0, 0, 11) };
        field.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(122) });
        field.ColumnDefinitions.Add(new ColumnDefinition());
        TextBlock caption = RailTheme.Label(label, 13, RailTheme.Muted);
        caption.VerticalAlignment = VerticalAlignment.Center;
        field.Children.Add(caption);
        Grid.SetColumn(control, 1);
        field.Children.Add(control);
        container.Children.Add(field);
    }

    private static StackPanel Footer(DockPanel root, TextBlock status)
    {
        var footer = new DockPanel { Margin = new Thickness(0, 8, 0, 0) };
        var actions = new StackPanel { Orientation = Orientation.Horizontal };
        DockPanel.SetDock(actions, Dock.Right);
        footer.Children.Add(actions);
        footer.Children.Add(status);
        DockPanel.SetDock(footer, Dock.Bottom);
        root.Children.Add(footer);
        return actions;
    }

    private static void AddDialogActions(Window dialog, StackPanel actions, string label, Func<bool> apply)
    {
        Button cancel = WorkspacePanelControls.Button("取消", (_, _) => dialog.DialogResult = false);
        cancel.IsCancel = true;
        WorkspacePanelControls.AddRight(actions, cancel);
        Button confirm = WorkspacePanelControls.Button(label, (_, _) =>
        {
            if (apply())
                dialog.DialogResult = true;
        }, accent: true);
        confirm.IsDefault = true;
        WorkspacePanelControls.AddRight(actions, confirm);
    }
}
