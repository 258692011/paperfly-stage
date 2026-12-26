using Workbench.Core;
using static Workbench.Windows.NativeMethods;

namespace Workbench.Windows;

public sealed class Thumbnail : IDisposable
{
    private nint handle;
    private ScreenRect destination;

    internal Thumbnail(nint handle) => this.handle = handle;

    public bool IsValid => handle != 0;

    // The destination is measured in physical client pixels of the owning top-level window.
    public bool Update(ScreenRect hostClientRect)
    {
        if (handle == 0 || hostClientRect.IsEmpty)
            return false;

        if (DwmQueryThumbnailSourceSize(handle, out var source) < 0 || source.Width <= 0 || source.Height <= 0)
        {
            Dispose();
            return false;
        }

        double scale = Math.Min((double)hostClientRect.Width / source.Width, (double)hostClientRect.Height / source.Height);
        int width = Math.Clamp((int)Math.Round(source.Width * scale), 1, hostClientRect.Width);
        int height = Math.Clamp((int)Math.Round(source.Height * scale), 1, hostClientRect.Height);
        int left = hostClientRect.Left + (hostClientRect.Width - width) / 2;
        int top = hostClientRect.Top + (hostClientRect.Height - height) / 2;
        var fitted = new ScreenRect(left, top, left + width, top + height);
        if (fitted == destination)
            return true;

        var properties = new ThumbnailProperties
        {
            Flags = DwmTnpRectDestination | DwmTnpVisible,
            Destination = Rect.FromScreenRect(fitted),
            Visible = 1
        };
        if (DwmUpdateThumbnailProperties(handle, in properties) < 0)
        {
            Dispose();
            return false;
        }

        destination = fitted;
        return true;
    }

    public void Dispose()
    {
        if (handle == 0)
            return;

        DwmUnregisterThumbnail(handle);
        handle = 0;
    }
}
