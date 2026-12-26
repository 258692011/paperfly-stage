using System.Runtime.InteropServices;
using System.Security;
using System.Security.Principal;
using System.Text;
using Microsoft.Win32.SafeHandles;
using Workbench.Core;
using static Workbench.Windows.NativeMethods;

namespace Workbench.Windows;

public readonly record struct WindowKey(nint Handle, uint ProcessId, uint ThreadId, long ProcessStartTicks);

public sealed record WindowCandidate(WindowKey Key, string Title, string Application);

public sealed record WindowSnapshot(
    ScreenRect Bounds, WindowPlacement Placement, bool IsMinimized, bool IsMaximized, bool IsVisible)
{
    public bool IsArranged { get; init; }
}

public readonly record struct MonitorInfo(ScreenRect Bounds, ScreenRect WorkArea, uint Dpi)
{
    public string DeviceId { get; init; } = string.Empty;
    public string Name { get; init; } = "显示器";
    public bool IsPrimary { get; init; }
}

internal readonly record struct WindowAppIdentity(string? ApplicationId, string? Executable);

public sealed class WindowPlacement
{
    internal NativeMethods.Placement Value { get; }

    internal WindowPlacement(NativeMethods.Placement value) => Value = value;
}

public sealed class WindowIcon : SafeHandleZeroOrMinusOneIsInvalid
{
    internal WindowIcon(nint handle) : base(ownsHandle: true) => SetHandle(handle);

    protected override bool ReleaseHandle() => DestroyIcon(handle);
}

// Use from the interactive desktop thread. The host must declare PerMonitorV2.
public sealed class WindowSystem : IDisposable
{
    private readonly uint ownProcessId = (uint)Environment.ProcessId;
    private readonly SecurityIdentifier? ownUser;
    private readonly uint? ownSession;
    private IVirtualDesktopManager? desktopManager;

    public WindowSystem()
    {
        using var identity = WindowsIdentity.GetCurrent();
        ownUser = identity.User;
        ownSession = ProcessIdToSessionId(ownProcessId, out uint sessionId) ? sessionId : null;

        try
        {
            var type = Type.GetTypeFromCLSID(new Guid("aa509086-5ca9-4c25-8f95-589d3c07b48a"));
            if (type is not null)
                desktopManager = Activator.CreateInstance(type) as IVirtualDesktopManager;
        }
        catch (COMException)
        {
            // If the shell cannot establish desktop membership, leave other windows alone.
        }
    }

    public IReadOnlyList<WindowCandidate> Discover()
    {
        var candidates = new List<WindowCandidate>();
        EnumWindows((handle, _) =>
        {
            if (!IsPlaceableWindow(handle))
                return true;

            var title = new StringBuilder(512);
            if (GetWindowTextW(handle, title, title.Capacity) == 0 ||
                !TryReadKey(handle, out var key) || !IsEligibleProcess(key, out var application))
                return true;

            var displayTitle = title.ToString().Trim();
            if (displayTitle.Length > 0)
                candidates.Add(new WindowCandidate(key, displayTitle, application));
            return true;
        }, 0);

        return candidates;
    }

    public bool IsCurrent(WindowKey key) => TryReadKey(key.Handle, out var current) && current == key;

    public WindowSnapshot? Read(WindowKey key)
    {
        if (!IsCurrent(key) || !GetWindowRect(key.Handle, out var frame))
            return null;

        var placement = NativeMethods.Placement.Create();
        if (!GetWindowPlacement(key.Handle, ref placement))
            return null;

        var snapshot = new WindowSnapshot(VisibleBounds(key.Handle, frame), new WindowPlacement(placement),
            IsIconic(key.Handle), IsZoomed(key.Handle), IsVisibleOnCurrentDesktop(key.Handle))
        {
            IsArranged = IsWindowArranged(key.Handle)
        };
        return IsCurrent(key) ? snapshot : null;
    }

    public bool Move(WindowKey key, ScreenRect visibleBounds, bool asynchronous = true)
    {
        if (visibleBounds.IsEmpty || !CanArrange(key) || !GetWindowRect(key.Handle, out var outer))
            return false;

        var visible = VisibleBounds(key.Handle, outer);
        if (visible == visibleBounds)
            return true;

        // SetWindowPos expects the whole frame, including the invisible resize border.
        var adjusted = new ScreenRect(
            visibleBounds.Left + outer.Left - visible.Left,
            visibleBounds.Top + outer.Top - visible.Top,
            visibleBounds.Right + outer.Right - visible.Right,
            visibleBounds.Bottom + outer.Bottom - visible.Bottom);
        if (adjusted.IsEmpty || !HasWindowThread(key))
            return false;

        uint flags = SwpNoActivate | SwpNoZOrder | SwpNoOwnerZOrder;
        if (outer.Left == adjusted.Left && outer.Top == adjusted.Top)
            flags |= SwpNoMove;
        if (outer.Right - outer.Left == adjusted.Width && outer.Bottom - outer.Top == adjusted.Height)
            flags |= SwpNoSize;
        if (asynchronous)
            flags |= SwpAsyncWindowPos;
        return SetWindowPos(key.Handle, 0, adjusted.Left, adjusted.Top, adjusted.Width, adjusted.Height, flags);
    }

