using Workbench.Core;

(string Name, Action Run)[] tests =
[
    ("Default layout respects the work area", DefaultLayout),
    ("Mixed DPI supports a negative monitor origin", ScaledLayout),
    ("Narrow displays retain a usable primary pane", NarrowLayout),
    ("Split panes and divider cover the primary bounds", SplitCoverage),
    ("Divider drag clamps both panes to their minimum size", DragLimits),
    ("Divider center round trips without a jump", DragRoundTrip),
    ("Window restoration requires the original identity and normal state", RestoreIdentity),
    ("Window restoration respects external moves and size changes", RestoreBounds),
    ("Preview viewport excludes partially visible tiles", PreviewViewport),
    ("Right rail appearance changes the primary bounds and preserves the work area", MirroredRailModes),
    ("Fullscreen ignores scale and aspect and keeps the inner margin", FullscreenLayout),
    ("Dock reserve is shared with normal primary geometry", DockInset),
    ("Dragging a pair in a three-member split keeps the third member fixed", AdjacentShares),
    ("Vertical split respects minimums and rejects a group that cannot fit", VerticalGroup),
    ("Dragging a minimum-clamped member leaves the adjacent pair's neighbor in place", ClampedAdjacentShares)
];

int failed = 0;
foreach (var (name, run) in tests)
{
    try
    {
        run();
        Console.WriteLine($"PASS {name}");
    }
    catch (Exception exception)
    {
        failed++;
        Console.Error.WriteLine($"FAIL {name}: {exception.Message}");
    }
}

Console.WriteLine($"{tests.Length - failed}/{tests.Length} checks passed.");
return failed == 0 ? 0 : 1;

static void DefaultLayout()
{
    var workArea = new ScreenRect(0, 0, 1920, 1040);
    var layout = StageLayout.Create(workArea, 96);
    Equal(new ScreenRect(0, 0, 232, 1040), layout.Rail);
    Equal(new ScreenRect(240, 8, 1912, 1032), layout.Primary);
    Equal(12, layout.SplitDividerWidth);
    Check(workArea.Contains(layout.Rail) && workArea.Contains(layout.Primary));
}

static void ScaledLayout()
{
    var workArea = new ScreenRect(-1920, -300, 0, 740);
    var layout = StageLayout.Create(workArea, 144);
    Equal(new ScreenRect(-1920, -300, -1572, 740), layout.Rail);
    Equal(new ScreenRect(-1560, -288, -12, 728), layout.Primary);
    Equal(18, layout.SplitDividerWidth);
    Equal(480, layout.MinimumPaneWidth);
    Equal(8, StageLayout.Pixels(8, 0));
}

static void NarrowLayout()
{
    var workArea = new ScreenRect(-100, 15, 540, 1024);
    var layout = StageLayout.Create(workArea, 192);
    Check(workArea.Contains(layout.Rail) && workArea.Contains(layout.Primary));
    Check(layout.Rail.Right < layout.Primary.Left);
    Check(!layout.TrySplit(0.5, out _));
    Equal(0.5, layout.SplitShareAt(workArea.Left));
    Check(!StageLayout.Create(default, 96).TrySplit(0.5, out _));
}

static void SplitCoverage()
{
    var layout = StageLayout.Create(new ScreenRect(-2496, -256, 0, 1040), 144);
    var split = RequireSplit(layout, 0.62);
    Equal(layout.Primary.Left, split.Left.Left);
    Equal(split.Left.Right, split.Divider.Left);
    Equal(split.Divider.Right, split.Right.Left);
    Equal(layout.Primary.Right, split.Right.Right);
    Equal(layout.Primary.Height, split.Left.Height);
    Equal(layout.Primary.Height, split.Right.Height);
    Equal(layout.SplitDividerWidth, split.Divider.Width);
    Equal(layout.Primary.Width, split.Left.Width + split.Divider.Width + split.Right.Width);
    Equal((double)split.Left.Width / (split.Left.Width + split.Right.Width), split.LeftShare);
}

