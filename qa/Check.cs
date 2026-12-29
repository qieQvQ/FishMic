using System.IO;
using System.Diagnostics;
using FishMic;
using QRCoder;

static void Check(bool condition, string reason)
{
    if (!condition) throw new Exception(reason);
}

if (args.Contains("--driver"))
{
    Check(CableInstaller.Bundled, "official package absent");
    string extracted;
    using (var package = new CableInstaller.Package())
    {
        extracted = Path.GetDirectoryName(package.Setup)!;
        Check(File.Exists(package.Setup) && File.Exists(Path.Combine(extracted, "readme.txt"))
            && File.Exists(Path.Combine(extracted, "vbMmeCable64_win10.inf")), "incomplete official package");
        Check(Directory.GetFiles(extracted).Length == 31, "unexpected file count for Pack46");
        Check(Convert.ToHexString(System.Security.Cryptography.SHA256.HashData(File.ReadAllBytes(package.Setup))) ==
            "734C35DFA6D98F48782A451633CEB471166EC70D60482FD89A1123D0EE3C4F41", "unexpected x64 installer");
    }
    Check(!Directory.Exists(extracted), "test package was not cleaned up");
    try
    {
        CableInstaller.CheckHash(new MemoryStream([0, 1, 2]));
        throw new Exception("unexpected package accepted");
    }
    catch (InvalidDataException) {}
    Check(CableProbe.IsOutput("CABLE Output (VB-Audio Virtual ") &&
          !CableProbe.IsOutput("CABLE-B Output (VB-Audio Cable B)") &&
          !WaveOutput.IsCable("CABLE In 16ch (VB-Audio Virtual Cable)"), "endpoint filter");
    Console.WriteLine($"PASS: original driver package, hash rejection, cleanup and endpoint filter. Device: {CableProbe.Check()}");
    return;
}

var mixer = new Mixer();
byte[] samples = new byte[1920];
var mixed = new byte[1920];
byte[] voice = [0x60, 0xea, 0, 0, 0x12, 0x54, 0, 0, 0xff, 0x7f, 0, 0];
voice.CopyTo(samples, 0);
mixer.Process(samples, mixed);
Check(mixed.AsSpan(0,8).SequenceEqual(new byte[]{0x60,0xea,0x60,0xea,0x12,0x54,0x12,0x54}), "unity gain / channels");
Check(BitConverter.ToInt16(mixed,8) is > 26000 and < 32767, "limiter");
mixer.Paused = true;
mixer.Process(samples, mixed);
Check(mixed.All(x => x==0), "mute");
Check(WaveOutput.CanPlay(WaveOutput.FindCable()), "VB-CABLE missing");
Console.WriteLine("PASS: mixer, limiter, mute, VB-CABLE 48k stereo.");

if (args.Contains("--jitter"))
{
    using var output = new WaveOutput();
    int[] intervals = [1,1,2,2,8,3,1,5,1,1,3,1,1,1];
    var clock = Stopwatch.StartNew();
    var count = 0;
    for (int n = 0; n < 160; n++)
    {
        int batch = n < 20 ? 8 : intervals[n%intervals.Length];
        count += batch;
        while (clock.ElapsedMilliseconds < count * 10) Thread.Sleep(1);
        for (int i = 0; i < batch; i++) Check(output.Submit(mixed), "dropped");
    }
    Console.WriteLine($"Silent jitter stream: {count} sent, {output.Submitted} submitted, {output.Trimmed} trimmed, {output.Breaks} buffer gaps");
    Check(output.Breaks == 0 && output.Submitted + output.Trimmed == count, "jitter");
}

if (!args.Contains("--wifi")) return;
// Use an isolated receiver identity, disposable test QR and only silent frames.
var temp = Directory.CreateTempSubdirectory("FishMic-test-");
string path = Path.Combine(temp.FullName, "fixture.png");
try
{
    string qr;
    using (var first = new Receiver(temp.FullName))
    {
        first.Start();
        qr = first.QrText;
        Check(qr.Length >= 100 && !first.Paired, "LAN unavailable");
        using var generator = new QRCodeGenerator();
        using var data = generator.CreateQrCode(qr, QRCodeGenerator.ECCLevel.M);
        using var bitmap = new PngByteQRCode(data);
        File.WriteAllBytes(path, bitmap.GetGraphic(7));
        Console.WriteLine("FIXTURE=" + path);
        Check(SpinWait.SpinUntil(() => first.Frames >= 125, 180000), "no data: " + first.Error);
        Check(first.Paired, "pair not persisted");
        Console.WriteLine("PASS: first stream, stopping listener.");
    }
    Thread.Sleep(900);
    using var second = new Receiver(temp.FullName);
    second.Start();
    Check(second.Paired && second.QrText == qr, "lost pairing");
    Check(SpinWait.SpinUntil(() => second.Frames >= 125, 30000), "did not reconnect: " + second.Error);
    Console.WriteLine("PASS: second stream after restart, rotating token.");
    second.ResetPairing();
    Check(!second.Paired && second.QrText != qr, "reset failed");
    Thread.Sleep(6000);
    Check(!second.Connected, "token was not revoked");
    Console.WriteLine("PASS: old credential revoked.");
}
finally
{
    File.Delete(path);
    File.Delete(Path.Combine(temp.FullName, "receiver.dat"));
    temp.Delete();
}
