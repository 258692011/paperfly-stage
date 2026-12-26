using System.IO;
using System.Windows;
using System.Windows.Threading;
using Workbench.Data;
using Workbench.Windows;

namespace Workbench.Desktop;

internal sealed class AppCoordinator : IDisposable
{
    private readonly Application application;
    private readonly WindowSystem windows = new();
    private readonly AppCatalog catalog;
    private readonly WorkspaceRepository repository = new();
    private readonly DispatcherTimer saveTimer = new() { Interval = TimeSpan.FromMilliseconds(350) };
    private readonly SemaphoreSlim navigation = new(1, 1);
    private readonly TaskCompletionSource ready = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private WorkspaceLibrary library = WorkspaceLibrary.Empty();
    private ManagementWindow? home;
    private RailWindow? stage;
    private bool dirty;
    private Task<bool>? saveInFlight;
    private bool quitting;
    private string? startupProblem;

    public AppCoordinator(Application application)
    {
        this.application = application;
        catalog = new AppCatalog(windows);
        saveTimer.Tick += async (_, _) => await SaveAsync();
    }

    public async Task StartAsync(Guid route)
    {
        try
        {
            library = await repository.LoadAsync();
        }
        catch (Exception error) when (IsFileFailure(error))
        {
            startupProblem = $"无法读取工作台配置。原文件已保留。{error.Message}";
        }
        ready.TrySetResult();
        if (route != Guid.Empty)
            await RouteAsync(route);
        else if (!library.Current.Cards.IsEmpty)
            await ShowStageAsync();
        else
            ShowHome();
    }

    public async Task RouteAsync(Guid id)
    {
        await ready.Task;
        await navigation.WaitAsync();
        try
        {
            if (quitting)
                return;
            if (id == Guid.Empty)
            {
                if (stage is not null)
                    stage.Resume();
                else
                    ShowHome();
            }
            else if (library.FindSaved(id) is WorkspaceDefinition saved)
            {
                await OpenAsync(saved);
            }
            else
            {
                const string message = "此快捷方式对应的组合已移除或不可用。";
                if (stage is not null)
                    stage.SetStatus(message);
                else
                {
                    ShowHome();
                    home?.SetStatus(message);
                }
            }
        }
        finally
        {
            navigation.Release();
        }
    }

    private void ShowHome()
    {
        if (home is null)
        {
            home = new ManagementWindow(() => library, ShowStageAsync, OpenAsync, EditAsync, DeleteAsync, ShortcutAsync,
                owner => { WorkspacePanels.CheckUpdates(owner, StageDiagnostics.Updates()); return Task.CompletedTask; });
            home.Closed += async (_, _) =>
            {
                home = null;
                if (stage is null && !quitting)
                    await QuitAsync();
            };
        }
        home.Refresh();
        home.Show();
        home.Activate();
        if (startupProblem is not null)
            home.SetStatus(startupProblem);
    }

    private Task ShowStageAsync()
    {
        if (quitting || stage is not null)
            return Task.CompletedTask;
        var controller = new WorkspaceController(windows, catalog, library.Current);
        controller.Changed += current =>
        {
            library = library.WithCurrent(current);
            QueueSave();
        };
        stage = new RailWindow(windows, catalog, controller, ReturnHomeAsync, SaveCurrentAsAsync, OverwriteSavedAsync, QuitAsync);
        home?.Hide();
        stage.Show();
        return Task.CompletedTask;
    }

    private async Task OpenAsync(WorkspaceDefinition saved)
    {
        await ReleaseStageAsync();
        if (library.FindSaved(saved.Id) is null || quitting)
            return;
        library = library.Activate(saved.Id);
        QueueSave();
        await ShowStageAsync();
    }

    private async Task EditAsync(Window owner, WorkspaceDefinition? initial)
    {
        WorkspaceDefinition? edited = WorkspacePanels.EditCombination(owner, initial, () => catalog.DiscoverAsync(), iconCatalog: catalog);
        if (edited is null)
            return;
        library = initial is null ? library.AddSaved(edited) : library.ReplaceSaved(edited);
        QueueSave();
        home?.Refresh();
        await SaveAsync();
    }

    private async Task DeleteAsync(WorkspaceDefinition saved)
    {
        library = library.RemoveSaved(saved.Id);
        QueueSave();
        home?.Refresh();
        await SaveAsync();
    }

    private async Task ShortcutAsync(WorkspaceDefinition saved)
    {
        if (!await SaveAsync())
            return;
        try
        {
            string? path = await WorkspaceShortcuts.CreateAsync(saved.Id, saved.Name);
            home?.SetStatus(path is null ? "无法创建桌面快捷方式。" : "桌面快捷方式已创建。");
        }
        catch (Exception error) when (IsFileFailure(error))
        {
            home?.SetStatus($"无法创建桌面快捷方式。{error.Message}");
        }
    }

