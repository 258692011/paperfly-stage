using System.Collections.Immutable;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using Workbench.Core;
using Workbench.Data;
using Workbench.Windows;

namespace Workbench.Desktop;

internal sealed partial class RailWindow
{
    private sealed record DividerDrag(Guid CardId, int Index, PaneLayout StartingPanes, StageLayout StartingStage)
    {
        public double[]? Weights { get; set; }
    }

    private readonly List<SplitHandle> dividers = [];
    private readonly Dictionary<SplitHandle, ScreenRect> dividerLocations = [];
    private WorkbenchDock? dock;
    private Window? backdrop;
    private ScreenRect backdropBounds;
    private ScreenRect railBounds;
    private WorkspaceStyle? backdropStyle;
    private bool? dividerHorizontal;
    private DividerDrag? dividerDrag;
    private bool insufficientSpace;

    private void InspectMonitor()
    {
        MonitorInfo? chosen = preferredMonitor is null ? null : windows.GetMonitors()
            .Where(item => item.DeviceId == preferredMonitor).Select(item => (MonitorInfo?)item).FirstOrDefault();
        if (chosen is null && windows.TryGetMonitor(handle, out MonitorInfo nearest))
            chosen = nearest;
        if (chosen is MonitorInfo current && monitor != current)
        {
            monitor = current;
            layout = null;
            placementRequested = true;
            dividerDrag = null;
        }
    }

    private StageOptions Options(bool overlayDock = false)
    {
        WorkspaceStyle style = controller.Current.Style;
        WorkspaceOptions preferences = controller.Current.Options;
        return new StageOptions(style.RailRight, (int)style.RailMode, style.PrimaryScale, style.AspectRatio,
            preferences.DockVisible && (!preferences.DockAutoHide || overlayDock), fullscreen);
    }

    private void Arrange(bool active, bool inspect)
    {
        if (monitor is not MonitorInfo display)
        {
            InspectMonitor();
            if (monitor is not MonitorInfo updated)
                return;
            display = updated;
        }
        ScreenRect workArea = fullscreen ? display.Bounds : display.WorkArea;
        StageLayout geometry = StageLayout.Create(workArea, display.Dpi, Options());
        ScreenRect railTarget = fullscreen ? StageLayout.Create(display.WorkArea, display.Dpi, Options()).Rail : geometry.Rail;
        if (railBounds != railTarget && WindowState == WindowState.Normal && windows.SetToolBounds(handle, railTarget))
            railBounds = railTarget;
        layout = geometry;

        var targets = new Dictionary<WindowKey, ScreenRect>();
        WorkspaceCard? main = controller.Primary;
        panes = main is null ? null : BuildTargets(main, geometry, targets);
        session.Reconcile(targets, active);
        if (!active || WindowState != WindowState.Normal)
        {
            HideStageTools();
            return;
        }

        UpdateDividers(main, panes);
        if (Options(overlayDock: true).DockVisible && !fullscreen)
        {
            dock ??= CreateDock();
            if (dockNeedsRefresh)
                RenderDock();
            ScreenRect dockBounds = StageLayout.Create(workArea, display.Dpi, Options(overlayDock: true)).Dock;
            if (!dockBounds.IsEmpty)
                dock.Present(dockBounds, display.Dpi, controller.Current.Options.DockAutoHide, windows.SetToolBounds);
            else
                dock.Suspend();
        }
        else
        {
            dock?.Suspend();
        }
        PlaceBackdrop(workArea, inspect, targets.Keys);
    }

    private PaneLayout? BuildTargets(WorkspaceCard card, StageLayout geometry, Dictionary<WindowKey, ScreenRect> targets)
    {
        int count = card.Members.Length;
        if (count == 1)
        {
            insufficientSpace = false;
            AddTarget(card.Members[0], geometry.Primary, targets);
            return null;
        }
        if (card.EffectiveFreeform)
        {
            insufficientSpace = false;
            for (int index = 0; index < count; index++)
            {
                AppTarget app = card.Members[index];
                RelativeRect box = card.Placements.GetValueOrDefault(app.Id, DefaultPlacement(index, count, stack: true));
                AddTarget(app, ToScreen(box, geometry.Primary), targets);
            }
            return null;
        }

        bool horizontal = card.Axis == PaneAxis.Horizontal || (card.Axis == PaneAxis.Automatic
            && geometry.Primary.Width >= geometry.Primary.Height);
        IReadOnlyList<double> weights = dividerDrag?.CardId == card.Id && dividerDrag.Weights is double[] dragging
            ? dragging : card.Members.Select(member => card.PaneWeights.GetValueOrDefault(member.Id, 1)).ToArray();
        PaneLayout? split = PaneLayout.Create(geometry, horizontal, weights);
        if (split is null && card.Axis == PaneAxis.Automatic)
            split = PaneLayout.Create(geometry, !horizontal, weights);
        if (split is null)
        {
            AppTarget focused = card.Members.FirstOrDefault(member => member.Id == card.FocusedMemberId
                && controller.Window(member.Id) is not null) ?? card.Members.FirstOrDefault(member => controller.Window(member.Id) is not null)
                ?? card.Members[0];
            AddTarget(focused, geometry.Primary, targets);
            if (!insufficientSpace)
                SetStatus("当前工作区放不下整组分屏。可调整方向或改为自由布局。");
            insufficientSpace = true;
            return null;
        }
        insufficientSpace = false;
        for (int index = 0; index < count; index++)
            AddTarget(card.Members[index], split.Members[index], targets);
        return split;
    }

