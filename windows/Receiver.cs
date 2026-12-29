using System;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Threading.Tasks;

namespace FishMic;

internal sealed class Receiver : IDisposable
{
    private const int Port = 38736;
    private readonly object gate = new();
    private readonly Pairing pairing;
    private readonly TcpListener listener = new(IPAddress.Any, Port);
    private readonly UdpClient discovery = new(AddressFamily.InterNetwork);
    private readonly SemaphoreSlim clients = new(6);
    private readonly CancellationTokenSource shutdown = new();
    private readonly Timer refresh;
    private TcpClient? current;
    private volatile bool closed;
    private volatile string error = "";
    private volatile Network[] networks = [];
    private volatile string addresses = "";
    private long frames;
    public readonly Mixer Mixer = new();
    public long Frames => Interlocked.Read(ref frames);
    public bool Paired { get { lock (gate) return pairing.Paired; } }
    public bool Connected { get { lock (gate) return current != null; } }
    public string Address => addresses.Split(',')[0];
    public string Error => error;
    public string QrText
    {
        get
        {
            lock (gate)
            {
                var list = addresses;
                return list.Length == 0 ? "" : pairing.Code(list);
            }
        }
    }

    public Receiver() : this(Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "FishMic")) {}
    internal Receiver(string directory)
    {
        pairing = Pairing.Load(directory);
        refresh = new Timer(_ => RefreshNetwork());
    }

    private record Network(IPAddress Local, int Prefix, bool HasGateway)
    {
        public bool Contains(IPAddress other) =>
            other.IsIPv4Private() && new System.Net.IPNetwork(Local.NetworkBase(Prefix), Prefix).Contains(other);
    }

    private void RefreshNetwork()
    {
        try
        {
            var active = NetworkInterface.GetAllNetworkInterfaces()
                .Where(n => n.OperationalStatus == OperationalStatus.Up &&
                            n.NetworkInterfaceType is NetworkInterfaceType.Wireless80211 or NetworkInterfaceType.Ethernet or NetworkInterfaceType.GigabitEthernet)
                .Select(n => n.GetIPProperties())
                .SelectMany(p => p.UnicastAddresses
                    .Where(a => a.Address.IsIPv4Private() && a.PrefixLength > 0 && a.PrefixLength <= 30)
                    .Select(a => new Network(a.Address, a.PrefixLength, p.GatewayAddresses.Any(g => g.Address.AddressFamily == AddressFamily.InterNetwork))))
                .OrderByDescending(n => n.HasGateway).ToArray();
            networks = active;
            addresses = string.Join(",", active.Select(n => n.Local.ToString()).Distinct().Take(4));
        }
        catch (NetworkInformationException) { /* An adapter was changing. Try again on the next tick. */ }
    }

    public void Start()
    {
        RefreshNetwork();
        refresh.Change(3000, 3000);
        listener.Server.ExclusiveAddressUse = true;
        discovery.ExclusiveAddressUse = true;
        listener.Start(6);
        discovery.Client.Bind(new IPEndPoint(IPAddress.Any, Port));
        _ = Task.Run(AcceptLoop);
        _ = Task.Run(DiscoveryLoop);
    }

    private bool Local(IPAddress ip) => networks.Any(n => n.Contains(ip));

    private async Task DiscoveryLoop()
    {
        byte[] query = Encoding.ASCII.GetBytes("FIND FM1 " + pairing.Id);
        byte[] answer = Encoding.ASCII.GetBytes("HERE FM1 " + pairing.Id);
        while (!closed)
        {
            try
            {
                var packet = await discovery.ReceiveAsync(shutdown.Token);
                if (packet.Buffer.AsSpan().SequenceEqual(query) && Local(packet.RemoteEndPoint.Address))
                    await discovery.SendAsync(answer, answer.Length, packet.RemoteEndPoint);
            }
            catch (OperationCanceledException) { break; }
            catch (ObjectDisposedException) { break; }
            catch (SocketException) { await Task.Delay(200); }
        }
    }

    private async Task AcceptLoop()
    {
        while (!closed)
        {
            try
            {
                var client = await listener.AcceptTcpClientAsync(shutdown.Token);
                if (client.Client.RemoteEndPoint is not IPEndPoint ep || !Local(ep.Address) || !clients.Wait(0))
                {
                    client.Dispose();
                    continue;
                }
                _ = Task.Run(() => Handle(client));
            }
            catch (OperationCanceledException) { break; }
            catch (ObjectDisposedException) { break; }
            catch (SocketException) { await Task.Delay(300); }
        }
    }

    private void Handle(TcpClient client)
    {
        try
        {
            client.NoDelay = true;
            client.ReceiveTimeout = 4000;
            client.SendTimeout = 2000;
            using var tls = new SslStream(client.GetStream(), false);
            using (var handshake = CancellationTokenSource.CreateLinkedTokenSource(shutdown.Token))
            {
                handshake.CancelAfter(4000);
                tls.AuthenticateAsServerAsync(new SslServerAuthenticationOptions {
                    ServerCertificate = pairing.Certificate,
                    EnabledSslProtocols = SslProtocols.Tls12 | SslProtocols.Tls13
                }, handshake.Token).GetAwaiter().GetResult();
            }
            var request = new byte[36];
            tls.ReadExactly(request);
            lock (gate)
            {
                if (closed || !request.AsSpan(0, 4).SequenceEqual("FM01"u8) || !pairing.Accepts(request.AsSpan(4)))
                {
                    tls.WriteByte(1);
                    return;
                }
                CryptographicOperations.ZeroMemory(request);
                if (current != null) { tls.WriteByte(2); return; }
                // The phone retries status 3 without enabling its microphone.
                if (CableProbe.Check() != CableState.Ready) { tls.WriteByte(3); return; }
                try { pairing.Remember(); }
                catch (Exception ex) when (ex is IOException or CryptographicException or UnauthorizedAccessException)
                {
                    error = "无法保存配对，请检查本地用户目录";
                    tls.WriteByte(3);
                    return;
                }
                current = client;
                Interlocked.Exchange(ref frames, 0);
            }
            WaveOutput player;
            try { player = new WaveOutput(); }
            catch (IOException ex) { error = ex.Message; tls.WriteByte(3); return; }
            using (player)
            {
                error = "";
                tls.WriteByte(0);
                var mono = new byte[960];
                var source = new byte[StreamFormat.FrameBytes];
                var output = new byte[source.Length];
                // Match the tutorial mixer: the left source is narration. No
                // duplicate signal in the right source; the mixer outputs stereo.
                while (!closed)
                {
                    tls.ReadExactly(mono);
                    for (int i = 0; i < mono.Length; i += 2)
                    {
                        source[2*i] = mono[i];
                        source[2*i+1] = mono[i+1];
                    }
                    Mixer.Process(source, output);
                    try { player.Submit(output); }
                    catch (IOException ex) { error = ex.Message; break; }
                    if (Interlocked.Increment(ref frames) % 25 == 0) tls.WriteByte(0);
                }
            }
        }
        catch (Exception ex) when (ex is IOException or SocketException or AuthenticationException or
            ObjectDisposedException or OperationCanceledException or CryptographicException or InvalidOperationException)
        {
            // Disconnect, stalled sender or malformed handshake. The next
            // authenticated client can take the stream once cleanup finishes.
        }
        finally
        {
            lock (gate) { if (current == client) current = null; }
            client.Dispose();
            clients.Release();
        }
    }

    public void ResetPairing()
    {
        lock (gate)
        {
            pairing.Reset();
            current?.Dispose();
            error = "";
        }
    }

    public void Dispose()
    {
        lock (gate)
        {
            if (closed) return;
            closed = true;
            refresh.Dispose();
            shutdown.Cancel();
            listener.Stop();
            discovery.Dispose();
            current?.Dispose();
            pairing.Dispose();
        }
    }
}

internal static class LanAddresses
{
    internal static bool IsIPv4Private(this IPAddress ip)
    {
        if (ip.AddressFamily != AddressFamily.InterNetwork) return false;
        var b = ip.GetAddressBytes();
        return b[0] == 10 || (b[0] == 172 && b[1] >= 16 && b[1] <= 31) || (b[0] == 192 && b[1] == 168);
    }

    internal static IPAddress NetworkBase(this IPAddress ip, int prefix)
    {
        var bytes = ip.GetAddressBytes();
        for (var i = 0; i < 4; ++i)
            bytes[i] &= (byte)(255 << Math.Clamp((i + 1) * 8 - prefix, 0, 8));
        return new IPAddress(bytes);
    }
}
