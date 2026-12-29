package cn.myfishai.fishmic

import android.Manifest.permission.CAMERA
import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.RECORD_AUDIO
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val light = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.WHITE)
        enableEdgeToEdge(statusBarStyle = light, navigationBarStyle = light)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(
                primary = Tea, onSurface = Navy, surface = Color.White, surfaceContainerHigh = Color.White
            )) { FishMicApp() }
        }
    }
}

internal data class MicUi(
    val active: Boolean,
    val connected: Boolean,
    val elapsed: Long,
    val status: String,
) {
    companion object {
        fun read() = MicUi(MicService.active, MicService.connected, MicService.elapsed, MicService.status)
    }
}

private enum class Dialog { Help, Paired, Computer, Forget, Camera, Mic, ScanError, Invalid, StartError }

@Composable
private fun FishMicApp() {
    val context = LocalContext.current
    var paired by remember { mutableStateOf(Lan.paired(context)) }
    var address by remember { mutableStateOf(Lan.address(context)) }
    var mic by remember { mutableStateOf(MicUi.read()) }
    var dialog by rememberSaveable { mutableStateOf<Dialog?>(null) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    var notified by rememberSaveable { mutableStateOf(false) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val next = MicUi.read()
                if (next.connected && !mic.connected) address = Lan.address(context)
                mic = next
                delay(180)
            }
        }
    }

    fun allowed(permission: String) = context.checkSelfPermission(permission) == PERMISSION_GRANTED
    fun start() {
        if (!allowed(RECORD_AUDIO)) {
            dialog = Dialog.Mic
            return
        }
        runCatching { MicService.start(context) }.onFailure { dialog = Dialog.StartError }
    }
    val audioPermission = rememberLauncherForActivityResult(RequestMultiplePermissions()) { start() }
    fun requestStart() {
        val requests = buildList {
            if (!allowed(RECORD_AUDIO)) add(RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33 && !notified && !allowed(POST_NOTIFICATIONS)) {
                notified = true
                add(POST_NOTIFICATIONS)
            }
        }
        if (requests.isEmpty()) start() else audioPermission.launch(requests.toTypedArray())
    }

    val cameraPermission = rememberLauncherForActivityResult(RequestPermission()) {
        if (it) scanning = true else dialog = Dialog.Camera
    }
    fun scan() {
        if (MicService.active) return
        if (allowed(CAMERA)) scanning = true else cameraPermission.launch(CAMERA)
    }

    if (scanning && allowed(CAMERA)) {
        QrScanner(
            onCancel = { scanning = false },
            onFailure = { scanning = false; dialog = Dialog.ScanError },
            onCode = { text ->
                if (scanning && !MicService.active) {
                    scanning = false
                    if (runCatching { Lan.save(context, text) }.getOrDefault(false)) {
                        paired = true
                        address = Lan.address(context)
                        dialog = Dialog.Paired
                    } else dialog = Dialog.Invalid
                }
            }
        )
        return
    }

    Dashboard(
        mic = mic,
        paired = paired,
        address = address,
        onHelp = { dialog = Dialog.Help },
        onComputer = { if (paired) dialog = Dialog.Computer else scan() },
        onAction = {
            when {
                mic.active -> MicService.stop(context)
                paired -> requestStart()
                else -> scan()
            }
        }
    )

    fun settings() {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)))
    }

    val current = dialog ?: return
    val sheet = when (current) {
        Dialog.Help -> Sheet(
            "如何使用 FishMic",
            "1   电脑和手机连到同一个局域网。在 Windows 打开 FishMic，用手机扫描配对码。",
            "2   点「开始收音」并允许麦克风权限。电脑录音软件的输入设备选择 CABLE Output。",
            "3   收音期间可以锁屏，网络恢复后会自动重连。结束时点「停止收音」。",
            "其他应用独占麦克风时，声音可能会中断。"
        )
        Dialog.Paired -> Sheet(
            "已保存配对信息", "开始收音后，即使锁屏，麦克风声音也会通过局域网传给这台电脑。你可以随时停止。",
            primary = "开始收音", secondary = "稍后", action = ::requestStart
        )
        Dialog.Computer -> Sheet(
            "已配对的电脑", "Windows  ·  $address", "重新扫码可切换电脑。取消配对会清除本机的连接信息。",
            primary = "重新扫码", secondary = "取消配对", action = ::scan, alternative = { dialog = Dialog.Forget }
        )
        Dialog.Forget -> Sheet(
            "取消配对？", "下次连接这台电脑时需要重新扫码。",
            primary = "确认取消", secondary = "保留配对", action = {
                if (!MicService.active) {
                    Lan.forget(context)
                    paired = false
                    address = ""
                }
            }
        )
        Dialog.Camera -> Sheet("需要相机权限", "仅在扫码配对时使用相机。请在应用权限中允许使用相机。",
            primary = "去设置", secondary = "取消", action = ::settings)
        Dialog.Mic -> Sheet("需要麦克风权限", "请在应用权限中允许 FishMic 使用麦克风，然后再次点「开始收音」。",
            primary = "去设置", secondary = "取消", action = ::settings)
        Dialog.ScanError -> Sheet("相机暂时不可用", "请关闭占用相机的应用，再试一次。",
            primary = "重试", secondary = "取消", action = ::scan)
        Dialog.Invalid -> Sheet("无法识别配对码", "请扫描 Windows 版 FishMic 显示的二维码。",
            primary = "重新扫码", secondary = "取消", action = ::scan)
        Dialog.StartError -> Sheet("暂时无法开始收音", "请检查麦克风权限并在手机前台重试。")
    }
    AlertDialog(
        onDismissRequest = { dialog = null },
        title = { Text(sheet.title) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { sheet.body.forEach { Text(it) } } },
        confirmButton = {
            TextButton(onClick = { dialog = null; sheet.action() }) { Text(sheet.primary) }
        },
        dismissButton = {
            sheet.secondary?.let {
                TextButton(onClick = { dialog = null; sheet.alternative() }) { Text(it, color = Muted) }
            }
        }
    )
}

private class Sheet(
    val title: String,
    vararg val body: String,
    val primary: String = "知道了",
    val secondary: String? = null,
    val action: () -> Unit = {},
    val alternative: () -> Unit = {},
)
