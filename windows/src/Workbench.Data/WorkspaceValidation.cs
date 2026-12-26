namespace Workbench.Data;

internal static class WorkspaceValidation
{
    public static void Validate(WorkspaceLibrary library)
    {
        var workspaceIds = new HashSet<Guid>();
        ValidateWorkspace(library.Current, workspaceIds);
        foreach (WorkspaceDefinition saved in library.Saved)
            ValidateWorkspace(saved, workspaceIds);
    }

    private static void ValidateWorkspace(WorkspaceDefinition? workspace, HashSet<Guid> workspaceIds)
    {
        if (workspace is null || !ValidName(workspace.Name) || !AddId(workspaceIds, workspace.Id))
            throw new InvalidDataException("工作台标识或名称无效。");

        if (workspace.Style is not { } style || workspace.Options is null ||
            !Enum.IsDefined(style.RailMode) || !ValidColor(style.BackgroundColor) ||
            !ValidRatio(style.PrimaryScale) || style.PrimaryScale > 1 ||
            style.AspectRatio is double aspectRatio && !ValidRatio(aspectRatio))
            throw new InvalidDataException("工作台外观无效。");

        var cardIds = new HashSet<Guid>();
        var memberIds = new HashSet<Guid>();
        foreach (WorkspaceCard card in workspace.Cards)
            ValidateCard(card, cardIds, memberIds);

        if (workspace.PrimaryCardId is Guid primaryId && !cardIds.Contains(primaryId))
            throw new InvalidDataException("主卡片未找到。");

        var dockIds = new HashSet<Guid>();
        foreach (DockEntry entry in workspace.Dock)
        {
            if (entry is null || !AddId(dockIds, entry.Id) || !ValidName(entry.Name) || entry.Targets.IsDefaultOrEmpty)
                throw new InvalidDataException("Dock 条目无效。");
            foreach (AppLaunchTarget target in entry.Targets)
                ValidateLaunchTarget(target);
        }
    }

    private static void ValidateCard(WorkspaceCard? card, HashSet<Guid> cardIds, HashSet<Guid> workspaceMemberIds)
    {
        if (card is null || !AddId(cardIds, card.Id) || card.Members.IsDefaultOrEmpty || !Enum.IsDefined(card.Axis))
            throw new InvalidDataException("卡片标识或布局无效。");

        foreach (AppTarget member in card.Members)
        {
            if (member is null || !AddId(workspaceMemberIds, member.Id) || !ValidName(member.Name))
                throw new InvalidDataException("应用成员标识或名称无效。");
            ValidateLaunchTarget(member.LaunchTarget);
        }
        if (card.FocusedMemberId is Guid focusedId && !card.Members.Any(member => member.Id == focusedId))
            throw new InvalidDataException("焦点成员不在该卡片内。");

        // A split card can become single-member. Preserve the unused layout entries until the user edits them.
        if (card.PaneWeights is null || card.PaneWeights.Any(entry => entry.Key == Guid.Empty || !ValidRatio(entry.Value)) ||
            card.Placements is null || card.Placements.Any(entry => entry.Key == Guid.Empty || !ValidPlacement(entry.Value)))
            throw new InvalidDataException("分屏比例或自由布局位置无效。");
    }

    private static void ValidateLaunchTarget(AppLaunchTarget? target)
    {
        if (target is null || !Enum.IsDefined(target.Kind) || target.Value is null || target.Value.Contains('\0') ||
            target.Kind != AppLaunchKind.Unavailable && string.IsNullOrWhiteSpace(target.Value))
            throw new InvalidDataException("应用启动目标无效。");
    }

    private static bool AddId(HashSet<Guid> ids, Guid id) => id != Guid.Empty && ids.Add(id);

    private static bool ValidName(string? name) => !string.IsNullOrWhiteSpace(name);

    private static bool ValidRatio(double ratio) => double.IsFinite(ratio) && ratio > 0;

    private static bool ValidColor(string? color) => color is { Length: 7 or 9 } && color[0] == '#'
        && color.AsSpan(1).IndexOfAnyExcept("0123456789abcdefABCDEF") < 0;

    private static bool ValidPlacement(RelativeRect placement) =>
        double.IsFinite(placement.X) && double.IsFinite(placement.Y) && placement.X >= 0 && placement.Y >= 0 &&
        ValidRatio(placement.Width) && ValidRatio(placement.Height) &&
        placement.X + placement.Width <= 1.0001 && placement.Y + placement.Height <= 1.0001;
}
