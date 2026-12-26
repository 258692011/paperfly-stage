using System.Collections.Immutable;
using System.Security.Cryptography;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace Workbench.Data;

public enum WorkspaceConfigurationFailure
{
    InvalidFile,
    UnsupportedVersion,
    ChangedOnDisk
}

public sealed class WorkspaceConfigurationException : IOException
{
    public WorkspaceConfigurationFailure Reason { get; }

    internal WorkspaceConfigurationException(WorkspaceConfigurationFailure reason, string message, Exception? cause = null)
        : base(message, cause) => Reason = reason;
}

public sealed class WorkspaceRepository
{
    public const int SchemaVersion = 1;

    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        WriteIndented = true,
        UnmappedMemberHandling = JsonUnmappedMemberHandling.Disallow,
        Converters = { new JsonStringEnumConverter(JsonNamingPolicy.CamelCase, allowIntegerValues: false) }
    };

    private readonly object queueLock = new();
    private Task tail = Task.CompletedTask;
    private bool initialized;
    private WorkspaceLibrary? latest;
    private byte[]? observedDigest;

    public WorkspaceRepository(string? path = null) => FilePath = Path.GetFullPath(path ?? DefaultPath);

    public static string DefaultPath => Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
        "OpenWorkbench", "workspaces.json");

    public string FilePath { get; }

    public Task<WorkspaceLibrary> LoadAsync(CancellationToken cancellationToken = default) => Enqueue(Load, cancellationToken);

    public Task SaveAsync(WorkspaceLibrary library, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(library);
        return Enqueue(() =>
        {
            Save(library, cancellationToken);
            return true;
        }, cancellationToken);
    }

    private Task<T> Enqueue<T>(Func<T> operation, CancellationToken cancellationToken)
    {
        lock (queueLock)
        {
            // A failed write is returned to its caller. Later writes run in submission order.
            Task<T> next = tail.ContinueWith(previous =>
            {
                _ = previous.Exception;
                cancellationToken.ThrowIfCancellationRequested();
                return operation();
            }, CancellationToken.None, TaskContinuationOptions.None, TaskScheduler.Default);
            tail = next;
            return next;
        }
    }

    private WorkspaceLibrary Load()
    {
        byte[]? bytes = ReadBytes();
        WorkspaceLibrary library = bytes is null
            ? initialized && observedDigest is null && latest is not null ? latest : WorkspaceLibrary.Empty()
            : Deserialize(bytes);

        latest = library;
        observedDigest = Digest(bytes);
        initialized = true;
        return library;
    }

    private void Save(WorkspaceLibrary library, CancellationToken cancellationToken)
    {
        WorkspaceValidation.Validate(library);
        if (!initialized)
            Load();

        string directory = Path.GetDirectoryName(FilePath)!;
        Directory.CreateDirectory(directory);
        using var writeLock = new FileStream(FilePath + ".lock", FileMode.OpenOrCreate, FileAccess.Write, FileShare.None);
        VerifyObservedFile();

        var file = new WorkspaceFile(SchemaVersion, library.Current, library.Saved);
        byte[] serialized = JsonSerializer.SerializeToUtf8Bytes(file, JsonOptions);
        string temporaryPath = Path.Combine(directory, $".{Path.GetFileName(FilePath)}.{Guid.NewGuid():N}.tmp");
        try
        {
            using (var temporary = new FileStream(temporaryPath, FileMode.CreateNew, FileAccess.Write, FileShare.None))
            {
                temporary.Write(serialized);
                temporary.Flush(flushToDisk: true);
            }
            cancellationToken.ThrowIfCancellationRequested();
            VerifyObservedFile();
            File.Move(temporaryPath, FilePath, overwrite: observedDigest is not null);
            observedDigest = Digest(serialized);
            latest = library;
        }
        finally
        {
            try
            {
                File.Delete(temporaryPath);
            }
            catch (IOException)
            {
                // Keep the original failure when the temp file cannot be cleaned up.
            }
            catch (UnauthorizedAccessException)
            {
            }
        }
    }

    private void VerifyObservedFile()
    {
        byte[]? bytes = ReadBytes();
        byte[]? diskDigest = Digest(bytes);
        if (observedDigest is null ? diskDigest is null : diskDigest is not null && observedDigest.AsSpan().SequenceEqual(diskDigest))
            return;

        // A newly corrupted or upgraded file reports its actual condition and is left intact.
        if (bytes is not null)
            Deserialize(bytes);
        throw new WorkspaceConfigurationException(WorkspaceConfigurationFailure.ChangedOnDisk,
            "配置文件已被其他进程修改，请重新读取后再保存。");
    }

    private byte[]? ReadBytes()
    {
        try
        {
            return File.ReadAllBytes(FilePath);
        }
        catch (FileNotFoundException)
        {
            return null;
        }
        catch (DirectoryNotFoundException)
        {
            return null;
        }
    }

    private static byte[]? Digest(byte[]? bytes) => bytes is null ? null : SHA256.HashData(bytes);

    private static WorkspaceLibrary Deserialize(byte[] bytes)
    {
        try
        {
            using JsonDocument document = JsonDocument.Parse(bytes);
            if (document.RootElement.ValueKind != JsonValueKind.Object ||
                !document.RootElement.TryGetProperty("schemaVersion", out JsonElement version) ||
                version.ValueKind != JsonValueKind.Number || !version.TryGetInt32(out int schemaVersion))
                throw new InvalidDataException("缺少配置版本。");
            if (schemaVersion != SchemaVersion)
                throw new WorkspaceConfigurationException(WorkspaceConfigurationFailure.UnsupportedVersion,
                    $"当前工作台无法读取配置版本 {schemaVersion}。原文件已保留。");

            WorkspaceFile file = JsonSerializer.Deserialize<WorkspaceFile>(bytes, JsonOptions)
                ?? throw new InvalidDataException("配置为空。");
            var library = new WorkspaceLibrary(file.Current, file.Saved);
            WorkspaceValidation.Validate(library);
            return library;
        }
        catch (Exception exception) when (exception is JsonException or InvalidDataException)
        {
            throw new WorkspaceConfigurationException(WorkspaceConfigurationFailure.InvalidFile,
                "工作台配置无法读取。原文件已保留。", exception);
        }
    }

    private sealed record WorkspaceFile(
        [property: JsonRequired] int SchemaVersion,
        [property: JsonRequired] WorkspaceDefinition Current,
        [property: JsonRequired] ImmutableArray<WorkspaceDefinition> Saved);
}
