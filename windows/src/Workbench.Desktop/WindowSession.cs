using Workbench.Core;
using Workbench.Windows;

namespace Workbench.Desktop;

// Tracks only geometry confirmed from the foreign window. The configuration layer never sees HWNDs.
internal sealed class WindowSession(WindowSystem windows)
{
    private sealed class Lease(WindowSnapshot original)
    {
        public WindowSnapshot Original { get; } = original;
        public ScreenRect LastApplied { get; set; } = original.Bounds;
        public ScreenRect? Pending { get; set; }
        public long RequestedAt { get; set; }
        public long? RestoringSince { get; set; }
        public bool Changed { get; set; }
        public bool Confirmed { get; set; }
        public bool Suspended { get; set; }
    }

    private const int MoveTimeoutMs = 700;
    private readonly Dictionary<WindowKey, Lease> leases = [];
    private readonly HashSet<WindowKey> detached = [];
    private readonly Queue<string> diagnostics = [];
    private HashSet<WindowKey> requested = [];

    public bool HasLeases => leases.Count != 0;
    public bool HasPendingMove => leases.Values.Any(lease => (!lease.Suspended && lease.Pending is not null)
        || lease.RestoringSince is not null);
    public bool IsPlaced(WindowKey key) => !detached.Contains(key)
        && leases.TryGetValue(key, out Lease? lease) && lease.Confirmed && !lease.Suspended && lease.RestoringSince is null;
    public IEnumerable<string> Diagnostics => diagnostics;
    public event Action<string>? StatusChanged;
    public Func<WindowKey, ScreenRect, bool>? AcceptManualPlacement { get; set; }

    public void Retry(WindowKey key) => detached.Remove(key);

    public void Reconcile(IReadOnlyDictionary<WindowKey, ScreenRect> targets, bool allowPlacement)
    {
        requested = targets.Keys.ToHashSet();
        detached.IntersectWith(requested);
        foreach (WindowKey key in leases.Keys.ToArray())
        {
            if (!targets.ContainsKey(key))
                Update(key, null, allowPlacement: false);
        }
        foreach (var (key, bounds) in targets)
            Update(key, bounds, allowPlacement);
    }

    private void Update(WindowKey key, ScreenRect? target, bool allowPlacement)
    {
        leases.TryGetValue(key, out Lease? lease);
        if (lease is null && (!allowPlacement || target is null || detached.Contains(key)))
            return;

        WindowSnapshot? current = windows.Read(key);
        if (lease?.RestoringSince is long restoringSince)
        {
            if (current is not null && current.Bounds.ApproximatelyEquals(lease.Original.Bounds, 2))
            {
                Record(key, "已确认交还原位");
                leases.Remove(key);
                lease = null;
            }
            else if (Environment.TickCount64 - restoringSince < MoveTimeoutMs)
            {
                return;
            }
            else
            {
                Detach(key, "未能确认窗口返回原位，已保留其当前状态。");
                return;
            }
        }

        bool temporarilyUnavailable = current is { IsMinimized: true }
            || (!allowPlacement && current is { IsVisible: false });
        if (lease is not null)
            lease.Suspended = target is not null && temporarilyUnavailable;
        if (target is not null && temporarilyUnavailable)
            return;

        if (current is null || !current.IsVisible || current.IsMinimized || current.IsMaximized || current.IsArranged)
        {
            if (lease is not null || allowPlacement)
                Detach(key, "窗口位置或状态已改变，请还原窗口后重新选择。");
            return;
        }

        if (lease?.Pending is ScreenRect pending)
        {
            if (current.Bounds.ApproximatelyEquals(pending, 2))
            {
                lease.Pending = null;
                lease.Changed = true;
                lease.Confirmed = true;
                lease.LastApplied = current.Bounds;
                Record(key, $"已确认 {current.Bounds}");
            }
            else if (Environment.TickCount64 - lease.RequestedAt < MoveTimeoutMs)
            {
                return;
            }
            else
            {
                if (current.Bounds.ApproximatelyEquals(lease.LastApplied, 2))
                {
                    lease.Pending = null;
                    PausePlacement(key, "窗口未采用请求的位置或尺寸，请检查应用能否缩放。");
                }
                else
                {
                    Detach(key, "窗口未采用请求的位置或尺寸，已保留当前位置。");
                }
                return;
            }
        }

        if (lease is not null && !WindowPlacementPolicy.CanRestore(lease.LastApplied, current.Bounds, true, true))
        {
            if (allowPlacement && target is not null && AcceptManualPlacement?.Invoke(key, current.Bounds) == true)
            {
                lease.Changed = true;
                lease.LastApplied = current.Bounds;
                return;
            }
            Detach(key, "窗口已由外部重新摆放。点击卡片可以重新安排行列。");
            return;
        }

        if (target is null)
        {
            if (lease?.Changed == true && !current.Bounds.ApproximatelyEquals(lease.Original.Bounds, 2))
            {
                bool restored = windows.Restore(key, lease.Original.Placement);
                if (restored)
                {
                    lease.RestoringSince = Environment.TickCount64;
                    Record(key, "已请求交还摆位");
                    return;
                }

                Record(key, "Windows 未接受交还摆位");
                StatusChanged?.Invoke("Windows 未能还原其中一个窗口的位置，窗口仍可从任务栏访问。");
            }

            leases.Remove(key);
            return;
        }

        if (!allowPlacement || target.Value.IsEmpty || detached.Contains(key))
            return;

        if (lease is null)
        {
            lease = new Lease(current);
            leases.Add(key, lease);
        }
        if (current.Bounds.ApproximatelyEquals(target.Value, 2))
        {
            lease.Confirmed = true;
            return;
        }

        if (!windows.Move(key, target.Value))
        {
            PausePlacement(key, "Windows 未接受摆位，请确认该窗口可调整大小。");
            return;
        }

        lease.Pending = target;
        lease.RequestedAt = Environment.TickCount64;
        Record(key, $"请求摆位 {target.Value}");
    }

    private void Detach(WindowKey key, string message)
    {
        leases.Remove(key);
        PausePlacement(key, message);
    }

    private void PausePlacement(WindowKey key, string message)
    {
        if (requested.Contains(key))
            detached.Add(key);
        Record(key, message);
        StatusChanged?.Invoke(message);
    }

    public void Record(WindowKey key, string message)
    {
        if (diagnostics.Count == 160)
            diagnostics.Dequeue();
        diagnostics.Enqueue($"{DateTimeOffset.Now:HH:mm:ss.fff} HWND=0x{key.Handle:X} PID={key.ProcessId} {message}");
    }
}
