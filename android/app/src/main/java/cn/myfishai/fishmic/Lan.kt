package cn.myfishai.fishmic

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.Closeable
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

/** Only an already-pinned receiver can request audio. No audio or client credentials in discovery. */
object Lan {
    private const val PORT = 38736
    private const val STORE = "FishMic-link-v1"
    private const val AES = "AES/GCM/NoPadding"

    private class Pair(val hosts: List<String>, val fingerprint: ByteArray, val key: ByteArray) {
        val id = fingerprint.take(8).joinToString("") { "%02X".format(it.toInt() and 255) }
    }

    private fun privateIp(s: String): Boolean {
        val b = s.split('.').map { it.toIntOrNull() ?: return false }
        return b.size == 4 && b.all { it in 0..255 } && b.joinToString(".") == s &&
            (b[0] == 10 || b[0] == 192 && b[1] == 168 || b[0] == 172 && b[1] in 16..31)
    }

    private fun decode(s: String) = Base64.decode(s, Base64.NO_WRAP)
    private fun parse(text: String): Pair {
        require(text.length in 100..160)
        val v = text.split('|')
        require(v.size == 4 && v[0] == "FM1")
        val hosts = v[1].split(',')
        require(hosts.size in 1..4 && hosts.all(::privateIp))
        val pin = decode(v[2])
        val token = decode(v[3])
        require(pin.size == 32 && token.size == 32)
        return Pair(hosts, pin, token)
    }

