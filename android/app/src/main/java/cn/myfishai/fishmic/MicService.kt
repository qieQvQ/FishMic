package cn.myfishai.fishmic

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs

/** One explicit user session, possibly spanning multiple authenticated connections. */
class MicService : Service() {
    companion object {
        private const val CHANNEL = "fishmic.live"
        private const val STOP = "cn.myfishai.fishmic.STOP"
        private const val NOTICE = 42
        private const val HZ = 48_000
        private const val BLOCK_BYTES = HZ / 100 * 2
        private const val MIC_ERROR = "麦克风不可用，请检查录音权限或关闭其他录音应用"
        private val recorderLock = Any()

        @Volatile var active = false
            private set
        @Volatile var connected = false
            private set
        @Volatile var status = ""
            private set
        @Volatile var peak = 0
            private set
        @Volatile var elapsed = 0L
            private set

        fun start(context: Context) {
            if (active) return
            try {
                context.startForegroundService(Intent(context, MicService::class.java))
            } catch (_: RuntimeException) {
                status = "请在前台打开 FishMic 并允许使用麦克风"
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MicService::class.java))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var worker: Thread? = null
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var failure = ""
    @Volatile private var closing = false
    @Volatile private var current: Stream? = null
    @Volatile private var sent = 0L

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (worker != null) return START_NOT_STICKY
        try {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                failure = "请先允许使用麦克风"
                stopSelf()
                return START_NOT_STICKY
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "无线麦克风", NotificationManager.IMPORTANCE_LOW)
            )
            status = "正在连接电脑"
            val notice = notification(status)
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(NOTICE, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTICE, notice)
            }
            if (!Lan.paired(this)) {
                failure = "请先扫码连接电脑"
                stopSelf()
                return START_NOT_STICKY
            }
            active = true
            keepAwake()
            worker = thread(name = "FishMic-link") { transmit() }
            updateMeter()
        } catch (_: RuntimeException) {
            failure = "无法开始收音，请检查麦克风和前台服务权限"
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification(message: String): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), flags
        )
        val stop = PendingIntent.getService(this, 1, Intent(this, MicService::class.java).setAction(STOP), flags)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("FishMic 无线麦克风").setContentText(message)
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "停止收音", stop).build())
            .apply {
                if (Build.VERSION.SDK_INT >= 31) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
            }.build()
    }

    @Suppress("DEPRECATION")
    private fun keepAwake() {
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FishMic:stream")
            .apply { setReferenceCounted(false) }
        renewWakeLock()
        val mode = if (Build.VERSION.SDK_INT >= 34) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifi = runCatching {
            applicationContext.getSystemService(WifiManager::class.java)
                .createWifiLock(mode, "FishMic:audio").apply { acquire() }
        }.getOrNull()
    }

    private fun renewWakeLock() {
        if (closing) return
        wake?.acquire(10 * 60_000L)
        main.postDelayed(::renewWakeLock, 5 * 60_000L)
    }

    private fun updateMeter() {
        if (closing) return
        peak = current?.level ?: 0
        elapsed = sent / 100
        main.postDelayed(::updateMeter, 50)
    }

    private fun publish(message: String, live: Boolean = false) {
        main.post {
            if (closing) return@post
            connected = live
            if (status != message) {
                status = message
                if (Build.VERSION.SDK_INT < 33 ||
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                ) {
                    runCatching { getSystemService(NotificationManager::class.java).notify(NOTICE, notification(message)) }
                }
            }
        }
    }

    private fun fail(message: String) {
        main.post {
            if (!closing) {
                failure = message
                stopSelf()
            }
        }
    }

    private fun transmit() {
        try {
            Lan.stream(this, { closing }, { publish(it) }) { link ->
                val stream = Stream(link)
                current = stream
                try {
                    if (!closing) stream.pump()
                } finally {
                    current = null
                }
            }
        } catch (_: InterruptedException) {
            return
        } catch (e: Lan.PairingExpired) {
            fail(e.message.orEmpty())
        } catch (_: MicUnavailable) {
            fail(MIC_ERROR)
        } catch (_: RuntimeException) {
            fail("连接失败，请检查网络和配对信息")
        }
    }

    private class MicUnavailable : Exception()

    // The queue belongs to this connection only. Never replay audio from a previous link.
    private inner class Stream(val link: AudioLink) {
        private val queue = ArrayBlockingQueue<ByteArray>(10)
        @Volatile private var ended = false
        @Volatile private var recorder: AudioRecord? = null
        @Volatile private var silenced = false
        @Volatile var level = 0
            private set

        fun pump() {
            val capture = thread(name = "FishMic-audio") {
                // A rapid stop/start must not open a second recorder during native teardown.
                synchronized(recorderLock) { record() }
            }
            var lastSilence: Boolean? = null
            try {
                while (!closing) {
                    val frame = queue.poll(2500, TimeUnit.MILLISECONDS) ?: throw MicUnavailable()
                    if (closing) break
                    if (frame.isEmpty()) throw MicUnavailable()
                    link.send(frame)
                    sent++
                    val muted = silenced
                    if (muted != lastSilence) {
                        publish(if (muted) "系统已静音，请检查其他录音应用" else "正在向电脑传送声音", true)
                        lastSilence = muted
                    }
                }
            } finally {
                ended = true
                runCatching { recorder?.stop() }
                capture.interrupt()
                capture.join(800)
            }
        }

        @SuppressLint("MissingPermission") // Checked before starting the microphone foreground service.
        private fun record() {
            var mic: AudioRecord? = null
            var echo: AcousticEchoCanceler? = null
            try {
                if (closing || ended) return
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                val min = AudioRecord.getMinBufferSize(HZ, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                check(min > 0)
                mic = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(HZ).setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(maxOf(min, BLOCK_BYTES * 4)).build()
                recorder = mic
                check(mic.state == AudioRecord.STATE_INITIALIZED)
                echo = runCatching { AcousticEchoCanceler.create(mic.audioSessionId) }.getOrNull()
                runCatching { echo?.enabled = true }
                if (closing || ended) return
                mic.startRecording()
                check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                var blocks = 0
                while (!closing && !ended) {
                    val frame = ByteArray(BLOCK_BYTES)
                    var offset = 0
                    while (!closing && !ended && offset < frame.size) {
                        val n = mic.read(frame, offset, frame.size - offset, AudioRecord.READ_BLOCKING)
                        check(n > 0)
                        offset += n
                    }
                    if (closing || ended) return
                    if (++blocks % 50 == 0 && Build.VERSION.SDK_INT >= 29) {
                        silenced = runCatching { mic.activeRecordingConfiguration?.isClientSilenced == true }
                            .getOrDefault(false)
                    }
                    var high = 0
                    for (i in frame.indices step 2) {
                        val sample = (frame[i].toInt() and 255) or (frame[i + 1].toInt() shl 8)
                        high = maxOf(high, abs(sample))
                    }
                    // Meter decay is display-only. The PCM always goes out unmodified.
                    level = maxOf(high, level * 9 / 10)
                    if (!queue.offer(frame)) {
                        queue.poll()
                        queue.offer(frame)
                    }
                }
            } catch (_: RuntimeException) {
                // A zero-length sentinel makes the sender report a microphone failure.
            } finally {
                queue.clear()
                queue.offer(ByteArray(0))
                recorder = null
                runCatching { mic?.stop() }
                runCatching { echo?.release() }
                runCatching { mic?.release() }
            }
        }
    }

    override fun onDestroy() {
        closing = true
        main.removeCallbacksAndMessages(null)
        worker?.interrupt()
        current?.let { stream ->
            thread(name = "FishMic-close") { runCatching { stream.link.close() } }
        }
        runCatching { wifi?.release() }
        runCatching { wake?.release() }
        connected = false
        active = false
        status = failure
        elapsed = 0
        peak = 0
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
