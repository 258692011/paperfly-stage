using System.Windows;
using Workbench.Core;
using Workbench.Windows;

namespace Workbench.Desktop;

internal sealed class PreviewTile(WindowKey key, FrameworkElement area)
{
    private Thumbnail? thumbnail;
    private ScreenRect? lastBounds;
    private long retryAt;

    public WindowKey Key { get; } = key;

    public void Update(WindowSystem windows, nint host, Point origin, ScreenRect viewport, bool inspect)
    {
        if (!area.IsLoaded || !area.IsVisible || area.ActualWidth <= 0 || area.ActualHeight <= 0)
        {
            Release();
            return;
        }

        ScreenRect bounds = BoundsInClient(area, origin);
        if (bounds.IsEmpty || !viewport.Contains(bounds))
        {
            Release();
            return;
        }

        if (inspect || thumbnail is null)
        {
            if (thumbnail is null && Environment.TickCount64 < retryAt)
                return;

            if (!windows.CanPreview(Key))
            {
                RetryLater();
                return;
            }
        }

        thumbnail ??= windows.Preview(host, Key);
        if (thumbnail is null || !thumbnail.IsValid)
        {
            RetryLater();
            return;
        }

        if (inspect || bounds != lastBounds)
        {
            if (!thumbnail.Update(bounds))
                RetryLater();
            else
                lastBounds = bounds;
        }
    }

    public void Release()
    {
        thumbnail?.Dispose();
        thumbnail = null;
        lastBounds = null;
    }

    private void RetryLater()
    {
        Release();
        retryAt = Environment.TickCount64 + 1_000;
    }

    public static ScreenRect BoundsInClient(FrameworkElement element, Point origin)
    {
        Point start = element.PointToScreen(new Point()) - (Vector)origin;
        Point end = element.PointToScreen(new Point(element.ActualWidth, element.ActualHeight)) - (Vector)origin;
        return new ScreenRect((int)Math.Round(start.X), (int)Math.Round(start.Y),
            (int)Math.Round(end.X), (int)Math.Round(end.Y));
    }
}
