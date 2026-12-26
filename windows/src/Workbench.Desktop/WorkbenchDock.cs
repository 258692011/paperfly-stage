using System.Globalization;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Threading;
using Workbench.Core;

namespace Workbench.Desktop;

internal sealed record DockAction(string Label, Action Execute, bool Enabled = true);

internal sealed record DockItem(string Name, ImageSource? Icon, bool Active, Action Open,
    IReadOnlyList<DockAction>? Actions = null, IReadOnlyList<DockItem>? Children = null, Guid? DragMemberId = null);

internal sealed class WorkbenchDock : Window
{
    private static readonly TimeSpan HoldDelay = TimeSpan.FromMilliseconds(450);
    private static readonly TimeSpan HideDelay = TimeSpan.FromMilliseconds(750);
    private readonly StackPanel items = new() { Orientation = Orientation.Horizontal };
    private readonly ScrollViewer scroll;
    private readonly FrameworkElement expandedContent;
    private readonly Border reveal;
    private readonly Popup popup = new() { Placement = PlacementMode.Top, AllowsTransparency = true, StaysOpen = true };
    private readonly DispatcherTimer holdTimer = new(DispatcherPriority.Input) { Interval = HoldDelay };
    private readonly DispatcherTimer hideTimer = new(DispatcherPriority.Background) { Interval = HideDelay };
    private Func<nint, ScreenRect, bool>? moveShell;
    private ScreenRect expandedBounds;
    private ScreenRect? appliedBounds;
    private uint dpi = 96;
    private bool autoHide;
    private bool expanded = true;
    private bool presenting;
    private Press? press;

    public WorkbenchDock(Window owner, Action add)
    {
        Owner = owner;
        WindowStyle = WindowStyle.None;
        ResizeMode = ResizeMode.NoResize;
        ShowActivated = false;
        ShowInTaskbar = false;
        Background = RailTheme.Background;
        Foreground = RailTheme.Text;
        Title = "开放工作台 Dock";
        Width = 420;
        Height = 58;

        scroll = new ScrollViewer
        {
            Content = items,
            VerticalScrollBarVisibility = ScrollBarVisibility.Disabled,
            HorizontalScrollBarVisibility = ScrollBarVisibility.Hidden,
            VerticalContentAlignment = VerticalAlignment.Center,
            PanningMode = PanningMode.HorizontalOnly,
            ClipToBounds = true
        };
        scroll.PreviewMouseWheel += (_, e) =>
        {
            if (scroll.ScrollableWidth <= 0)
                return;
            scroll.ScrollToHorizontalOffset(scroll.HorizontalOffset - Math.Sign(e.Delta) * 52);
            e.Handled = true;
        };

        Button addButton = WorkspacePanelControls.Button("＋", (_, _) => { ClosePopup(); add(); });
        addButton.Width = 42;
        addButton.Height = 40;
        addButton.Padding = new Thickness(3);
        addButton.FontSize = 20;
        addButton.Margin = new Thickness(7, 0, 0, 0);
        addButton.ToolTip = "添加应用";
        AutomationProperties.SetName(addButton, "添加应用");

        var row = new DockPanel { VerticalAlignment = VerticalAlignment.Center };
        DockPanel.SetDock(addButton, Dock.Right);
        row.Children.Add(addButton);
        row.Children.Add(scroll);
        expandedContent = new Border
        {
            Background = RailTheme.Panel,
            BorderBrush = RailTheme.Edge,
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(11),
            Padding = new Thickness(7, 4, 7, 4),
            Child = row
        };
        reveal = new Border { Background = RailTheme.Accent, CornerRadius = new CornerRadius(3) };
        AutomationProperties.SetName(reveal, "展开 Dock");
        var shell = new Grid();
        shell.Children.Add(expandedContent);
        shell.Children.Add(reveal);
        Content = shell;

        holdTimer.Tick += (_, _) => Hold();
        hideTimer.Tick += (_, _) =>
        {
            hideTimer.Stop();
            if (autoHide && !IsMouseOver && !popup.IsOpen && press is null)
            {
                expanded = false;
                ApplyBounds();
            }
        };
        MouseEnter += (_, _) =>
        {
            hideTimer.Stop();
            if (!expanded)
            {
                expanded = true;
                ApplyBounds();
            }
        };
        MouseLeave += (_, _) => ScheduleHide();
        Deactivated += (_, _) =>
        {
            if (press is null)
                ClosePopup();
        };
        PreviewKeyDown += (_, e) =>
        {
            if (e.Key != Key.Escape || (press is null && !popup.IsOpen))
                return;
            CancelPress();
            ClosePopup();
            e.Handled = true;
        };
        Closed += (_, _) =>
        {
            holdTimer.Stop();
            hideTimer.Stop();
            ClosePopup();
        };
    }

