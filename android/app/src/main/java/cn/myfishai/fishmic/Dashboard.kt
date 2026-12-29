package cn.myfishai.fishmic

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal val Navy = Color(0xff10293B)
internal val Muted = Color(0xff597184)
internal val Tea = Color(0xff008575)
private val Mint = Color(0xff00AD99)
private val Ice = Color(0xffE1F8F4)
private val Line = Color(0xffE2EBEF)
private val Paper = Color.White.copy(alpha = .93f)
private val Card = RoundedCornerShape(25.dp)
private val Sea = Brush.linearGradient(listOf(Color(0xff00AA99), Color(0xff00897E)))

@Composable
internal fun Dashboard(
    mic: MicUi,
    paired: Boolean,
    address: String,
    onHelp: () -> Unit,
    onComputer: () -> Unit,
    onAction: () -> Unit,
) {
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xffF1F9FF), Color(0xffF3FBFA), Color(0xffF7F9FC))))
            .safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        val compact = maxHeight < 760.dp
        val side = if (maxWidth < 360.dp) 16.dp else 24.dp
        // Reserve space for the controls and sponsor. The compact layout uses smaller gaps.
        val heroHeight = (maxHeight - if (compact) 555.dp else 602.dp).coerceIn(100.dp, 275.dp)
        Column(
            Modifier.widthIn(max = 490.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                .padding(horizontal = side, vertical = if (compact) 8.dp else 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Mark(Symbol.Sound, Mint, Modifier.size(31.dp))
                Spacer(Modifier.width(6.dp))
                Text("FishMic", color = Navy, fontWeight = FontWeight.Bold, fontSize = 25.sp, letterSpacing = (-1).sp)
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(46.dp).clip(CircleShape).background(Paper).border(1.dp, Line, CircleShape)
                        .clickable(role = Role.Button, onClick = onHelp)
                        .semantics { contentDescription = "使用帮助" },
                    contentAlignment = Alignment.Center
                ) { Mark(Symbol.Help, Muted, Modifier.size(23.dp)) }
            }
            Spacer(Modifier.weight(.75f))
            Hero(mic.connected, Modifier.fillMaxWidth().height(heroHeight))
            Text(
                when {
                    mic.connected -> duration(mic.elapsed)
                    mic.active -> "连接中"
                    paired -> "准备就绪"
                    else -> "无线麦克风"
                },
                fontSize = if (compact) 28.sp else 32.sp,
                fontWeight = FontWeight.Bold, color = Navy,
                fontFamily = if (mic.connected) FontFamily.Monospace else FontFamily.SansSerif
            )
            Spacer(Modifier.height(8.dp))
            Text(
                when {
                    !paired -> "让手机成为电脑的麦克风"
                    mic.status.isNotBlank() -> mic.status
                    mic.active -> "正在连接电脑"
                    else -> "点下方按钮，开始向电脑传送声音"
                },
                fontSize = 15.sp, lineHeight = 22.sp, textAlign = TextAlign.Center,
                color = when {
                    paired && !mic.active && mic.status.isNotBlank() -> Color(0xffA54C19)
                    mic.connected -> Tea
                    else -> Muted
                }
            )
            Spacer(Modifier.height(if (compact) 16.dp else 28.dp))
            Spacer(Modifier.weight(1.3f))
            Column(Modifier.fillMaxWidth().shadow(14.dp, Card, spotColor = Color(0xffAECACB),
                ambientColor = Color(0xffE3F1F2)).background(Paper, Card).border(1.dp, Color.White, Card)) {
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = !mic.active, role = Role.Button, onClick = onComputer)
                        .padding(horizontal = 18.dp, vertical = if (compact) 14.dp else 19.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(44.dp).background(Ice, RoundedCornerShape(14.dp)), Alignment.Center) {
                        Mark(Symbol.Desktop, Tea, Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Windows 电脑", color = Navy, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(2.dp))
                        Text(if (paired) address else "等待扫码配对", color = Muted, fontSize = 13.sp)
                    }
                    val tint = when {
                        mic.connected -> Tea
                        mic.active -> Color(0xffA9660C)
                        else -> Muted
                    }
                    Row(
                        Modifier.background(tint.copy(alpha = .08f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(6.dp).background(tint, CircleShape))
                        Spacer(Modifier.width(5.dp))
                        Text(when {
                            mic.connected -> "已连接"
                            mic.active -> "连接中"
                            paired -> "已配对"
                            else -> "未配对"
                        }, fontSize = 12.sp, color = tint, fontWeight = FontWeight.Medium)
                    }
                    if (!mic.active) {
                        Spacer(Modifier.width(5.dp))
                        Mark(Symbol.Chevron, Muted, Modifier.size(15.dp))
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = Line)
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = if (compact) 12.dp else 17.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Stat("48 kHz", "采样率", Modifier.weight(1f))
                    Divider()
                    Stat("16 bit", "位深", Modifier.weight(1f))
                    Divider()
                    Stat("PCM", "无压缩", Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(if (compact) 16.dp else 24.dp))
            Box(
                Modifier.fillMaxWidth().heightIn(min = 62.dp)
                    .shadow(10.dp, CircleShape, spotColor = Mint, ambientColor = Ice)
                    .background(if (mic.active) SolidColor(Navy) else Sea, CircleShape)
                    .clickable(role = Role.Button, onClick = onAction)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when {
                        mic.active -> Mark(Symbol.Stop, Color.White, Modifier.size(24.dp))
                        paired -> Image(painterResource(R.drawable.ic_mic), null, Modifier.size(24.dp))
                        else -> Mark(Symbol.Scan, Color.White, Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(when {
                        mic.active -> "停止收音"
                        paired -> "开始收音"
                        else -> "扫码连接"
                    }, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(when {
                mic.active -> "锁屏后继续收音  ·  断线自动重连"
                paired -> "点击电脑卡片可更换配对"
                else -> "连接同一 Wi-Fi，扫描电脑端的二维码"
            }, color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(if (compact) 16.dp else 22.dp))
            FishAiBanner()
        }
    }
}

@Composable
private fun Stat(value: String, title: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = Navy, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(3.dp))
        Text(title, color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun Divider() = Box(Modifier.width(1.dp).height(28.dp).background(Line))

internal fun duration(seconds: Long) =
    String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)

// Keep history only for the visible meter. Each point is a scalar peak, never PCM.
@Composable
private fun Hero(live: Boolean, modifier: Modifier) {
    val samples = remember(live) { FloatArray(14) }
    var cursor by remember(live) { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(live, lifecycle) {
        if (live) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                samples[cursor] = sqrt(MicService.peak.coerceIn(0, 32768) / 32768f)
                cursor = (cursor + 1) % samples.size
                delay(64)
            }
        }
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val diameter = minOf(maxHeight * .58f, maxWidth * .43f)
        Canvas(Modifier.matchParentSize()) {
            val radius = diameter.toPx() / 2
            val last = (cursor + samples.lastIndex) % samples.size
            val pulse = samples[last] * .24f
            drawCircle(Brush.radialGradient(listOf(Color(0xffA7F1EA), Color.Transparent),
                radius = radius * 1.78f), radius * 1.78f)
            drawCircle(Mint.copy(alpha = .10f), radius * (1.47f + pulse), style = Stroke(1.dp.toPx()))
            drawCircle(Mint.copy(alpha = .16f), radius * (1.24f + pulse), style = Stroke(1.dp.toPx()))
            val gap = (center.x - radius * 1.13f) / samples.size
            for (i in samples.indices) {
                val opacity = 1f - i / samples.size.toFloat()
                val level = if (live) samples[(last + samples.size - i) % samples.size]
                    else abs(cos(i * 1.41) * sin((i + 1) * .53)).toFloat() * .65f
                val amplitude = radius * level * opacity * .85f + .8.dp.toPx()
                val offset = radius * 1.13f + gap * i
                for (x in listOf(center.x - offset, center.x + offset)) {
                    drawLine(Mint.copy(alpha = opacity * (if (live) 1f else .55f)),
                        Offset(x, center.y - amplitude), Offset(x, center.y + amplitude),
                        gap * .54f, StrokeCap.Round)
                }
            }
        }
        Image(painterResource(R.drawable.fish), null,
            Modifier.size(diameter).shadow(20.dp, CircleShape, spotColor = Mint, ambientColor = Ice)
                .clip(CircleShape))
    }
}

private enum class Symbol { Desktop, Chevron, Scan, Sound, Stop, Help }

@Composable
private fun Mark(symbol: Symbol, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val u = size.minDimension / 24f
        val stroke = Stroke(1.9f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun line(x: Float, y: Float, dx: Float, dy: Float, width: Float = 1.9f) =
            drawLine(color, Offset(x*u, y*u), Offset(dx*u, dy*u), width*u, StrokeCap.Round)
        when (symbol) {
            Symbol.Sound -> listOf(4f, 11f, 17f, 9f, 5f).forEachIndexed { index, h ->
                val x = 3f + index * 4.5f
                line(x, 12 - h / 2, x, 12 + h / 2, 2.8f)
            }
            Symbol.Desktop -> {
                drawRoundRect(color, Offset(2*u, 3*u), Size(20*u, 14*u), CornerRadius(2*u), style = stroke)
                line(12f, 17f, 12f, 21f)
                line(8f, 21f, 16f, 21f)
            }
            Symbol.Chevron -> {
                line(8f, 5f, 15f, 12f, 2.5f)
                line(15f, 12f, 8f, 19f, 2.5f)
            }
            Symbol.Scan -> {
                for (x in listOf(3f, 21f)) for (y in listOf(3f, 21f)) {
                    line(x, y, x, y + if (y > 12) -5f else 5f)
                    line(x, y, x + if (x > 12) -5f else 5f, y)
                }
                line(3f, 12f, 21f, 12f)
            }
            Symbol.Stop -> drawRoundRect(color, Offset(4*u, 4*u), Size(16*u, 16*u), CornerRadius(3*u))
            Symbol.Help -> {
                drawCircle(color, 10*u, style = stroke)
                drawPath(Path().apply {
                    moveTo(9*u, 9*u)
                    cubicTo(9*u, 5*u, 15*u, 5*u, 15*u, 9*u)
                    cubicTo(15*u, 11.5f*u, 12*u, 11.5f*u, 12*u, 14*u)
                }, color, style = stroke)
                drawCircle(color, 1.1f*u, Offset(12*u, 17*u))
            }
        }
    }
}
