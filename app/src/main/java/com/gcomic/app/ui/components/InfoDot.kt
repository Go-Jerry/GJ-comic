package com.gcomic.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 圆圈内带点的 i 图标说明入口。
 *
 * 界面规范：不写常驻的解释功能小字；确需说明时只放这么一个 i 图标，
 * 用户点开后才弹出说明内容。
 */
@Composable
fun InfoDot(
    text: String,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    size: Int = 15
) {
    if (text.isBlank()) return
    var show by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .size(size.dp)
            .background(Color.Transparent, CircleShape)
            .border(1.dp, tint.copy(alpha = 0.55f), CircleShape)
            .clickable { show = true },
        contentAlignment = Alignment.Center
    ) {
        // 圆圈内的 i：上方圆点 + 下方竖笔，「点 + 间隙 + 竖笔」整体在圆圈内水平垂直居中
        Canvas(
            Modifier
                .fillMaxSize()
                .padding(size.dp * 0.24f)
        ) {
            val w = this.size.width
            val h = this.size.height
            val ink = tint.copy(alpha = 0.85f)
            // 以圆圈内可用区域为基准换算：圆点直径约 2.6dp、竖笔宽约 1.4dp、高约 4.6dp（15dp 图标下）
            val dotR = w * 0.13f
            val gap = h * 0.11f
            val stemW = w * 0.14f
            val stemH = h * 0.46f
            val blockH = dotR * 2f + gap + stemH
            val top = (h - blockH) / 2f
            val cx = w / 2f
            drawCircle(color = ink, radius = dotR, center = Offset(cx, top + dotR))
            drawRoundRect(
                color = ink,
                topLeft = Offset(cx - stemW / 2f, top + dotR * 2f + gap),
                size = Size(stemW, stemH),
                cornerRadius = CornerRadius(stemW / 2f)
            )
        }
    }

    if (show) {
        AlertDialog(
            onDismissRequest = { show = false },
            shape = RoundedCornerShape(18.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            text = {
                Text(
                    text = text,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            confirmButton = {
                TextButton(onClick = { show = false }) { Text("知道了") }
            }
        )
    }
}