    public bool Restore(WindowKey key, WindowPlacement placement)
    {
        if (!CanArrange(key))
            return false;

        var native = placement.Value;
        // All admitted windows are visible and restored. Keep Windows' workspace coordinates.
        native.ShowCommand = SwShowNoActivate;
        native.Flags |= WpfAsyncWindowPlacement;
        return HasWindowThread(key) && SetWindowPlacement(key.Handle, in native);
    }

    public bool Activate(WindowKey key)
    {
        if (!IsCurrent(key) || !IsEligibleProcess(key) || IsIconic(key.Handle) ||
            !IsVisibleOnCurrentDesktop(key.Handle))
            return false;

        nint popup = GetLastActivePopup(key.Handle);
        nint target = popup != 0 && popup != key.Handle && GetAncestor(popup, GaRootOwner) == key.Handle &&
            IsWindowEnabled(popup) && IsVisibleOnCurrentDesktop(popup) ? popup : key.Handle;
        return IsWindowEnabled(target) && HasWindowThread(key) && SetForegroundWindow(target);
    }

    public bool RestoreMinimizedForSelection(WindowKey key) => IsIconic(key.Handle)
        && IsPlaceableWindow(key.Handle, allowMinimized: true) && IsEligibleProcess(key) && HasWindowThread(key)
        && ShowWindowAsync(key.Handle, SwRestore);

    public bool Raise(WindowKey key)
    {
        if (!CanArrange(key) || !HasWindowThread(key))
            return false;

        // HWND_TOP moves within the normal z-order and leaves keyboard activation to the explicit user action.
        return SetWindowPos(key.Handle, 0, 0, 0, 0, 0,
            SwpNoMove | SwpNoSize | SwpNoActivate | SwpNoOwnerZOrder | SwpAsyncWindowPos);
    }

    public WindowKey? ForegroundRoot()
    {
        nint foreground = GetForegroundWindow();
        if (foreground == 0)
            return null;

        nint root = GetAncestor(foreground, GaRootOwner);
        return TryReadKey(root, out var key) ? key : null;
    }

    public bool TryGetMonitor(nint handle, out MonitorInfo info) => TryGetDialogMonitor(handle, out info);

    public static bool TryGetDialogMonitor(nint handle, out MonitorInfo info)
    {
        nint monitor = MonitorFromWindow(handle, MonitorDefaultToNearest);
        return TryReadMonitor(monitor, GetDpiForWindow(handle), out info);
    }

    public IReadOnlyList<MonitorInfo> GetMonitors()
    {
        var monitors = new List<MonitorInfo>();
        EnumDisplayMonitors(0, 0, (monitor, _, _, _) =>
        {
            if (TryReadMonitor(monitor, 0, out MonitorInfo info))
                monitors.Add(info);
            return true;
        }, 0);
        return monitors.OrderByDescending(monitor => monitor.IsPrimary).ThenBy(monitor => monitor.DeviceId).ToArray();
    }

    private static bool TryReadMonitor(nint monitor, uint dpi, out MonitorInfo info)
    {
        var native = NativeMethods.Monitor.Create();
        if (monitor == 0 || !GetMonitorInfoW(monitor, ref native))
        {
            info = default;
            return false;
        }

        if (dpi == 0 && GetDpiForMonitor(monitor, 0, out dpi, out _) < 0)
            dpi = 96;
        string displayNumber = native.DeviceName.Split("DISPLAY", StringSplitOptions.None).Last();
        info = new MonitorInfo(native.Bounds.ToScreenRect(), native.WorkArea.ToScreenRect(), dpi == 0 ? 96 : dpi)
        {
            DeviceId = native.DeviceName,
            Name = $"显示器 {displayNumber}",
            IsPrimary = (native.Flags & MonitorInfoPrimary) != 0
        };
        return true;
    }

    internal WindowAppIdentity? ReadAppIdentity(WindowKey key)
    {
        if (!IsEligibleProcess(key) || !IsVisibleOnCurrentDesktop(key.Handle) || GetAncestor(key.Handle, GaRoot) != key.Handle)
            return null;

        using var process = OpenProcess(ProcessQueryLimitedInformation, false, key.ProcessId);
        if (process.IsInvalid || !GetProcessTimes(process, out var start, out _, out _, out _) || start.Value != key.ProcessStartTicks)
            return null;

        var path = new StringBuilder(1024);
        uint pathLength = (uint)path.Capacity;
        string? executable = QueryFullProcessImageNameW(process, 0, path, ref pathLength) ? path.ToString() : null;
        string? applicationId = ShellInterop.ReadWindowApplicationId(key.Handle) ?? GetPackagedAppId(process);
        if (string.Equals(Path.GetFileName(executable), "ApplicationFrameHost.exe", StringComparison.OrdinalIgnoreCase))
        {
            executable = null;
            applicationId ??= FindHostedApplication(key);
        }

        return HasWindowThread(key) ? new WindowAppIdentity(applicationId, executable) : null;
    }

