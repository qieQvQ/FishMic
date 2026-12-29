using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Reflection;
using System.Security.Cryptography;
using System.Threading.Tasks;

namespace FishMic;

// FishMic stays unelevated. Only an explicit click opens the original, stand-alone
// VB-Audio setup, whose own manifest requests administrator confirmation.
internal static class CableInstaller
{
    public const string Website = "https://vb-audio.com/Cable/";
    public const string License = "https://vb-audio.com/Services/licensing.htm";
    const string Resource = "FishMic.VBCable.zip";
    static readonly Assembly App = typeof(CableInstaller).Assembly;
    static readonly string? Hash = App.GetCustomAttributes<AssemblyMetadataAttribute>()
        .FirstOrDefault(a => a.Key == "VBCableSha256")?.Value;
    public static bool Bundled { get; } = Hash != null && App.GetManifestResourceInfo(Resource) != null;

    internal static void CheckHash(Stream archive)
    {
        if (Hash == null || !Convert.ToHexString(SHA256.HashData(archive)).Equals(Hash, StringComparison.OrdinalIgnoreCase))
            throw new InvalidDataException("安装包校验失败，请改用官方网站下载。");
        archive.Position = 0;
    }

    internal sealed class Package : IDisposable
    {
        readonly DirectoryInfo folder = Directory.CreateTempSubdirectory("FishMic-VBCable-");
        readonly List<string> files = new();
        readonly List<FileStream> locks = new();
        internal string Setup => Path.Combine(folder.FullName, "VBCABLE_Setup_x64.exe");

        internal Package()
        {
            try
            {
                using var source = App.GetManifestResourceStream(Resource) ?? throw new FileNotFoundException();
                CheckHash(source);
                using var archive = new ZipArchive(source, ZipArchiveMode.Read);
                foreach (var entry in archive.Entries)
                {
                    if (string.IsNullOrEmpty(entry.Name) || entry.FullName != Path.GetFileName(entry.FullName)
                        || entry.FullName.IndexOfAny(Path.GetInvalidFileNameChars()) >= 0)
                        throw new InvalidDataException();
                    var path = Path.Combine(folder.FullName, entry.Name);
                    using (var writer = new FileStream(path, FileMode.CreateNew, FileAccess.Write, FileShare.None))
                    using (var stream = entry.Open())
                    {
                        files.Add(path);
                        stream.CopyTo(writer);
                    }
                    // Keep files read-only until setup exits, including the
                    // catalog, INF, and driver binaries. Verify each after opening.
                    var reader = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.Read);
                    locks.Add(reader);
                    using var original = entry.Open();
                    if (!SHA256.HashData(original).AsSpan().SequenceEqual(SHA256.HashData(reader)))
                        throw new InvalidDataException();
                }
                if (!files.Contains(Setup)) throw new InvalidDataException();
            }
            catch { Dispose(); throw; }
        }

        public void Dispose()
        {
            foreach (var handle in locks) handle.Dispose();
            foreach (var file in files)
            {
                try { File.Delete(file); }
                catch (IOException) {}
                catch (UnauthorizedAccessException) {}
            }
            // Never recursively remove files created by another process.
            try { folder.Delete(); }
            catch (IOException) {}
            catch (UnauthorizedAccessException) {}
        }
    }

    public static async Task RunAsync()
    {
        using var package = await Task.Run(() => new Package());
        if (CableProbe.Check() != CableState.Missing) return;
        using var installer = Process.Start(new ProcessStartInfo(package.Setup)
        {
            WorkingDirectory = Path.GetDirectoryName(package.Setup)!,
            UseShellExecute = true
        }) ?? throw new IOException("无法启动安装程序");
        await installer.WaitForExitAsync();
    }
}