    private void AddTarget(AppTarget member, ScreenRect bounds, Dictionary<WindowKey, ScreenRect> targets)
    {
        if (!bounds.IsEmpty && controller.Window(member.Id) is WindowCandidate window)
            targets[window.Key] = bounds;
    }

    private void UpdateDividers(WorkspaceCard? card, PaneLayout? split)
    {
        if (card is null || split is null)
        {
            foreach (SplitHandle divider in dividers)
                divider.Hide();
            return;
        }
        if (dividerHorizontal != split.Horizontal)
        {
            foreach (SplitHandle divider in dividers)
                divider.Close();
            dividers.Clear();
            dividerLocations.Clear();
            dividerHorizontal = split.Horizontal;
        }
        while (dividers.Count < split.Dividers.Length)
            dividers.Add(NewDivider(dividers.Count, split.Horizontal));
        for (int index = 0; index < dividers.Count; index++)
        {
            SplitHandle divider = dividers[index];
            bool visible = index < split.Dividers.Length
                && controller.Window(card.Members[index].Id) is WindowCandidate first && session.IsPlaced(first.Key)
                && controller.Window(card.Members[index + 1].Id) is WindowCandidate second && session.IsPlaced(second.Key);
            if (!visible)
            {
                divider.Hide();
                dividerLocations.Remove(divider);
                continue;
            }
            ScreenRect bounds = split.Dividers[index];
            if (!divider.IsVisible)
            {
                windows.SetToolBounds(divider.Handle, bounds);
                divider.Show();
            }
            if (dividerLocations.GetValueOrDefault(divider) != bounds && windows.SetToolBounds(divider.Handle, bounds))
                dividerLocations[divider] = bounds;
        }
    }

    private SplitHandle NewDivider(int index, bool horizontal)
    {
        var divider = new SplitHandle(this, horizontal);
        divider.PreviewMouseRightButtonUp += (_, args) =>
        {
            if (controller.Primary is WorkspaceCard card && index + 1 < card.Members.Length)
            {
                args.Handled = true;
                divider.ShowActions(DividerMenu(card, index));
            }
        };
        divider.DragStarted += () =>
        {
            if (controller.Primary is WorkspaceCard card && panes is PaneLayout split && layout is StageLayout geometry
                && index < split.Dividers.Length)
                dividerDrag = new DividerDrag(card.Id, index, split, geometry);
        };
        divider.DragMoved += position =>
        {
            if (dividerDrag is { } drag && drag.Index == index)
            {
                drag.Weights = drag.StartingPanes.ResizeAdjacent(index, position, drag.StartingStage);
                placementRequested = true;
            }
        };
        divider.DragFinished += (canceled, _) =>
        {
            DividerDrag? drag = dividerDrag;
            dividerDrag = null;
            placementRequested = true;
            if (canceled || drag is null || controller.Primary is not WorkspaceCard card || card.Id != drag.CardId)
                return;
            if (drag.Weights is double[] weights)
                SaveShares(card, weights);
            else
                divider.ShowActions(DividerMenu(card, index));
        };
        divider.StepRequested += step =>
        {
            if (controller.Primary is WorkspaceCard card && panes is PaneLayout split && layout is StageLayout geometry
                && index < split.Dividers.Length)
            {
                ScreenRect boundary = split.Dividers[index];
                int center = horizontal ? boundary.Left + boundary.Width / 2 : boundary.Top + boundary.Height / 2;
                int length = horizontal ? geometry.Primary.Width : geometry.Primary.Height;
                SaveShares(card, split.ResizeAdjacent(index, center + (int)(length * step), geometry));
            }
        };
        return divider;
    }

    private void SaveShares(WorkspaceCard card, double[] weights)
    {
        if (weights.Length == card.Members.Length)
            controller.ReplaceCard(card with { PaneWeights = card.PaneWeights.SetItems(card.Members.Select((member, index) =>
                KeyValuePair.Create(member.Id, weights[index]))) });
    }

    private bool AcceptFreeformMove(WindowKey key, ScreenRect bounds)
    {
        if (controller.Primary is not { EffectiveFreeform: true } card || layout is not StageLayout geometry
            || controller.BoundMember(key) is not Guid member || controller.Find(member)?.Card.Id != card.Id
            || !geometry.Primary.Contains(bounds))
            return false;
        ScreenRect limit = geometry.Primary;
        var box = new RelativeRect((bounds.Left - limit.Left) / (double)limit.Width,
            (bounds.Top - limit.Top) / (double)limit.Height, bounds.Width / (double)limit.Width, bounds.Height / (double)limit.Height);
        controller.ReplaceCard(card with { Placements = card.Placements.SetItem(member, box) });
        return true;
    }

