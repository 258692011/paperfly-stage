using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Interop;

namespace Workbench.Desktop;

internal sealed class SplitHandle : Window
{
    private readonly Thumb thumb;

    public SplitHandle(Window owner, bool horizontal)
    {
        Owner = owner;
        WindowStyle = WindowStyle.None;
        ResizeMode = ResizeMode.NoResize;
        ShowActivated = false;
        ShowInTaskbar = false;
        Background = RailTheme.Background;
        Width = 10;
        Height = 220;

        var grip = new FrameworkElementFactory(typeof(Border));
        grip.SetValue(Border.BackgroundProperty, RailTheme.Edge);
        grip.SetValue(horizontal ? Border.WidthProperty : Border.HeightProperty, 3.0);
        grip.SetValue(Border.CornerRadiusProperty, new CornerRadius(1.5));
        var surface = new FrameworkElementFactory(typeof(Border));
        surface.SetValue(Border.BackgroundProperty, RailTheme.Background);
        surface.AppendChild(grip);
        thumb = new Thumb
        {
            Cursor = horizontal ? Cursors.SizeWE : Cursors.SizeNS,
            Focusable = true,
            Template = new ControlTemplate(typeof(Thumb)) { VisualTree = surface }
        };
        AutomationProperties.SetName(thumb, "拖动调整分屏比例");
        thumb.DragStarted += (_, _) => DragStarted?.Invoke();
        int Coordinate()
        {
            Point point = thumb.PointToScreen(Mouse.GetPosition(thumb));
            return (int)Math.Round(horizontal ? point.X : point.Y);
        }
        thumb.DragDelta += (_, _) => DragMoved?.Invoke(Coordinate());
        thumb.DragCompleted += (_, e) => DragFinished?.Invoke(e.Canceled, Coordinate());
        thumb.PreviewKeyDown += (_, e) =>
        {
            if (e.Key == Key.Escape && thumb.IsDragging)
            {
                thumb.CancelDrag();
                e.Handled = true;
            }
            else if ((horizontal && e.Key is Key.Left or Key.Right) || (!horizontal && e.Key is Key.Up or Key.Down))
            {
                StepRequested?.Invoke(e.Key is Key.Left or Key.Up ? -0.05 : 0.05);
                e.Handled = true;
            }
        };
        Content = thumb;
    }

    public nint Handle => new WindowInteropHelper(this).EnsureHandle();
    public bool IsDragging => thumb.IsDragging;
    public event Action? DragStarted;
    public event Action<int>? DragMoved;
    public event Action<bool, int>? DragFinished;
    public event Action<double>? StepRequested;

    public void ShowActions(ContextMenu menu)
    {
        menu.PlacementTarget = thumb;
        menu.IsOpen = true;
    }
}
