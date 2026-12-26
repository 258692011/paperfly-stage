using System.Collections.Immutable;
using Workbench.Data;
using Workbench.Windows;

namespace Workbench.Desktop;

internal sealed class WorkspaceController(WindowSystem windows, AppCatalog catalog, WorkspaceDefinition initial) : IDisposable
{
    private readonly Dictionary<Guid, WindowCandidate> bindings = [];
    private readonly HashSet<Guid> loading = [];
    private readonly Dictionary<Guid, long> recent = [];
    private readonly CancellationTokenSource lifetime = new();
    private long recency;
    private bool disposed;

    public WorkspaceDefinition Current { get; private set; } = initial;
    public WorkspaceCard? Primary => Current.Cards.FirstOrDefault(card => card.Id == Current.PrimaryCardId)
        ?? Current.Cards.FirstOrDefault();
    public event Action<WorkspaceDefinition>? Changed;
    public event Action? BindingsChanged;
    public event Action<string>? Status;

    public WindowCandidate? Window(Guid memberId) => bindings.GetValueOrDefault(memberId);
    public long Recent(Guid memberId) => recent.GetValueOrDefault(memberId);
    public long Recent(WindowCandidate candidate) => bindings.FirstOrDefault(pair => pair.Value.Key == candidate.Key) is var pair
        && pair.Key != Guid.Empty ? Recent(pair.Key) : 0;
    public long Recent(LaunchableApp app) => Current.Cards.SelectMany(card => card.Members)
        .Where(member => catalog.SameApplication(member.LaunchTarget, app.Target))
        .Select(member => Recent(member.Id)).DefaultIfEmpty().Max();

    public (WorkspaceCard Card, AppTarget Member)? Find(Guid id)
    {
        foreach (WorkspaceCard card in Current.Cards)
        {
            AppTarget? member = card.Members.FirstOrDefault(member => member.Id == id);
            if (member is not null)
                return (card, member);
        }
        return null;
    }

    public Guid? BoundMember(WindowKey key)
    {
        foreach (var (id, candidate) in bindings)
        {
            if (candidate.Key == key)
                return id;
        }
        return null;
    }

    public Guid Add(WindowCandidate candidate)
    {
        if (BoundMember(candidate.Key) is Guid existing)
        {
            SelectMember(existing);
            return existing;
        }
        LaunchableApp? known = catalog.FromWindow(candidate.Key);
        var app = new AppTarget(Guid.NewGuid(), known?.Name ?? candidate.Title,
            known?.Target ?? new AppLaunchTarget(AppLaunchKind.Unavailable, string.Empty));
        bindings[app.Id] = candidate;
        AddMember(app);
        return app.Id;
    }

    public Guid Add(LaunchableApp app)
    {
        AppTarget? existing = Current.Cards.SelectMany(card => card.Members)
            .FirstOrDefault(member => catalog.SameApplication(member.LaunchTarget, app.Target));
        if (existing is not null)
        {
            SelectMember(existing.Id);
            return existing.Id;
        }
        var member = new AppTarget(Guid.NewGuid(), app.Name, app.Target);
        AddMember(member);
        return member.Id;
    }

    private void AddMember(AppTarget app)
    {
        WorkspaceCard inserted = WorkspaceCard.Single(app);
        var cards = Current.Cards.ToBuilder();
        int primaryIndex = Primary is WorkspaceCard previous ? Current.Cards.IndexOf(previous) : 0;
        cards.Add(inserted);
        (cards[primaryIndex], cards[^1]) = (cards[^1], cards[primaryIndex]);
        recent[app.Id] = ++recency;
        Apply(Current with { Cards = cards.ToImmutable(), PrimaryCardId = inserted.Id });
    }

    public void Select(Guid cardId, Guid? focused = null)
    {
        WorkspaceCard? card = Current.Cards.FirstOrDefault(card => card.Id == cardId);
        if (card is null)
            return;
        Guid member = focused ?? card.FocusedMemberId ?? card.Members[0].Id;
        if (!card.Members.Any(app => app.Id == member))
            member = card.Members[0].Id;
        recent[member] = ++recency;
        var cards = Current.Cards.ToBuilder();
        int target = Current.Cards.IndexOf(card);
        int primary = Current.Cards.IndexOf(Primary ?? card);
        if (primary != target)
            cards[target] = cards[primary];
        cards[primary] = card.FocusedMemberId == member ? card : card with { FocusedMemberId = member };
        if (Current.PrimaryCardId == card.Id && card.FocusedMemberId == member)
            BindingsChanged?.Invoke();
        else
            Apply(Current with { Cards = cards.ToImmutable(), PrimaryCardId = card.Id });
    }

    public void SelectMember(Guid id)
    {
        if (Find(id) is { } item)
            Select(item.Card.Id, id);
    }

