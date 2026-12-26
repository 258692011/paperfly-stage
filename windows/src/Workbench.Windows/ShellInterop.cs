using System.Runtime.InteropServices;
using System.Runtime.InteropServices.ComTypes;
using System.Text;

namespace Workbench.Windows;

internal static class ShellInterop
{
    private static readonly Guid ShellLinkClass = new("00021401-0000-0000-c000-000000000046");
    private static readonly Guid ApplicationActivationManagerClass = new("45ba127d-10a8-46ea-8ab7-56ea9078943c");
    private static readonly Guid PropertyStoreId = typeof(IPropertyStore).GUID;
    private static readonly PropertyKey ApplicationId = new(new Guid("9f4c2855-9f79-4b39-a8d0-e1d42de1d5f3"), 5);

    internal readonly record struct LinkIdentity(string? ApplicationId, string? Executable, string? Arguments);

    internal static string? CurrentPackageFamily()
    {
        uint length = 0;
        const int insufficientBuffer = 122;
        if (NativeMethods.GetCurrentPackageFamilyName(ref length, null) != insufficientBuffer || length is 0 or > 1024)
            return null;

        var family = new StringBuilder((int)length);
        return NativeMethods.GetCurrentPackageFamilyName(ref length, family) == 0 ? family.ToString() : null;
    }

    internal static LinkIdentity ReadLink(string file, bool forExistingShortcut = false)
    {
        object? shell = null;
        try
        {
            shell = Create(ShellLinkClass);
            if (shell is not IShellLink link || shell is not IPersistFile persistence)
                return default;

            persistence.Load(file, 0);
            var path = new StringBuilder(1024);
            const uint rawPath = 4;
            string? executable = link.GetPath(path, path.Capacity, 0, forExistingShortcut ? rawPath : 0) >= 0 && path.Length > 0
                ? path.ToString() : null;
            string? id = shell is IPropertyStore store ? ReadApplicationId(store) : null;
            string? arguments = null;
            if (forExistingShortcut)
            {
                var text = new StringBuilder(256);
                if (link.GetArguments(text, text.Capacity) >= 0)
                    arguments = text.ToString();
            }
            return new LinkIdentity(id, executable, arguments);
        }
        catch (COMException)
        {
            return default;
        }
        finally
        {
            Release(shell);
        }
    }

    internal static bool WriteLink(string destination, string executable, string arguments, string name)
    {
        object? shell = null;
        try
        {
            shell = Create(ShellLinkClass);
            if (shell is not IShellLink link || shell is not IPersistFile persistence
                || link.SetPath(executable) < 0 || link.SetArguments(arguments) < 0
                || link.SetDescription(name) < 0)
                return false;

            persistence.Save(destination, false);
            return true;
        }
        catch (COMException)
        {
            return false;
        }
        finally
        {
            Release(shell);
        }
    }

    internal static bool ActivatePackaged(string id)
    {
        object? manager = null;
        try
        {
            manager = Create(ApplicationActivationManagerClass);
            return manager is IApplicationActivationManager activation && activation.ActivateApplication(id, null, 0, out _) >= 0;
        }
        catch (COMException)
        {
            return false;
        }
        finally
        {
            Release(manager);
        }
    }

    internal static string? ReadWindowApplicationId(nint window)
    {
        IPropertyStore? store = null;
        try
        {
            return SHGetPropertyStoreForWindow(window, in PropertyStoreId, out store) >= 0 && store is not null
                ? ReadApplicationId(store) : null;
        }
        catch (COMException)
        {
            return null;
        }
        finally
        {
            Release(store);
        }
    }

    internal static WindowIcon? ReadFileIcon(string path)
    {
        const uint iconFlags = 0x100 | 1;
        return SHGetFileInfoW(path, 0, out ShellFileInfo info, (uint)Marshal.SizeOf<ShellFileInfo>(), iconFlags) != 0 && info.Icon != 0
            ? new WindowIcon(info.Icon) : null;
    }

    internal static WindowIcon? ReadPackagedIcon(string applicationId)
    {
        if (SHParseDisplayName($"shell:AppsFolder\\{applicationId}", 0, out nint item, 0, out _) < 0 || item == 0)
            return null;
        try
        {
            const uint pidlIconFlags = 0x8 | 0x100 | 1;
            return SHGetFileInfoW(item, 0, out ShellFileInfo info, (uint)Marshal.SizeOf<ShellFileInfo>(), pidlIconFlags) != 0 && info.Icon != 0
                ? new WindowIcon(info.Icon) : null;
        }
        finally
        {
            Marshal.FreeCoTaskMem(item);
        }
    }

