package com.gcomic.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * 书架手动排序：记录「本地漫画」与「在线收藏」两个分区各自的显示顺序。
 * 顺序以条目 key 列表保存，未登记的条目排在已登记条目之后（保持原相对顺序）。
 */
object ShelfOrder {

    private const val PREF_NAME = "gcomic_shelf_order"
    private const val KEY_LOCAL = "local_order"
    private const val KEY_ONLINE = "online_order"
    private const val KEY_ONLINE_PINNED = "online_pinned"
    private const val KEY_ONLINE_LAST_OPS = "online_last_ops"
    private const val KEY_ONLINE_HOLD = "online_hold"

    /** 因更新置顶的条目最多保留多少条，防止长期累积把列表撑大 */
    private const val MAX_PINNED = 200

    /** 「最后一次操作时间」最多保留多少条，超出时丢弃最久未操作的条目 */
    private const val MAX_OPS = 500

    private var prefs: SharedPreferences? = null

    var localOrder by mutableStateOf<List<String>>(emptyList())
        private set

    var onlineOrder by mutableStateOf<List<String>>(emptyList())
        private set

    /**
     * 「因更新置顶」的在线收藏 key（`OnlineComic.key` 原值，按置顶先后排列），持久化。
     *
     * 与 [onlineOrder] 分开存放：检查到更新时把条目写入本列表最前。v2.5.36 起红点（更新状态）
     * 一旦被清除，该书立即离开第一层，改为按「最近操作」时间进入第二层排序；只有用户手动排序
     * 保存顺序时才清空本列表。
     */
    var onlinePinned by mutableStateOf<List<String>>(emptyList())
        private set

    /**
     * 在线收藏的「最后一次操作时间」（`OnlineComic.key` -> 毫秒时间戳），持久化。
     *
     * 1.4.5 起书架第二层（其余收藏）按本表倒序排列，三类操作同等级：
     * - **阅读**：不单独打点，由 [mergedOps] 在排序时与 `ReadingProgress.readTimes` 取较大值合并（最简且不漏）；
     * - **刚取消「有更新」状态**：`UpdateChecker.markSeen` 清除更新状态时 [markOp] 打点；
     * - **新收藏**：`Favorites.toggle` 的收藏分支 [markOp] 打点。
     *
     * 取消收藏时由 `Favorites` 调 [clearOps] 一并剔除，避免重新收藏后带着旧时间戳跳到前面。
     */
    var onlineLastOps by mutableStateOf<Map<String, Long>>(emptyMap())

    /**
     * 位置锁定（v2.5.20 引入、v2.5.36 起不再参与排序）：保留数据与读写接口，仅为兼容旧版已持久化的键值。
     *
     * v2.5.36 排序规则：只有仍处于「有更新」状态的书留在第一层；取消更新状态的书一律带
     * [markOp] 打点的时间戳进入第二层，不再靠位置锁定钉在原位，因此 [orderOnline] 已不再读取本列表。
     * 手动排序、取消收藏、重置置顶时仍会一并解除，避免旧数据残留。
     */
    var onlineHold by mutableStateOf<List<String>>(emptyList())
        private set

    fun ensureLoaded(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        localOrder = decode(sp.getString(KEY_LOCAL, null))
        onlineOrder = decode(sp.getString(KEY_ONLINE, null))
        onlinePinned = decode(sp.getString(KEY_ONLINE_PINNED, null))
        onlineLastOps = decodeOps(sp.getString(KEY_ONLINE_LAST_OPS, null))
        onlineHold = decode(sp.getString(KEY_ONLINE_HOLD, null))
        prefs = sp
    }

    /** 把因更新置顶的在线收藏整体并入置顶列表最前并落盘（重复调用不会改变既有相对顺序） */
    fun pinOnline(context: Context, comicKeys: Collection<String>) {
        ensureLoaded(context)
        val targets = comicKeys.filter { it.isNotBlank() }.distinct()
        if (targets.isEmpty()) return
        val merged = mergeToFront(onlinePinned, targets).take(MAX_PINNED)
        if (merged == onlinePinned) return
        onlinePinned = merged
        prefs?.edit()?.putString(KEY_ONLINE_PINNED, JSONArray(merged).toString())?.apply()
    }

