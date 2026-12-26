using System.Collections.Immutable;
using System.ComponentModel;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Threading;
using Workbench.Core;
using Workbench.Data;
using Workbench.Windows;

namespace Workbench.Desktop;

internal sealed partial class RailWindow : Window
{
    private readonly WindowSystem windows;
    private readonly AppCatalog catalog;
    private readonly WorkspaceController controller;
    private readonly WindowSession session;
    private readonly Func<Task> returnHome;
    private readonly Func<Window, Task> saveCombination;
    private readonly Func<Window, Task> overwriteCombination;
    private readonly Func<Task> quit;
    private readonly DispatcherTimer timer = new(DispatcherPriority.Background);
    private readonly DockPanel surface = new();
    private readonly Grid header = new();
    private readonly StackPanel primaryPanel = new();
    private readonly StackPanel tiles = new();
    private readonly StackPanel footer = new();
    private readonly ScrollViewer viewport;
    private readonly TextBlock status = RailTheme.Label(string.Empty, 12, RailTheme.Muted);
    private readonly Button mainButton;
    private readonly Button bottomMenu;
    private readonly List<PreviewTile> previews = [];
    private readonly HashSet<Guid> iconOnly = [];
    private readonly TaskCompletionSource closed = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private StageLayout? layout;
    private MonitorInfo? monitor;
    private string? preferredMonitor;
    private PaneLayout? panes;
    private nint handle;
    private long nextInspection;
    private bool showPreviews = true;
    private bool fullscreen;
    private bool closing;
    private bool readyToClose;
    private bool placementRequested = true;
    private bool renderRequested = true;
    private bool initialized;
    private bool previousActive;
    private bool pickerOpen;
    private bool addHotkeyRegistered;
    private HwndSource? messages;
    private const int AddHotkeyId = 0x421;
    private int selectionGeneration;

    public RailWindow(WindowSystem windows, AppCatalog catalog, WorkspaceController controller,
        Func<Task> returnHome, Func<Window, Task> saveCombination, Func<Window, Task> overwriteCombination, Func<Task> quit)
    {
        this.windows = windows;
        this.catalog = catalog;
        this.controller = controller;
        this.returnHome = returnHome;
        this.saveCombination = saveCombination;
        this.overwriteCombination = overwriteCombination;
        this.quit = quit;
        session = new WindowSession(windows) { AcceptManualPlacement = AcceptFreeformMove };
        session.StatusChanged += SetStatus;
        controller.Status += SetStatus;
        controller.Changed += _ => RequestRender();
        controller.BindingsChanged += RequestRender;
        Title = "开放工作台";
        Width = 232;
        Height = 640;
        WindowStartupLocation = WindowStartupLocation.CenterScreen;
        WindowStyle = WindowStyle.None;
        ResizeMode = ResizeMode.NoResize;
        Background = RailTheme.Background;
        Foreground = RailTheme.Text;
        FontSize = 13;
        Content = surface;

        header.Margin = new Thickness(9, 8, 9, 7);
        DockPanel.SetDock(header, Dock.Top);
        surface.Children.Add(header);
        primaryPanel.Margin = new Thickness(9, 0, 9, 8);
        mainButton = RailTheme.Button(string.Empty, async (_, _) => await SelectMainAsync());
        mainButton.HorizontalContentAlignment = HorizontalAlignment.Left;
        primaryPanel.Children.Add(mainButton);
        DockPanel.SetDock(primaryPanel, Dock.Top);
        surface.Children.Add(primaryPanel);
        footer.Margin = new Thickness(9, 4, 9, 9);
        status.TextWrapping = TextWrapping.Wrap;
        status.MaxHeight = 60;
        footer.Children.Add(status);
        bottomMenu = RailTheme.Button("☰", (sender, _) =>
        {
            if (sender is FrameworkElement anchor)
                ShowMenu(anchor);
        });
        System.Windows.Automation.AutomationProperties.SetName(bottomMenu, "工作台菜单");
        footer.Children.Add(bottomMenu);
        DockPanel.SetDock(footer, Dock.Bottom);
        surface.Children.Add(footer);

        viewport = new ScrollViewer
        {
            Content = tiles, Margin = new Thickness(9, 0, 9, 0), ClipToBounds = true,
            VerticalScrollBarVisibility = ScrollBarVisibility.Hidden,
            HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled
        };
        viewport.ScrollChanged += (_, _) => RefreshPreviews(previousActive, false);
        surface.Children.Add(viewport);
        Loaded += async (_, _) => await StartAsync();
        StateChanged += (_, _) => { nextInspection = 0; };
        Activated += (_, _) => { placementRequested = true; };
        PreviewKeyDown += async (_, args) =>
        {
            if (args.Key == Key.Escape && draggedCard is not null)
            {
                CancelCardDrag(animate: true);
                args.Handled = true;
            }
            else if (!addHotkeyRegistered && args.Key == Key.N && Keyboard.Modifiers == (ModifierKeys.Control | ModifierKeys.Alt))
            {
                args.Handled = true;
                await PickAsync();
            }
        };
        Render();
    }