    private async Task SaveCurrentAsAsync(Window owner)
    {
        if (library.Current.Cards.IsEmpty)
        {
            stage?.SetStatus("先添加应用，再保存组合。");
            return;
        }
        string? name = WorkspacePanels.PromptName(owner, "保存应用组合", library.Current.Name);
        if (name is null)
            return;
        library = library.SaveCurrentAs(name);
        QueueSave();
        if (await SaveAsync())
            stage?.SetStatus($"已保存组合「{name}」。");
    }

    private async Task OverwriteSavedAsync(Window owner)
    {
        if (library.Current.Cards.IsEmpty || library.Saved.IsEmpty)
        {
            stage?.SetStatus("覆盖组合需要已有应用和一个已保存的组合。");
            return;
        }

        WorkspaceDefinition? destination = ChooseSavedCombination(owner, library);
        if (destination is null || MessageBox.Show(owner, $"用当前工作台覆盖「{destination.Name}」？",
            "覆盖应用组合", MessageBoxButton.YesNo, MessageBoxImage.Question, MessageBoxResult.No) != MessageBoxResult.Yes)
            return;
        if (library.FindSaved(destination.Id) is null)
            return;
        library = library.OverwriteSavedWithCurrent(destination.Id);
        QueueSave();
        if (await SaveAsync())
            stage?.SetStatus($"已覆盖组合「{destination.Name}」。");
    }

    private static WorkspaceDefinition? ChooseSavedCombination(Window owner, WorkspaceLibrary data)
    {
        var dialog = new Window
        {
            Owner = owner, Title = "选择要覆盖的组合", Width = 390, Height = 310,
            ShowInTaskbar = false, WindowStartupLocation = WindowStartupLocation.CenterOwner,
            Background = RailTheme.Background, ResizeMode = ResizeMode.NoResize
        };
        var panel = new System.Windows.Controls.DockPanel { Margin = new Thickness(12) };
        var items = new System.Windows.Controls.ListBox
        {
            ItemsSource = data.Saved, DisplayMemberPath = nameof(WorkspaceDefinition.Name),
            Background = RailTheme.Panel, Foreground = RailTheme.Text, BorderBrush = RailTheme.Edge
        };
        var choose = RailTheme.Button("继续", (_, _) => dialog.DialogResult = true);
        choose.IsDefault = true;
        choose.IsEnabled = false;
        choose.Margin = new Thickness(0, 8, 0, 0);
        items.SelectionChanged += (_, _) => choose.IsEnabled = items.SelectedItem is not null;
        System.Windows.Controls.DockPanel.SetDock(choose, System.Windows.Controls.Dock.Bottom);
        panel.Children.Add(choose);
        panel.Children.Add(items);
        dialog.Content = panel;
        return dialog.ShowDialog() == true ? items.SelectedItem as WorkspaceDefinition : null;
    }

    private async Task ReturnHomeAsync()
    {
        await ReleaseStageAsync();
        if (!quitting)
        {
            ShowHome();
            await SaveAsync();
        }
    }

    private async Task ReleaseStageAsync()
    {
        if (stage is not RailWindow previous)
            return;
        await previous.ReleaseAsync();
        if (stage == previous)
            stage = null;
    }

    private async Task QuitAsync()
    {
        if (quitting)
            return;
        quitting = true;
        await ReleaseStageAsync();
        bool pending = dirty || saveInFlight is not null;
        if (!await SaveAsync() && pending)
        {
            quitting = false;
            ShowHome();
            home?.SetStatus("有尚未保存的工作台更改。再次退出可以重试写入。");
            if (home is null || MessageBox.Show(home, "配置未写入。要放弃本次尚未保存的更改并退出吗？",
                "退出工作台", MessageBoxButton.YesNo, MessageBoxImage.Question, MessageBoxResult.No) != MessageBoxResult.Yes)
                return;
            quitting = true;
        }
        application.Shutdown();
    }

    private void QueueSave()
    {
        dirty = true;
        saveTimer.Stop();
        saveTimer.Start();
    }

    private async Task<bool> SaveAsync()
    {
        saveTimer.Stop();
        if (!dirty)
            return saveInFlight is Task<bool> existing ? await existing : startupProblem is null;
        dirty = false;
        Task<bool> write = StoreAsync(library);
        saveInFlight = write;
        bool saved = await write;
        if (saveInFlight == write)
            saveInFlight = null;
        return saved;
    }

    private async Task<bool> StoreAsync(WorkspaceLibrary snapshot)
    {
        try
        {
            await repository.SaveAsync(snapshot);
            return true;
        }
        catch (Exception error) when (IsFileFailure(error))
        {
            dirty = true;
            string message = $"工作台配置尚未保存。{error.Message}";
            stage?.SetStatus(message);
            home?.SetStatus(message);
            return false;
        }
    }

    private static bool IsFileFailure(Exception error) => error is IOException or InvalidDataException or UnauthorizedAccessException
        or System.Text.Json.JsonException or InvalidOperationException or NotSupportedException;

    public void Dispose()
    {
        saveTimer.Stop();
        windows.Dispose();
    }
}
