package com.gcomic.app.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * 用 FileProvider 把安装包交给系统安装器。
 *
 * Android 7.0 起不允许直接把 file:// 交给别的应用，必须走 content:// + 临时读权限；
 * Android 8.0 起还需要「安装未知应用」权限，未授权时先跳到本应用的授权页。
 */
object ApkInstaller {

    private const val MIME_APK = "application/vnd.android.package-archive"

    private fun authority(context: Context) = "${context.packageName}.fileprovider"

    /** 是否已允许安装未知来源应用（8.0 以下恒为 true） */
    fun canInstall(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    } catch (e: Exception) {
        true
    }

    /** 跳转到「安装未知应用」授权页 */
    fun openInstallPermission(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }.onFailure {
            // 个别 ROM 没有该页面，退到应用详情页
            val detail = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(detail) }
        }
    }

    /**
     * 调起系统安装器。
     * @return true 表示安装界面已成功打开
     */
    fun install(context: Context, apk: File): Boolean {
        if (!apk.exists() || apk.length() <= 0L) return false
        val uri = try {
            FileProvider.getUriForFile(context, authority(context), apk)
        } catch (e: Exception) {
            return false
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, MIME_APK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