    public nint Handle => new WindowInteropHelper(this).EnsureHandle();
    public event Action<Guid, Point>? MemberDropped;

    public void Present(ScreenRect bounds, uint dpi, bool autoHide, Func<nint, ScreenRect, bool> setBounds)
    {
        if (bounds.IsEmpty)
        {
            Suspend();
            return;
        }

        bool entering = !presenting;
        bool policyChanged = this.autoHide != autoHide;
        expandedBounds = bounds;
        this.dpi = dpi;
        moveShell = setBounds;
        presenting = true;
        this.autoHide = autoHide;
        if (entering || policyChanged)
            expanded = !autoHide || IsMouseOver;
        if (!IsVisible)
        {
            ApplyBounds();
            Show();
            appliedBounds = null;
        }
        ApplyBounds();
    }

    public void Suspend()
    {
        presenting = false;
        CancelPress();
        ClosePopup();
        hideTimer.Stop();
        if (IsVisible)
            Hide();
        appliedBounds = null;
    }

    public void SetEntries(IReadOnlyList<DockItem> entries)
    {
        CancelPress();
        ClosePopup();
        items.Children.Clear();
        foreach (DockItem item in entries)
            items.Children.Add(BuildButton(item));
    }

    private Button BuildButton(DockItem item)
    {
        Button button = WorkspacePanelControls.Button(string.Empty, (sender, _) =>
        {
            if (sender is Button target)
                OpenItem(target, item);
        }, item.Active);
        button.MinWidth = 40;
        button.MaxWidth = 158;
        button.Height = 40;
        button.Margin = new Thickness(0, 0, 5, 0);
        button.Padding = new Thickness(7, 4, 7, 4);
        button.ToolTip = item.Name;
        AutomationProperties.SetName(button, item.Name);

        FrameworkElement icon = DockIcon(item);
        if (item.Active)
        {
            var content = new DockPanel();
            icon.Margin = new Thickness(0, 0, 6, 0);
            DockPanel.SetDock(icon, Dock.Left);
            content.Children.Add(icon);
            var name = new TextBlock
            {
                Text = item.Name,
                VerticalAlignment = VerticalAlignment.Center,
                TextTrimming = TextTrimming.CharacterEllipsis,
                MaxWidth = 96
            };
            content.Children.Add(name);
            button.Content = content;
        }
        else
        {
            button.Content = icon;
        }

        button.PreviewMouseRightButtonUp += (_, e) =>
        {
            e.Handled = true;
            ShowActions(button, item);
        };
        button.PreviewKeyDown += (_, e) =>
        {
            if (e.Key != Key.Apps && (e.Key != Key.F10 || (Keyboard.Modifiers & ModifierKeys.Shift) == 0))
                return;
            e.Handled = true;
            ShowActions(button, item);
        };
        button.PreviewMouseLeftButtonDown += (_, e) =>
        {
            ClosePopup();
            press = new Press(button, item, PointToScreen(e.GetPosition(this)), scroll.HorizontalOffset);
            if (item.Actions?.Count > 0 || item.DragMemberId is not null)
                holdTimer.Start();
        };
        button.PreviewMouseMove += (_, e) => MovePress(button, e);
        button.PreviewMouseLeftButtonUp += (_, e) => ReleasePress(button, e);
        button.LostMouseCapture += (_, _) =>
        {
            if (press?.Button == button)
                CancelPress();
        };
        return button;
    }

    private void OpenItem(Button button, DockItem item)
    {
        if (item.Children is { Count: > 0 } children)
        {
            OpenPopup(button, children.Select(child => new DockAction(child.Name, child.Open)));
            return;
        }

        ClosePopup();
        item.Open();
    }

    private void ShowActions(Button button, DockItem item)
    {
        if (item.Actions is { Count: > 0 } actions)
            OpenPopup(button, actions);
    }

    private void OpenPopup(Button anchor, IEnumerable<DockAction> actions)
    {
        var buttons = new StackPanel { MinWidth = 148 };
        foreach (DockAction action in actions)
        {
            Button button = WorkspacePanelControls.Button(action.Label, (_, _) =>
            {
                ClosePopup();
                action.Execute();
            });
            button.IsEnabled = action.Enabled;
            button.HorizontalContentAlignment = HorizontalAlignment.Left;
            button.Margin = new Thickness(0, 0, 0, 4);
            buttons.Children.Add(button);
        }
        popup.PlacementTarget = anchor;
        popup.VerticalOffset = -6;
        popup.Child = new Border
        {
            Background = RailTheme.Background,
            BorderBrush = RailTheme.Edge,
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(9),
            Padding = new Thickness(6, 6, 6, 2),
            Child = buttons
        };
        popup.IsOpen = true;
        hideTimer.Stop();
    }

