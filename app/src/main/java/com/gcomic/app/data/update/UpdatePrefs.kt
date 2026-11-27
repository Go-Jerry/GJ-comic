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
    private const val KEY_LAST_CHECK = "last_check_at"
    private const val KEY_IGNORE_VERSION = "ignore_version"
    private const val KEY_IGNORE_AT = "ignore_at"
    private const val KEY_LAST_SEEN = "last_seen_version"

    /** 自动检查的最小间隔：6 小时。GitHub 未登录 API 限流为 60 次/小时，正常使用远达不到 */
    const val MIN_INTERVAL_MS = 6 * 60 * 60 * 1000L

    /** 同一版本被「稍后再说」后，24 小时内不再自动弹窗 */
    private const val IGNORE_WINDOW_MS = 24 * 60 * 60 * 1000L

    /** 自动检查开关，默认开启（Compose 可直接观察） */
    var autoCheck by mutableStateOf(true)
        private set

    private var loaded = false

    private fun sp(context: Context) =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** 首次使用时把磁盘值读进来；漏读字段会导致开关显示与实际不一致，故集中在一处读全 */
    fun ensureLoaded(context: Context) {
        if (loaded) return
        val p = sp(context)
        autoCheck = p.getBoolean(KEY_AUTO_CHECK, true)
        loaded = true
    }

    fun setAutoCheck(context: Context, enabled: Boolean) {
        autoCheck = enabled
        sp(context).edit().putBoolean(KEY_AUTO_CHECK, enabled).apply()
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
