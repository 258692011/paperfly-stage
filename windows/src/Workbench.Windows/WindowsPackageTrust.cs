using System.IO.Compression;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Xml;
using System.Xml.Linq;

namespace Workbench.Windows;

internal static class WindowsPackageTrust
{
    private const int MaximumManifestBytes = 256 * 1024;
    private static readonly XNamespace ManifestNamespace = "http://schemas.microsoft.com/appx/manifest/foundation/windows10";
    private static readonly Guid VerifyPolicy = new("00aac56b-cd44-11d0-8cc2-00c04fc295ee");

    internal static void Verify(string file, string identity, string publisher, string architecture, Version version, byte[] signerHash)
    {
        VerifyIdentity(file, identity, publisher, architecture, version);
        if (!VerifySignature(file, signerHash))
            throw new InvalidDataException("Windows 更新包的签名不受信任或与配置的发行证书不一致。");
    }

    private static void VerifyIdentity(string file, string identity, string publisher, string architecture, Version version)
    {
        using var archive = ZipFile.OpenRead(file);
        ZipArchiveEntry[] manifests = archive.Entries.Where(entry =>
            string.Equals(entry.FullName, "AppxManifest.xml", StringComparison.OrdinalIgnoreCase)).Take(2).ToArray();
        if (manifests.Length != 1 || manifests[0].Length is <= 0 or > MaximumManifestBytes)
            throw new InvalidDataException("Windows 更新包缺少有效的 MSIX 清单。");

        using Stream content = manifests[0].Open();
        using XmlReader reader = XmlReader.Create(content, new XmlReaderSettings
        {
            DtdProcessing = DtdProcessing.Prohibit,
            MaxCharactersInDocument = MaximumManifestBytes,
            XmlResolver = null
        });
        XElement package;
        try { package = XElement.Load(reader); }
        catch (XmlException error) { throw new InvalidDataException("Windows 更新包清单无效。", error); }

        XElement? details = package.Element(ManifestNamespace + "Identity");
        if (package.Name != ManifestNamespace + "Package" || details is null
            || (string?)details.Attribute("Name") != identity || (string?)details.Attribute("Publisher") != publisher
            || (string?)details.Attribute("ProcessorArchitecture") != architecture
            || !Version.TryParse((string?)details.Attribute("Version"), out Version? packageVersion) || packageVersion != version)
            throw new InvalidDataException("Windows 更新包的名称、发行者、架构或版本不匹配。");

        var systems = package.Element(ManifestNamespace + "Dependencies")?.Elements(ManifestNamespace + "TargetDeviceFamily");
        bool supported = systems?.Any(system => (string?)system.Attribute("Name") is "Windows.Desktop" or "Windows.Universal"
            && Version.TryParse((string?)system.Attribute("MinVersion"), out Version? minimum)
            && Environment.OSVersion.Version >= minimum) == true;
        if (!supported)
            throw new InvalidDataException("Windows 更新包需要其他 Windows 版本。");
    }

    private static bool VerifySignature(string file, byte[] signerHash)
    {
        nint path = Marshal.StringToCoTaskMemUni(file);
        nint fileInfo = 0;
        var data = new TrustData
        {
            Size = (uint)Marshal.SizeOf<TrustData>(),
            UiChoice = 2,
            UnionChoice = 1,
            StateAction = 1,
            // Keep trust verification local. The original trust policy and the signer pin must both pass.
            ProviderFlags = 0x1000 | 0x2000
        };
        try
        {
            var info = new TrustFile { Size = (uint)Marshal.SizeOf<TrustFile>(), Path = path };
            fileInfo = Marshal.AllocHGlobal(Marshal.SizeOf<TrustFile>());
            Marshal.StructureToPtr(info, fileInfo, fDeleteOld: false);
            data.File = fileInfo;
            if (WinVerifyTrust(new nint(-1), in VerifyPolicy, ref data) != 0 || data.State == 0)
                return false;

            nint provider = WTHelperProvDataFromStateData(data.State);
            nint signer = provider == 0 ? 0 : WTHelperGetProvSignerFromChain(provider, 0, false, 0);
            if (signer == 0)
                return false;
            SignerPrefix chain = Marshal.PtrToStructure<SignerPrefix>(signer);
            if (chain.ChainCount == 0 || chain.Chain == 0)
                return false;
            CertificatePrefix leaf = Marshal.PtrToStructure<CertificatePrefix>(chain.Chain);
            if (leaf.Context == 0)
                return false;
            CertificateContextPrefix certificate = Marshal.PtrToStructure<CertificateContextPrefix>(leaf.Context);
            if (certificate.Encoded == 0 || certificate.Length is 0 or > 1024 * 1024)
                return false;

            byte[] encoded = new byte[certificate.Length];
            Marshal.Copy(certificate.Encoded, encoded, 0, encoded.Length);
            return CryptographicOperations.FixedTimeEquals(signerHash, SHA256.HashData(encoded));
        }
        catch (EntryPointNotFoundException)
        {
            return false;
        }
        finally
        {
            if (data.State != 0)
            {
                data.StateAction = 2;
                WinVerifyTrust(new nint(-1), in VerifyPolicy, ref data);
            }
            if (fileInfo != 0)
                Marshal.FreeHGlobal(fileInfo);
            Marshal.FreeCoTaskMem(path);
        }
    }

    [DllImport("wintrust.dll", ExactSpelling = true)]
    private static extern int WinVerifyTrust(nint window, in Guid policy, ref TrustData data);

    [DllImport("wintrust.dll", ExactSpelling = true)]
    private static extern nint WTHelperProvDataFromStateData(nint state);

    [DllImport("wintrust.dll", ExactSpelling = true)]
    private static extern nint WTHelperGetProvSignerFromChain(nint provider, uint signer,
        [MarshalAs(UnmanagedType.Bool)] bool counterSigner, uint counterIndex);

    [StructLayout(LayoutKind.Sequential)]
    private struct TrustData
    {
        internal uint Size;
        private nint policyCallback;
        private nint signalClient;
        internal uint UiChoice;
        private uint revocation;
        internal uint UnionChoice;
        internal nint File;
        internal uint StateAction;
        internal nint State;
        private nint urlReference;
        internal uint ProviderFlags;
        private uint uiContext;
        private nint signatureSettings;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct TrustFile
    {
        internal uint Size;
        internal nint Path;
        private nint file;
        private nint knownSubject;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct SignerPrefix
    {
        private uint size;
        private uint verificationTimeLow;
        private uint verificationTimeHigh;
        internal uint ChainCount;
        internal nint Chain;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct CertificatePrefix
    {
        private uint size;
        internal nint Context;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct CertificateContextPrefix
    {
        private uint encoding;
        internal nint Encoded;
        internal uint Length;
    }
}