    public void Resume()
    {
        if (closing)
            return;
        WindowState = WindowState.Normal;
        Show();
        Activate();
        placementRequested = true;
    }

    public Task ReleaseAsync()
    {
        if (!closing)
        {
            closing = true;
            selectionGeneration++;
            controller.Dispose();
            SetHotkey(false);
            CancelCardDrag();
            UpdateReturningGhost(Environment.TickCount64, false);
            ReleasePreviews();
            HideStageTools();
            if (!initialized || !session.HasLeases)
            {
                readyToClose = true;
                Close();
            }
            else
            {
                SetStatus("正在交还窗口…");
            }
        }
        return closed.Task;
    }

    private async Task StartAsync()
    {
        if (initialized || closing)
            return;
        initialized = true;
        handle = new WindowInteropHelper(this).Handle;
        messages = HwndSource.FromHwnd(handle);
        messages?.AddHook(HandleMessage);
        timer.Interval = TimeSpan.FromMilliseconds(32);
        timer.Tick += (_, _) => Tick();
        timer.Start();
        Tick();
        int generation = selectionGeneration;
        try
        {
            await controller.StartWorkspaceAsync();
            if (!closing && generation == selectionGeneration)
                PlaceAndActivate(allowWorkspaceForeground: true);
        }
        catch (OperationCanceledException) when (closing)
        {
        }
        catch (Exception error) when (IsPlatformFailure(error))
        {
            SetStatus($"部分应用未能恢复。{error.Message}");
        }
    }

    private void Tick()
    {
        if (closing)
        {
            session.Reconcile(ImmutableDictionary<WindowKey, ScreenRect>.Empty, false);
            if (!session.HasLeases)
            {
                readyToClose = true;
                Close();
            }
            return;
        }
        long now = Environment.TickCount64;
        bool inspect = now >= nextInspection;
        if (inspect)
        {
            nextInspection = now + 220;
            InspectMonitor();
            controller.Prune();
        }
        if (!inspect && !placementRequested && !renderRequested && !session.HasPendingMove && dividerDrag is null
            && now >= railMotionUntil && returningGhost is null)
            return;
        placementRequested = false;
        WindowKey? foreground = windows.ForegroundRoot();
        bool active = IsStageForeground(foreground);
        if (active != previousActive)
            SetHotkey(active);
        if (foreground is WindowKey key && active)
            controller.FocusWindow(key);
        if (renderRequested && draggedCard is null)
            Render();
        if (previousActive && !active)
            CancelCardDrag();
        previousActive = active;
        UpdateReturningGhost(now, active);
        Arrange(active, inspect);
        RefreshPreviews(active, inspect);
    }

    private async Task PickAsync()
    {
        if (closing || pickerOpen)
            return;
        pickerOpen = true;
        try
        {
            ApplicationSelection? selected = WorkspacePanels.PickApplication(this, windows.Discover(),
                () => catalog.DiscoverAsync(), controller.Recent, controller.Recent, iconCatalog: catalog, windows: windows);
            if (closing)
                return;
            if (selected?.Running is WindowCandidate running)
                await FocusAsync(controller.Add(running));
            else if (selected?.Installed is LaunchableApp installed)
                await FocusAsync(controller.Add(installed));
        }
        finally
        {
            pickerOpen = false;
        }
    }

    private void SetHotkey(bool active)
    {
        if (handle == 0 || active == addHotkeyRegistered)
            return;
        if (active)
            addHotkeyRegistered = windows.RegisterAddHotkey(handle, AddHotkeyId);
        else
        {
            windows.UnregisterAddHotkey(handle, AddHotkeyId);
            addHotkeyRegistered = false;
        }
    }

