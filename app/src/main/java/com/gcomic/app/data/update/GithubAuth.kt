package com.gcomic.app.data.update

import com.gcomic.app.BuildConfig
import okhttp3.Request

/**
 * GitHub API 认证。
 *
 * Token 只在构建期从 local.properties（或环境变量 GITHUB_TOKEN）读取，并以 **Base64** 形式
 * 注入 BuildConfig：常量会被内联进 dex 字符串常量池，直接放明文等于把 token 写进 APK，
 * 用 strings / dexdump 就能抠出来；编码后再解码，APK 里不会出现可读的 ghp_xxx。
 * local.properties 已被 .gitignore 排除，推送到公开仓库也不会带走 token。
 *
 * 未配置时自动降级为未认证请求：仍能正常检查更新，只是限额从 5000 次/小时降到 60 次/小时，日志提示一次。
 */
internal object GithubAuth {

    private const val TAG = "GithubAuth"

    /** 构建期注入的编码值；空串表示未配置 */
    private val injected: String = BuildConfig.GITHUB_TOKEN.trim()

    /** 运行时解码出的真实 token；只在内存里存在，不落盘、不打日志 */
    val token: String by lazy { decodeToken(injected) }

    val hasToken: Boolean
        get() = token.isNotEmpty()

    private var warned = false

    /** 配置了 token 才加 Authorization 头，避免发出 "Bearer " 这种非法头 */
    fun attach(builder: Request.Builder) {
        if (hasToken) {
            builder.header("Authorization", "Bearer $token")
        } else if (!warned) {
            warned = true
            android.util.Log.i(
                TAG,
                "未配置 GITHUB_TOKEN（local.properties），更新检查降级为未认证请求：限额 60 次/小时"
            )
        }
    }

    /** 仅用于「关于」页/日志排查：不输出 token 本身 */
    fun describe(): String = if (hasToken) "已配置 Token（认证请求）" else "未配置 Token（未认证请求）"
}

/**
 * 解码构建期注入的 token。
 *
 * 正常情况下注入的是 Base64；若拿到的是明文（有人手工改过 BuildConfig 或用了旧的构建缓存），
 * 解码会失败或解出不可打印内容，此时回退为原值，保证功能不受影响。
 */
internal fun decodeToken(injected: String): String {
    val value = injected.trim()
    if (value.isEmpty()) return ""
    val decoded = try {
        String(java.util.Base64.getDecoder().decode(value), Charsets.UTF_8)
    } catch (e: IllegalArgumentException) {
        return value
    }
    val printable = decoded.isNotEmpty() && decoded.all { it.code in 32..126 }
    return if (printable) decoded.trim() else value
}