static void DragLimits()
{
    var layout = StageLayout.Create(new ScreenRect(0, 0, 1920, 1040), 96);
    var leftmost = RequireSplit(layout, layout.SplitShareAt(int.MinValue));
    var rightmost = RequireSplit(layout, layout.SplitShareAt(int.MaxValue));
    Equal(layout.MinimumPaneWidth, leftmost.Left.Width);
    Equal(layout.MinimumPaneWidth, rightmost.Right.Width);
    Check(leftmost.Right.Width > layout.MinimumPaneWidth);
    Check(rightmost.Left.Width > layout.MinimumPaneWidth);
    Equal(RequireSplit(layout, 0.5), RequireSplit(layout, double.NaN));
}

static void DragRoundTrip()
{
    var layout = StageLayout.Create(new ScreenRect(-2496, -256, 0, 1040), 120);
    var initial = RequireSplit(layout, 0.5);
    int initialCenter = initial.Divider.Left + initial.Divider.Width / 2;
    Equal(initial, RequireSplit(layout, layout.SplitShareAt(initialCenter)));

    var dragged = RequireSplit(layout, layout.SplitShareAt(initialCenter + 100));
    Equal(initial.Left.Left, dragged.Left.Left);
    Equal(initial.Right.Right, dragged.Right.Right);
    Equal(initial.Left.Width + 100, dragged.Left.Width);
    Equal(initial.Right.Width - 100, dragged.Right.Width);
}

static void RestoreIdentity()
{
    var bounds = new ScreenRect(200, 0, 1920, 1040);
    Check(WindowPlacementPolicy.CanRestore(bounds, bounds, identityMatches: true, normalWindow: true));
    Check(!WindowPlacementPolicy.CanRestore(bounds, bounds, identityMatches: false, normalWindow: true));
    Check(!WindowPlacementPolicy.CanRestore(bounds, bounds, identityMatches: true, normalWindow: false));
    Check(!WindowPlacementPolicy.CanRestore(default, default, identityMatches: true, normalWindow: true));
}

static void RestoreBounds()
{
    var bounds = new ScreenRect(-1520, 8, -8, 1040);
    Check(WindowPlacementPolicy.CanRestore(bounds, bounds with { Left = -1518 }, true, true));
    Check(!WindowPlacementPolicy.CanRestore(bounds, bounds with { Left = -1517 }, true, true));
    Check(!WindowPlacementPolicy.CanRestore(bounds, bounds with { Bottom = 1000 }, true, true));
    Check(!WindowPlacementPolicy.CanRestore(bounds, bounds with { Right = -7 }, true, true, tolerance: 0));
}

static void PreviewViewport()
{
    var viewport = new ScreenRect(-300, -50, -160, 30);
    Check(viewport.Contains(new ScreenRect(-300, -30, -200, 30)));
    Check(!viewport.Contains(new ScreenRect(-301, -30, -200, 30)));
    Check(!viewport.Contains(new ScreenRect(-300, -30, -200, 31)));
    Check(!viewport.Contains(new ScreenRect(-200, -50, -200, 30)));
}

static void MirroredRailModes()
{
    var display = new ScreenRect(-1920, 0, 0, 1080);
    StageLayout standard = StageLayout.Create(display, 96, new StageOptions(RailRight: true));
    StageLayout compact = StageLayout.Create(display, 96, new StageOptions(RailRight: true, RailMode: 1));
    StageLayout icons = StageLayout.Create(display, 96, new StageOptions(RailRight: true, RailMode: 2));
    Equal(0, standard.Rail.Right);
    Equal(190, compact.Rail.Width);
    Equal(68, icons.Rail.Width);
    Check(standard.Primary.Width < compact.Primary.Width && compact.Primary.Width < icons.Primary.Width);
    Check(display.Contains(icons.Primary));
}