    public bool Reconnect(Guid id, WindowCandidate candidate)
    {
        if (Find(id) is not { } item || BoundMember(candidate.Key) is not null || !windows.IsCurrent(candidate.Key))
            return false;
        if (item.Member.LaunchTarget.Kind != AppLaunchKind.Unavailable && !catalog.Matches(item.Member.LaunchTarget, candidate.Key))
            return false;
        bindings[id] = candidate;
        if (item.Member.LaunchTarget.Kind == AppLaunchKind.Unavailable && catalog.FromWindow(candidate.Key) is LaunchableApp actual)
        {
            var known = item.Member with { Name = actual.Name, LaunchTarget = actual.Target };
            ReplaceCard(item.Card with { Members = item.Card.Members.Replace(item.Member, known) });
        }
        BindingsChanged?.Invoke();
        return true;
    }

    public async Task<IReadOnlyList<WindowCandidate>> ReconnectOptionsAsync(Guid id)
    {
        if (Find(id) is not { } item)
            return [];
        if (item.Member.LaunchTarget.Kind == AppLaunchKind.Unavailable)
            return windows.Discover().Where(window => BoundMember(window.Key) is null).ToArray();
        try
        {
            await catalog.PrepareAsync([item.Member.LaunchTarget], lifetime.Token);
            return disposed ? [] : Candidates(item.Member.LaunchTarget);
        }
        catch (OperationCanceledException) when (disposed)
        {
            return [];
        }
    }

    public void FocusWindow(WindowKey foreground)
    {
        if (Primary is not WorkspaceCard main || BoundMember(foreground) is not Guid member
            || main.FocusedMemberId == member || !main.Members.Any(app => app.Id == member))
            return;
        recent[member] = ++recency;
        ReplaceCard(main with { FocusedMemberId = member });
    }

    public void Merge(Guid sourceCardId, Guid? onlyMember = null)
    {
        if (Primary is not WorkspaceCard main || main.Id == sourceCardId
            || Current.Cards.FirstOrDefault(card => card.Id == sourceCardId) is not WorkspaceCard source)
            return;

        ImmutableArray<AppTarget> moved = onlyMember is Guid id
            ? source.Members.Where(member => member.Id == id).ToImmutableArray() : source.Members;
        if (moved.IsEmpty)
            return;
        ImmutableArray<AppTarget> rest = source.Members.Where(member => !moved.Contains(member)).ToImmutableArray();
        var cards = Current.Cards.ToBuilder();
        cards[Current.Cards.IndexOf(main)] = main with
        {
            Members = main.Members.AddRange(moved),
            FocusedMemberId = moved[0].Id,
            PaneWeights = main.PaneWeights.SetItems(source.PaneWeights.Where(pair => moved.Any(app => app.Id == pair.Key))),
            Placements = main.Placements.SetItems(source.Placements.Where(pair => moved.Any(app => app.Id == pair.Key)))
        };
        int index = Current.Cards.IndexOf(source);
        if (rest.IsEmpty)
            cards.RemoveAt(index);
        else
            cards[index] = WithMembers(source, rest);
        Apply(Current with { Cards = cards.ToImmutable() });
    }

    public void SplitOff(Guid memberId)
    {
        if (Find(memberId) is not { } item || item.Card.Members.Length < 2)
            return;
        int index = Current.Cards.IndexOf(item.Card);
        var cards = Current.Cards.ToBuilder();
        cards[index] = WithMembers(item.Card, item.Card.Members.Remove(item.Member));
        var separate = WorkspaceCard.Single(item.Member);
        cards.Insert(index + 1, separate with
        {
            Freeform = item.Card.Freeform,
            Axis = item.Card.Axis,
            Placements = item.Card.Placements.Where(pair => pair.Key == memberId).ToImmutableDictionary(),
            PaneWeights = item.Card.PaneWeights.Where(pair => pair.Key == memberId).ToImmutableDictionary()
        });
        Apply(Current with { Cards = cards.ToImmutable() });
    }

    public void Remove(Guid cardId, Guid? memberId = null)
    {
        WorkspaceCard? card = Current.Cards.FirstOrDefault(card => card.Id == cardId);
        if (card is null)
            return;
        var rest = memberId is Guid id ? card.Members.Where(member => member.Id != id).ToImmutableArray() : [];
        foreach (AppTarget member in card.Members.Where(member => !rest.Contains(member)))
        {
            bindings.Remove(member.Id);
            recent.Remove(member.Id);
        }
        ImmutableArray<WorkspaceCard> cards = rest.IsEmpty ? Current.Cards.Remove(card)
            : Current.Cards.Replace(card, WithMembers(card, rest));
        Guid? primary = rest.IsEmpty && Primary?.Id == cardId ? cards.FirstOrDefault()?.Id : Current.PrimaryCardId;
        Apply(Current with { Cards = cards, PrimaryCardId = primary });
    }

