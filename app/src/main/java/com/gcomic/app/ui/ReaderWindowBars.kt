package com.gcomic.app.ui

import android.app.Activity
import android.view.View
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.lang.ref.WeakReference

/**
 * v2.5.25：阅读页「窗口级沉浸状态栏」状态机。
 *
 * v2.5.24 的状态栏隐藏挂在 Compose 组合树里（ReaderImmersiveBars 只在 ReaderStage 真正渲染的那个分支内），
 * 真机上因此有两条必然可见的路径：
 * 1. 从详情页点「阅读」进来时，阅读页先进入加载分支（加载圈 / 章节为空 / 错误提示 / epub 分支），
 *    这些分支里根本没有 ReaderImmersiveBars，状态栏一直可见，直到章节加载完成、ReaderStage 组合出来才隐藏；
 * 2. 跨章时 pagesOwner 与当前章节不一致会切到加载分支，ReaderImmersiveBars 被卸载（onDispose 里 show），
 *    新章节加载完成后再重新挂上 hide —— 一 show 一 hide 就是用户看到的闪现。
 *
 * 本类把状态栏可见性彻底移出 Compose 组合树，改为 Activity 层窗口级状态：
 * - 进入阅读路由之前（详情页点「阅读」的回调里）就调用 [enterImmersive]，窗口先进入全屏；
 * - 阅读期间任何窗口重新获得焦点、重新布局、触摸结束都补一次隐藏（[reinforce]）；
 * - 只有真正退出阅读路由（[exitImmersive]）才恢复状态栏；
 * - 跨章、换章、加载中、出错都不会有任何 show 路径，因此不存在「先可见后补 hide」的窗口期。
 */
object ReaderWindowBars {

    private var activityRef: WeakReference<Activity>? = null

    /** 已挂上「重新布局就补一次隐藏」的 decorView，避免重复注册 */
    private var hookedDecor: View? = null
    private var layoutHook: View.OnLayoutChangeListener? = null
    private var focusHook: View.OnAttachStateChangeListener? = null

    /** 当前是否处于阅读沉浸态。只由 [enterImmersive] / [exitImmersive] 改写。 */
    @Volatile
    var immersive: Boolean = false
        private set

    /** MainActivity onCreate 里绑定宿主 Activity（setContent 之前） */
    fun bind(activity: Activity) {
        if (activityRef?.get() === activity) return
        releaseHooks()
        activityRef = WeakReference(activity)
        // 进程重建（Activity 被系统回收后重建）时 immersive 复位，新窗口按普通态显示
        immersive = false
    }

    /** 进入阅读沉浸态：幂等，可重复调用；越早调用（导航前）越没有可见窗口期 */
    fun enterImmersive() {
        immersive = true
        val a = activityRef?.get()
        a?.let { hide(it) }
    }

    /** 退出阅读沉浸态：只有这里会恢复状态栏 */
    fun exitImmersive() {
        if (!immersive) return
        immersive = false
        activityRef?.get()?.let { restore(it) }
    }

    /** 窗口焦点变化 / 重新布局 / 触摸结束时补一次隐藏（系统会在这几个时机把系统栏重新显示出来） */
    fun reinforce() {
        if (!immersive) return
        activityRef?.get()?.let { hide(it) }
    }

    private fun hide(activity: Activity) {
        val window = activity.window ?: return
        val decor = window.decorView ?: return
        val controller = WindowCompat.getInsetsController(window, decor)
        // 侧滑可临时露出，松手自动收回；普通触摸不会把状态栏拉出来
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.statusBars())
        if (hookedDecor !== decor) attachHooks(decor)
    }

    private fun restore(activity: Activity) {
        val window = activity.window ?: return
        val decor = window.decorView ?: return
        releaseHooks()
        val controller = WindowCompat.getInsetsController(window, decor)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        controller.show(WindowInsetsCompat.Type.statusBars())
    }

    private fun attachHooks(decor: View) {
        releaseHooks()
        val layout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            // 每次窗口重新布局（亮度/常亮改窗口属性、折叠展开、旋转、跨章重建页面）都补一次隐藏
            reinforce()
        }
        val attach = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = reinforce()
            override fun onViewDetachedFromWindow(v: View) = Unit
        }
        decor.addOnLayoutChangeListener(layout)
        decor.addOnAttachStateChangeListener(attach)
        hookedDecor = decor
        layoutHook = layout
        focusHook = attach
    }

    private fun releaseHooks() {
        hookedDecor?.let { decor ->
            layoutHook?.let { decor.removeOnLayoutChangeListener(it) }
            focusHook?.let { decor.removeOnAttachStateChangeListener(it) }
        }
        hookedDecor = null
        layoutHook = null
        focusHook = null
    }
}