    /**
     * 从「因更新置顶」列表剔除指定收藏（取消收藏 / 批量删除收藏时调用）。
     *
     * 置顶记录属于收藏自身的状态，收藏被取消后若继续残留，重新收藏同一本书会直接跳进
     * 置顶块，因此取消收藏时必须同步剔除。
     */
    fun unpinOnline(context: Context, comicKeys: Collection<String>) {
        ensureLoaded(context)
        // 取消收藏后位置锁定失去意义，一并解除
        releaseHold(context, comicKeys)
        val kept = withoutKeys(onlinePinned, comicKeys)
        if (kept == onlinePinned) return
        onlinePinned = kept
        prefs?.edit()?.putString(KEY_ONLINE_PINNED, JSONArray(kept).toString())?.apply()
    }

    /** 清空「因更新置顶」列表（用户手动排序保存顺序时调用，避免与手动顺序冲突） */
    fun clearOnlinePinned(context: Context) {
        ensureLoaded(context)
        clearHold()
        if (onlinePinned.isEmpty()) return
        onlinePinned = emptyList()
        prefs?.edit()?.putString(KEY_ONLINE_PINNED, JSONArray().toString())?.apply()
    }

    /**
     * 记录某本在线收藏的「最后一次操作时间」（1.4.5）：新收藏、取消「有更新」状态时调用。
     *
     * 阅读事件不在此打点——排序时由 [mergedOps] 与 `ReadingProgress.readTimes` 合并取较大值，
     * 既省掉每页翻页写盘，也不会漏记录。
     */
    fun markOp(context: Context, key: String, at: Long = System.currentTimeMillis()) {
        if (key.isBlank()) return
        ensureLoaded(context)
        val next = LinkedHashMap(onlineLastOps)
        next[key] = at
        val trimmed = if (next.size > MAX_OPS) {
            next.entries.sortedByDescending { it.value }.take(MAX_OPS).reversed()
                .associateTo(LinkedHashMap()) { it.key to it.value }
        } else {
            next
        }
        onlineLastOps = trimmed
        prefs?.edit()?.putString(KEY_ONLINE_LAST_OPS, encodeOps(trimmed))?.apply()
    }

    /** 剔除指定收藏的「最后一次操作时间」记录（取消收藏 / 批量删除收藏时调用） */
    fun clearOps(context: Context, comicKeys: Collection<String>) {
        ensureLoaded(context)
        val targets = comicKeys.filter { it.isNotBlank() }.toSet()
        if (targets.isEmpty() || onlineLastOps.keys.none { it in targets }) return
        val next = onlineLastOps.filterKeys { it !in targets }
        onlineLastOps = next
        prefs?.edit()?.putString(KEY_ONLINE_LAST_OPS, encodeOps(next))?.apply()
    }

    /** 书架排序用的「最后一次操作时间」：打点记录与阅读进度时间取较大值合并（Compose 可观察） */
    fun mergedOps(readTimes: Map<String, Long>): Map<String, Long> = mergeTimes(onlineLastOps, readTimes)

    /** 两张时间表按 key 合并，取较大值（纯函数，便于单元测试） */
    fun mergeTimes(a: Map<String, Long>, b: Map<String, Long>): Map<String, Long> {
        if (b.isEmpty()) return a
        if (a.isEmpty()) return b
        val merged = LinkedHashMap<String, Long>(a.size + b.size)
        merged.putAll(a)
        b.forEach { (key, time) ->
            val previous = merged[key]
            if (previous == null || time > previous) merged[key] = time
        }
        return merged
    }

    fun saveLocalOrder(context: Context, keys: List<String>) {
        ensureLoaded(context)
        localOrder = keys
        prefs?.edit()?.putString(KEY_LOCAL, JSONArray(keys).toString())?.apply()
    }

