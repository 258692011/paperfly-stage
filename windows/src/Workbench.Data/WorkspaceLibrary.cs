using System.Collections.Immutable;

namespace Workbench.Data;

public sealed record WorkspaceLibrary(WorkspaceDefinition Current, ImmutableArray<WorkspaceDefinition> Saved)
{
    public ImmutableArray<WorkspaceDefinition> Saved { get; init; } = Saved.IsDefault ? [] : Saved;

    public static WorkspaceLibrary Empty() => new(WorkspaceDefinition.CreateEmpty(), []);

    public WorkspaceLibrary WithCurrent(WorkspaceDefinition current) => this with
    {
        Current = current with { Id = Current.Id }
    };

    public WorkspaceDefinition? FindSaved(Guid id) => Saved.FirstOrDefault(workspace => workspace.Id == id);

    public WorkspaceLibrary SaveCurrentAs(string name)
    {
        ArgumentException.ThrowIfNullOrWhiteSpace(name);
        return AddSaved(Current with { Id = Guid.NewGuid(), Name = name.Trim() });
    }

    public WorkspaceLibrary AddSaved(WorkspaceDefinition definition)
    {
        if (definition.Id == Guid.Empty || definition.Id == Current.Id || FindSaved(definition.Id) is not null)
            throw new ArgumentException("应用组合的标识必须唯一。", nameof(definition));
        return this with { Saved = Saved.Add(definition) };
    }

    public WorkspaceLibrary Activate(Guid id) => WithCurrent(RequireSaved(id));

    public WorkspaceLibrary ReplaceSaved(WorkspaceDefinition definition)
    {
        WorkspaceDefinition previous = RequireSaved(definition.Id);
        return this with { Saved = Saved.Replace(previous, definition) };
    }

    public WorkspaceLibrary RenameSaved(Guid id, string name)
    {
        ArgumentException.ThrowIfNullOrWhiteSpace(name);
        return ReplaceSaved(RequireSaved(id) with { Name = name.Trim() });
    }

    public WorkspaceLibrary OverwriteSavedWithCurrent(Guid id)
    {
        WorkspaceDefinition target = RequireSaved(id);
        return ReplaceSaved(Current with { Id = target.Id, Name = target.Name });
    }

    public WorkspaceLibrary RemoveSaved(Guid id) => FindSaved(id) is { } definition
        ? this with { Saved = Saved.Remove(definition) }
        : this;

    private WorkspaceDefinition RequireSaved(Guid id) => FindSaved(id)
        ?? throw new KeyNotFoundException("此应用组合已不存在。");
}