    private nint HandleMessage(nint hwnd, int message, nint wParam, nint lParam, ref bool handled)
    {
        const int HotkeyMessage = 0x0312;
        if (message == HotkeyMessage && wParam == AddHotkeyId)
        {
            handled = true;
            if (IsStageForeground(windows.ForegroundRoot()))
                Dispatcher.InvokeAsync(() => _ = PickAsync(), DispatcherPriority.Input);
        }
        return 0;
    }

    private Task SelectMainAsync() => controller.Primary is WorkspaceCard main
        ? FocusAsync(main.FocusedMemberId ?? main.Members[0].Id) : PickAsync();

    private async Task FocusAsync(Guid member)
    {
        if (closing)
            return;
        controller.SelectMember(member);
        int generation = ++selectionGeneration;
        try
        {
            WindowCandidate? selected = await controller.BindAsync(member, options => WindowPicker.Pick(this, options, windows));
            if (selected is not null && !closing && generation == selectionGeneration)
            {
                if (IsStageForeground(windows.ForegroundRoot()) && windows.RestoreMinimizedForSelection(selected.Key))
                {
                    for (int attempt = 0; attempt < 12 && !closing && generation == selectionGeneration
                        && windows.Read(selected.Key) is { IsMinimized: true }; attempt++)
                        await Task.Delay(50);
                }
                if (closing || generation != selectionGeneration)
                    return;
                session.Retry(selected.Key);
                PlaceAndActivate(allowWorkspaceForeground: true);
            }
        }
        catch (Exception error) when (IsPlatformFailure(error))
        {
            SetStatus($"无法接入该窗口。{error.Message}");
        }
    }

    private void PlaceAndActivate(bool allowWorkspaceForeground = false)
    {
        WindowKey? foreground = windows.ForegroundRoot();
        if (closing || (!IsStageForeground(foreground)
            && !(allowWorkspaceForeground && foreground is WindowKey key && controller.BoundMember(key) is not null)))
            return;
        Arrange(true, false);
        if (controller.Primary is not WorkspaceCard main)
            return;
        Guid focused = main.FocusedMemberId ?? main.Members[0].Id;
        WindowCandidate? target = controller.Window(focused) ?? main.Members.Select(member => controller.Window(member.Id))
            .FirstOrDefault(candidate => candidate is not null);
        if (target is null)
            return;
        foreach (AppTarget member in main.Members)
            if (controller.Window(member.Id) is WindowCandidate sibling && sibling.Key != target.Key)
                windows.Raise(sibling.Key);
        bool succeeded = windows.Activate(target.Key);
        session.Record(target.Key, succeeded ? "已请求激活" : "Windows 未授予前台激活");
        if (!succeeded)
            SetStatus(windows.Read(target.Key) is { IsMinimized: true }
                ? "请从任务栏还原应用窗口。" : "可直接点击主区窗口继续输入。");
    }

    private bool IsStageForeground(WindowKey? foreground) => WindowState == WindowState.Normal
        && foreground is WindowKey key
        && (key.ProcessId == (uint)Environment.ProcessId
            || (controller.BoundMember(key) is Guid id && controller.Find(id)?.Card.Id == controller.Primary?.Id));

    private void RequestRender()
    {
        renderRequested = true;
        placementRequested = true;
    }

    public void SetStatus(string message) => status.Text = message;

    private void ReleasePreviews()
    {
        foreach (PreviewTile preview in previews)
            preview.Release();
    }

    private void RefreshPreviews(bool active, bool inspect)
    {
        if (!active || !showPreviews || closing || handle == 0 || !viewport.IsVisible
            || viewport.ActualHeight <= 0 || viewport.ActualWidth <= 0)
        {
            ReleasePreviews();
            return;
        }
        Point origin = surface.PointToScreen(new Point());
        ScreenRect visible = PreviewTile.BoundsInClient(viewport, origin);
        foreach (PreviewTile preview in previews)
            preview.Update(windows, handle, origin, visible, inspect);
    }

    private static bool IsPlatformFailure(Exception error) => error is System.IO.IOException or UnauthorizedAccessException
        or System.Runtime.InteropServices.ExternalException or InvalidOperationException;

    protected override void OnClosing(CancelEventArgs args)
    {
        if (!readyToClose)
        {
            args.Cancel = true;
            if (!closing)
                Dispatcher.InvokeAsync(() => _ = quit());
        }
        base.OnClosing(args);
    }

    protected override void OnClosed(EventArgs args)
    {
        timer.Stop();
        SetHotkey(false);
        messages?.RemoveHook(HandleMessage);
        ReleasePreviews();
        CloseStageTools();
        closed.TrySetResult();
        base.OnClosed(args);
    }
}
