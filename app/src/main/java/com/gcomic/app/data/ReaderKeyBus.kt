package com.gcomic.app.data

/**
 * 音量键翻页的转发总线。
 *
 * Activity 层只能看到按键，阅读器只能看到页面，两者用这里对接：
 * 阅读器可见时把自己的翻页方法登记进来，Activity 收到音量键后交给它消费；
 * 没有阅读器登记（handler 为 null）时返回 false，音量键照常调整系统音量。
 */
object ReaderKeyBus {

    /** 由阅读器登记；参数 true 表示下一页，false 表示上一页 */
    var turnHandler: ((Boolean) -> Unit)? = null

    /**
     * 请求翻一页。
     *
     * @param forward true 为下一页，false 为上一页
     * @return true 表示已被阅读器消费，Activity 应吞掉这次按键；false 表示当前没有阅读器
     */
    fun requestTurn(forward: Boolean): Boolean {
        val handler = turnHandler ?: return false
        handler(forward)
        return true
    }
}
