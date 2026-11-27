package com.gcomic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 圆圈感叹号说明入口。
 *
 * 界面规范：不写常驻的解释功能小字；确需说明时只放这么一个圆圈感叹号，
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
        Text(
            text = "!",
            fontSize = (size * 0.62f).sp,
            fontWeight = FontWeight.SemiBold,
            color = tint.copy(alpha = 0.75f)
        )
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
