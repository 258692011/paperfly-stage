using System.Collections.Immutable;
using Workbench.Data;

(string Name, Func<Task> Run)[] tests =
[
    ("Windows workspace snapshots round trip with stable member IDs", RoundTrip),
    ("Current changes stay separate from saved combinations", SavedIsolation),
    ("Single-member cards preserve dormant freeform layout", DormantFreeform),
    ("Corrupt files are never overwritten", ProtectCorruption),
    ("Future configuration is preserved on both load and write", ProtectFutureVersion),
    ("An external valid edit requires an explicit reload", ProtectExternalEdit),
    ("A failed atomic save preserves data and permits retry", RetryFailedSave),
    ("Queued writes complete in submission order", QueueOrder),
    ("Invalid member ownership cannot be persisted", RejectDuplicateMembers)
];

int failed = 0;
foreach (var (name, run) in tests)
{
    try
    {
        await run();
        Console.WriteLine($"PASS {name}");
    }
    catch (Exception exception)
    {
        failed++;
        Console.Error.WriteLine($"FAIL {name}: {exception}");
    }
}

Console.WriteLine($"{tests.Length - failed}/{tests.Length} checks passed.");
return failed == 0 ? 0 : 1;

static async Task RoundTrip()
{
    using var directory = new TemporaryDirectory();
    var repository = new WorkspaceRepository(directory.Configuration);
    WorkspaceLibrary empty = await repository.LoadAsync();
    Equal(empty.Current.Id, (await repository.LoadAsync()).Current.Id);

    var notepad = new AppTarget(Guid.NewGuid(), "记事本", new(AppLaunchKind.PackagedApp, "Windows.Notepad_123!App"));
    var unresolvable = new AppTarget(Guid.NewGuid(), "临时窗口", new(AppLaunchKind.Unavailable, ""));
    var firstPlacement = new RelativeRect(0.03, 0.06, 0.60, 0.71);
    var group = new WorkspaceCard(Guid.NewGuid(), [notepad, unresolvable], unresolvable.Id, true, PaneAxis.Vertical,
        ImmutableDictionary<Guid, double>.Empty.Add(notepad.Id, 0.33).Add(unresolvable.Id, 0.67),
        ImmutableDictionary<Guid, RelativeRect>.Empty.Add(notepad.Id, firstPlacement));
    var fixedFolder = new DockEntry(Guid.NewGuid(), "工作", [notepad.LaunchTarget], true);
    WorkspaceDefinition draft = empty.Current with
    {
        Cards = [group],
        PrimaryCardId = group.Id,
        Dock = [fixedFolder],
        Style = new WorkspaceStyle(RailMode.Compact, true, "#663399", "C:\\wallpaper.png", 0.75, 16.0 / 9),
        Options = new WorkspaceOptions(DockVisible: true, DockAutoHide: true)
    };
    WorkspaceLibrary snapshot = empty.WithCurrent(draft).SaveCurrentAs("写作");
    await repository.SaveAsync(snapshot);

    WorkspaceLibrary reopened = await new WorkspaceRepository(directory.Configuration).LoadAsync();
    Equal(draft.Id, reopened.Current.Id);
    Equal(snapshot.Saved[0].Id, reopened.Saved[0].Id);
    Equal(group.Id, reopened.Current.PrimaryCardId);
    WorkspaceCard actual = reopened.Current.Cards.Single();
    Check(actual.Members.SequenceEqual(group.Members));
    Equal(unresolvable.Id, actual.FocusedMemberId);
    Equal(0.67, actual.PaneWeights[unresolvable.Id]);
    Equal(firstPlacement, actual.Placements[notepad.Id]);
    Equal(PaneAxis.Vertical, actual.Axis);
    Check(actual.EffectiveFreeform);
    Equal(draft.Style, reopened.Current.Style);
    Equal(draft.Options, reopened.Current.Options);
    DockEntry actualFolder = reopened.Current.Dock.Single();
    Equal(fixedFolder.Id, actualFolder.Id);
    Check(actualFolder.IsFolder && actualFolder.Targets.Single().Matches(notepad.LaunchTarget));
    Check(File.ReadAllText(directory.Configuration).Contains("\"schemaVersion\": 1", StringComparison.Ordinal));
}

