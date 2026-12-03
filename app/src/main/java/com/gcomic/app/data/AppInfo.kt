package com.gcomic.app.data

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat

/** 应用基础信息（名称 / 版本号 / 包名），供「我的」与「关于」页展示 */
object AppInfo {

    const val NAME = "GJ comic"

    fun version(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "1.0" }

    /** 数字版本号（versionCode），公告的版本区间过滤用 */
    fun versionCode(context: Context): Int = runCatching {
        PackageInfoCompat.getLongVersionCode(
            context.packageManager.getPackageInfo(context.packageName, 0)
        ).toInt()
    }.getOrDefault(0)

    fun packageName(context: Context): String = context.packageName
}
