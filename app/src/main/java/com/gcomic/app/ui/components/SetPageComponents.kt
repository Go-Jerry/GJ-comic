package com.gcomic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 设置类子页面（阅读设置 / 下载管理 / 图源管理 / 缓存管理）公共组件。
 *
 * 统一口径：
 * - 顶栏 = RdwTopBar + 返回键 + RdwBrandMark
 * - 页面标题 = 标题在上、绿条在下（RdwFluidDecorBar 70%、2dp）
 * - 分组 = 标题在上 + 绿条（同页面标题口径）+ 10dp 圆角浅底卡片
 * - 设置行 = 52dp 行高、左右 2dp 内边距、左标题 15sp、右值 13sp 灰、极浅分隔线
 * 主色只用 Rdw.Green。
 */
object SetStyle {
    /** 设置行统一行高 */
    val RowH = 52.dp

    /** 卡片统一圆角 */
    val CardR = 10.dp

    /** 卡片左右/内部内边距 */
    val CardPadH = 14.dp
    val CardPadV = 2.dp

    /** 行标题字号 */
    val RowTitle = 15.sp

    /** 行右侧值字号 */
    val RowValue = 13.sp

    /** 页面标题字号 */
    val PageTitle = 22.sp

    /** 极浅分隔线 */
    val Divider = Color(0xFFEDF0EE)

    /** 开关配色：选中绿、未选中中性灰 */
    val SwitchOn = Rdw.Green
    val SwitchOff = Color(0xFFD9DDDB)

    /** 勾选指示器尺寸：固定槽位，保证多行右侧徽标右缘一致 */
    val PickSize = 20.dp
}

/** 子页面顶栏：左侧返回键 + GJ COMIC 字标，右侧由各页传入自己的按钮 */
@Composable
fun SetPageTopBar(
    onBack: () -> Unit,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    RdwTopBar(
        startInset = Rdw.PageMargin - 16.dp,
        leading = {
            IconButton(onClick = onBack, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = Rdw.Ink,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(2.dp))
        },
        trailing = trailing
    )
}

/** 页面标题：标题在上、绿条在下、靠左、35%（v2.0.27 由 70% 减半）、2dp */
@Composable
fun SetPageTitle(text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp)) {
        Text(text = text, fontSize = SetStyle.PageTitle, fontWeight = FontWeight.Bold, color = Rdw.Ink)
        Spacer(Modifier.height(6.dp))
        RdwFluidDecorBar(fraction = 0.35f)
    }
}

/** 分组：标题在上 + 绿条在上 + 浅底圆角卡片 */
@Composable
fun SetGroup(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.fillMaxWidth().padding(top = 20.dp)) {
        Text(text = title, fontSize = Rdw.NameSize, fontWeight = FontWeight.Bold, color = Rdw.Ink)
        Spacer(Modifier.height(6.dp))
        RdwFluidDecorBar(fraction = 0.7f)
        Spacer(Modifier.height(10.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(SetStyle.CardR),
            color = Rdw.Card
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = SetStyle.CardPadH, vertical = SetStyle.CardPadV)) {
                content()
            }
        }
    }
}

/** 分组内极浅分隔线 */
@Composable
fun SetDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(SetStyle.Divider))
}

/**
 * 统一设置行：左侧标题，右侧可放当前值 / 箭头 / 自定义内容。
 */
@Composable
fun SetRow(
    title: String,
    value: String? = null,
    showArrow: Boolean = false,
    onClick: (() -> Unit)? = null,
    titleColor: Color = Rdw.Ink,
    /** 标题右侧紧跟的 ⓘ 说明（与标题同处一行，不占第二行） */
    info: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(SetStyle.RowH)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = SetStyle.RowTitle,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (info != null) {
                // 紧贴标题末尾：只留 2dp，视觉上与标题文字连成一体
                Spacer(Modifier.width(2.dp))
                SetInfo(info)
            }
        }
        if (value != null) {
            Text(
                text = value,
                fontSize = SetStyle.RowValue,
                color = Rdw.Gray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(6.dp))
            trailing()
        }
        if (showArrow) {
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = Rdw.LGray,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** 统一开关行 */
@Composable
fun SetSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    info: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(SetStyle.RowH),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = SetStyle.RowTitle,
            color = Rdw.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (info != null) {
            SetInfo(info)
            Spacer(Modifier.width(4.dp))
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = SetStyle.SwitchOn,
                checkedBorderColor = SetStyle.SwitchOn,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = SetStyle.SwitchOff,
                uncheckedBorderColor = SetStyle.SwitchOff
            )
        )
    }
}

/** 统一勾选行（整行可点） */
@Composable
fun SetCheckRow(
    title: String,
    value: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(SetStyle.RowH)
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = SetStyle.RowTitle,
            color = Rdw.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (value != null) {
            Text(text = value, fontSize = SetStyle.RowValue, color = Rdw.Gray, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        // 勾选指示器：固定 20dp 槽位，未选中/选中同尺寸同位置，保证多行右缘完全对齐
        Box(
            modifier = Modifier.size(SetStyle.PickSize),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(SetStyle.PickSize)
                    .background(
                        color = if (checked) Rdw.Green else Color.Transparent,
                        shape = CircleShape
                    )
                    .border(
                        width = 1.5.dp,
                        color = if (checked) Rdw.Green else Rdw.LGray,
                        shape = CircleShape
                    )
            )
            if (checked) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

/** 统一滑块：主色绿、轨道浅中性色 */
@Composable
fun SetSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    modifier: Modifier = Modifier
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        steps = steps,
        modifier = modifier.fillMaxWidth(),
        colors = SliderDefaults.colors(
            thumbColor = Rdw.Green,
            activeTrackColor = Rdw.Green,
            inactiveTrackColor = SetStyle.SwitchOff,
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent
        )
    )
}

/** ⓘ 图标：点击展开说明，替代页面里的解释性小字 */
@Composable
fun SetInfo(text: String, modifier: Modifier = Modifier) {
    var show by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { show = true }, modifier = Modifier.size(22.dp)) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = "说明",
                tint = Rdw.LGray,
                modifier = Modifier.size(15.dp)
            )
        }
        if (show) {
            AlertDialog(
                onDismissRequest = { show = false },
                confirmButton = {
                    TextButton(onClick = { show = false }) { Text("知道了", color = Rdw.Green) }
                },
                title = { Text("说明", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Rdw.Ink) },
                text = { Text(text, fontSize = 13.sp, color = Rdw.Gray) },
                shape = RoundedCornerShape(SetStyle.CardR),
                containerColor = Rdw.Bg
            )
        }
    }
}

/** 分组内的纯文字段（说明/统计），13sp 灰、行内左右不留解释小字，仅在分组顶部用 */
@Composable
fun SetNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontSize = 12.sp,
        color = Rdw.Gray,
        modifier = modifier.fillMaxWidth().padding(vertical = 6.dp)
    )
}