    private fun prefs(context: Context) = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)

    @Synchronized
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(STORE, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(STORE, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return generator.generateKey()
    }

    fun save(context: Context, text: String): Boolean = runCatching {
        val pair = parse(text)
        val cipher = Cipher.getInstance(AES).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val blob = cipher.iv + cipher.doFinal(text.toByteArray())
        prefs(context).edit().putString("pair", Base64.encodeToString(blob, Base64.NO_WRAP))
            .putString("host", pair.hosts.first()).commit()
    }.getOrDefault(false)

    fun forget(context: Context) = prefs(context).edit().clear().apply()
    fun paired(context: Context) = prefs(context).contains("pair")
    fun address(context: Context) = prefs(context).getString("host", "").orEmpty()

    private fun load(context: Context): Pair {
        try {
            val data = decode(prefs(context).getString("pair", "").orEmpty())
            val cipher = Cipher.getInstance(AES)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
            return parse(String(cipher.doFinal(data, 12, data.size - 12), Charsets.UTF_8))
        } catch (_: Exception) {
            throw IOException("请重新扫码配对")
        }
    }

    @Suppress("DEPRECATION")
    private fun wifi(cm: ConnectivityManager): Network {
        return cm.allNetworks.firstOrNull {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) == true
        } ?: throw IOException("请连接 Wi-Fi")
    }

    internal fun discoverStored(context: Context): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        return find(cm, wifi(cm), load(context).id)
    }

    private fun find(cm: ConnectivityManager, network: Network, id: String): String? {
        val query = "FIND FM1 $id".toByteArray()
        val result = "HERE FM1 $id"
        val targets = mutableSetOf(InetAddress.getByName("255.255.255.255"))
        cm.getLinkProperties(network)?.linkAddresses?.forEach {
            if (it.address is Inet4Address && it.prefixLength in 1..30) {
                val bytes = it.address.address
                for (bit in it.prefixLength..31) {
                    bytes[bit / 8] = (bytes[bit / 8].toInt() or (128 shr (bit % 8))).toByte()
                }
                targets.add(InetAddress.getByAddress(bytes))
            }
        }
        DatagramSocket().use { udp ->
            network.bindSocket(udp)
            udp.broadcast = true
            targets.forEach { ip ->
                runCatching { udp.send(DatagramPacket(query, query.size, ip, PORT)) }
            }
            val until = SystemClock.elapsedRealtime() + 650
            while (SystemClock.elapsedRealtime() < until) {
                udp.soTimeout = (until - SystemClock.elapsedRealtime()).toInt().coerceAtLeast(1)
                val packet = DatagramPacket(ByteArray(64), 64)
                udp.receive(packet)
                val host = packet.address.hostAddress ?: continue
                if (packet.port == PORT && String(packet.data, 0, packet.length, Charsets.US_ASCII) == result && privateIp(host))
                    return host
            }
        }
        return null
    }

    // Trust only the exact end-entity certificate the phone scanned in person.
    private class Pin(private val expected: ByteArray) : X509TrustManager {
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
            throw CertificateException()
        }
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            val leaf = chain.firstOrNull() ?: throw CertificateException()
            val digest = MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
            if (!MessageDigest.isEqual(digest, expected)) throw CertificateException()
            leaf.checkValidity()
        }
    }

    private class Refused(message: String) : IOException(message)
    class PairingExpired : IOException("配对已重置，请重新扫码")

    /** One explicitly started stream. The callback never outlives its authenticated socket. */
    fun stream(
        context: Context,
        stopped: () -> Boolean,
        retrying: (String) -> Unit,
        produce: (AudioLink) -> Unit,
    ) {
        var retries = 0
        while (!stopped()) {
            try {
                connect(context, discover = retries > 0).use { link ->
                    if (stopped()) return
                    retries = 0
                    produce(link)
                }
                return
            } catch (e: PairingExpired) {
                throw e
            } catch (e: IOException) {
                if (stopped()) return
                val detail = e.message?.takeIf { it.length <= 32 && it.any { ch -> ch in '一'..'鿿' } }
                retrying(if (detail == null) "连接中断，正在重连" else "$detail · 自动重连")
            }
            if (stopped()) return
            retries = (retries + 1).coerceAtMost(4)
            Thread.sleep(500L shl (retries - 1))
        }
    }

    fun connect(context: Context, discover: Boolean): AudioLink {
        val pair = load(context)
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val network = wifi(cm)
        val found = if (discover) runCatching { find(cm, network, pair.id) }.getOrNull() else null
        val hosts = (listOfNotNull(found, address(context)) + pair.hosts).filter(::privateIp).distinct()
        for (host in hosts) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val raw = Socket()
            try {
                network.bindSocket(raw)
                raw.tcpNoDelay = true
                raw.sendBufferSize = 24576
                raw.soTimeout = 3500
                raw.connect(InetSocketAddress(host, PORT), 1250)
                val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(Pin(pair.fingerprint)), null) }
                val socket = ssl.socketFactory.createSocket(raw, host, PORT, true) as SSLSocket
                socket.enabledProtocols = socket.supportedProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }.toTypedArray()
                socket.soTimeout = 3500
                socket.startHandshake()
                socket.outputStream.write("FM01".toByteArray() + pair.key)
                when (socket.inputStream.read()) {
                    0 -> {
                        prefs(context).edit().putString("host", host).apply()
                        return AudioLink(socket, raw)
                    }
                    1 -> throw PairingExpired()
                    2 -> throw Refused("电脑正在收音")
                    3 -> throw Refused("请检查电脑音频设备")
                    else -> throw IOException()
                }
            } catch (e: Exception) {
                runCatching { raw.close() }
                if (e is Refused || e is PairingExpired) throw e
            }
        }
        throw IOException("未找到电脑")
    }
}

/** Acknowledgments close a stalled TCP connection even when a write blocks indefinitely. */
class AudioLink internal constructor(private val secure: SSLSocket, private val transport: Socket) : Closeable {
    private val done = AtomicBoolean()
    private val output = secure.outputStream
    init {
        thread(name = "FishMic-ack", isDaemon = true) {
            try {
                val input = secure.inputStream
                while (!done.get() && input.read() == 0) { /* 250 ms heartbeat */ }
            } catch (_: IOException) {
            } finally { close() }
        }
    }

    fun send(mono: ByteArray) {
        require(mono.size == 960)
        if (done.get()) throw IOException()
        output.write(mono)
    }

    override fun close() {
        if (done.compareAndSet(false, true)) {
            runCatching { transport.close() }
            runCatching { secure.close() }
        }
    }
}
