package com.gcomic.app.data

import android.content.Context

/**
 * 「清空阅读记录」的统一入口。
 *
 * 一本书的阅读记录由两部分组成，清空时一起处理，避免只清一半：
 * 1. `ReadingProgress`：阅读进度（章节 + 页码）与已读章节标记（详情页章节置灰的依据）；
 * 2. `History`：阅读历史条目（历史页里的那条记录）。
 *
 * 只清记录，不删除漫画文件、不影响收藏 / 分组 / 下载。
 */
object ReadingRecords {

    /**
     * 清空指定书籍的阅读记录。
     * @param keys 书籍 key（本地为 comic.id，在线为 "sourceId:pathWord"）
     * @return 真正清掉过记录的书本数（本来就没有记录的不会计入）
     */
    fun clearAll(context: Context, keys: Collection<String>): Int {
        val targets = keys.filter { it.isNotEmpty() }.distinct()
        if (targets.isEmpty()) return 0
        val historyKeys = History.items.map { it.key }.toSet()
        val cleared = targets.count { ReadingProgress.has(context, it) || it in historyKeys }
        ReadingProgress.removeAll(context, targets)
        History.remove(targets)
        return cleared
    }
}
