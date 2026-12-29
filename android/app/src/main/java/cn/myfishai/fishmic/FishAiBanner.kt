package cn.myfishai.fishmic

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val Website = "https://myfishai.cn/"

private fun visitFishAi(context: Context) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Website)))
        return
    } catch (_: ActivityNotFoundException) {
        // A browser might be unavailable on the device.
    } catch (_: SecurityException) {
        // Managed devices can disallow opening external links.
    }
    Toast.makeText(context, "请用浏览器访问 $Website", Toast.LENGTH_LONG).show()
}

@Composable
internal fun FishAiBanner() {
    val context = LocalContext.current
    val shape = RoundedCornerShape(18.dp)
    BoxWithConstraints(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFFE3F2FF), Color(0xFFF2F8FF), Color(0xFFD4F1FF))))
            .border(1.dp, Color(0xFFD6E9FC), shape)
            .clickable(role = Role.Button, onClickLabel = "访问 FishAi 官网 myfishai.cn") { visitFishAi(context) }
    ) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            repeat(8) { n ->
                val path = Path().apply {
                    moveTo(w * (.44f + .05f * n), h)
                    cubicTo(w * (.76f + .02f * n), h, w * (.7f + .025f * n), h * .43f,
                        w * (.83f + .02f * n), 0f)
                }
                drawPath(path, Color(0x242DA3ED), style = Stroke(.7.dp.toPx()))
            }
        }
        val textWidth = maxWidth / LocalDensity.current.fontScale
        val narrow = textWidth < 298.dp
        Column(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 11.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.fishai), null, Modifier.size(34.dp))
                Spacer(Modifier.width(8.dp))
                Text(buildAnnotatedString {
                    append("Fish")
                    withStyle(SpanStyle(color = Color(0xFF007ACC))) { append("Ai") }
                }, fontSize = 20.sp, lineHeight = 24.sp, letterSpacing = (-.7).sp,
                    color = Color(0xFF0A305A), fontWeight = FontWeight.Bold)
                if (!narrow) {
                    Canvas(Modifier.padding(start = 3.dp).size(15.dp)) {
                        fun glint(x: Float, y: Float, r: Float) {
                            val path = Path().apply {
                                moveTo(x - r, y)
                                quadraticTo(x, y, x, y - r)
                                quadraticTo(x, y, x + r, y)
                                quadraticTo(x, y, x, y + r)
                                quadraticTo(x, y, x - r, y)
                            }
                            drawPath(path, Color(0xFF039EEC))
                        }
                        glint(6.dp.toPx(), 8.dp.toPx(), 6.dp.toPx())
                        glint(12.dp.toPx(), 3.dp.toPx(), 2.8.dp.toPx())
                    }
                }
                Spacer(Modifier.width(6.dp))
                Text("广告", Modifier.border(.7.dp, Color(0xFF8CAAC7), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
                    fontSize = 10.sp, lineHeight = 14.sp, color = Color(0xFF476786))
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.background(Brush.horizontalGradient(listOf(Color(0xFF0B3971), Color(0xFF0767B9))), CircleShape)
                        .padding(horizontal = if (narrow) 9.dp else 12.dp, vertical = if (narrow) 9.dp else 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!narrow) {
                        Text("myfishai.cn", color = Color.White, fontSize = 13.sp, lineHeight = 17.sp,
                            fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(7.dp))
                    }
                    Canvas(Modifier.size(11.dp)) {
                        val edge = Offset(size.width, 0f)
                        for (start in listOf(Offset(0f, size.height), Offset.Zero, Offset(size.width, size.height))) {
                            drawLine(Color.White, start, edge, 1.5.dp.toPx(), StrokeCap.Round)
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(if (narrow) "Ai聊天 · 聚合 Ai Api\n满血大模型 · 极高缓存"
                 else "Ai聊天 · 聚合 Ai Api · 满血大模型 · 极高缓存",
                color = Color(0xFF193F66), fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
        }
    }
}
