package com.gcomic.app.data

/** 章节：pages 中元素为本地绝对路径或 asset:// 开头的资源路径 */
data class Chapter(
    val title: String,
    val pages: List<String>
)

/** 漫画条目；[isText] 为 true 时表示正文为纯文本的电子书（epub 导入），阅读器按文本渲染 */
data class Comic(
    val id: String,
    val title: String,
    val author: String,
    val description: String,
    val coverPath: String?,
    val chapters: List<Chapter>,
    val isText: Boolean = false
)
