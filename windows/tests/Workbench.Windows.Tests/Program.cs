using System.Runtime.InteropServices;
using System.Text.Json;
using Workbench.Windows;

const string manifest = "https://updates.example.test/workbench.json";
Environment.SetEnvironmentVariable("OPENWORKBENCH_UPDATE_URL", manifest);
Environment.SetEnvironmentVariable("OPENWORKBENCH_UPDATE_IDENTITY", "OpenWorkbench");
Environment.SetEnvironmentVariable("OPENWORKBENCH_UPDATE_PUBLISHER", "CN=Test Publisher");
Environment.SetEnvironmentVariable("OPENWORKBENCH_UPDATE_SIGNER_SHA256", new string('c', 64));
using WindowsUpdateClient client = WindowsUpdateClient.FromEnvironment(new Version("1.0.0.0")) ?? throw new Exception("Configuration rejected");
string currentArchitecture = RuntimeInformation.ProcessArchitecture == Architecture.Arm64 ? "arm64" : "x64";
var testCases = new (string Name, string Url, string? Arch, string Version, long Code, long Size, string Hash, bool Valid, bool Current)[]
{
    ("valid signed-manifest metadata", "https://updates.example.test/packages/OpenWorkbench.msix", null, "1.0.1.0", 68719480832, 7000, new string('c', 64), true, false),
    ("same-version result is current", "https://updates.example.test/packages/OpenWorkbench.msix", null, "1.0.0.0", 68719476736, 7000, new string('c', 64), true, true),
    ("cross-origin artifact is rejected", "https://other.example.test/unrelated.msix", null, "1.0.1.0", 68719480832, 7000, new string('c', 64), false, false),
    ("changed port is rejected", "https://updates.example.test:8443/unrelated.msix", null, "1.0.1.0", 68719480832, 7000, new string('c', 64), false, false),
    ("non-MSIX artifact is rejected", "https://updates.example.test/setup.exe", null, "1.0.1.0", 68719480832, 7000, new string('c', 64), false, false),
    ("foreign architecture is rejected", "https://updates.example.test/workbench.msix", "x86", "1.0.1.0", 68719480832, 7000, new string('c', 64), false, false),
    ("version-code mismatch is rejected", "https://updates.example.test/workbench.msix", null, "1.0.1.0", 1, 7000, new string('c', 64), false, false),
    ("wrong hash shape is rejected", "https://updates.example.test/workbench.msix", null, "1.0.1.0", 68719480832, 7000, "not-a-digest", false, false),
    ("oversized package is rejected", "https://updates.example.test/workbench.msix", null, "1.0.1.0", 68719480832, 700000000, new string('c', 64), false, false)
};
foreach (var test in testCases)
{
    using JsonDocument doc = JsonDocument.Parse(JsonSerializer.Serialize(new
    {
        schemaVersion=1, appId="open-workbench", channel="stable", version=test.Version, versionCode=test.Code,
        artifact = new { platform="windows", arch=test.Arch ?? currentArchitecture, kind="msix", contentType="application/msix",
            url=test.Url, size=test.Size, sha256=test.Hash }
    }));
    try
    {
        WindowsUpdateRelease? result = client.Parse(doc.RootElement);
        if (!test.Valid || (result is null) != test.Current)
            throw new Exception(test.Name + ": wrong result");
    }
    catch (InvalidDataException) when (!test.Valid)
    {
    }
    Console.WriteLine("PASS " + test.Name);
}
Environment.SetEnvironmentVariable("OPENWORKBENCH_UPDATE_URL", "http://192.0.2.120/insecure.json");
if (WindowsUpdateClient.FromEnvironment(new Version("1.0.0.0")) is not null)
    throw new Exception("Foreign plaintext feed accepted");
Console.WriteLine("PASS foreign plaintext feed is rejected");
Console.WriteLine($"{testCases.Length + 1}/{testCases.Length + 1} checks passed.");
