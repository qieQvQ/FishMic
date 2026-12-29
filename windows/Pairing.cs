using System;
using System.IO;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;

namespace FishMic;

// The QR pins this installation's TLS certificate. The separate random client
// credential travels only inside that authenticated connection.
internal sealed class Pairing : IDisposable
{
    private readonly string file;
    private readonly byte[] token;
    public X509Certificate2 Certificate { get; }
    public string Id { get; }
    public bool Paired { get; private set; }

    private Pairing(string path, X509Certificate2 certificate, byte[] secret, bool paired)
    {
        file = path;
        Certificate = certificate;
        token = secret;
        Paired = paired;
        Id = Convert.ToHexString(certificate.GetCertHash(HashAlgorithmName.SHA256), 0, 8);
    }

    public static Pairing Load(string directory)
    {
        Directory.CreateDirectory(directory);
        string path = Path.Combine(directory, "receiver.dat");
        if (!File.Exists(path))
        {
            using var key = RSA.Create(2048);
            var request = new CertificateRequest("CN=FishMic", key, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1);
            request.CertificateExtensions.Add(new X509BasicConstraintsExtension(false, false, 0, true));
            request.CertificateExtensions.Add(new X509EnhancedKeyUsageExtension(new OidCollection { new Oid("1.3.6.1.5.5.7.3.1") }, false));
            using var created = request.CreateSelfSigned(DateTimeOffset.UtcNow.AddDays(-1), DateTimeOffset.UtcNow.AddYears(15));
            var result = new Pairing(path, ReadCertificate(created.Export(X509ContentType.Pfx)), RandomNumberGenerator.GetBytes(32), false);
            result.Save();
            return result;
        }
        var bytes = ProtectedData.Unprotect(File.ReadAllBytes(path), null, DataProtectionScope.CurrentUser);
        try
        {
            if (bytes.Length <= 34 || bytes[0] != 1) throw new InvalidDataException("配对数据版本有误");
            return new Pairing(path, ReadCertificate(bytes.AsSpan(34)), bytes[2..34], bytes[1] != 0);
        }
        finally { CryptographicOperations.ZeroMemory(bytes); }
    }

    // Schannel must be able to open the private key. Do not install a trusted
    // root or modify the machine certificate stores.
    private static X509Certificate2 ReadCertificate(ReadOnlySpan<byte> pfx) =>
        X509CertificateLoader.LoadPkcs12(pfx, null, X509KeyStorageFlags.UserKeySet | X509KeyStorageFlags.Exportable);

    private void Save()
    {
        var data = Certificate.Export(X509ContentType.Pfx);
        var raw = new byte[34 + data.Length];
        try
        {
            raw[0] = 1;
            raw[1] = Paired ? (byte)1 : (byte)0;
            token.CopyTo(raw, 2);
            data.CopyTo(raw, 34);
            var encrypted = ProtectedData.Protect(raw, null, DataProtectionScope.CurrentUser);
            File.WriteAllBytes(file + ".new", encrypted);
            File.Move(file + ".new", file, true);
        }
        finally
        {
            CryptographicOperations.ZeroMemory(raw);
            CryptographicOperations.ZeroMemory(data);
        }
    }

    public string Code(string addresses) =>
        "FM1|" + addresses + "|" + Convert.ToBase64String(Certificate.GetCertHash(HashAlgorithmName.SHA256)) +
        "|" + Convert.ToBase64String(token);

    public bool Accepts(ReadOnlySpan<byte> candidate) => CryptographicOperations.FixedTimeEquals(token, candidate);

    public void Remember()
    {
        if (Paired) return;
        Paired = true;
        try { Save(); } catch { Paired = false; throw; }
    }

    public void Reset()
    {
        var previous = (byte[])token.Clone();
        var paired = Paired;
        RandomNumberGenerator.Fill(token);
        Paired = false;
        try { Save(); }
        catch { previous.CopyTo(token, 0); Paired = paired; throw; }
        finally { CryptographicOperations.ZeroMemory(previous); }
    }

    public void Dispose()
    {
        CryptographicOperations.ZeroMemory(token);
        Certificate.Dispose();
    }
}
