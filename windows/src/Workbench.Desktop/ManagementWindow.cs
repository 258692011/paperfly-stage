using System.Windows;
using System.Windows.Controls;
using System.Windows.Interop;
using Workbench.Data;

namespace Workbench.Desktop;

internal sealed class ManagementWindow : Window
{
    private readonly Func<WorkspaceLibrary> library;
    private readonly Func<Task> continueCurrent;
    private readonly Func<WorkspaceDefinition, Task> open;
    private readonly Func<Window, WorkspaceDefinition?, Task> edit;
    private readonly Func<WorkspaceDefinition, Task> delete;
    private readonly Func<WorkspaceDefinition, Task> shortcut;
    private readonly StackPanel current = new();
    private readonly StackPanel combinations = new();
    private readonly TextBlock status = WorkspacePanelControls.Status();
    private bool busy;

    public ManagementWindow(Func<WorkspaceLibrary> library, Func<Task> continueCurrent,
        Func<WorkspaceDefinition, Task> open, Func<Window, WorkspaceDefinition?, Task> edit,
        Func<WorkspaceDefinition, Task> delete, Func<WorkspaceDefinition, Task> shortcut, Func<Window, Task>? updates = null)
    {
        this.library = library;
        this.continueCurrent = continueCurrent;
        this.open = open;
        this.edit = edit;
        this.delete = delete;
        this.shortcut = shortcut;

        Title = "开放工作台";
        Width = 760;
        Height = 590;
        MinWidth = 480;
        MinHeight = 380;
        WindowStartupLocation = WindowStartupLocation.CenterScreen;
        Background = RailTheme.Background;
        Foreground = RailTheme.Text;
        FontSize = 14;
        Loaded += (_, _) => WorkspacePanelControls.FitToMonitor(this, new WindowInteropHelper(this).Handle);

        var root = new DockPanel { Margin = new Thickness(25, 22, 25, 18) };
        var header = new DockPanel { Margin = new Thickness(0, 0, 0, 18) };
        if (updates is not null)
        {
            Button checkUpdates = WorkspacePanelControls.Button("软件更新", async (_, _) => await Run(() => updates(this)));
            DockPanel.SetDock(checkUpdates, Dock.Right);
            header.Children.Add(checkUpdates);
        }
        header.Children.Add(WorkspacePanelControls.Heading(Title, 27));
        DockPanel.SetDock(header, Dock.Top);
        root.Children.Add(header);

        status.Margin = new Thickness(0, 10, 0, 0);
        DockPanel.SetDock(status, Dock.Bottom);
        root.Children.Add(status);

        var content = new StackPanel();
        content.Children.Add(current);
        var row = new DockPanel { Margin = new Thickness(0, 25, 0, 9) };
        Button create = WorkspacePanelControls.Button("新建组合", async (_, _) => await Run(() => edit(this, null)));
        DockPanel.SetDock(create, Dock.Right);
        row.Children.Add(create);
        TextBlock groupTitle = WorkspacePanelControls.Heading("应用组合", 19);
        groupTitle.VerticalAlignment = VerticalAlignment.Center;
        row.Children.Add(groupTitle);
        content.Children.Add(row);
        content.Children.Add(combinations);
        root.Children.Add(new ScrollViewer
        {
            VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
            HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled,
            Content = content
        });
        Content = root;
        Refresh();
    }

    public void SetStatus(string message) => status.Text = message;

    public void Refresh()
    {
        WorkspaceLibrary snapshot = library();
        current.Children.Clear();
        combinations.Children.Clear();

        WorkspaceDefinition draft = snapshot.Current;
        var draftContent = new DockPanel();
        Button enter = WorkspacePanelControls.Button(draft.Cards.IsEmpty ? "进入工作台" : "继续工作台",
            async (_, _) => await Run(continueCurrent), accent: true);
        enter.VerticalAlignment = VerticalAlignment.Center;
        enter.Margin = new Thickness(12, 0, 0, 0);
        DockPanel.SetDock(enter, Dock.Right);
        draftContent.Children.Add(enter);
        draftContent.Children.Add(Summary("当前工作台", draft));
        current.Children.Add(RowBorder(draftContent));

        if (snapshot.Saved.IsEmpty)
        {
            TextBlock empty = RailTheme.Label("还没有保存的组合", 14, RailTheme.Muted);
            empty.Margin = new Thickness(0, 12, 0, 0);
            combinations.Children.Add(empty);
            return;
        }

        foreach (WorkspaceDefinition combination in snapshot.Saved)
        {
            var body = new StackPanel();
            body.Children.Add(Summary(combination.Name, combination));
            var actions = new WrapPanel { Margin = new Thickness(0, 10, 0, 0) };
            AddAction(actions, "打开", () => open(combination), true);
            AddAction(actions, "编辑", () => edit(this, combination));
            AddAction(actions, "创建桌面快捷方式", () => shortcut(combination));
            AddAction(actions, "删除", () => ConfirmDelete(combination));
            body.Children.Add(actions);
            Border container = RowBorder(body);
            container.Margin = new Thickness(0, 0, 0, 9);
            combinations.Children.Add(container);
        }
    }

    private async Task ConfirmDelete(WorkspaceDefinition combination)
    {
        MessageBoxResult result = MessageBox.Show(this, $"删除组合「{combination.Name}」？",
            Title, MessageBoxButton.YesNo, MessageBoxImage.Warning, MessageBoxResult.No);
        if (result == MessageBoxResult.Yes)
            await delete(combination);
    }

    private void AddAction(Panel container, string label, Func<Task> execute, bool accent = false)
    {
        Button button = WorkspacePanelControls.Button(label, async (_, _) => await Run(execute), accent);
        button.Margin = new Thickness(0, 0, 8, 4);
        container.Children.Add(button);
    }

    private async Task Run(Func<Task> operation)
    {
        if (busy)
            return;

        busy = true;
        SetStatus(string.Empty);
        try
        {
            await operation();
        }
        catch (Exception error)
        {
            SetStatus(error.Message);
        }
        finally
        {
            busy = false;
            Refresh();
        }
    }

    private static StackPanel Summary(string title, WorkspaceDefinition combination)
    {
        string[] names = combination.Cards.SelectMany(card => card.Members).Select(member => member.Name).ToArray();
        var summary = new StackPanel();
        summary.Children.Add(WorkspacePanelControls.Heading(title, 17));
        TextBlock detail = RailTheme.Label(names.Length == 0 ? "空工作台" : string.Join("、", names), 13, RailTheme.Muted);
        detail.Margin = new Thickness(0, 5, 0, 0);
        detail.ToolTip = detail.Text;
        summary.Children.Add(detail);
        return summary;
    }

    private static Border RowBorder(UIElement child) => new()
    {
        Background = RailTheme.Panel,
        BorderBrush = RailTheme.Edge,
        BorderThickness = new Thickness(1),
        Padding = new Thickness(13),
        CornerRadius = new CornerRadius(10),
        Child = child
    };
}