    private string? FindHostedApplication(WindowKey parent)
    {
        string? applicationId = null;
        EnumChildWindows(parent.Handle, (handle, unused) =>
        {
            if (!TryReadKey(handle, out WindowKey child) || child.ProcessId == parent.ProcessId || !IsEligibleProcess(child))
                return true;

            using var process = OpenProcess(ProcessQueryLimitedInformation, false, child.ProcessId);
            if (!process.IsInvalid && GetProcessTimes(process, out var started, out _, out _, out _)
                && started.Value == child.ProcessStartTicks)
                applicationId = GetPackagedAppId(process);
            return applicationId is null;
        }, 0);
        return applicationId;
    }

    private static string? GetPackagedAppId(SafeProcessHandle process)
    {
        uint length = 0;
        const int insufficientBuffer = 122;
        if (GetApplicationUserModelId(process, ref length, null) != insufficientBuffer || length is 0 or > 1024)
            return null;

        var id = new StringBuilder((int)length);
        return GetApplicationUserModelId(process, ref length, id) == 0 ? id.ToString() : null;
    }

    public bool SetToolBounds(nint handle, ScreenRect bounds)
    {
        if (bounds.IsEmpty || !Owns(handle))
            return false;

        return SetWindowPos(handle, 0, bounds.Left, bounds.Top, bounds.Width, bounds.Height,
            SwpNoActivate | SwpNoZOrder | SwpNoOwnerZOrder);
    }

    public bool SendToolBehind(nint handle) => SendToolBehind(handle, []);

    public bool SendToolBehind(nint handle, IReadOnlyCollection<nint> anchors)
    {
        if (!Owns(handle))
            return false;

        nint insertAfter = 1; // HWND_BOTTOM if no tracked anchor is visible.
        if (anchors.Count > 0)
        {
            var remaining = anchors.Where(anchor => anchor != 0 && anchor != handle
                && GetAncestor(anchor, GaRoot) == anchor && (GetWindowLongW(anchor, GwlExStyle) & WsExTopmost) == 0
                && (Owns(anchor) ? IsWindowVisible(anchor) : IsVisibleOnCurrentDesktop(anchor))).ToHashSet();
            nint anchor = GetTopWindow(0);
            for (int index = 0; anchor != 0 && remaining.Count > 0 && index < 4096; index++, anchor = GetWindow(anchor, GwNext))
                if (remaining.Remove(anchor))
                    insertAfter = anchor;
        }

        return SetWindowPos(handle, insertAfter, 0, 0, 0, 0,
            SwpNoMove | SwpNoSize | SwpNoActivate | SwpNoOwnerZOrder);
    }

    public bool RegisterAddHotkey(nint handle, int id) => Owns(handle) && id is >= 0 and <= 0xbfff
        && RegisterHotKey(handle, id, ModControl | ModAlt | ModNoRepeat, VirtualKeyN);

    public bool UnregisterAddHotkey(nint handle, int id) => Owns(handle) && id is >= 0 and <= 0xbfff
        && UnregisterHotKey(handle, id);

    private bool Owns(nint handle) => GetWindowThreadProcessId(handle, out uint owner) != 0 && owner == ownProcessId;

    public bool CanPreview(WindowKey key) => IsCurrent(key) && !IsIconic(key.Handle) &&
        IsVisibleOnCurrentDesktop(key.Handle) &&
        (!GetWindowDisplayAffinity(key.Handle, out uint affinity) || affinity == 0);

    public WindowIcon? TryGetIcon(WindowKey key)
    {
        if (!IsCurrent(key))
            return null;

        // Class icons are available without sending a synchronous message to an external window.
        nint shared = GetClassLongPtrW(key.Handle, GclpSmallIcon);
        if (shared == 0)
            shared = GetClassLongPtrW(key.Handle, GclpIcon);
        if (shared == 0 || !HasWindowThread(key))
            return null;

        nint copy = CopyIcon(shared);
        return copy == 0 ? null : new WindowIcon(copy);
    }