    fun saveOnlineOrder(context: Context, keys: List<String>) {
        ensureLoaded(context)
        // 用户手动排序后位置由用户自己决定，旧的位置锁定随即失效
        clearHold()
        onlineOrder = keys
        prefs?.edit()?.putString(KEY_ONLINE, JSONArray(keys).toString())?.apply()
    }

    /** 在线收藏在顺序表中的 key 前缀（与实际条目 key 拼成 `online:<comic.key>`） */
    const val ONLINE_PREFIX = "online:"

    /** 把 [keys] 整体挪到 [order] 最前，其余保持既有相对顺序（纯函数，便于单元测试） */
    fun mergeToFront(order: List<String>, keys: Collection<String>): List<String> {
        val head = keys.filter { it.isNotBlank() }.distinct()
        if (head.isEmpty()) return order
        return head + order.filter { it !in head }
    }

    /** 按已保存顺序重排条目；顺序表为空时原样返回 */
    fun <T> apply(order: List<String>, items: List<T>, keyOf: (T) -> String): List<T> {
        if (order.isEmpty() || items.isEmpty()) return items
        val position = order.withIndex().associate { it.value to it.index }
        return items.sortedBy { position[keyOf(it)] ?: Int.MAX_VALUE }
    }

    /** 从 [order] 中剔除 [keys] 命中的条目，其余保持既有相对顺序（纯函数，便于单元测试） */
    fun withoutKeys(order: List<String>, keys: Collection<String>): List<String> {
        val targets = keys.filter { it.isNotBlank() }.toSet()
        if (targets.isEmpty() || order.isEmpty()) return order
        return order.filter { it !in targets }
    }

    /**
     * 在线收藏两层排序结果：[updating] 当前仍有「更新」状态、[rest] 其余收藏（已按最后一次操作时间排好）。
     */
    data class OnlineOrder<T>(
        val updating: List<T>,
        val rest: List<T>
    ) {
        /** 两层顺次拼接 */
        fun concat(): List<T> = updating + rest
    }

    /**
     * 位置锁定：把 [keys] 登记为「已清掉更新标识但仍留在原位」的收藏（v2.5.20）。
     *
     * 顺序优先沿用因更新置顶的顺序，保证书架里的先后完全不变；
     * 「清除更新状态」只摘掉封面角标，不移动位置、不删除「最近更新」记录。
     */
    fun holdPosition(context: Context, keys: Collection<String>) {
        ensureLoaded(context)
        val next = mergeHold(onlinePinned, onlineHold, keys)
        if (next == onlineHold) return
        onlineHold = next
        prefs?.edit()?.putString(KEY_ONLINE_HOLD, JSONArray(next).toString())?.apply()
    }

    /** 解除位置锁定（取消收藏、手动排序、重置置顶时调用） */
    fun releaseHold(context: Context, keys: Collection<String>) {
        ensureLoaded(context)
        val kept = withoutKeys(onlineHold, keys)
        if (kept == onlineHold) return
        onlineHold = kept
        prefs?.edit()?.putString(KEY_ONLINE_HOLD, JSONArray(kept).toString())?.apply()
    }

    /** 清空全部位置锁定 */
    private fun clearHold() {
        if (onlineHold.isEmpty()) return
        onlineHold = emptyList()
        prefs?.edit()?.putString(KEY_ONLINE_HOLD, JSONArray().toString())?.apply()
    }

    /** 合并位置锁定列表：优先沿用 [pinned] 的顺序，未登记的按既有顺序补在其后（纯函数，便于单元测试） */
    fun mergeHold(pinned: List<String>, hold: List<String>, keys: Collection<String>): List<String> {
        val targets = (hold + keys.filter { it.isNotBlank() }).filter { it.isNotBlank() }.distinct()
        if (targets.isEmpty()) return hold
        val targetSet = targets.toSet()
        val inPinned = pinned.filter { it in targetSet }
        val others = targets.filter { it !in inPinned }
        return (inPinned + others).take(MAX_PINNED)
    }

