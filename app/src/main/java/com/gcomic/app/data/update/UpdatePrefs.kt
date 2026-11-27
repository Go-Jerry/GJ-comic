package com.gcomic.app.data.update

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 更新模块的本地偏好（SharedPreferences + Compose 状态）。
 *
 * 之所以单独放在 gj_update 里、不塞进 ReaderSettingsStore：
 * 更新相关的状态（自动检查开关、上次检查时间、忽略的版本）与阅读设置无关，
 * 混在一起会让阅读设置的备份/导入带上无关字段。
 */
object UpdatePrefs {

    private const val PREF = "gj_update"

    private const val KEY_AUTO_CHECK = "auto_check"
    private const val KEY_INTERVAL = "auto_check_interval"
    private const val KEY_LAST_CHECK = "last_check_at"
    private const val KEY_IGNORE_VERSION = "ignore_version"
    private const val KEY_IGNORE_AT = "ignore_at"
    private const val KEY_LAST_SEEN = "last_seen_version"

    /** 同一版本被「稍后再说」后，24 小时内不再自动弹窗 */
    private const val IGNORE_WINDOW_MS = 24 * 60 * 60 * 1000L

    /**
     * 自动检查更新的频率：替代早期「6 小时固定间隔 + 布尔开关」。
     * [intervalMs] 为两次自动检查之间的最小间隔，[NEVER] 表示完全不自动检查。
     */
    enum class AutoCheckInterval(
        val label: String,
        val intervalMs: Long,
        val desc: String
    ) {
        /** 每天最多自动检查一次 */
        DAILY("每天", 24 * 60 * 60 * 1000L, "启动时静默检查，距上次检查满 24 小时才会再请求"),

        /** 每周最多自动检查一次 */
        WEEKLY("每周", 7 * 24 * 60 * 60 * 1000L, "启动时静默检查，距上次检查满 7 天才会再请求"),

        /** 关闭自动检查，只能手动检查 */
        NEVER("不检查", 0L, "不做任何自动检查，只在你点「检查更新」时请求");

        /** 是否启用自动检查 */
        val enabled: Boolean get() = this != NEVER
    }

    /** 自动检查频率，默认每天（Compose 可直接观察） */
    var autoCheckInterval by mutableStateOf(AutoCheckInterval.DAILY)
        private set

    /** 兼容旧调用点：true 等价「每天」，false 等价「不检查」 */
    val autoCheck: Boolean get() = autoCheckInterval.enabled

    private var loaded = false

    private fun sp(context: Context) =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** 首次使用时把磁盘值读进来；漏读字段会导致开关显示与实际不一致，故集中在一处读全 */
    fun ensureLoaded(context: Context) {
        if (loaded) return
        autoCheckInterval = readInterval(sp(context))
        loaded = true
    }

    /**
     * 读取自动检查频率，并完成旧版布尔开关的平滑迁移：
     * - 已有频率键：直接用它；
     * - 只有旧的 [KEY_AUTO_CHECK]：true → 每天，false → 不检查，并立即写回频率键；
     * - 两者都没有（新装）：默认每天。
     */
    private fun readInterval(p: android.content.SharedPreferences): AutoCheckInterval {
        val saved = p.getString(KEY_INTERVAL, null)
        AutoCheckInterval.values().firstOrNull { it.name == saved }?.let { return it }
        val legacy = p.getBoolean(KEY_AUTO_CHECK, true)
        val migrated = if (legacy) AutoCheckInterval.DAILY else AutoCheckInterval.NEVER
        p.edit().putString(KEY_INTERVAL, migrated.name).apply()
        return migrated
    }

    fun setAutoCheckInterval(context: Context, interval: AutoCheckInterval) {
        autoCheckInterval = interval
        sp(context).edit().putString(KEY_INTERVAL, interval.name).apply()
    }

    /** 兼容旧调用点：true → 每天，false → 不检查 */
    fun setAutoCheck(context: Context, enabled: Boolean) {
        setAutoCheckInterval(
            context,
            if (enabled) AutoCheckInterval.DAILY else AutoCheckInterval.NEVER
        )
    }

    fun lastCheckAt(context: Context): Long = sp(context).getLong(KEY_LAST_CHECK, 0L)

    fun markChecked(context: Context, at: Long = System.currentTimeMillis()) {
        sp(context).edit().putLong(KEY_LAST_CHECK, at).apply()
    }

    /** 用户点了「稍后再说」：记录忽略的版本与时间 */
    fun ignoreVersion(context: Context, versionName: String) {
        sp(context).edit()
            .putString(KEY_IGNORE_VERSION, versionName)
            .putLong(KEY_IGNORE_AT, System.currentTimeMillis())
            .apply()
    }

    /** 该版本是否处于忽略窗口内（用于自动检查静默跳过） */
    fun isIgnored(context: Context, versionName: String): Boolean {
        val p = sp(context)
        val v = p.getString(KEY_IGNORE_VERSION, "").orEmpty()
        if (v != versionName) return false
        return System.currentTimeMillis() - p.getLong(KEY_IGNORE_AT, 0L) < IGNORE_WINDOW_MS
    }

    fun clearIgnore(context: Context) {
        sp(context).edit().remove(KEY_IGNORE_VERSION).remove(KEY_IGNORE_AT).apply()
    }

    /** 上次运行时记录的已安装版本，用于「安装完成后提示」 */
    fun lastSeenVersion(context: Context): String =
        sp(context).getString(KEY_LAST_SEEN, "").orEmpty()

    fun setLastSeenVersion(context: Context, versionName: String) {
        sp(context).edit().putString(KEY_LAST_SEEN, versionName).apply()
    }
}
