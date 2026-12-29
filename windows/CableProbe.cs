using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Security;
using Microsoft.Win32;

namespace FishMic;

internal enum CableState { Missing, Disabled, Ready, Unknown }

internal static class CableProbe
{
    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    private struct WaveInCaps
    {
        public ushort Manufacturer, Product;
        public uint Version;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 32)] public string? Name;
        public uint Formats;
        public ushort Channels, Reserved;
    }

    [DllImport("winmm.dll")] private static extern uint waveInGetNumDevs();
    [DllImport("winmm.dll", ExactSpelling = true)]
    private static extern uint waveInGetDevCapsW(UIntPtr device, out WaveInCaps caps, uint size);

    // WinMM truncates endpoint names after 31 characters. Match the stock
    // recording endpoint, not CABLE-A/B/C/D or the separate 16-channel input.
    internal static bool IsOutput(string? name) =>
        string.Equals(name, "CABLE Output", StringComparison.OrdinalIgnoreCase) ||
        name?.StartsWith("CABLE Output (VB-Audio", StringComparison.OrdinalIgnoreCase) == true;

    public static CableState Check()
    {
        try
        {
            // Query capabilities only. Never open a mic or play a test signal.
            bool render = WaveOutput.FindCable() >= 0;
            bool unreadable = false;
            uint count = waveInGetNumDevs();
            for (uint i = 0; i < count; i++)
            {
                if (waveInGetDevCapsW(i, out var caps, (uint)Marshal.SizeOf<WaveInCaps>()) != 0)
                {
                    unreadable = true;
                    continue;
                }
                if (IsOutput(caps.Name)) return render ? CableState.Ready : CableState.Disabled;
            }
            if (render) return CableState.Disabled;

            // Pack46 and earlier use this exact service name, independent of
            // locale and user-renamed endpoints. Do not suggest a fresh install
            // when the driver exists but one or both endpoints are unavailable.
            using var service = Registry.LocalMachine.OpenSubKey(
                @"SYSTEM\CurrentControlSet\Services\VBAudioVACMME", writable: false);
            if (service != null) return CableState.Disabled;
            return unreadable ? CableState.Unknown : CableState.Missing;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or SecurityException
            or DllNotFoundException or EntryPointNotFoundException)
        {
            return CableState.Unknown;
        }
    }
}
