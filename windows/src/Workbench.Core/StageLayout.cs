namespace Workbench.Core;

public readonly record struct SplitLayout(ScreenRect Left, ScreenRect Divider, ScreenRect Right, double LeftShare);
public readonly record struct StageOptions(bool RailRight = false, int RailMode = 0,
    double Scale = 1, double? AspectRatio = null, bool DockVisible = false, bool Fullscreen = false);

/// <summary>Bounds and drag geometry for one monitor's work area.</summary>
public readonly record struct StageLayout
{
    private const int RailWidthDip = 232;
    private const double MaximumRailFraction = 0.30;
    private const int PrimaryMarginDip = 8;
    private const int DividerWidthDip = 12;
    private const int MinimumPaneWidthDip = 320;

    public ScreenRect Rail { get; }
    public ScreenRect Primary { get; }
    public ScreenRect Dock { get; }
    public int SplitDividerWidth { get; }
    public int MinimumPaneWidth { get; }

    private int PaneWidth => Primary.Width - SplitDividerWidth;

    private StageLayout(ScreenRect rail, ScreenRect primary, ScreenRect dock, int splitDividerWidth, int minimumPaneWidth)
    {
        Rail = rail;
        Primary = primary;
        Dock = dock;
        SplitDividerWidth = splitDividerWidth;
        MinimumPaneWidth = minimumPaneWidth;
    }

    public static StageLayout Create(ScreenRect workArea, uint dpi) => Create(workArea, dpi, new StageOptions(Scale: 1));

    public static StageLayout Create(ScreenRect workArea, uint dpi, StageOptions options)
    {
        if (workArea.Width < 2 || workArea.IsEmpty)
        {
            return default;
        }

        int maximumRail = Math.Max(1, (int)Math.Floor(workArea.Width * MaximumRailFraction));
        double railDip = options.RailMode switch { 1 => RailWidthDip * 0.82, 2 => 68, _ => RailWidthDip };
        int railWidth = Math.Clamp(Pixels(railDip, dpi), 1, maximumRail);
        var rail = options.RailRight ? workArea with { Left = workArea.Right - railWidth }
            : workArea with { Right = workArea.Left + railWidth };
        var main = options.RailRight ? workArea with { Right = rail.Left } : workArea with { Left = rail.Right };
        int availableWidth = main.Width;
        int marginX = Math.Min(Pixels(PrimaryMarginDip, dpi), (availableWidth - 1) / 2);
        int marginY = Math.Min(Pixels(PrimaryMarginDip, dpi), (workArea.Height - 1) / 2);

        var dock = default(ScreenRect);
        if (options.DockVisible && !options.Fullscreen && main.Height > Pixels(72, dpi))
        {
            int dockHeight = Pixels(52, dpi);
            dock = new ScreenRect(main.Left + marginX, main.Bottom - dockHeight - marginY,
                main.Right - marginX, main.Bottom - marginY);
        }

        var primary = options.Fullscreen
            ? (options.RailRight ? main with { Right = main.Right - marginX } : main with { Left = main.Left + marginX })
            : new ScreenRect(main.Left + marginX, main.Top + marginY, main.Right - marginX,
                (dock.IsEmpty ? main.Bottom : dock.Top) - marginY);
        if (!options.Fullscreen)
            primary = Fit(primary, options.Scale, options.AspectRatio);
        return new StageLayout(rail, primary, dock, Math.Max(1, Pixels(DividerWidthDip, dpi)),
            Math.Max(1, Pixels(MinimumPaneWidthDip, dpi)));
    }

    private static ScreenRect Fit(ScreenRect bounds, double scale, double? aspectRatio)
    {
        scale = double.IsFinite(scale) && scale > 0 ? Math.Clamp(scale, 0.5, 1) : 1;
        int width = Math.Max(1, (int)Math.Round(bounds.Width * scale));
        int height = Math.Max(1, (int)Math.Round(bounds.Height * scale));
        if (aspectRatio is double ratio && double.IsFinite(ratio) && ratio > 0)
        {
            width = Math.Max(1, (int)Math.Round(Math.Min(width, height * ratio)));
            height = Math.Max(1, (int)Math.Round(Math.Min(height, width / ratio)));
        }
        int left = bounds.Left + (bounds.Width - width) / 2;
        int top = bounds.Top + (bounds.Height - height) / 2;
        return new ScreenRect(left, top, left + width, top + height);
    }

    public bool TrySplit(double leftShare, out SplitLayout split)
    {
        if (SplitDividerWidth == 0 || PaneWidth < 2L * MinimumPaneWidth)
        {
            split = default;
            return false;
        }

        double share = double.IsNaN(leftShare) ? 0.5 : Math.Clamp(leftShare, 0, 1);
        int requested = (int)Math.Round(PaneWidth * share, MidpointRounding.AwayFromZero);
        int leftWidth = Math.Clamp(requested, MinimumPaneWidth, PaneWidth - MinimumPaneWidth);
        int dividerLeft = Primary.Left + leftWidth;
        int dividerRight = dividerLeft + SplitDividerWidth;
        split = new SplitLayout(Primary with { Right = dividerLeft },
            new ScreenRect(dividerLeft, Primary.Top, dividerRight, Primary.Bottom),
            Primary with { Left = dividerRight }, (double)leftWidth / PaneWidth);
        return true;
    }

    /// <summary>Converts the divider's screen-space center to a share of the two panes.</summary>
    public double SplitShareAt(int dividerCenterX)
    {
        if (SplitDividerWidth == 0 || PaneWidth < 2L * MinimumPaneWidth)
        {
            return 0.5;
        }

        long requested = (long)dividerCenterX - Primary.Left - SplitDividerWidth / 2;
        return (double)Math.Clamp(requested, MinimumPaneWidth, PaneWidth - MinimumPaneWidth) / PaneWidth;
    }

    public static int Pixels(double dip, uint dpi) =>
        checked((int)Math.Round(dip * (dpi == 0 ? 96 : dpi) / 96, MidpointRounding.AwayFromZero));
}