static Task SavedIsolation()
{
    WorkspaceLibrary library = SampleLibrary().SaveCurrentAs("写作");
    WorkspaceDefinition saved = library.Saved.Single();
    WorkspaceLibrary changed = library.WithCurrent(library.Current with { Cards = [], PrimaryCardId = null });
    Equal(1, library.Current.Cards.Length);
    Equal(0, changed.Current.Cards.Length);
    Equal(1, changed.Saved[0].Cards.Length);

    WorkspaceLibrary activated = changed.Activate(saved.Id);
    Equal(library.Current.Id, activated.Current.Id);
    Equal(saved.Cards[0].Id, activated.Current.Cards[0].Id);
    WorkspaceLibrary renamed = activated.RenameSaved(saved.Id, "新名称");
    Equal(saved.Id, renamed.Saved[0].Id);
    Equal("写作", renamed.Current.Name);
    Equal("新名称", renamed.Saved[0].Name);

    WorkspaceLibrary overwritten = renamed.WithCurrent(changed.Current).OverwriteSavedWithCurrent(saved.Id);
    Equal(saved.Id, overwritten.Saved[0].Id);
    Equal("新名称", overwritten.Saved[0].Name);
    Equal(0, overwritten.Saved[0].Cards.Length);
    Check(overwritten.RemoveSaved(saved.Id).FindSaved(saved.Id) is null);
    return Task.CompletedTask;
}

static async Task DormantFreeform()
{
    using var directory = new TemporaryDirectory();
    var repository = new WorkspaceRepository(directory.Configuration);
    WorkspaceLibrary fixture = SampleLibrary();
    WorkspaceCard card = fixture.Current.Cards.Single();
    var second = new AppTarget(Guid.NewGuid(), "浏览器", new(AppLaunchKind.Executable, "C:\\Apps\\Browser.exe"));
    var placement = new RelativeRect(0.2, 0.1, 0.6, 0.7);
    card = card with
    {
        Freeform = true,
        PaneWeights = card.PaneWeights.Add(second.Id, 0.65),
        Placements = card.Placements.Add(second.Id, placement)
    };
    await repository.SaveAsync(fixture.WithCurrent(fixture.Current with { Cards = [card] }));
    WorkspaceCard reopened = (await repository.LoadAsync()).Current.Cards.Single();
    Check(reopened.Freeform && !reopened.EffectiveFreeform);
    Equal(placement, reopened.Placements[second.Id]);
    Equal(0.65, reopened.PaneWeights[second.Id]);
    Check((reopened with { Members = reopened.Members.Add(second) }).EffectiveFreeform);
}

static async Task ProtectCorruption()
{
    using var directory = new TemporaryDirectory();
    byte[] invalid = [0xFF, 0x20, 0x7B, 0x7D];
    await File.WriteAllBytesAsync(directory.Configuration, invalid);
    var repository = new WorkspaceRepository(directory.Configuration);
    await ExpectedFailure(repository.LoadAsync(), WorkspaceConfigurationFailure.InvalidFile);
    await ExpectedFailure(repository.SaveAsync(SampleLibrary()), WorkspaceConfigurationFailure.InvalidFile);
    byte[] actual = await File.ReadAllBytesAsync(directory.Configuration);
    Check(invalid.SequenceEqual(actual));
}

static async Task ProtectFutureVersion()
{
    using var directory = new TemporaryDirectory();
    var repository = new WorkspaceRepository(directory.Configuration);
    WorkspaceLibrary library = SampleLibrary();
    await repository.SaveAsync(library);
    const string future = "{\"schemaVersion\":104,\"extra\":\"keep exactly\"}\n";
    await File.WriteAllTextAsync(directory.Configuration, future);
    await ExpectedFailure(new WorkspaceRepository(directory.Configuration).LoadAsync(), WorkspaceConfigurationFailure.UnsupportedVersion);
    await ExpectedFailure(repository.SaveAsync(library), WorkspaceConfigurationFailure.UnsupportedVersion);
    Equal(future, await File.ReadAllTextAsync(directory.Configuration));
}

static async Task ProtectExternalEdit()
{
    using var directory = new TemporaryDirectory();
    var first = new WorkspaceRepository(directory.Configuration);
    var second = new WorkspaceRepository(directory.Configuration);
    await first.SaveAsync(SampleLibrary());
    WorkspaceLibrary older = await first.LoadAsync();
    WorkspaceLibrary latest = await second.LoadAsync();
    await second.SaveAsync(latest.WithCurrent(latest.Current with { Name = "在外部修改" }));
    await ExpectedFailure(first.SaveAsync(older), WorkspaceConfigurationFailure.ChangedOnDisk);
    latest = await first.LoadAsync();
    Equal("在外部修改", latest.Current.Name);
    await first.SaveAsync(latest.WithCurrent(latest.Current with { Name = "重新读取后保存" }));
    Equal("重新读取后保存", (await first.LoadAsync()).Current.Name);
}

