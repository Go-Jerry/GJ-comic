package com.gcomic.app.data.update

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gcomic.app.data.AppInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/** 更新流程的 UI 状态（由全局宿主 AppUpdateHost 渲染聊天框/进度条） */
sealed interface UpdateState {

    /** 空闲：什么都没发生 */
    data object Idle : UpdateState

    /** 正在请求 GitHub */
    data object Checking : UpdateState

    /** 发现新版本 */
    data class Available(val info: UpdateInfo, val manual: Boolean) : UpdateState

    /** 下载中（downloaded/total 以字节计，total<=0 表示未知） */
    data class Downloading(
        val info: UpdateInfo,
        val downloaded: Long,
        val total: Long
    ) : UpdateState {
        val percent: Int
            get() = if (total > 0L) ((downloaded * 100) / total).toInt().coerceIn(0, 100) else -1
    }

    /** 下载完成，等待调起安装 */
    data class Ready(val info: UpdateInfo, val file: File) : UpdateState

    /** 出错（manual=true 时弹提示，自动检查静默失败） */
    data class Failed(val message: String, val manual: Boolean) : UpdateState
}

/**
 * 更新中心：手动检查、启动静默检查、下载、安装的单一状态机。
 *
 * 状态放在 object 上而不是各页面里，好处是「关于」页点检查、下载进度、安装提示
 * 都共用一份状态，切换页面不会丢失进度；全局宿主只负责把它画出来。
 */
object AppUpdater {

    /** 全局 UI 状态 */
    var state by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var checkJob: Job? = null
    private var downloadJob: Job? = null
    private var attached = false

    // ---------------------------------------------------------------- 生命周期

    /**
     * 应用启动时调用一次：
     * 1) 读取更新偏好；
     * 2) 对比「上次运行的版本」与当前版本，判断是不是刚装完新包，装完则提示并清理旧安装包。
     */
    fun attach(context: Context) {
        val app = context.applicationContext
        UpdatePrefs.ensureLoaded(app)
        if (attached) return
        attached = true
        detectInstalled(app)
    }

    /** 安装完成后首次启动：版本号变了就提示一下，并清掉下载残留 */
    private fun detectInstalled(context: Context) {
        val current = AppInfo.version(context)
        val last = UpdatePrefs.lastSeenVersion(context)
        if (last.isNotBlank() && last != current) {
            ApkDownloader.clearAll(context)
            UpdatePrefs.clearIgnore(context)
            toast(context, "已更新到新版本 v$current")
        }
        UpdatePrefs.setLastSeenVersion(context, current)
    }

    // ---------------------------------------------------------------- 检查更新

    /** 手动检查：无论间隔、无论忽略，都会真的去请求一次 */
    fun checkManually(context: Context) {
        if (state is UpdateState.Checking) return
        if (state is UpdateState.Downloading) {
            toast(context, "正在下载更新，请稍候")
            return
        }
        startCheck(context.applicationContext, manual = true)
    }

    /**
     * 启动时静默检查：
     * - 频率为「不检查」/ 距上次检查不足所选间隔（每天 24 小时、每周 7 天）时跳过，
     *   避免有些用户一天开关几十次就触发 GitHub 限流；
     * - 用户对同一版本点过「稍后再说」且在 24 小时内，不重复弹窗。
     */
    fun autoCheckOnLaunch(context: Context) {
        val app = context.applicationContext
        attach(app)
        UpdatePrefs.ensureLoaded(app)
        val interval = UpdatePrefs.autoCheckInterval
        if (!interval.enabled) return
        if (state !is UpdateState.Idle) return
        val now = System.currentTimeMillis()
        if (now - UpdatePrefs.lastCheckAt(app) < interval.intervalMs) return
        startCheck(app, manual = false)
    }

    private fun startCheck(context: Context, manual: Boolean) {
        checkJob?.cancel()
        state = UpdateState.Checking
        checkJob = scope.launch {
            try {
                // manual=true（用户点检查）时强制绕过 30 分钟本地缓存，其余走缓存省限额
                val info = GithubReleases.fetchLatest(context, forceRefresh = manual)
                UpdatePrefs.markChecked(context)
                val current = AppInfo.version(context)
                if (!VersionNumbers.isNewer(info.versionName, current)) {
                    state = UpdateState.Idle
                    if (manual) toast(context, "当前已是最新版本 v$current")
                    return@launch
                }
                if (!manual && UpdatePrefs.isIgnored(context, info.versionName)) {
                    state = UpdateState.Idle
                    return@launch
                }
                state = UpdateState.Available(info, manual)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.message ?: "检查更新失败，请稍后重试"
                state = if (manual) UpdateState.Failed(message, manual = true) else UpdateState.Idle
            }
        }
    }

    // ---------------------------------------------------------------- 下载

    /** 从「发现新版本」开始下载（自动续传未完成的 .part） */
    fun startDownload(context: Context) {
        val available = state as? UpdateState.Available ?: return
        val app = context.applicationContext
        val info = available.info
        if (!info.hasApk) {
            state = UpdateState.Failed("该版本未提供 APK 下载地址", manual = true)
            return
        }
        downloadJob?.cancel()
        val known = ApkDownloader.downloadedBytes(app, info)
        state = UpdateState.Downloading(info, known, info.asset?.size ?: 0L)

        downloadJob = scope.launch {
            try {
                val file = ApkDownloader.download(app, info) { downloaded, total ->
                    val current = state
                    if (current is UpdateState.Downloading && current.info.versionName == info.versionName) {
                        state = current.copy(downloaded = downloaded, total = total)
                    }
                }
                state = UpdateState.Ready(info, file)
                // 已授权则直接拉起安装器；未授权时把对话框留在 Ready，由用户点「去授权」
                if (ApkInstaller.canInstall(app)) {
                    install(context)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = UpdateState.Failed(e.message ?: "下载失败，请重试", manual = true)
            }
        }
    }

    /** 取消下载：保留 .part 文件，下次继续 */
    fun cancelDownload(context: Context) {
        downloadJob?.cancel()
        downloadJob = null
        state = UpdateState.Idle
        toast(context, "已暂停下载，下次会从断点继续")
    }

    // ---------------------------------------------------------------- 安装

    /** 调起系统安装器（未授予「安装未知应用」时先跳授权页） */
    fun install(context: Context) {
        val ready = state as? UpdateState.Ready ?: return
        val app = context.applicationContext
        if (!ApkInstaller.canInstall(app)) {
            ApkInstaller.openInstallPermission(app)
            toast(app, "请允许「${AppInfo.NAME}」安装未知来源应用后返回重试")
            return
        }
        val ok = ApkInstaller.install(app, ready.file)
        if (ok) {
            state = UpdateState.Idle
        } else {
            state = UpdateState.Failed("无法调起系统安装器，请检查安装包是否完整", manual = true)
        }
    }

    /** 用户点了「稍后再说」 */
    fun postpone(context: Context, info: UpdateInfo?) {
        val app = context.applicationContext
        if (info != null) UpdatePrefs.ignoreVersion(app, info.versionName)
        state = UpdateState.Idle
    }

    /** 关闭当前提示（下载中不关闭，避免用户以为下载被中断） */
    fun dismiss() {
        if (state is UpdateState.Downloading || state is UpdateState.Checking) return
        state = UpdateState.Idle
    }

    private fun toast(context: Context, message: String) {
        runCatching {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
}
