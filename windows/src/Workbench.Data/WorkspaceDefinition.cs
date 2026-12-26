using System.Collections.Immutable;
using System.Text.Json.Serialization;

namespace Workbench.Data;

public enum AppLaunchKind
{
    Unavailable,
    StartMenuShortcut,
    PackagedApp,
    Executable
}

public sealed record AppLaunchTarget(AppLaunchKind Kind, string Value)
{
    public bool Matches(AppLaunchTarget? other) => other is not null && Kind == other.Kind
        && string.Equals(Value, other.Value, StringComparison.OrdinalIgnoreCase);
}

public sealed record AppTarget(Guid Id, string Name, AppLaunchTarget LaunchTarget);

public enum RailMode
{
    Default,
    Compact,
    Icons
}

public enum PaneAxis
{
    Automatic,
    Horizontal,
    Vertical
}

public readonly record struct RelativeRect(double X, double Y, double Width, double Height);

public sealed record WorkspaceCard(
    Guid Id,
    ImmutableArray<AppTarget> Members,
    Guid? FocusedMemberId = null,
    bool Freeform = false,
    PaneAxis Axis = PaneAxis.Automatic,
    ImmutableDictionary<Guid, double>? PaneWeights = null,
    ImmutableDictionary<Guid, RelativeRect>? Placements = null)
{
    public ImmutableArray<AppTarget> Members { get; init; } = Members.IsDefault ? [] : Members;
    public ImmutableDictionary<Guid, double> PaneWeights { get; init; } = PaneWeights ?? ImmutableDictionary<Guid, double>.Empty;
    public ImmutableDictionary<Guid, RelativeRect> Placements { get; init; } = Placements ?? ImmutableDictionary<Guid, RelativeRect>.Empty;

    [JsonIgnore]
    public bool EffectiveFreeform => Freeform && Members.Length > 1;

    public static WorkspaceCard Single(AppTarget member) => new(Guid.NewGuid(), [member], member.Id);
}

public sealed record WorkspaceStyle(
    RailMode RailMode = RailMode.Default,
    bool RailRight = false,
    string BackgroundColor = "#171A21",
    string? BackgroundImagePath = null,
    double PrimaryScale = 1,
    double? AspectRatio = null);

public sealed record WorkspaceOptions(bool DockVisible = true, bool DockAutoHide = false);

public sealed record DockEntry(Guid Id, string Name, ImmutableArray<AppLaunchTarget> Targets, bool Folder = false)
{
    public ImmutableArray<AppLaunchTarget> Targets { get; init; } = Targets.IsDefault ? [] : Targets;

    [JsonIgnore]
    public bool IsFolder => Folder || Targets.Length > 1;
}

public sealed record WorkspaceDefinition(
    Guid Id,
    string Name,
    ImmutableArray<WorkspaceCard> Cards,
    Guid? PrimaryCardId = null,
    WorkspaceStyle? Style = null,
    WorkspaceOptions? Options = null,
    ImmutableArray<DockEntry> Dock = default)
{
    public ImmutableArray<WorkspaceCard> Cards { get; init; } = Cards.IsDefault ? [] : Cards;
    public WorkspaceStyle Style { get; init; } = Style ?? new WorkspaceStyle();
    public WorkspaceOptions Options { get; init; } = Options ?? new WorkspaceOptions();
    public ImmutableArray<DockEntry> Dock { get; init; } = Dock.IsDefault ? [] : Dock;

    public static WorkspaceDefinition CreateEmpty(string name = "当前工作台") => new(Guid.NewGuid(), name, []);
}