static async Task RetryFailedSave()
{
    using var directory = new TemporaryDirectory();
    var repository = new WorkspaceRepository(directory.Configuration);
    WorkspaceLibrary original = SampleLibrary();
    await repository.SaveAsync(original);
    byte[] prior = await File.ReadAllBytesAsync(directory.Configuration);
    WorkspaceLibrary next = original.WithCurrent(original.Current with { Name = "重试后写入" });

    string lockPath = directory.Configuration + ".lock";
    File.Delete(lockPath);
    Directory.CreateDirectory(lockPath);
    try
    {
        await repository.SaveAsync(next);
        throw new InvalidOperationException("预期保存失败。");
    }
    catch (Exception exception) when (exception is IOException or UnauthorizedAccessException)
    {
        byte[] unchanged = await File.ReadAllBytesAsync(directory.Configuration);
        Check(prior.SequenceEqual(unchanged));
    }
    Directory.Delete(lockPath);

    await repository.SaveAsync(next);
    Equal("重试后写入", (await repository.LoadAsync()).Current.Name);
    Check(!Directory.EnumerateFiles(directory.Location).Any(path => path.EndsWith(".tmp", StringComparison.Ordinal)));
}

static async Task QueueOrder()
{
    using var directory = new TemporaryDirectory();
    var repository = new WorkspaceRepository(directory.Configuration);
    WorkspaceLibrary original = SampleLibrary();
    Task[] writes = Enumerable.Range(1, 6)
        .Select(i => repository.SaveAsync(original.WithCurrent(original.Current with { Name = $"快照 {i}" }))).ToArray();
    await Task.WhenAll(writes);
    Equal("快照 6", (await new WorkspaceRepository(directory.Configuration).LoadAsync()).Current.Name);
}

static async Task RejectDuplicateMembers()
{
    using var directory = new TemporaryDirectory();
    var repository = new WorkspaceRepository(directory.Configuration);
    WorkspaceLibrary original = SampleLibrary();
    await repository.SaveAsync(original);
    byte[] previous = await File.ReadAllBytesAsync(directory.Configuration);
    WorkspaceCard card = original.Current.Cards.Single();
    WorkspaceDefinition invalid = original.Current with { Cards = [card, WorkspaceCard.Single(card.Members[0])] };
    try
    {
        await repository.SaveAsync(original.WithCurrent(invalid));
        throw new InvalidOperationException("预期拒绝重复成员。");
    }
    catch (InvalidDataException)
    {
        byte[] unchanged = await File.ReadAllBytesAsync(directory.Configuration);
        Check(previous.SequenceEqual(unchanged));
    }
}

static WorkspaceLibrary SampleLibrary()
{
    var card = WorkspaceCard.Single(new AppTarget(Guid.NewGuid(), "文档", new(AppLaunchKind.StartMenuShortcut, "文档.lnk")));
    WorkspaceLibrary library = WorkspaceLibrary.Empty();
    return library.WithCurrent(library.Current with { Cards = [card], PrimaryCardId = card.Id });
}

static async Task ExpectedFailure(Task operation, WorkspaceConfigurationFailure expected)
{
    try
    {
        await operation;
        throw new InvalidOperationException($"预期配置操作失败。{expected}");
    }
    catch (WorkspaceConfigurationException exception)
    {
        Equal(expected, exception.Reason);
    }
}

static void Check(bool condition)
{
    if (!condition)
        throw new InvalidOperationException("Assertion failed.");
}

static void Equal<T>(T expected, T actual)
{
    if (!EqualityComparer<T>.Default.Equals(expected, actual))
        throw new InvalidOperationException($"Expected {expected}, got {actual}.");
}

file sealed class TemporaryDirectory : IDisposable
{
    public TemporaryDirectory() => Location = Directory.CreateTempSubdirectory("open-workbench-data-").FullName;

    public string Location { get; }
    public string Configuration => Path.Combine(Location, "workspaces.json");

    public void Dispose() => Directory.Delete(Location, recursive: true);
}