    /**
     * 在线收藏两层排序（纯函数，便于单元测试），1.4.5 规则：
     *
     * - **第一层**：当前仍处于「更新」状态的收藏，按 [pinned]（因更新置顶列表）先后顺序，
     *   [pinned] 里没有登记的按 [base] 原序补在其后；
     * - **第二层**：其余收藏，凡在 [lastOps] 中有时间戳的（= 发生过「最近阅读 / 刚刚取消有更新状态 /
     *   最近收藏」三类操作之一）视为同一等级，按时间**倒序**（越近越靠前）；没有任何时间戳的
     *   剩余收藏按 [base] 原顺序排在最后。
     *
     * v2.5.36：第一层只保留仍处于「有更新」状态的收藏——取消更新状态（markSeen / clearAllUpdates /
     * clearUpdateMarks）时一律 [markOp] 打点，该书于是带着时间戳进入第二层，按时间与其他最近操作过
     * 的收藏一起排序，不会回弹到手动排序的原始位置。
     *
     * @param pinned 因更新置顶的收藏 key（`OnlineComic.key` 原值，按置顶先后排列）
     * @param updated 当前仍有「更新」状态的收藏 key
     * @param base 已按手动顺序排好的收藏列表
     * @param lastOps 最后一次操作时间（key -> 毫秒时间戳），可用 [mergeTimes] 合并阅读时间
     * @param hold 位置锁定列表：v2.5.36 起仅为兼容既有调用方保留签名，不再参与排序（第一层只认 [updated]）
     * @param keyOf 取条目 key 的方法
     */
    fun <T> orderOnline(
        pinned: List<String>,
        updated: Collection<String>,
        base: List<T>,
        lastOps: Map<String, Long> = emptyMap(),
        hold: List<String> = emptyList(),
        keyOf: (T) -> String
    ): OnlineOrder<T> {
        if (base.isEmpty()) return OnlineOrder(emptyList(), emptyList())
        val pinOrder = pinned.filter { it.isNotBlank() }.distinct()
        val updatedSet = updated.toHashSet()
        // v2.5.36：第一层只认仍处于「有更新」状态的书；hold（位置锁定）保留签名以兼容既有调用方，
        // 不再参与排序，取消更新状态的书靠 markOp 打点落入第二层，不会回弹到手动排序的原始位置
        val frontSet = updatedSet
        val byKey = HashMap<String, T>(base.size)
        base.forEach { comic -> byKey.putIfAbsent(keyOf(comic), comic) }

        val updatingPinned = pinOrder.mapNotNull { byKey[it] }.filter { keyOf(it) in frontSet }
        val updatingPinnedKeys = updatingPinned.mapTo(HashSet()) { keyOf(it) }
        val updatingRest = base.filter { keyOf(it) in frontSet && keyOf(it) !in updatingPinnedKeys }
        val updating = updatingPinned + updatingRest
        val updatingKeys = updating.mapTo(HashSet()) { keyOf(it) }

        val remaining = base.filter { keyOf(it) !in updatingKeys }
        val withOps = remaining.filter { lastOps[keyOf(it)] != null }
            .sortedByDescending { lastOps[keyOf(it)] ?: Long.MIN_VALUE }
        val withoutOps = remaining.filter { lastOps[keyOf(it)] == null }
        return OnlineOrder(updating, withOps + withoutOps)
    }

    private fun encodeOps(ops: Map<String, Long>): String {
        val json = JSONObject()
        ops.forEach { (key, time) -> if (key.isNotBlank()) json.put(key, time) }
        return json.toString()
    }

    private fun decodeOps(raw: String?): Map<String, Long> {
        if (raw.isNullOrEmpty()) return emptyMap()
        return runCatching {
            val json = JSONObject(raw)
            val result = LinkedHashMap<String, Long>(json.length())
            json.keys().forEach { key ->
                val time = json.optLong(key, 0L)
                if (key.isNotEmpty() && time > 0L) result[key] = time
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun decode(raw: String?): List<String> {
        if (raw.isNullOrEmpty()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { array.optString(it).takeIf { s -> s.isNotEmpty() } }
        }.getOrDefault(emptyList())
    }
}