static void FullscreenLayout()
{
    var display = new ScreenRect(0, 20, 1920, 1100);
    StageLayout fullscreen = StageLayout.Create(display, 96,
        new StageOptions(RailRight: true, Scale: 0.5, AspectRatio: 1, DockVisible: true, Fullscreen: true));
    Equal(display.Left, fullscreen.Primary.Left);
    Equal(display.Top, fullscreen.Primary.Top);
    Equal(display.Bottom, fullscreen.Primary.Bottom);
    Equal(8, fullscreen.Rail.Left - fullscreen.Primary.Right);
    Check(fullscreen.Dock.IsEmpty);
}

static void DockInset()
{
    var display = new ScreenRect(0, 0, 1920, 1080);
    StageLayout layout = StageLayout.Create(display, 96, new StageOptions(Scale: 0.8, AspectRatio: 1, DockVisible: true));
    Check(display.Contains(layout.Dock));
    Equal(52, layout.Dock.Height);
    Check(layout.Primary.Bottom < layout.Dock.Top);
    Equal(layout.Primary.Width, layout.Primary.Height);
}

static void AdjacentShares()
{
    StageLayout layout = StageLayout.Create(new ScreenRect(-2600, -100, 0, 1280), 120);
    PaneLayout original = PaneLayout.Create(layout, true, [1, 1, 1])!;
    int center = (original.Dividers[0].Left + original.Dividers[0].Right) / 2;
    double[] weights = original.ResizeAdjacent(0, center + 85, layout);
    PaneLayout resized = PaneLayout.Create(layout, true, weights)!;
    Equal(original.Shares[2], weights[2]);
    Equal(original.Members[2], resized.Members[2]);
    Check(resized.Members[0].Width > original.Members[0].Width);
    Check(resized.Members[1].Width < original.Members[1].Width);
}

static void VerticalGroup()
{
    StageLayout layout = StageLayout.Create(new ScreenRect(40, -400, 920, 1510), 144);
    Check(PaneLayout.Create(layout, true, [1, 1, 1]) is null);
    PaneLayout vertical = PaneLayout.Create(layout, false, [0.00001, 0.5, 0.49999])!;
    Equal(layout.Primary.Top, vertical.Members[0].Top);
    Equal(layout.Primary.Bottom, vertical.Members[2].Bottom);
    Equal(layout.SplitDividerWidth, vertical.Dividers[0].Height);
    Equal(vertical.Members[0].Bottom, vertical.Dividers[0].Top);
    Equal(vertical.Dividers[0].Bottom, vertical.Members[1].Top);
    Check(vertical.Members[0].Height >= layout.MinimumPaneWidth * 9 / 16);
}

static void ClampedAdjacentShares()
{
    StageLayout layout = StageLayout.Create(new ScreenRect(0, 0, 1920, 1080), 96);
    PaneLayout original = PaneLayout.Create(layout, true, [0.01, 0.49, 0.50])!;
    Equal(layout.MinimumPaneWidth, original.Members[0].Width);
    int center = original.Dividers[0].Left + original.Dividers[0].Width / 2;
    double[] weights = original.ResizeAdjacent(0, center + 75, layout);
    PaneLayout resized = PaneLayout.Create(layout, true, weights)!;
    Equal(original.Members[2], resized.Members[2]);
    Check(resized.Members[0].Width > original.Members[0].Width);
}

static SplitLayout RequireSplit(StageLayout layout, double leftShare)
{
    Check(layout.TrySplit(leftShare, out var split));
    return split;
}

static void Equal<T>(T expected, T actual)
{
    if (!EqualityComparer<T>.Default.Equals(expected, actual))
    {
        throw new InvalidOperationException($"Expected {expected}, got {actual}.");
    }
}

static void Check(bool condition)
{
    if (!condition)
    {
        throw new InvalidOperationException("Condition was false.");
    }
}
