using System.Collections.Immutable;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Media.Animation;
using System.Windows.Threading;
using Workbench.Core;
using Workbench.Data;
using Workbench.Windows;

namespace Workbench.Desktop;

internal sealed partial class RailWindow
{
    private string? tileComposition;
    private Guid? draggedCard;
    private Button? dragButton;
    private Window? ghost;
    private ScreenRect ghostBounds;
    private (Window Visual, ScreenRect From, ScreenRect To, long Started)? returningGhost;
    private Point downAt;
    private long railMotionUntil;
    private bool dockNeedsRefresh = true;
    private readonly Dictionary<WindowKey, ImageSource> windowIcons = [];
    private readonly Dictionary<AppLaunchTarget, (string Name, ImageSource? Icon)> installedIcons = [];
    private readonly HashSet<AppLaunchTarget> loadingIcons = [];

    private void Render()
    {
        renderRequested = false;
        dockNeedsRefresh = true;
        WorkspaceStyle style = controller.Current.Style;
        bool narrow = style.RailMode == RailMode.Icons;
        header.Visibility = fullscreen ? Visibility.Collapsed : Visibility.Visible;
        primaryPanel.Visibility = fullscreen || narrow ? Visibility.Collapsed : Visibility.Visible;
        status.Visibility = fullscreen || narrow ? Visibility.Collapsed : Visibility.Visible;
        bottomMenu.Visibility = fullscreen ? Visibility.Visible : Visibility.Collapsed;
        header.Children.Clear();
        header.ColumnDefinitions.Clear();
        header.ColumnDefinitions.Add(new ColumnDefinition());
        if (!narrow)
        {
            Button back = RailTheme.Button("‹ 首页", async (_, _) => await returnHome());
            back.HorizontalAlignment = HorizontalAlignment.Left;
            AutomationProperties.SetName(back, "返回首页并交还窗口");
            header.Children.Add(back);
            header.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        }
        Button menu = RailTheme.Button("☰", (sender, _) =>
        {
            if (sender is FrameworkElement anchor)
                ShowMenu(anchor);
        });
        AutomationProperties.SetName(menu, "工作台菜单");
        Grid.SetColumn(menu, narrow ? 0 : 1);
        header.Children.Add(menu);

        WorkspaceCard? primary = controller.Primary;
        mainButton.Content = RailTheme.Label(primary is null ? "添加主应用" : CardTitle(primary), 13);
        AutomationProperties.SetName(mainButton, primary is null ? "添加主应用" : $"主区 {CardTitle(primary)}");
        mainButton.ContextMenu = primary is null ? null : CardMenu(primary);
        string signature = $"{style.RailMode}/{primary?.Id}/" + string.Join('/', controller.Current.Cards.Select(card =>
            $"{card.Id}:{card.Axis}:{card.EffectiveFreeform}:{string.Join(',', card.Members.Select(app =>
                $"{app.Id}:{controller.Window(app.Id)?.Key.Handle}:{card.PaneWeights.GetValueOrDefault(app.Id, 1):G}"))}"));
        if (tileComposition == signature)
            return;
        Dictionary<Guid, double> positions = handle != 0 && previousActive && IsVisible
            ? tiles.Children.OfType<Button>().Where(entry => entry.Tag is Guid && entry.IsLoaded)
                .ToDictionary(entry => (Guid)entry.Tag, entry => entry.PointToScreen(new Point()).Y)
            : [];
        tileComposition = signature;
        ReleasePreviews();
        previews.Clear();
        tiles.Children.Clear();
        foreach (WorkspaceCard card in controller.Current.Cards)
            if (primary?.Id != card.Id)
                tiles.Children.Add(CreateSideCard(card, style.RailMode));
        Button add = RailTheme.Button(narrow ? "＋" : "＋ 添加应用", async (_, _) => await PickAsync());
        AutomationProperties.SetName(add, "添加应用");
        tiles.Children.Add(add);
        if (positions.Count != 0)
            AnimateCardPositions(positions);
    }

    private void AnimateCardPositions(Dictionary<Guid, double> positions)
    {
        tiles.UpdateLayout();
        double dpi = VisualTreeHelper.GetDpi(this).DpiScaleY;
        foreach (Button tile in tiles.Children.OfType<Button>())
        {
            if (tile.Tag is not Guid id || !positions.TryGetValue(id, out double oldY))
                continue;
            double delta = (oldY - tile.PointToScreen(new Point()).Y) / dpi;
            if (Math.Abs(delta) < 1 || Math.Abs(delta) > 460)
                continue;
            var pose = new TranslateTransform();
            tile.RenderTransform = pose;
            pose.BeginAnimation(TranslateTransform.YProperty, new DoubleAnimation(delta, 0, TimeSpan.FromMilliseconds(170))
            {
                EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut }
            });
            railMotionUntil = Environment.TickCount64 + 190;
        }
    }

    private Button CreateSideCard(WorkspaceCard card, RailMode mode)
    {
        bool narrow = mode == RailMode.Icons;
        Button button = RailTheme.Button(string.Empty, async (_, _) =>
        {
            if (ghost is null)
                await FocusAsync(card.FocusedMemberId ?? card.Members[0].Id);
        });
        button.HorizontalContentAlignment = HorizontalAlignment.Stretch;
        button.Tag = card.Id;
        button.Margin = new Thickness(0, 0, 0, 12);
        button.Padding = narrow ? new Thickness(2) : new Thickness(5);
        button.ToolTip = CardTitle(card);
        button.ContextMenuOpening += (_, _) => button.ContextMenu = CurrentCard(card.Id) is WorkspaceCard current
            ? CardMenu(current) : null;
        button.ContextMenu = CardMenu(card);
        AutomationProperties.SetName(button, $"切换到 {CardTitle(card)}");
        var visuals = new Grid { Height = narrow ? 38 : mode == RailMode.Compact ? 68 : 92, Background = RailTheme.Background };
        var content = new StackPanel();
        content.Children.Add(visuals);
        if (narrow)
        {
            AppTarget app = card.Members.FirstOrDefault(member => member.Id == card.FocusedMemberId) ?? card.Members[0];
            visuals.Children.Add(AppIcon(app, 25));
            if (card.Members.Length > 1)
            {
                TextBlock count = RailTheme.Label(card.Members.Length.ToString(), 10, RailTheme.Accent);
                count.HorizontalAlignment = HorizontalAlignment.Right;
                count.VerticalAlignment = VerticalAlignment.Bottom;
                visuals.Children.Add(count);
            }
        }
        else
        {
            bool stacked = card.Axis == PaneAxis.Vertical || card.EffectiveFreeform;
            foreach (AppTarget member in card.Members)
            {
                var slot = new Border { Child = AppIcon(member, 23), Background = RailTheme.Background };
                double share = card.PaneWeights.GetValueOrDefault(member.Id, 1);
                if (stacked)
                {
                    Grid.SetRow(slot, visuals.RowDefinitions.Count);
                    visuals.RowDefinitions.Add(new RowDefinition { Height = new GridLength(share, GridUnitType.Star) });
                }
                else
                {
                    Grid.SetColumn(slot, visuals.ColumnDefinitions.Count);
                    visuals.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(share, GridUnitType.Star) });
                }
                visuals.Children.Add(slot);
                if (controller.Window(member.Id) is WindowCandidate source && !iconOnly.Contains(member.Id))
                    previews.Add(new PreviewTile(source.Key, slot));
            }
            TextBlock name = RailTheme.Label(CardTitle(card), 12);
            name.Margin = new Thickness(3, 5, 2, 1);
            content.Children.Add(name);
        }
        button.Content = content;
        button.PreviewMouseLeftButtonDown += (_, args) =>
        {
            downAt = PointToScreen(args.GetPosition(this));
            dragButton = button;
        };
        button.PreviewMouseMove += (_, args) =>
        {
            if (dragButton != button || args.LeftButton != MouseButtonState.Pressed)
                return;
            Point screen = PointToScreen(args.GetPosition(this));
            if (draggedCard is null)
            {
                double inward = controller.Current.Style.RailRight ? downAt.X - screen.X : screen.X - downAt.X;
                if (inward <= SystemParameters.MinimumHorizontalDragDistance)
                    return;
                draggedCard = card.Id;
                ghost = CreateGhost(CardTitle(card));
                ghost.Show();
            }
            var size = monitor?.Dpi ?? 96;
            int x = (int)screen.X - StageLayout.Pixels(65, size), y = (int)screen.Y - StageLayout.Pixels(23, size);
            ghostBounds = new ScreenRect(x, y, x + StageLayout.Pixels(130, size), y + StageLayout.Pixels(46, size));
            windows.SetToolBounds(new WindowInteropHelper(ghost!).Handle, ghostBounds);
        };
        button.PreviewMouseLeftButtonUp += async (_, args) =>
        {
            if (draggedCard != card.Id)
            {
                dragButton = null;
                return;
            }
            args.Handled = true;
            Point screen = PointToScreen(args.GetPosition(this));
            bool landed = InPrimary(screen);
            CancelCardDrag(animate: !landed);
            if (landed)
                await MergeAsync(card.Id);
        };
        button.LostMouseCapture += (_, _) => CancelCardDrag(animate: true);
        return button;
    }

    private Window CreateGhost(string caption) => new()
    {
        Owner = this, ShowInTaskbar = false, ShowActivated = false, WindowStyle = WindowStyle.None,
        ResizeMode = ResizeMode.NoResize, Width = 130, Height = 46, IsHitTestVisible = false,
        Background = RailTheme.Panel, Opacity = 0.86,
        Content = new Border { BorderBrush = RailTheme.Accent, BorderThickness = new Thickness(1),
            Padding = new Thickness(12), Child = RailTheme.Label(caption, 12) }
    };

    private void CancelCardDrag(bool animate = false)
    {
        Button? captured = ghost is null ? null : dragButton;
        if (ghost is Window visual)
        {
            if (returningGhost is { } previous)
                previous.Visual.Close();
            returningGhost = null;
            if (animate && dragButton is { IsLoaded: true } button && !ghostBounds.IsEmpty)
            {
                Point center = button.PointToScreen(new Point(button.ActualWidth / 2, button.ActualHeight / 2));
                int x = (int)center.X - ghostBounds.Width / 2, y = (int)center.Y - ghostBounds.Height / 2;
                returningGhost = (visual, ghostBounds, new ScreenRect(x, y, x + ghostBounds.Width, y + ghostBounds.Height),
                    Environment.TickCount64);
            }
            else
            {
                visual.Close();
            }
        }
        draggedCard = null;
        dragButton = null;
        ghost = null;
        ghostBounds = default;
        if (captured?.IsMouseCaptured == true)
            captured.ReleaseMouseCapture();
    }

    private void UpdateReturningGhost(long now, bool active)
    {
        if (returningGhost is not { } motion)
            return;
        double progress = (now - motion.Started) / 145d;
        if (!active || closing || progress >= 1)
        {
            motion.Visual.Close();
            returningGhost = null;
            return;
        }
        double eased = 1 - Math.Pow(1 - progress, 3);
        int x = motion.From.Left + (int)((motion.To.Left - motion.From.Left) * eased);
        int y = motion.From.Top + (int)((motion.To.Top - motion.From.Top) * eased);
        motion.Visual.Opacity = 0.86 - 0.4 * progress;
        windows.SetToolBounds(new WindowInteropHelper(motion.Visual).Handle,
            new ScreenRect(x, y, x + motion.From.Width, y + motion.From.Height));
    }

    private bool InPrimary(Point point) => layout is StageLayout stage
        && point.X >= stage.Primary.Left && point.X < stage.Primary.Right
        && point.Y >= stage.Primary.Top && point.Y < stage.Primary.Bottom;

    private async Task MergeAsync(Guid card, Guid? member = null)
    {
        controller.Merge(card, member);
        if (controller.Primary?.FocusedMemberId is Guid focused)
            await FocusAsync(focused);
    }

    private ContextMenu CardMenu(WorkspaceCard card)
    {
        var menu = new ContextMenu();
        PopulateCardMenu(menu, card);
        return menu;
    }

    private void PopulateCardMenu(ItemsControl menu, WorkspaceCard card)
    {
        bool isPrimary = controller.Primary?.Id == card.Id;
        if (!isPrimary && controller.Primary is not null)
            Add(menu, "合并到主区", () => MergeAsync(card.Id));
        if (!isPrimary)
        {
            bool icons = card.Members.All(member => iconOnly.Contains(member.Id));
            Add(menu, icons ? "恢复这张卡的预览" : "这张卡仅显示图标", () =>
            {
                foreach (AppTarget member in card.Members)
                    if (icons) iconOnly.Remove(member.Id); else iconOnly.Add(member.Id);
                tileComposition = null;
                RequestRender();
            });
        }
        if (isPrimary && card.Members.Length > 1)
        {
            Add(menu, card.EffectiveFreeform ? "切换为分屏" : "切换为自由布局", () =>
            {
                if (CurrentCard(card.Id) is WorkspaceCard active)
                    controller.ReplaceCard(active with { Freeform = !active.EffectiveFreeform });
            });
            if (card.EffectiveFreeform)
            {
                Add(menu, "整理为网格", () => ArrangeFreeform(false));
                Add(menu, "层叠排列", () => ArrangeFreeform(true));
            }
            else
            {
                var direction = new MenuItem { Header = "分屏方向" };
                foreach (var pair in new[] { ("自动", PaneAxis.Automatic), ("左右", PaneAxis.Horizontal), ("上下", PaneAxis.Vertical) })
                    Add(direction, pair.Item1, () =>
                    {
                        if (CurrentCard(card.Id) is WorkspaceCard active)
                            controller.ReplaceCard(active with { Axis = pair.Item2 });
                    }, pair.Item2 == card.Axis);
                menu.Items.Add(direction);
            }
        }
        foreach (AppTarget member in card.Members)
        {
            var item = new MenuItem { Header = member.Name };
            Add(item, "切换到此窗口", () => FocusAsync(member.Id));
            if (controller.Window(member.Id) is null)
                Add(item, "重新接入已打开窗口", () => ReconnectAsync(member.Id));
            if (card.Members.Length > 1)
                Add(item, "拆为独立卡片", () => controller.SplitOff(member.Id));
            if (member.LaunchTarget.Kind != AppLaunchKind.Unavailable)
                Add(item, IsPinned(member.LaunchTarget) ? "取消固定" : "固定到 Dock", () => TogglePin(member));
            if (card.Members.Length > 1)
                Add(item, "移出这个窗口", () => controller.Remove(card.Id, member.Id));
            menu.Items.Add(item);
        }
        Add(menu, "移出卡片", () => controller.Remove(card.Id));
    }

    private async Task ReconnectAsync(Guid id)
    {
        IReadOnlyList<WindowCandidate> candidates = await controller.ReconnectOptionsAsync(id);
        if (closing)
            return;
        if (candidates.Count == 0)
        {
            SetStatus("请将要接入的应用还原成普通窗口，再试一次。");
            return;
        }
        WindowCandidate? chosen = WindowPicker.Pick(this, candidates, windows);
        if (chosen is not null && controller.Reconnect(id, chosen))
            await FocusAsync(id);
    }

    private ContextMenu DividerMenu(WorkspaceCard card, int index)
    {
        var menu = new ContextMenu();
        foreach (AppTarget app in card.Members.Skip(index).Take(2))
        {
            var item = new MenuItem { Header = app.Name };
            Add(item, "拆为独立卡片", () => controller.SplitOff(app.Id));
            Add(item, "移出这个窗口", () => controller.Remove(card.Id, app.Id));
            menu.Items.Add(item);
        }
        return menu;
    }

    private void ShowMenu(FrameworkElement anchor)
    {
        var menu = new ContextMenu { PlacementTarget = anchor };
        Add(menu, fullscreen ? "退出工作台全屏" : "整个工作台全屏", () =>
        {
            fullscreen = !fullscreen;
            layout = null;
            RequestRender();
        });
        Add(menu, showPreviews ? "关闭侧栏实时预览" : "开启侧栏实时预览", () =>
        {
            showPreviews = !showPreviews;
            if (!showPreviews)
                ReleasePreviews();
            nextInspection = 0;
        });
        Add(menu, "外观比例与 Dock", () =>
        {
            if (WorkspacePanels.EditAppearance(this, controller.Current.Style, controller.Current.Options) is var changed
                && changed is { } result)
                controller.SetStyle(result.Style, result.Options);
        });
        var displays = new MenuItem { Header = "所在显示器" };
        foreach (MonitorInfo screen in windows.GetMonitors())
            Add(displays, screen.Name, () => { preferredMonitor = screen.DeviceId; nextInspection = 0; },
                monitor?.DeviceId == screen.DeviceId);
        if (displays.Items.Count > 1)
            menu.Items.Add(displays);
        if (controller.Primary is WorkspaceCard activeCard)
        {
            var primaryActions = new MenuItem { Header = "主卡操作" };
            PopulateCardMenu(primaryActions, activeCard);
            menu.Items.Add(primaryActions);
        }
        if (controller.Current.Dock.Count(entry => !entry.IsFolder) >= 2)
            Add(menu, "整理 Dock 固定项到文件夹", CreateFolder);
        Add(menu, "工作台内存", () => StageDiagnostics.ShowMemory(this, session, BoundProcessIds));
        Add(menu, "复制摆位诊断", CopyDiagnostics);
        Add(menu, "检查更新", () => WorkspacePanels.CheckUpdates(this, StageDiagnostics.Updates()));
        Add(menu, "保存为应用组合", () => saveCombination(this));
        Add(menu, "覆盖已保存的组合", () => overwriteCombination(this));
        Add(menu, "返回首页", returnHome);
        Add(menu, "退出", quit);
        menu.IsOpen = true;
    }

    private void Add(ItemsControl menu, string title, Action action, bool isChecked = false) =>
        Add(menu, title, () => { action(); return Task.CompletedTask; }, isChecked);

    private void Add(ItemsControl menu, string title, Func<Task> action, bool isChecked = false)
    {
        var item = new MenuItem { Header = title, IsCheckable = isChecked, IsChecked = isChecked };
        item.Click += (_, _) => Dispatcher.InvokeAsync(async () =>
        {
            if (closing)
                return;
            try { await action(); }
            catch (Exception error) when (IsPlatformFailure(error)) { SetStatus(error.Message); }
        }, DispatcherPriority.Input);
        menu.Items.Add(item);
    }

    private WorkspaceCard? CurrentCard(Guid id) => controller.Current.Cards.FirstOrDefault(card => card.Id == id);
    private static string CardTitle(WorkspaceCard card) => string.Join(" · ", card.Members.Select(member => member.Name));

    private FrameworkElement AppIcon(AppTarget app, int size)
    {
        ImageSource? icon = IconFor(app);
        FrameworkElement visual = icon is null ? RailTheme.Label("\uE7C4", size, RailTheme.Accent)
            : new Image { Source = icon, Width = size, Height = size };
        if (visual is TextBlock fallback)
            fallback.FontFamily = new FontFamily("Segoe Fluent Icons");
        visual.HorizontalAlignment = HorizontalAlignment.Center;
        visual.VerticalAlignment = VerticalAlignment.Center;
        return visual;
    }

    private ImageSource? IconFor(AppTarget app)
    {
        if (controller.Window(app.Id) is WindowCandidate source)
        {
            if (windowIcons.TryGetValue(source.Key, out ImageSource? icon))
                return icon;
            using WindowIcon? native = windows.TryGetIcon(source.Key);
            if (ReadIcon(native) is ImageSource picture)
                return windowIcons[source.Key] = picture;
        }
        return InstalledInfo(app.LaunchTarget).Icon;
    }

    private static ImageSource? ReadIcon(WindowIcon? icon)
    {
        if (icon is null)
            return null;
        try
        {
            BitmapSource bitmap = Imaging.CreateBitmapSourceFromHIcon(icon.DangerousGetHandle(), Int32Rect.Empty,
                BitmapSizeOptions.FromEmptyOptions());
            bitmap.Freeze();
            return bitmap;
        }
        catch (System.Runtime.InteropServices.ExternalException)
        {
            return null;
        }
    }

    private (string Name, ImageSource? Icon) InstalledInfo(AppLaunchTarget target)
    {
        if (installedIcons.TryGetValue(target, out var info))
            return info;
        if (target.Kind != AppLaunchKind.Unavailable && loadingIcons.Add(target))
            _ = LoadIconAsync(target);
        string name = System.IO.Path.GetFileNameWithoutExtension(target.Value);
        return (string.IsNullOrWhiteSpace(name) ? "应用" : name, null);
    }

    private async Task LoadIconAsync(AppLaunchTarget target)
    {
        try
        {
            IReadOnlyList<LaunchableApp> options = await catalog.DiscoverAsync();
            LaunchableApp? app = options.FirstOrDefault(candidate => catalog.SameApplication(target, candidate.Target));
            using WindowIcon? icon = await catalog.TryGetIconAsync(target);
            if (!closing)
            {
                string fallback = System.IO.Path.GetFileNameWithoutExtension(target.Value);
                installedIcons[target] = (app?.Name ?? fallback, ReadIcon(icon));
                tileComposition = null;
                RequestRender();
            }
        }
        catch (Exception error) when (IsPlatformFailure(error))
        {
            installedIcons[target] = ("应用", null);
        }
        finally
        {
            loadingIcons.Remove(target);
        }
    }

    private WorkbenchDock CreateDock()
    {
        var result = new WorkbenchDock(this, () => _ = PickAsync());
        result.MemberDropped += async (id, screen) =>
        {
            if (InPrimary(screen) && controller.Find(id) is { } item && item.Card.Id != controller.Primary?.Id)
                await MergeAsync(item.Card.Id, id);
        };
        return result;
    }

    private void RenderDock()
    {
        dockNeedsRefresh = false;
        var entries = new List<DockItem>();
        var shown = new HashSet<Guid>();
        var pins = controller.Current.Dock;
        foreach (DockEntry entry in pins)
        {
            if (entry.IsFolder)
            {
                DockItem[] children = entry.Targets.Select(target => DockTargetItem(target, InstalledInfo(target).Name, shown)).ToArray();
                entries.Add(new DockItem(entry.Name, null, children.Any(child => child.Active), () => { },
                    [new DockAction("重命名", () => RenameFolder(entry)), new DockAction("解散文件夹", () => Unfold(entry))], children));
            }
            else if (!entry.Targets.IsEmpty)
            {
                entries.Add(DockTargetItem(entry.Targets[0], entry.Name, shown));
            }
        }
        foreach (AppTarget member in controller.Current.Cards.SelectMany(card => card.Members)
            .OrderByDescending(member => controller.Recent(member.Id)))
        {
            if (!shown.Contains(member.Id))
                entries.Add(DockMemberItem(member));
        }
        dock?.SetEntries(entries);
    }

    private DockItem DockTargetItem(AppLaunchTarget target, string label, HashSet<Guid> shown)
    {
        AppTarget? member = controller.Current.Cards.SelectMany(card => card.Members)
            .Where(app => !shown.Contains(app.Id) && catalog.SameApplication(app.LaunchTarget, target))
            .OrderByDescending(app => controller.Window(app.Id) is not null)
            .ThenByDescending(app => controller.Recent(app.Id)).FirstOrDefault();
        if (member is not null)
        {
            shown.Add(member.Id);
            return DockMemberItem(member);
        }
        return new DockItem(label, InstalledInfo(target).Icon, false,
            () => _ = FocusAsync(controller.Add(new LaunchableApp(label, target))),
            [new DockAction("取消固定", () => RemovePin(target))]);
    }

    private DockItem DockMemberItem(AppTarget member)
    {
        bool pinned = IsPinned(member.LaunchTarget);
        var actions = new List<DockAction>();
        if (member.LaunchTarget.Kind != AppLaunchKind.Unavailable)
            actions.Add(new DockAction(pinned ? "取消固定" : "固定到 Dock", () => TogglePin(member)));
        if (controller.Find(member.Id) is { } item)
        {
            actions.Add(new DockAction("移出这个窗口", () => controller.Remove(item.Card.Id, member.Id)));
            if (item.Card.Members.Length > 1)
                actions.Add(new DockAction("拆为独立卡片", () => controller.SplitOff(member.Id)));
        }
        return new DockItem(member.Name, IconFor(member), controller.Primary?.FocusedMemberId == member.Id,
            () => _ = FocusAsync(member.Id), actions, DragMemberId: member.Id);
    }

    private bool IsPinned(AppLaunchTarget target) => target.Kind != AppLaunchKind.Unavailable && controller.Current.Dock
        .Any(entry => entry.Targets.Any(pin => catalog.SameApplication(pin, target)));

    private void TogglePin(AppTarget app)
    {
        if (IsPinned(app.LaunchTarget))
            RemovePin(app.LaunchTarget);
        else
            controller.SetDock(controller.Current.Dock.Add(new DockEntry(Guid.NewGuid(), app.Name, [app.LaunchTarget])));
    }

    private void RemovePin(AppLaunchTarget target)
    {
        var replacement = ImmutableArray.CreateBuilder<DockEntry>();
        foreach (DockEntry entry in controller.Current.Dock)
        {
            var kept = entry.Targets.Where(pin => !catalog.SameApplication(pin, target)).ToImmutableArray();
            if (!kept.IsEmpty)
                replacement.Add(entry with { Targets = kept });
        }
        controller.SetDock(replacement.ToImmutable());
    }

    private void CreateFolder()
    {
        if (WorkspacePanels.PickDockFolder(this, controller.Current.Dock) is not { } folder)
            return;
        var pins = controller.Current.Dock;
        var selected = pins.Where(pin => folder.Pins.Contains(pin.Id)).ToArray();
        if (selected.Length < 2)
            return;
        var replacement = pins.Where(pin => !folder.Pins.Contains(pin.Id)).ToImmutableArray();
        int index = Math.Min(pins.IndexOf(selected[0]), replacement.Length);
        controller.SetDock(replacement.Insert(index, new DockEntry(Guid.NewGuid(), folder.Name,
            selected.SelectMany(pin => pin.Targets).ToImmutableArray(), Folder: true)));
    }

    private void RenameFolder(DockEntry entry)
    {
        if (WorkspacePanels.PromptName(this, "重命名文件夹", entry.Name) is string name)
            controller.SetDock(controller.Current.Dock.Replace(entry, entry with { Name = name }));
    }

    private void Unfold(DockEntry entry)
    {
        var pins = controller.Current.Dock;
        int index = pins.IndexOf(entry);
        if (index < 0)
            return;
        controller.SetDock(pins.RemoveAt(index).InsertRange(index, entry.Targets.Select(target =>
            new DockEntry(Guid.NewGuid(), InstalledInfo(target).Name, [target]))));
    }

    private IEnumerable<uint> BoundProcessIds() => controller.Current.Cards.SelectMany(card => card.Members)
        .Select(member => controller.Window(member.Id)?.Key.ProcessId).OfType<uint>().Distinct();

    private void CopyDiagnostics()
    {
        Clipboard.SetText(StageDiagnostics.Format(session, monitor));
        SetStatus("已复制窗口摆位诊断。");
    }
}