    public Thumbnail? Preview(nint hostHwnd, WindowKey key)
    {
        if (GetWindowThreadProcessId(hostHwnd, out uint owner) == 0 || owner != ownProcessId ||
            GetAncestor(hostHwnd, GaRoot) != hostHwnd || GetAncestor(key.Handle, GaRoot) != key.Handle ||
            !IsEligibleProcess(key) || !CanPreview(key) ||
            DwmRegisterThumbnail(hostHwnd, key.Handle, out nint thumbnail) < 0 || thumbnail == 0)
            return null;

        return new Thumbnail(thumbnail);
    }

    public void Dispose()
    {
        if (desktopManager is not null)
            Marshal.ReleaseComObject(desktopManager);
        desktopManager = null;
    }

    private bool CanArrange(WindowKey key) => IsPlaceableWindow(key.Handle) && IsEligibleProcess(key);

    private bool IsPlaceableWindow(nint handle, bool allowMinimized = false)
    {
        if (handle == 0 || !IsWindowVisible(handle) || handle == GetShellWindow() || handle == GetDesktopWindow() ||
            GetAncestor(handle, GaRoot) != handle || GetWindow(handle, GwOwner) != 0 || !IsWindowEnabled(handle) ||
            (!allowMinimized && IsIconic(handle)) || IsZoomed(handle) || IsWindowArranged(handle))
            return false;

        int style = GetWindowLongW(handle, GwlExStyle);
        return (style & (WsExToolWindow | WsExNoActivate | WsExTopmost)) == 0 && IsVisibleOnCurrentDesktop(handle);
    }

    private bool IsVisibleOnCurrentDesktop(nint handle)
    {
        if (desktopManager is null || !IsWindowVisible(handle) ||
            DwmGetWindowAttribute(handle, DwmwaCloaked, out uint cloaked, sizeof(uint)) < 0 || cloaked != 0)
            return false;

        try
        {
            return desktopManager.IsWindowOnCurrentVirtualDesktop(handle, out bool current) >= 0 && current;
        }
        catch (COMException)
        {
            return false;
        }
    }

    private bool IsEligibleProcess(WindowKey key) => IsEligibleProcess(key, out _, readName: false);

    private bool IsEligibleProcess(WindowKey key, out string application, bool readName = true)
    {
        application = $"PID {key.ProcessId}";
        if (ownUser is null || ownSession is null || key.ProcessId == ownProcessId ||
            !ProcessIdToSessionId(key.ProcessId, out uint session) || session != ownSession)
            return false;

        using var process = OpenProcess(ProcessQueryLimitedInformation, false, key.ProcessId);
        if (process.IsInvalid || !GetProcessTimes(process, out var started, out _, out _, out _) ||
            started.Value != key.ProcessStartTicks || !OpenProcessToken(process, TokenQuery, out var token))
            return false;

        using (token)
        {
            if (!GetTokenInformation(token, TokenElevation, out uint elevated, sizeof(uint), out _) || elevated != 0)
                return false;

            try
            {
                using var identity = new WindowsIdentity(token.DangerousGetHandle());
                if (identity.User is not SecurityIdentifier user || !ownUser.Equals(user))
                    return false;
            }
            catch (Exception error) when (error is ArgumentException or SecurityException or UnauthorizedAccessException)
            {
                return false;
            }
        }

        if (readName)
        {
            var path = new StringBuilder(1024);
            uint size = (uint)path.Capacity;
            if (QueryFullProcessImageNameW(process, 0, path, ref size))
                application = Path.GetFileNameWithoutExtension(path.ToString());
        }

        return HasWindowThread(key);
    }

    private static bool TryReadKey(nint handle, out WindowKey key)
    {
        key = default;
        uint threadId = GetWindowThreadProcessId(handle, out uint processId);
        if (threadId == 0 || processId == 0)
            return false;

        using var process = OpenProcess(ProcessQueryLimitedInformation, false, processId);
        if (process.IsInvalid || !GetProcessTimes(process, out var started, out _, out _, out _))
            return false;

        key = new WindowKey(handle, processId, threadId, started.Value);
        return HasWindowThread(key);
    }

    private static bool HasWindowThread(WindowKey key) =>
        GetWindowThreadProcessId(key.Handle, out uint processId) == key.ThreadId && processId == key.ProcessId;

    private static ScreenRect VisibleBounds(nint handle, Rect outer)
    {
        if (DwmGetWindowAttribute(handle, DwmwaExtendedFrameBounds, out Rect visible, (uint)Marshal.SizeOf<Rect>()) >= 0 &&
            visible.Right > visible.Left && visible.Bottom > visible.Top)
            return visible.ToScreenRect();
        return outer.ToScreenRect();
    }

    [ComImport]
    [Guid("a5cd92ff-29be-454c-8d04-d82879fb3f1b")]
    [InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IVirtualDesktopManager
    {
        [PreserveSig]
        int IsWindowOnCurrentVirtualDesktop(nint topLevelWindow, [MarshalAs(UnmanagedType.Bool)] out bool onCurrentDesktop);
    }
}