    private void ClosePopup()
    {
        if (!popup.IsOpen)
            return;
        popup.IsOpen = false;
        popup.Child = null;
        popup.PlacementTarget = null;
        ScheduleHide();
    }

    private void Hold()
    {
        holdTimer.Stop();
        if (press is not { } current || current.Mode != PressMode.Click || Mouse.LeftButton != MouseButtonState.Pressed)
            return;
        current.Mode = PressMode.Hold;
        ShowActions(current.Button, current.Item);
    }

    private void MovePress(Button button, MouseEventArgs e)
    {
        if (press is not { } current || current.Button != button || e.LeftButton != MouseButtonState.Pressed)
            return;

        Point screen = PointToScreen(e.GetPosition(this));
        double dx = (screen.X - current.Origin.X) * 96 / dpi;
        double dy = (screen.Y - current.Origin.Y) * 96 / dpi;
        if (current.Mode == PressMode.Hold && current.Item.DragMemberId is not null && dy < -12)
        {
            current.Mode = PressMode.Drag;
            ClosePopup();
        }
        else if (current.Mode == PressMode.Click && Math.Abs(dx) > 8 && Math.Abs(dx) > Math.Abs(dy))
        {
            holdTimer.Stop();
            current.Mode = PressMode.Scroll;
        }
        else if (current.Mode == PressMode.Click && Math.Abs(dy) > 8)
        {
            holdTimer.Stop();
            current.Mode = PressMode.Cancel;
        }

        if (current.Mode == PressMode.Scroll)
        {
            scroll.ScrollToHorizontalOffset(current.InitialOffset - dx);
            e.Handled = true;
        }
        else if (current.Mode == PressMode.Drag)
        {
            e.Handled = true;
        }
    }

    private void ReleasePress(Button button, MouseButtonEventArgs e)
    {
        if (press is not { } current || current.Button != button)
            return;

        holdTimer.Stop();
        press = null;
        if (current.Mode != PressMode.Click)
        {
            e.Handled = true;
            button.ReleaseMouseCapture();
            if (current.Mode == PressMode.Drag && current.Item.DragMemberId is Guid member)
                MemberDropped?.Invoke(member, PointToScreen(e.GetPosition(this)));
        }
        ScheduleHide();
    }

    private void CancelPress()
    {
        Press? current = press;
        press = null;
        holdTimer.Stop();
        if (current?.Button.IsMouseCaptured == true)
            current.Button.ReleaseMouseCapture();
    }

    private void ScheduleHide()
    {
        if (!presenting || !autoHide || IsMouseOver || popup.IsOpen || press is not null)
            return;
        hideTimer.Stop();
        hideTimer.Start();
    }

    private void ApplyBounds()
    {
        if (!presenting || moveShell is null || expandedBounds.IsEmpty)
            return;

        expandedContent.Visibility = expanded ? Visibility.Visible : Visibility.Collapsed;
        reveal.Visibility = expanded ? Visibility.Collapsed : Visibility.Visible;
        ScreenRect bounds = expanded ? expandedBounds : SmallBounds();
        if (appliedBounds != bounds && moveShell(Handle, bounds))
            appliedBounds = bounds;
    }

    private ScreenRect SmallBounds()
    {
        int width = Math.Min(expandedBounds.Width, StageLayout.Pixels(84, dpi));
        int height = Math.Min(expandedBounds.Height, Math.Max(1, StageLayout.Pixels(6, dpi)));
        int left = expandedBounds.Left + (expandedBounds.Width - width) / 2;
        return new ScreenRect(left, expandedBounds.Bottom - height, left + width, expandedBounds.Bottom);
    }

    private static FrameworkElement DockIcon(DockItem item)
    {
        if (item.Icon is not null)
            return new Image { Source = item.Icon, Width = 23, Height = 23, Stretch = Stretch.Uniform };

        string glyph = item.Children is not null ? "\uE8B7" : string.IsNullOrWhiteSpace(item.Name) ? "?"
            : StringInfo.GetNextTextElement(item.Name.Trim());
        var label = new TextBlock
        {
            Text = glyph,
            FontSize = 17,
            Width = 23,
            TextAlignment = TextAlignment.Center,
            VerticalAlignment = VerticalAlignment.Center
        };
        if (item.Children is not null)
            label.FontFamily = new FontFamily("Segoe Fluent Icons");
        return label;
    }

    private enum PressMode { Click, Hold, Scroll, Drag, Cancel }

    private sealed record Press(Button Button, DockItem Item, Point Origin, double InitialOffset)
    {
        public PressMode Mode { get; set; }
    }
}