    public void SetStyle(WorkspaceStyle style, WorkspaceOptions options) => Apply(Current with { Style = style, Options = options });
    public void SetDock(ImmutableArray<DockEntry> entries) => Apply(Current with { Dock = entries });

    public void ReplaceCard(WorkspaceCard card)
    {
        WorkspaceCard? old = Current.Cards.FirstOrDefault(candidate => candidate.Id == card.Id);
        if (old is not null && old != card)
            Apply(Current with { Cards = Current.Cards.Replace(old, card) });
    }

    public async Task StartWorkspaceAsync()
    {
        AppTarget[] members = Current.Cards.SelectMany(card => card.Members).ToArray();
        await catalog.PrepareAsync(members.Select(member => member.LaunchTarget), lifetime.Token);
        foreach (AppTarget member in members)
        {
            if (disposed)
                return;
            await BindAsync(member.Id);
        }
    }

    public async Task<WindowCandidate?> BindAsync(Guid memberId, Func<IReadOnlyList<WindowCandidate>, WindowCandidate?>? choose = null)
    {
        if (disposed || Find(memberId) is not { } item)
            return null;
        if (bindings.TryGetValue(memberId, out var bound) && windows.IsCurrent(bound.Key))
            return bound;
        if (item.Member.LaunchTarget.Kind == AppLaunchKind.Unavailable)
        {
            Status?.Invoke($"{item.Member.Name} 需要重新从已打开窗口接入。");
            return null;
        }
        if (!loading.Add(memberId))
            return null;

        try
        {
            CancellationToken token = lifetime.Token;
            await catalog.PrepareAsync([item.Member.LaunchTarget], token);
            var candidates = Candidates(item.Member.LaunchTarget);
            if (candidates.Length == 0)
            {
                if (!await catalog.LaunchAsync(item.Member.LaunchTarget, token))
                {
                    Status?.Invoke($"无法打开 {item.Member.Name}。应用仍保留在组合中。");
                    return null;
                }
                long until = Environment.TickCount64 + 5_000;
                do
                {
                    await Task.Delay(240, token);
                    candidates = Candidates(item.Member.LaunchTarget);
                }
                while (candidates.Length == 0 && Environment.TickCount64 < until && Find(memberId) is not null);
            }

            WindowCandidate? candidate = candidates.Length switch
            {
                0 => null,
                1 => candidates[0],
                _ => choose?.Invoke(candidates)
            };
            if (candidate is null)
            {
                Status?.Invoke(candidates.Length > 1 ? $"{item.Member.Name} 有多个窗口，点击卡片后选择。"
                    : $"{item.Member.Name} 暂时没有可接入的普通窗口。");
                return null;
            }
            if (disposed || Find(memberId) is null)
                return null;
            if (bindings.TryGetValue(memberId, out WindowCandidate? assigned) && windows.IsCurrent(assigned.Key))
                return assigned;
            if (BoundMember(candidate.Key) is not null || !windows.IsCurrent(candidate.Key))
                return null;
            bindings[memberId] = candidate;
            BindingsChanged?.Invoke();
            return candidate;
        }
        catch (OperationCanceledException) when (disposed)
        {
            return null;
        }
        finally
        {
            loading.Remove(memberId);
        }
    }

    public void Prune()
    {
        bool changed = false;
        foreach (var pair in bindings.ToArray())
            if (!windows.IsCurrent(pair.Value.Key))
                changed |= bindings.Remove(pair.Key);
        if (changed)
            BindingsChanged?.Invoke();
    }

    private WindowCandidate[] Candidates(AppLaunchTarget target) => windows.Discover()
        .Where(window => BoundMember(window.Key) is null && catalog.Matches(target, window.Key)).ToArray();

    private void Apply(WorkspaceDefinition next)
    {
        Current = next;
        Changed?.Invoke(next);
    }

    private static WorkspaceCard WithMembers(WorkspaceCard card, ImmutableArray<AppTarget> members)
    {
        var ids = members.Select(member => member.Id).ToHashSet();
        return card with
        {
            Members = members,
            FocusedMemberId = card.FocusedMemberId is Guid id && ids.Contains(id) ? id : members[0].Id,
            PaneWeights = card.PaneWeights.Where(pair => ids.Contains(pair.Key)).ToImmutableDictionary(),
            Placements = card.Placements.Where(pair => ids.Contains(pair.Key)).ToImmutableDictionary()
        };
    }

    public void Dispose()
    {
        if (disposed)
            return;
        disposed = true;
        lifetime.Cancel();
        lifetime.Dispose();
    }
}
