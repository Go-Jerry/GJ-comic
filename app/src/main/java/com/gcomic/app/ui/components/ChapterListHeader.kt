package com.gcomic.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width

/**
 * 章节列表标题栏：章节总数 + 正序 / 倒序切换。
 * 折叠 / 展开已改为章节列表末尾的同尺寸按钮（见 [ChapterButtonGrid]）。
 */
@Composable
fun ChapterListHeader(
    total: Int,
    ascending: Boolean,
    onToggleOrder: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 稿件：分区标题 = 6×24px 绿竖条 + 加粗标题
        Box(
            modifier = Modifier
                .width(Rdw.BarW)
                .height(Rdw.BarH)
                .background(Rdw.Green)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "章节列表（$total）",
            fontSize = Rdw.SectionSize,
            fontWeight = FontWeight.Bold,
            color = Rdw.Ink,
            modifier = Modifier.weight(1f)
        )
        if (total > 0) {
            HeaderChip(
                text = if (ascending) "正序" else "倒序",
                icon = Icons.Filled.SwapVert,
                onClick = onToggleOrder
            )
        }
    }
}

@Composable
private fun HeaderChip(text: String, icon: ImageVector, onClick: () -> Unit) {
    // 稿件：灰色 1px 描边的小按钮，不用实心灰底
    Surface(
        shape = RoundedCornerShape(Rdw.ChipH / 2),
        color = Rdw.Bg,
        border = androidx.compose.foundation.BorderStroke(1.dp, Rdw.Line),
        modifier = Modifier
            .padding(start = 8.dp)
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = Rdw.Gray
            )
            Text(text, fontSize = Rdw.SubSize, color = Rdw.Gray)
        }
    }
}
