package com.gcomic.app.data

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

/**
 * 阅读页「自定义布局」元素。
 *
 * - 区域类（[isArea] = true）：菜单 / 上一页 / 下一页，决定手势点击落在哪里，绘制时只描边不遮挡画面
 * - 信息类（[isArea] = false）：电量、标题、进度、时间、设置图标，实际渲染文字 / 图标
 */
enum class ReaderLayoutElement(
    val id: String,
    val label: String,
    val isArea: Boolean
) {
    PREV("prev", "上一页区域", true),
    NEXT("next", "下一页区域", true),
    MENU("menu", "菜单点击区域", true),
    TITLE("title", "本话标题", false),
    BATTERY("battery", "电量", false),
    PROGRESS("progress", "阅读进度", false),
    TIME("time", "时间", false),
    SETTINGS("settings", "设置图标", false);

    companion object {
        fun ofId(id: String?): ReaderLayoutElement? = entries.firstOrNull { it.id == id }
    }
}

/**
 * 单个布局节点，坐标与尺寸均为屏幕比例（0f..1f），与具体分辨率无关。
 */
data class ReaderLayoutNode(
    val id: String,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float
) {
    val element: ReaderLayoutElement? get() = ReaderLayoutElement.ofId(id)

    fun leftPx(width: Float): Float = x * width
    fun topPx(height: Float): Float = y * height
    fun widthPx(width: Float): Float = w * width
    fun heightPx(height: Float): Float = h * height

    /** 该节点在给定画布尺寸下的边界矩形 */
    fun bounds(size: Size): Pair<Offset, Size> =
        Offset(x * size.width, y * size.height) to Size(w * size.width, h * size.height)

    fun contains(point: Offset, size: Size): Boolean {
        val (topLeft, nodeSize) = bounds(size)
        return point.x >= topLeft.x && point.x <= topLeft.x + nodeSize.width &&
            point.y >= topLeft.y && point.y <= topLeft.y + nodeSize.height
    }
}

/** 自定义布局：默认值、序列化与命中测试 */
object ReaderLayout {
    /** 节点最小尺寸比例，避免缩放到不可见后无法再操作 */
    const val MIN_W = 0.05f
    const val MIN_H = 0.02f

    /** 已停用的元素：默认布局不再提供右上角设置键（设置入口改由菜单点击区域打开控制栏） */
    private val retiredIds: Set<String> = setOf(ReaderLayoutElement.SETTINGS.id)

    /**
     * 默认布局：信息元素贴边、三块点击区域三等分。
     * 信息类元素的框高按「旧版本阅读页 UI」的观感反推（覆盖层字号取框高的 60%，
     * 因此 0.024~0.026 的框高正好还原旧版 11~12sp 的时间 / 电量 / 标题）。
     */
    fun defaults(): List<ReaderLayoutNode> = listOf(
        ReaderLayoutNode(ReaderLayoutElement.PREV.id, 0f, 0f, 0.33f, 1f),
        ReaderLayoutNode(ReaderLayoutElement.NEXT.id, 0.67f, 0f, 0.33f, 1f),
        ReaderLayoutNode(ReaderLayoutElement.MENU.id, 0.33f, 0.30f, 0.34f, 0.40f),
        ReaderLayoutNode(ReaderLayoutElement.TITLE.id, 0.60f, 0.010f, 0.36f, 0.026f),
        ReaderLayoutNode(ReaderLayoutElement.TIME.id, 0.018f, 0.964f, 0.13f, 0.024f),
        ReaderLayoutNode(ReaderLayoutElement.PROGRESS.id, 0.39f, 0.964f, 0.22f, 0.024f),
        ReaderLayoutNode(ReaderLayoutElement.BATTERY.id, 0.862f, 0.964f, 0.12f, 0.024f)
    )

    /** 2.2.1 及更早版本的默认值：仅用于把仍是默认态的老用户平滑迁移到新版默认尺寸 */
    private fun legacyDefaults(): List<ReaderLayoutNode> = listOf(
        ReaderLayoutNode(ReaderLayoutElement.TITLE.id, 0.58f, 0.02f, 0.40f, 0.045f),
        ReaderLayoutNode(ReaderLayoutElement.TIME.id, 0.03f, 0.955f, 0.14f, 0.035f),
        ReaderLayoutNode(ReaderLayoutElement.PROGRESS.id, 0.38f, 0.955f, 0.24f, 0.035f),
        ReaderLayoutNode(ReaderLayoutElement.BATTERY.id, 0.84f, 0.955f, 0.13f, 0.035f),
        ReaderLayoutNode(ReaderLayoutElement.SETTINGS.id, 0.90f, 0.02f, 0.07f, 0.045f)
    )

