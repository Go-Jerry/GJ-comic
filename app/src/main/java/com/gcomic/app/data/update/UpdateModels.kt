package com.gcomic.app.data.update

/** GitHub Release 中的一个资产（取 apk 的 browser_download_url） */
data class UpdateAsset(
    val name: String,
    val url: String,
    val size: Long
)

/** 解析后的最新版本信息 */
data class UpdateInfo(
    /** release 原始 tag，例如 v2.5.8 */
    val tag: String,
    /** 归一化后的版本号，例如 2.5.8（用于对比与命名） */
    val versionName: String,
    /** release 正文（更新日志），可能为空 */
    val notes: String,
    /** release 名称 */
    val title: String,
    /** 发布 APK 资产，未上传 apk 时为 null */
    val asset: UpdateAsset?,
    /** 发布时间（ISO 字符串，可能为空） */
    val publishedAt: String
) {
    val hasApk: Boolean get() = asset != null && asset.url.isNotBlank()
}

/** 版本号工具：从 tag / versionName 里取数字段做逐段比较 */
object VersionNumbers {

    private val DIGITS = Regex("\\d+")

    /** "v2.5.8-beta1" -> [2, 5, 8, 1] */
    fun segments(raw: String): List<Int> =
        DIGITS.findAll(raw).mapNotNull { it.value.toIntOrNull() }.toList()

    /** "v2.5.8" -> "2.5.8"；无法解析时原样返回（去掉开头 v） */
    fun normalize(raw: String): String {
        val parts = segments(raw)
        if (parts.isEmpty()) return raw.trim().removePrefix("v").removePrefix("V")
        // 只取 tag 中主版本号连续段（遇到预发布后缀已在 segments 里，保留亦可）
        return parts.joinToString(".")
    }

    /** candidate 是否比 current 新 */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = segments(candidate)
        val b = segments(current)
        if (a.isEmpty()) return false
        val size = maxOf(a.size, b.size)
        for (i in 0 until size) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
