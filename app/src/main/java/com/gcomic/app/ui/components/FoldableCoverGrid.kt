package com.gcomic.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import com.gcomic.app.data.FoldableLayout
import com.gcomic.app.data.ReaderSettingsStore

/**
 * 封面网格列数的局部覆盖值。
 *
 * 默认 `null` 表示按整屏窗口尺寸与「阅读设置 → 每行展示图片数量」取列
 * （[FoldableLayout.gridColumnsFor]）；分栏（左列表 + 右详情）时由外层提供
 * 双页分屏模式下的每行本数，让推荐 / 搜索 / 分类 / 书架页在窄栏里统一排布，
 * 页面自身不必感知是否分栏。
 */
val LocalCoverGridColumns = compositionLocalOf<Int?> { null }

/**
 * 封面网格每行本数：取「阅读设置 → 每行展示图片数量」中对应形态的设置值
 * （单屏 / 双页 / 双页分屏各自独立，范围 2-8）；分栏窄栏内用双页分屏的设置值。
 *
 * 推荐页 / 搜索页 / 分类页 / 书架页共用本方法，形态判定统一由 [FoldableLayout] 提供
 * （宽 >= 600dp 且宽高比 <= 1.25 视为展开，即双页模式）。每行本数变化后，封面宽度按
 * 行数均分，封面尺寸自动适配。
 */
@Composable
fun rememberCoverGridColumns(): Int {
    val override = LocalCoverGridColumns.current
    if (override != null) return override
    val configuration = LocalConfiguration.current
    val single = ReaderSettingsStore.gridColumnsSingle
    val dual = ReaderSettingsStore.gridColumnsDual
    val split = ReaderSettingsStore.gridColumnsSplit
    return FoldableLayout.gridColumnsFor(
        widthDp = configuration.screenWidthDp,
        heightDp = configuration.screenHeightDp,
        singleColumns = single,
        dualColumns = dual,
        splitColumns = split
    )
}