    /**
     * 老布局迁移：停用元素（设置键）直接移除；
     * 尺寸仍等于旧默认值的元素换成新版默认值，用户手动改过的节点原样保留。
     */
    fun migrate(nodes: List<ReaderLayoutNode>): List<ReaderLayoutNode> {
        val legacy = legacyDefaults().associateBy { it.id }
        val current = defaults().associateBy { it.id }
        return nodes.filter { it.id !in retiredIds }.map { node ->
            val old = legacy[node.id]
            val now = current[node.id]
            if (old != null && now != null && sameBox(node, old)) now else node
        }
    }

    private fun sameBox(a: ReaderLayoutNode, b: ReaderLayoutNode): Boolean =
        kotlin.math.abs(a.x - b.x) < 1e-4f && kotlin.math.abs(a.y - b.y) < 1e-4f &&
            kotlin.math.abs(a.w - b.w) < 1e-4f && kotlin.math.abs(a.h - b.h) < 1e-4f

    /** 把节点夹紧到画布内并保证最小尺寸 */
    fun normalize(node: ReaderLayoutNode): ReaderLayoutNode {
        val minW = if (node.element?.isArea == true) node.w.coerceAtLeast(MIN_W) else node.w
        val w = minW.coerceIn(MIN_W, 1f)
        val h = node.h.coerceIn(MIN_H, 1f)
        return node.copy(
            x = node.x.coerceIn(0f, (1f - w).coerceAtLeast(0f)),
            y = node.y.coerceIn(0f, (1f - h).coerceAtLeast(0f)),
            w = w,
            h = h
        )
    }

    /** 序列化：id:x:y:w:h;...  （不依赖 JSON，读写稳定） */
    fun encode(nodes: List<ReaderLayoutNode>): String = nodes.joinToString(";") { n ->
        "${n.id}:${n.x}:${n.y}:${n.w}:${n.h}"
    }

    fun decode(raw: String?, removed: Set<String> = emptySet()): List<ReaderLayoutNode> {
        if (raw.isNullOrBlank()) return defaults().filter { it.id !in removed }
        val list = raw.split(';').mapNotNull { item ->
            val parts = item.split(':')
            if (parts.size != 5) return@mapNotNull null
            val element = ReaderLayoutElement.ofId(parts[0]) ?: return@mapNotNull null
            val x = parts[1].toFloatOrNull() ?: return@mapNotNull null
            val y = parts[2].toFloatOrNull() ?: return@mapNotNull null
            val w = parts[3].toFloatOrNull() ?: return@mapNotNull null
            val h = parts[4].toFloatOrNull() ?: return@mapNotNull null
            normalize(ReaderLayoutNode(element.id, x, y, w, h))
        }
        // 缺项补齐（升级后新增元素也能出现），但用户显式删除的元素不再补回
        // 已停用元素（如设置图标）无论存储里是否还有，一律不再保留
        val available = list.filter { it.id !in retiredIds }
        if (available.isEmpty()) return defaults().filter { it.id !in removed }
        val existIds = available.map { it.id }.toSet()
        val missing = defaults().filter { it.id !in existIds && it.id !in removed }
        return if (missing.isEmpty()) available else available + missing
    }

    /** 全部命中节点（后绘制者在前） */
    fun hitAll(nodes: List<ReaderLayoutNode>, point: Offset, size: Size): List<ReaderLayoutElement> =
        nodes.filter { it.id !in retiredIds && it.contains(point, size) }
            .mapNotNull { it.element }
            .reversed()

    /**
     * 点击区域命中测试：优先返回区域类（翻页 / 菜单），
     * 信息类中的设置图标由调用方自行判断，避免图标挡住翻页区域。
     */
    fun hitTest(
        nodes: List<ReaderLayoutNode>,
        point: Offset,
        size: Size
    ): ReaderLayoutElement? {
        val hits = hitAll(nodes, point, size)
        return hits.firstOrNull { it.isArea } ?: hits.firstOrNull()
    }
}
