using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Input;
using Workbench.Windows;

namespace Workbench.Desktop;

internal static class WindowPicker
{
    private sealed record Item(WindowCandidate Candidate, string Caption);

    public static WindowCandidate? Pick(Window owner, IReadOnlyList<WindowCandidate> candidates, WindowSystem windows)
    {
        var dialog = new Window
        {
            Owner = owner,
            Title = "添加已打开的窗口",
            Width = 460,
            Height = 390,
            MinWidth = 320,
            MinHeight = 250,
            ShowInTaskbar = false,
            WindowStartupLocation = WindowStartupLocation.CenterOwner,
            Background = RailTheme.Background,
            Foreground = RailTheme.Text
        };

        var root = new DockPanel { Margin = new Thickness(12) };
        var footer = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            HorizontalAlignment = HorizontalAlignment.Right,
            Margin = new Thickness(0, 10, 0, 0)
        };
        DockPanel.SetDock(footer, Dock.Bottom);
        root.Children.Add(footer);

        var duplicateNames = candidates.GroupBy(candidate => (candidate.Title, candidate.Application))
            .Where(group => group.Skip(1).Any()).Select(group => group.Key).ToHashSet();
        var entries = new List<Item>(candidates.Count);
        foreach (WindowCandidate candidate in candidates)
        {
            string caption = $"{candidate.Title}  ·  {candidate.Application}";
            if (duplicateNames.Contains((candidate.Title, candidate.Application)))
            {
                if (windows.Read(candidate.Key) is { } current)
                    caption += $"  ·  左 {current.Bounds.Left}，上 {current.Bounds.Top}";
                caption += $"  ·  0x{candidate.Key.Handle:X}";
            }
            entries.Add(new Item(candidate, caption));
        }

        var list = new ListBox
        {
            Background = RailTheme.Panel,
            Foreground = RailTheme.Text,
            BorderBrush = RailTheme.Edge,
            ItemsSource = entries,
            DisplayMemberPath = nameof(Item.Caption)
        };
        AutomationProperties.SetName(list, "可添加的原生窗口");
        root.Children.Add(list);
        dialog.Content = root;

        Button cancel = RailTheme.Button("取消", (_, _) => dialog.DialogResult = false);
        cancel.IsCancel = true;
        footer.Children.Add(cancel);
        var accept = RailTheme.Button("添加", (_, _) =>
        {
            if (list.SelectedItem is Item)
                dialog.DialogResult = true;
        });
        accept.IsDefault = true;
        accept.IsEnabled = false;
        accept.Margin = new Thickness(8, 0, 0, 0);
        footer.Children.Add(accept);

        list.SelectionChanged += (_, _) => accept.IsEnabled = list.SelectedItem is Item;
        list.PreviewMouseLeftButtonUp += (_, args) =>
        {
            if (args.OriginalSource is DependencyObject source
                && ItemsControl.ContainerFromElement(list, source) is ListBoxItem row && row.DataContext is Item item)
            {
                list.SelectedItem = item;
                args.Handled = true;
                dialog.DialogResult = true;
            }
        };
        dialog.Loaded += (_, _) => Keyboard.Focus(list);
        return dialog.ShowDialog() == true && list.SelectedItem is Item selected ? selected.Candidate : null;
    }
}