    private void ArrangeFreeform(bool stack)
    {
        if (controller.Primary is not { EffectiveFreeform: true } card)
            return;
        controller.ReplaceCard(card with
        {
            Placements = card.Members.Select((app, index) => (app.Id, DefaultPlacement(index, card.Members.Length, stack)))
                .ToImmutableDictionary(pair => pair.Id, pair => pair.Item2)
        });
    }

    private static RelativeRect DefaultPlacement(int index, int count, bool stack)
    {
        if (stack)
        {
            double offset = 0.055 + 0.27 * index / Math.Max(1, count - 1);
            return new RelativeRect(offset, offset, 0.65, 0.64);
        }
        int columns = (int)Math.Ceiling(Math.Sqrt(count));
        int rows = (int)Math.Ceiling(count / (double)columns);
        return new RelativeRect((index % columns + 0.02) / columns, (index / columns + 0.02) / rows,
            0.96 / columns, 0.96 / rows);
    }

    private static ScreenRect ToScreen(RelativeRect box, ScreenRect target)
    {
        int width = Math.Clamp((int)Math.Round(target.Width * box.Width), 1, target.Width);
        int height = Math.Clamp((int)Math.Round(target.Height * box.Height), 1, target.Height);
        int left = Math.Clamp(target.Left + (int)Math.Round(target.Width * box.X), target.Left, target.Right - width);
        int top = Math.Clamp(target.Top + (int)Math.Round(target.Height * box.Y), target.Top, target.Bottom - height);
        return new ScreenRect(left, top, left + width, top + height);
    }

    private void PlaceBackdrop(ScreenRect bounds, bool inspect, IEnumerable<WindowKey> members)
    {
        if (backdrop is null)
        {
            backdrop = new Window
            {
                WindowStyle = WindowStyle.None, ResizeMode = ResizeMode.NoResize, ShowInTaskbar = false,
                ShowActivated = false, Width = 100, Height = 100, IsHitTestVisible = false,
                Background = RailTheme.Background
            };
            nint messageOwner = new WindowInteropHelper(backdrop).EnsureHandle();
            HwndSource.FromHwnd(messageOwner)?.AddHook(BackdropMessage);
        }
        WorkspaceStyle style = controller.Current.Style;
        if (backdropStyle != style)
        {
            backdropStyle = style;
            Color color = (Color)ColorConverter.ConvertFromString(style.BackgroundColor);
            backdrop.Background = new SolidColorBrush(color);
            backdrop.Content = null;
            if (style.BackgroundImagePath is string path)
                _ = ShowBackdropImageAsync(backdrop, style, path);
        }
        nint own = new WindowInteropHelper(backdrop).EnsureHandle();
        if (!backdrop.IsVisible)
        {
            windows.SetToolBounds(own, bounds);
            backdrop.Show();
            backdropBounds = default;
            inspect = true;
        }
        if (backdropBounds != bounds && windows.SetToolBounds(own, bounds))
            backdropBounds = bounds;
        if (inspect)
        {
            var anchors = new List<nint> { handle };
            anchors.AddRange(members.Where(session.IsPlaced).Select(member => member.Handle));
            anchors.AddRange(dividers.Where(divider => divider.IsVisible).Select(divider => divider.Handle));
            if (dock?.IsVisible == true)
                anchors.Add(new WindowInteropHelper(dock).Handle);
            windows.SendToolBehind(own, anchors);
        }
    }

    private static nint BackdropMessage(nint hwnd, int message, nint wParam, nint lParam, ref bool handled)
    {
        const int MouseActivate = 0x0021;
        const int DoNotActivate = 3;
        handled = message == MouseActivate;
        return handled ? DoNotActivate : 0;
    }

    private async Task ShowBackdropImageAsync(Window host, WorkspaceStyle style, string path)
    {
        BitmapImage? picture = await Task.Run(() => LoadBackdrop(path));
        if (!closing && picture is not null && style == backdropStyle)
            host.Content = new Image { Source = picture, Stretch = Stretch.UniformToFill };
    }

    private static BitmapImage? LoadBackdrop(string path)
    {
        if (!Path.IsPathFullyQualified(path) || !File.Exists(path))
            return null;
        try
        {
            var image = new BitmapImage();
            using FileStream source = File.OpenRead(path);
            image.BeginInit();
            image.StreamSource = source;
            image.CacheOption = BitmapCacheOption.OnLoad;
            image.DecodePixelWidth = 1920;
            image.EndInit();
            image.Freeze();
            return image;
        }
        catch (Exception error) when (error is IOException or NotSupportedException or UnauthorizedAccessException
            or System.Runtime.InteropServices.ExternalException or ArgumentException)
        {
            return null;
        }
    }

    private void HideStageTools()
    {
        dividerDrag = null;
        foreach (SplitHandle divider in dividers)
            divider.Hide();
        dividerLocations.Clear();
        dock?.Suspend();
        backdrop?.Hide();
    }

    private void CloseStageTools()
    {
        backdrop?.Close();
    }
}
