package cn.myfishai.fishmic

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeView
import com.journeyapps.barcodescanner.CameraPreview
import com.journeyapps.barcodescanner.DefaultDecoderFactory

@Composable
internal fun QrScanner(onCancel: () -> Unit, onFailure: () -> Unit, onCode: (String) -> Unit) {
    BackHandler(onBack = onCancel)
    val context = LocalContext.current
    val fail by rememberUpdatedState(onFailure)
    val deliver by rememberUpdatedState(onCode)
    val scanner = remember(context) {
        BarcodeView(context).apply {
            setUseTextureView(true)
            setMarginFraction(.10)
            decoderFactory = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
            addStateListener(object : CameraPreview.StateListener {
                override fun previewSized() = Unit
                override fun previewStarted() = Unit
                override fun previewStopped() = Unit
                override fun cameraClosed() = Unit
                override fun cameraError(error: Exception) = fail()
            })
        }
    }
    LifecycleResumeEffect(scanner) {
        scanner.decodeSingle { deliver(it.text.orEmpty()) }
        runCatching { scanner.resume() }.onFailure { fail() }
        onPauseOrDispose {
            scanner.stopDecoding()
            scanner.pause()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFFF2FAFA)).safeDrawingPadding(),
        contentAlignment = Alignment.Center) {
        val dimension = minOf(maxWidth - 32.dp, maxHeight * .58f, 400.dp).coerceAtLeast(120.dp)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("扫描配对码", fontSize = 28.sp, color = Navy, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text("打开电脑上的 FishMic\n将二维码完整放入框内", textAlign = TextAlign.Center, color = Muted)
            Spacer(Modifier.height(26.dp))
            Box(Modifier.size(dimension).clip(RoundedCornerShape(26.dp)).background(Navy)) {
                AndroidView(factory = { scanner }, modifier = Modifier.matchParentSize())
                Canvas(Modifier.matchParentSize()) {
                    val mint = Color(0xff35FFDB)
                    val w = size.width
                    val stroke = 4.dp.toPx()
                    for (x in listOf(.1f, .9f)) for (y in listOf(.1f, .9f)) {
                        val corner = Offset(x * w, y * w)
                        val dx = Offset(if (x < .5f) .09f * w else -.09f * w, 0f)
                        val dy = Offset(0f, if (y < .5f) .09f * w else -.09f * w)
                        drawLine(mint, corner, corner + dx, stroke, StrokeCap.Round)
                        drawLine(mint, corner, corner + dy, stroke, StrokeCap.Round)
                    }
                }
            }
            Spacer(Modifier.height(26.dp))
            TextButton(onClick = onCancel) { Text("取消扫码", fontSize = 16.sp) }
        }
    }
}
