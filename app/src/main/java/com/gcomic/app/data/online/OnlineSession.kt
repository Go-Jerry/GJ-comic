package com.gcomic.app.data.online

/**
 * 详情页 → 阅读器之间的章节列表内存缓存。
 * 阅读器需要整份章节列表才能做跨章衔接，这里复用详情页已经取到的数据，避免重复请求。
 * 缓存失效（例如从历史记录直接进入阅读器）时，阅读器会自动重新拉取详情与章节。
 */
object OnlineSession {

    private var key: String = ""
    private var comicRef: OnlineComic? = null
    private var groupName: String = ""
    private var chapterList: List<OnlineChapter> = emptyList()

    fun put(
        sourceId: String,
        pathWord: String,
        comic: OnlineComic,
        groupName: String,
        chapters: List<OnlineChapter>
    ) {
        key = keyOf(sourceId, pathWord)
        comicRef = comic
        this.groupName = groupName
        chapterList = chapters
    }

    fun comic(sourceId: String, pathWord: String): OnlineComic? =
        comicRef.takeIf { key == keyOf(sourceId, pathWord) }

    fun chapters(sourceId: String, pathWord: String, groupName: String): List<OnlineChapter>? {
        if (key != keyOf(sourceId, pathWord)) return null
        if (chapterList.isEmpty()) return null
        if (groupName.isNotBlank() && this.groupName.isNotBlank() && groupName != this.groupName) return null
        return chapterList
    }

    private fun keyOf(sourceId: String, pathWord: String) = "$sourceId:$pathWord"
}
