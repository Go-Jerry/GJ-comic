package com.gcomic.app.data.online

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ConcurrentHashMap

/**
 * 图源登录态过期（接口返回 401）时的自动重登。
 *
 * 背景：图源登录拿到的 token 会过期。过期后站点一律回 401，用户正在搜索或看漫画会被硬生生打断，
 * 需要自己回到「图源管理 → 登录」重新登一次。本类把这一步自动化：
 * 只要该图源有 App 内账号密码直连接口、且用户在图源登录页勾选过「记住账号密码」，
 * 就在发出 401 的那次请求内部用本地凭据重登一次，重登成功后自动重发原请求。
 *
 * 边界（与用户确认过的方案 A 一致）：
 * - 只覆盖 [AUTO_DOMAINS] 里的直连源（再漫画 / KOMIIC / 哔咔），网页登录类图源不在范围；
 * - 凭据只存在本地 Keystore 加密的保险箱（[SourceCredential]），不上传、不进日志；
 * - 同一图源同一时刻只跑一次重登，失败后 60 秒内不再重试，避免被风控或反复弹登录；
 * - 没有保存凭据 = 行为与以前完全一致（提示用户手动登录）。
 */
object SourceReauth {

    private const val TAG = "SourceReauth"

    /** 失败冷却：同一个源重登失败后，这段时间内不再尝试（毫秒） */
    private const val FAIL_COOLDOWN_MS = 60_000L

    /**
     * 可自动重登的站点域名 → 图源 id。
     * 按「请求打到哪个站点」判定归属，避免要求脚本运行时把源 key 一路透传给宿主。
     */
    private val AUTO_DOMAINS = listOf(
        "zaimanhua.com" to "zaimanhua",
        "komiic.com" to "venera_komiic",
        "picacomic.com" to "venera_picacg"
    )

    /**
     * 脚本图源把登录票据存在自己的 SharedPreferences 里（键固定 `d_token`，值是 JSON 字符串字面量）。
     * 重登前抓旧值、重登后抓新值，用于把脚本请求里残留的旧票据换成新的。
     */
    private val SCRIPT_TOKEN_PREFS = mapOf(
        "venera_komiic" to "venera_src_Komiic",
        "venera_picacg" to "venera_src_picacg"
    )

    /** 读脚本图源当前保存的 token（已剥掉 JSON 引号）；没有则返回 null */
    fun scriptToken(context: Context, sourceId: String): String? {
        val prefName = SCRIPT_TOKEN_PREFS[sourceId] ?: return null
        val raw = runCatching {
            context.applicationContext.getSharedPreferences(prefName, Context.MODE_PRIVATE)
                .getString("d_token", null)
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val token = runCatching { org.json.JSONArray("[$raw]").optString(0) }.getOrNull()
        return token?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
    }

    /** 界面刷新信号：自动重登成功 / 失败后自增，图源管理页据此更新状态 */
    var revision by mutableIntStateOf(0)
        private set

    /** 最近一次自动重登的结论（供界面提示） */
    var lastMessage: String? = null
        private set

    /** 同一源的重登串行化 */
    private val locks = ConcurrentHashMap<String, Any>()

    /** 各源上次失败时间 */
    private val lastFailAt = ConcurrentHashMap<String, Long>()

    /** 重登进行中标志（防止登录请求自身再触发重登，形成递归） */
    private val inReauth = ThreadLocal.withInitial { false }

    fun isReauthRunning(): Boolean = inReauth.get() == true

    /** 请求 URL 归属哪个可重登图源；不是这 3 个站点返回 null */
    fun sourceIdFor(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull() ?: return null
        return AUTO_DOMAINS.firstOrNull { (domain, _) ->
            host == domain || host.endsWith(".$domain")
        }?.second
    }

    /** 该图源是否具备「自动重登」能力（有直连接口 + 已保存凭据） */
    fun available(context: Context, sourceId: String): Boolean =
        NativeLogin.providerFor(sourceId) != null && SourceCredential.has(context, sourceId)

    /**
     * 遇到 401 时调用：命中可重登源则重登一次。
     *
     * @return true 表示重登成功，调用方应重发原请求；false 表示不处理或重登失败
     */
    fun onUnauthorized(context: Context?, url: String?): Boolean {
        val ctx = context?.applicationContext ?: return false
        val sourceId = sourceIdFor(url) ?: return false
        return reauth(ctx, sourceId)
    }

    /**
     * 用本地保存的凭据重登某个图源（同步执行，可在脚本宿主 / 网络层直接调用）。
     *
     * @return 重登成功返回 true；无凭据、冷却中、正在重登或站点拒绝均返回 false
     */
    fun reauth(context: Context, sourceId: String): Boolean {
        if (inReauth.get() == true) return false
        val cred = SourceCredential.load(context, sourceId) ?: return false
        val lock = locks.getOrPut(sourceId) { Any() }
        synchronized(lock) {
            val failedAt = lastFailAt[sourceId] ?: 0L
            if (failedAt > 0L && System.currentTimeMillis() - failedAt < FAIL_COOLDOWN_MS) {
                Log.d(TAG, "skip $sourceId: cooldown")
                return false
            }
            inReauth.set(true)
            val outcome = runCatching {
                runBlocking { NativeLogin.login(context, sourceId, cred.first, cred.second) }
            }
            inReauth.set(false)
            val result = outcome.getOrNull()
            if (result != null && result.ok) {
                lastFailAt.remove(sourceId)
                lastMessage = "登录态已过期，已自动重登成功"
                Log.d(TAG, "reauth ok: $sourceId")
                revision++
                return true
            }
            val why = result?.message?.takeIf { it.isNotBlank() }
                ?: outcome.exceptionOrNull()?.message
                ?: "站点没有返回结果"
            lastFailAt[sourceId] = System.currentTimeMillis()
            lastMessage = "自动重登失败：$why"
            Log.w(TAG, "reauth fail: $sourceId -> $why")
            revision++
            return false
        }
    }

    /** 清掉失败冷却（用户手动登录成功后调用，让自动重登立刻重新可用） */
    fun resetCooldown(sourceId: String) {
        lastFailAt.remove(sourceId)
    }
}