    internal static void Release(object? value)
    {
        if (value is not null && Marshal.IsComObject(value))
            Marshal.ReleaseComObject(value);
    }

    private static string? ReadApplicationId(IPropertyStore store)
    {
        if (store.GetValue(in ApplicationId, out PropVariant value) < 0)
            return null;
        try
        {
            return value.Type switch
            {
                31 => Marshal.PtrToStringUni(value.Pointer),
                8 when value.Pointer != 0 => Marshal.PtrToStringBSTR(value.Pointer),
                _ => null
            };
        }
        finally
        {
            PropVariantClear(ref value);
        }
    }

    private static object? Create(Guid classId)
    {
        Type? type = Type.GetTypeFromCLSID(classId);
        return type is null ? null : Activator.CreateInstance(type);
    }

    [DllImport("shell32.dll", ExactSpelling = true)]
    private static extern int SHGetPropertyStoreForWindow(nint window, in Guid interfaceId, out IPropertyStore? store);

    [DllImport("ole32.dll", ExactSpelling = true)]
    private static extern int PropVariantClear(ref PropVariant value);

    [DllImport("shell32.dll", CharSet = CharSet.Unicode, ExactSpelling = true)]
    private static extern nint SHGetFileInfoW(string path, uint attributes, out ShellFileInfo info, uint size, uint flags);

    [DllImport("shell32.dll", CharSet = CharSet.Unicode, ExactSpelling = true)]
    private static extern nint SHGetFileInfoW(nint item, uint attributes, out ShellFileInfo info, uint size, uint flags);

    [DllImport("shell32.dll", CharSet = CharSet.Unicode, ExactSpelling = true)]
    private static extern int SHParseDisplayName(string path, nint context, out nint item, uint requestedAttributes, out uint actualAttributes);

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    private struct ShellFileInfo
    {
        internal nint Icon;
        private int iconIndex;
        private uint attributes;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 260)] private string displayName;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 80)] private string typeName;
    }

    [StructLayout(LayoutKind.Sequential)]
    private readonly struct PropertyKey(Guid formatId, uint propertyId)
    {
        private readonly Guid format = formatId;
        private readonly uint property = propertyId;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct PropVariant
    {
        internal ushort Type;
        private ushort reserved1;
        private ushort reserved2;
        private ushort reserved3;
        internal nint Pointer;
        private nint unionPadding;
    }

    [ComImport, Guid("886d8eeb-8cf2-4446-8d02-cdba1dbdcf99"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IPropertyStore
    {
        [PreserveSig] int GetCount(out uint count);
        [PreserveSig] int GetAt(uint index, out PropertyKey key);
        [PreserveSig] int GetValue(in PropertyKey key, out PropVariant value);
    }

    [ComImport, Guid("2e941141-7f97-4756-ba1d-9decde894a3d"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IApplicationActivationManager
    {
        [PreserveSig]
        int ActivateApplication([MarshalAs(UnmanagedType.LPWStr)] string applicationId,
            [MarshalAs(UnmanagedType.LPWStr)] string? arguments, uint options, out uint processId);
    }

    [ComImport, Guid("000214f9-0000-0000-c000-000000000046"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IShellLink
    {
        [PreserveSig] int GetPath([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder file, int length, nint data, uint flags);
        [PreserveSig] int GetIdList(out nint list);
        [PreserveSig] int SetIdList(nint list);
        [PreserveSig] int GetDescription([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder description, int length);
        [PreserveSig] int SetDescription([MarshalAs(UnmanagedType.LPWStr)] string description);
        [PreserveSig] int GetWorkingDirectory([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder directory, int length);
        [PreserveSig] int SetWorkingDirectory([MarshalAs(UnmanagedType.LPWStr)] string directory);
        [PreserveSig] int GetArguments([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder arguments, int length);
        [PreserveSig] int SetArguments([MarshalAs(UnmanagedType.LPWStr)] string arguments);
        [PreserveSig] int GetHotkey(out ushort hotkey);
        [PreserveSig] int SetHotkey(ushort hotkey);
        [PreserveSig] int GetShowCmd(out int command);
        [PreserveSig] int SetShowCmd(int command);
        [PreserveSig] int GetIconLocation([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder icon, int length, out int index);
        [PreserveSig] int SetIconLocation([MarshalAs(UnmanagedType.LPWStr)] string icon, int index);
        [PreserveSig] int SetRelativePath([MarshalAs(UnmanagedType.LPWStr)] string file, uint reserved);
        [PreserveSig] int Resolve(nint window, uint flags);
        [PreserveSig] int SetPath([MarshalAs(UnmanagedType.LPWStr)] string file);
    }
}
