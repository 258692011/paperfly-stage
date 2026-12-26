namespace Workbench.Core;

public static class WindowPlacementPolicy
{
    /// <summary>Only undo the position this session applied to the same window.</summary>
    public static bool CanRestore(ScreenRect lastAppliedBounds, ScreenRect currentBounds,
        bool identityMatches, bool normalWindow, int tolerance = 2) =>
        identityMatches && normalWindow && !lastAppliedBounds.IsEmpty && !currentBounds.IsEmpty &&
        lastAppliedBounds.ApproximatelyEquals(currentBounds, tolerance);
}
