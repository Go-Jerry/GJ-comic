package com.gcomic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * 方向 A 白底版 · ui_rdw2 定稿设计令牌与基础组件。
 *
 * 稿件画布为 1080×2400，几何尺寸按 1dp = 2px 折算；字号按「稿件字号 ÷1.5」折算，
 * 保证 360dp 宽度设备上仍可读、且层级比例与稿件一致。
 */
object Rdw {
    // 配色：主色只有一支绿，其余为中性灰阶 + 低饱和六彩
    val Bg = Color(0xFFFFFFFF)
    val Ink = Color(0xFF1A1D1B)
    val Gray = Color(0xFF8A8F8C)
    val LGray = Color(0xFFB0B4B2)
    val Line = Color(0xFFE5E8E6)
    val Card = Color(0xFFF7F9F8)
    val Green = Color(0xFF0E9A4C)

    /** 顶部 GJ COMIC 横条的淡灰底色（比 Card 再浅一档，只做区分不做装饰） */
    val TopBar = Color(0xFFF2F4F3)

    // 低饱和六彩：仅用于图标底与分类图块，不做大面积铺色
    val SixOrange = Color(0xFFC2703F)
    val SixBlue = Color(0xFF3D5A80)
    val SixPurple = Color(0xFF8B5E83)
    val SixRed = Color(0xFFA8443A)
    val SixTeal = Color(0xFF3F7A6B)
    val SixOchre = Color(0xFF9A7B3F)

    // 几何：稿件 px ÷ 2
    val PageMargin = 20.dp
    val GridGap = 12.dp
    val CoverRadius = 8.dp

    // 字号：稿件 44/30/24/20/16 ÷1.5
    val TitleSize = 29.sp
    val SectionSize = 20.sp
    val NameSize = 16.sp
    val BodySize = 13.sp
    val SubSize = 11.sp
    val BadgeSize = 9.sp
    val BrandSize = 20.sp

    /** 稿件绿竖条 6×24px（3x 图）= 2dp × 8dp */
    val BarW = 2.dp
    val BarH = 8.dp

    /** 稿件更新绿条 198×24px */
    val TagW = 66.dp
    val TagH = 8.dp

    /** 稿件芯片高 48px、搜索框高 80px */
    val ChipH = 24.dp
    val SearchBoxH = 40.dp
}

/** 品牌字标：GJ 加粗 + COMIC 字距拉开，五页顶栏统一使用 */
@Composable
fun RdwBrandMark(size: TextUnit = Rdw.BrandSize, color: Color = Rdw.Ink) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "GJ",
            fontSize = size,
            fontWeight = FontWeight.Bold,
            color = color
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "COMIC",
            fontSize = (size.value * 0.66f).sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 2.sp,
            color = color
        )
    }
}

/**
 * 顶栏：左侧品牌字标，右侧由各页传入自己的图标按钮（均为源码中真实存在的入口）。
 * 稿件顶栏占位 y=60–140px，折算约 40dp。
 */
@Composable
fun RdwTopBar(
    modifier: Modifier = Modifier,
    /** 字标左内边距：所在页面若已加水平内边距，传入差值即可让字标统一落在距屏幕左边 20dp */
    startInset: androidx.compose.ui.unit.Dp = Rdw.PageMargin,
    /** 字标之前的插槽：子页面在这里放返回键，保证字标与主页面同位置 */
    leading: @Composable RowScope.() -> Unit = {},
    trailing: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Rdw.TopBar)
            .height(40.dp)
            .padding(start = startInset, end = 6.dp, top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        leading()
        RdwBrandMark()
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

/**
 * 分区标题：左侧 6×24px 绿竖条 + 分区名（稿件 30px 加粗）+ 右侧计数 / 操作。
 */
@Composable
fun RdwSectionTitle(
    text: String,
    count: String? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(Rdw.BarW)
                .height(Rdw.BarH)
                .background(Rdw.Green)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            fontSize = Rdw.SectionSize,
            fontWeight = FontWeight.Bold,
            color = Rdw.Ink
        )
        if (count != null) {
            Spacer(Modifier.width(8.dp))
            Text(text = count, fontSize = Rdw.SubSize, color = Rdw.Gray)
        }
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

/** 书架更新标记：稿件 198×24px（66dp×8dp）直角绿条，紧贴封面左上角，条内白字「新」约 6sp */
@Composable
fun RdwUpdateTag(
    text: String = "新",
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(Rdw.TagH)
            .background(Rdw.Green),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 7.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1
        )
    }
}

/**
 * 轻量芯片：稿件高 114px（折算 38dp、胶囊全圆角）。选中态为实心绿填充 + 白字，未选中为浅灰填充灰字。
 */
