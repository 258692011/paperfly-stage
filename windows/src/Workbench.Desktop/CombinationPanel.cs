using System.Collections.Immutable;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using Workbench.Data;
using Workbench.Windows;

namespace Workbench.Desktop;

internal static partial class WorkspacePanels
{
    private sealed record CatalogRow(string Caption, LaunchableApp App);
    private sealed record SavedCardRow(string Caption, WorkspaceCard Card);

    public static WorkspaceDefinition? EditCombination(Window owner, WorkspaceDefinition? initial,
        Func<Task<IReadOnlyList<LaunchableApp>>> catalog, AppCatalog? iconCatalog = null)
    {
        using var lifetime = new CancellationTokenSource();
        var dialog = WorkspacePanelControls.Dialog(owner, initial is null ? "新建应用组合" : "编辑应用组合", 780, 580);
        dialog.MinWidth = Math.Min(610, dialog.MaxWidth);
        var root = new DockPanel { Margin = new Thickness(18) };
        var header = new StackPanel { Margin = new Thickness(0, 0, 0, 13) };
        TextBlock nameLabel = RailTheme.Label("组合名称", 13, RailTheme.Muted);
        header.Children.Add(nameLabel);
        TextBox name = WorkspacePanelControls.TextBox("组合名称", initial?.Name ?? string.Empty);
        name.MaxLength = 120;
        name.Margin = new Thickness(0, 5, 0, 0);
        header.Children.Add(name);
        DockPanel.SetDock(header, Dock.Top);
        root.Children.Add(header);

        var footer = new DockPanel { Margin = new Thickness(0, 13, 0, 0) };
        var buttons = new StackPanel { Orientation = Orientation.Horizontal };
        DockPanel.SetDock(buttons, Dock.Right);
        footer.Children.Add(buttons);
        TextBlock status = WorkspacePanelControls.Status();
        footer.Children.Add(status);
        DockPanel.SetDock(footer, Dock.Bottom);
        root.Children.Add(footer);

        Button cancel = WorkspacePanelControls.Button("取消", (_, _) => dialog.DialogResult = false);
        cancel.IsCancel = true;
        WorkspacePanelControls.AddRight(buttons, cancel);
        Button save = WorkspacePanelControls.Button("保存组合", accent: true);
        save.IsDefault = true;
        WorkspacePanelControls.AddRight(buttons, save);

        var columns = new Grid();
        columns.ColumnDefinitions.Add(new ColumnDefinition());
        columns.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(14) });
        columns.ColumnDefinitions.Add(new ColumnDefinition());
        root.Children.Add(columns);

        var available = new DockPanel();
        TextBlock directory = WorkspacePanelControls.Heading("可添加的应用", 16);
        DockPanel.SetDock(directory, Dock.Top);
        available.Children.Add(directory);
        TextBox search = WorkspacePanelControls.TextBox("搜索可添加的应用");
        search.Margin = new Thickness(0, 7, 0, 7);
        search.ToolTip = "搜索应用名称";
        DockPanel.SetDock(search, Dock.Top);
        available.Children.Add(search);
        Button add = WorkspacePanelControls.Button("添加选中的应用");
        add.Margin = new Thickness(0, 8, 0, 0);
        DockPanel.SetDock(add, Dock.Bottom);
        available.Children.Add(add);
        ListBox appList = WorkspacePanelControls.List("应用目录，可多选", nameof(CatalogRow.Caption), SelectionMode.Multiple);
        if (iconCatalog is not null)
            WorkspacePanelControls.UseIcons<CatalogRow>(appList,
                (row, token) => new ValueTask<WindowIcon?>(iconCatalog.TryGetIconAsync(row.App.Target, token)), lifetime.Token);
        available.Children.Add(appList);
        columns.Children.Add(available);

        var selection = new DockPanel();
        TextBlock selectedTitle = WorkspacePanelControls.Heading("组合中的卡片", 16);
        selectedTitle.Margin = new Thickness(0, 0, 0, 7);
        DockPanel.SetDock(selectedTitle, Dock.Top);
        selection.Children.Add(selectedTitle);
        var arrange = new WrapPanel { Margin = new Thickness(0, 8, 0, 0) };
        DockPanel.SetDock(arrange, Dock.Bottom);
        selection.Children.Add(arrange);
        ListBox selectionList = WorkspacePanelControls.List("已选卡片", nameof(SavedCardRow.Caption));
        selection.Children.Add(selectionList);
        Grid.SetColumn(selection, 2);
        columns.Children.Add(selection);

        Button up = ActionButton("上移");
        Button down = ActionButton("下移");
        Button setPrimary = ActionButton("设为主卡");
        Button remove = ActionButton("移除卡片");

        dialog.Content = root;
        List<WorkspaceCard> cards = initial?.Cards.ToList() ?? [];
        Guid? primaryId = initial?.PrimaryCardId ?? cards.FirstOrDefault()?.Id;
        WorkspaceDefinition? result = null;
        IReadOnlyList<LaunchableApp> applications = [];
        bool closed = false;
        dialog.Closed += (_, _) => { closed = true; lifetime.Cancel(); };
        dialog.Loaded += async (_, _) =>
        {
            Keyboard.Focus(name);
            status.Text = "正在读取应用目录…";
            try
            {
                applications = await catalog();
                if (!closed)
                {
                    status.Text = string.Empty;
                    RenderAvailable();
                }
            }
            catch (Exception error)
            {
                if (!closed)
                    status.Text = error.Message;
            }
        };

        search.TextChanged += (_, _) => RenderAvailable();
        name.TextChanged += (_, _) => RefreshButtons();
        appList.SelectionChanged += (_, _) => RefreshButtons();
        selectionList.SelectionChanged += (_, _) => RefreshButtons();
        save.Click += (_, _) => Save();
        add.Click += (_, _) => AddSelected();
        up.Click += (_, _) => Move(-1);
        down.Click += (_, _) => Move(1);
        setPrimary.Click += (_, _) => SetPrimary();
        remove.Click += (_, _) => RemoveCard();
        RenderAvailable();
        RenderSelected();
        return dialog.ShowDialog() == true ? result : null;

        Button ActionButton(string label)
        {
            Button button = WorkspacePanelControls.Button(label);
            button.Margin = new Thickness(0, 0, 5, 4);
            arrange.Children.Add(button);
            return button;
        }

        void RenderAvailable()
        {
            string filter = search.Text.Trim();
            appList.ItemsSource = applications.OrderBy(app => app.Name, StringComparer.CurrentCultureIgnoreCase)
                .Where(app => app.Name.Contains(filter, StringComparison.CurrentCultureIgnoreCase)
                    && !cards.Any(card => card.Members.Any(member => member.LaunchTarget.Matches(app.Target))))
                .Select(app => new CatalogRow(app.Name, app)).ToArray();
            RefreshButtons();
        }

        void RenderSelected(Guid? keepSelection = null)
        {
            SavedCardRow[] rows = cards.Select(card => new SavedCardRow(
                (card.Id == primaryId ? "主卡  ·  " : string.Empty)
                + string.Join(" / ", card.Members.Select(member => member.Name)), card)).ToArray();
            selectionList.ItemsSource = rows;
            selectionList.SelectedItem = rows.FirstOrDefault(row => row.Card.Id == keepSelection);
            RefreshButtons();
        }

        void RefreshButtons()
        {
            int index = selectionList.SelectedIndex;
            save.IsEnabled = cards.Count > 0 && !string.IsNullOrWhiteSpace(name.Text);
            add.IsEnabled = appList.SelectedItems.Count > 0;
            up.IsEnabled = index > 0;
            down.IsEnabled = index >= 0 && index < cards.Count - 1;
            remove.IsEnabled = index >= 0;
            setPrimary.IsEnabled = selectionList.SelectedItem is SavedCardRow row && row.Card.Id != primaryId;
        }

        void AddSelected()
        {
            Guid? lastAdded = null;
            foreach (CatalogRow row in appList.SelectedItems.OfType<CatalogRow>().ToArray())
            {
                if (cards.Any(card => card.Members.Any(member => member.LaunchTarget.Matches(row.App.Target))))
                    continue;
                WorkspaceCard card = WorkspaceCard.Single(new AppTarget(Guid.NewGuid(), row.App.Name, row.App.Target));
                cards.Add(card);
                primaryId ??= card.Id;
                lastAdded = card.Id;
            }
            RenderAvailable();
            RenderSelected(lastAdded);
        }

        void Move(int delta)
        {
            int index = selectionList.SelectedIndex;
            int adjacent = index + delta;
            if (index < 0 || adjacent < 0 || adjacent >= cards.Count)
                return;
            Guid keep = cards[index].Id;
            (cards[index], cards[adjacent]) = (cards[adjacent], cards[index]);
            RenderSelected(keep);
        }

        void SetPrimary()
        {
            if (selectionList.SelectedItem is not SavedCardRow row)
                return;
            primaryId = row.Card.Id;
            RenderSelected(primaryId);
        }

        void RemoveCard()
        {
            int index = selectionList.SelectedIndex;
            if (index < 0)
                return;
            Guid removedId = cards[index].Id;
            cards.RemoveAt(index);
            if (primaryId == removedId)
                primaryId = cards.FirstOrDefault()?.Id;
            RenderAvailable();
            RenderSelected(cards.ElementAtOrDefault(index)?.Id ?? cards.LastOrDefault()?.Id);
        }

        void Save()
        {
            if (cards.Count == 0 || string.IsNullOrWhiteSpace(name.Text))
                return;
            WorkspaceDefinition original = initial ?? WorkspaceDefinition.CreateEmpty();
            result = original with
            {
                Name = name.Text.Trim(),
                Cards = cards.ToImmutableArray(),
                PrimaryCardId = primaryId
            };
            dialog.DialogResult = true;
        }
    }
}