@Composable
fun RdwChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    chipHeight: androidx.compose.ui.unit.Dp = 38.dp
) {
    // 定稿稿件：选中态为白底 + 1dp 绿描边 + 绿字（不是绿底填充），未选中为浅卡底无描边
    Box(
        modifier = modifier
            .height(chipHeight)
            .background(
                color = if (selected) Color.White else Rdw.Card,
                shape = RoundedCornerShape(chipHeight / 2)
            )
            .then(
                if (selected) {
                    Modifier.border(1.dp, Rdw.Green, RoundedCornerShape(chipHeight / 2))
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = Rdw.SubSize,
            color = if (selected) Rdw.Green else Rdw.Gray,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1
        )
    }
}

/** 通栏描边按钮（分类页「加载更多」、详情页「收藏 / 评论」）：稿件高 76px */
@Composable
fun RdwOutlineButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    solidInk: Boolean = false,
    greenText: Boolean = false,
    content: (@Composable () -> Unit)? = null
) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .height(38.dp)
            .background(
                color = if (solidInk) Rdw.Ink else Color.Transparent,
                shape = shape
            )
            .border(
                width = 1.dp,
                color = if (solidInk) Rdw.Ink else Rdw.Line,
                shape = shape
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (content != null) {
            content()
        } else {
            Text(
                text = text,
                fontSize = Rdw.BodySize,
                color = if (solidInk) Color.White else if (!enabled) Rdw.LGray else if (greenText) Rdw.Green else Rdw.Ink,
                maxLines = 1
            )
        }
    }
}

/** 1px 分割线（稿件 LINE #E5E8E6） */
@Composable
fun RdwDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Rdw.Line)
    )
}

/** 小圆点（稿件 8×8px 绿点，用于「来源」等前置标记） */
@Composable
fun RdwDot(color: Color = Rdw.Green, size: Int = 4) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .background(color, RoundedCornerShape(size.dp))
    )
}

/** 页面标题（稿件 44px 加粗） */
@Composable
fun RdwPageTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        fontSize = Rdw.TitleSize,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface
    )
}

/**
 * 横向绿色装饰条：书名与作者名之间、分组名称前统一使用这一种装饰。
 * 尺寸 16×2dp、两端圆角，只用主色，不叠渐变。
 */
@Composable
fun RdwDecorBar(modifier: Modifier = Modifier, width: Int = 16) {
    Box(
        modifier = modifier
            .width(width.dp)
            .height(2.dp)
            .background(Rdw.Green, RoundedCornerShape(1.dp))
    )
}

/**
 * 自适应行宽的绿色装饰条：靠左对齐，宽度 = 所在行宽度 × fraction（默认 70%）。
 * 书架封面卡「书名与作者名之间」、分组标题「分组名下方」统一使用，
 * 宽度由 BoxWithConstraints 的可用宽度派生，随卡片/行宽自适应，不使用固定 dp。
 */
@Composable
fun RdwFluidDecorBar(
    modifier: Modifier = Modifier,
    fraction: Float = 0.7f
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .height(2.dp)
                .background(Rdw.Green, RoundedCornerShape(1.dp))
        )
    }
}
/**
 * v2.0.28：把单行文本的可布局高度裁到「首行基线 + 字形墨迹下伸量」，让紧随其后的装饰条
 * 真正贴住字形墨迹底部（padding 归零只对齐行盒，行盒内仍留有字体留白）。
 *
 * 计算模型：行盒内字形垂直居中（includeFontPadding = false）时
 *   行盒底到基线的距离 = (H + ascent + descent) / 2      （ascent 为负值，H = 实测行盒高度）
 *   墨迹下伸量 = Paint.getTextBounds(标题 + 参考汉字) 的 bottom（覆盖中文底部笔画与 g/j/p/q/y 下伸笔画）
 *   需要裁掉的空白 = 行盒底到基线距离 − 墨迹下伸量，≤ 0 表示墨迹已越过行盒，不裁
 *
 * 只改文本占位高度、不移动绘制位置：文字仍按原行盒绘制（无 clip，不裁字头、不裁底部笔画）。
 */
fun Modifier.trimInkBottom(text: String, fontSizeSP: Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val paint = android.graphics.Paint().apply {
        textSize = fontSizeSP.sp.toPx()
        typeface = android.graphics.Typeface.DEFAULT
    }
    val metrics = paint.fontMetrics
    // 参考汉字「国」强制覆盖中文底部笔画，避免纯拉丁标题下裁量偏大
    val probe = if (text.isEmpty()) "国" else text + "国"
    val rect = android.graphics.Rect()
    paint.getTextBounds(probe, 0, probe.length, rect)
    val inkDepth = if (rect.bottom > 0) rect.bottom.toFloat() else 0f
    val boxBottomToBaseline = (placeable.height + metrics.ascent + metrics.descent) / 2f
    val gap = boxBottomToBaseline - inkDepth
    val trim = if (gap > 0f) gap.roundToInt().coerceAtMost(placeable.height / 3) else 0
    layout(placeable.width, (placeable.height - trim).coerceAtLeast(1)) {
        placeable.place(0, 0)
    }
}
