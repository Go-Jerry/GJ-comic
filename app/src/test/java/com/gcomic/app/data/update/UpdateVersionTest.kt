package com.gcomic.app.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 版本号解析与比较：更新模块判断「有没有新版本」的唯一依据，必须稳 */
class UpdateVersionTest {

    @Test
    fun normalizeStripsVPrefix() {
        assertEquals("2.5.8", VersionNumbers.normalize("v2.5.8"))
        assertEquals("2.5.8", VersionNumbers.normalize("V2.5.8"))
        assertEquals("2.5.8", VersionNumbers.normalize("2.5.8"))
        assertEquals("141", VersionNumbers.normalize("v141"))
    }

    @Test
    fun newerPatchIsDetected() {
        assertTrue(VersionNumbers.isNewer("2.5.8", "2.5.7"))
        assertFalse(VersionNumbers.isNewer("2.5.7", "2.5.7"))
        assertFalse(VersionNumbers.isNewer("2.5.6", "2.5.7"))
    }

    @Test
    fun segmentCompareHandlesMultiDigit() {
        // 字符串比较会把 2.10 判成小于 2.9，逐段数字比较不会
        assertTrue(VersionNumbers.isNewer("2.10.0", "2.9.9"))
        assertTrue(VersionNumbers.isNewer("v3.0", "2.99.99"))
        assertFalse(VersionNumbers.isNewer("2.9", "2.10"))
    }

    @Test
    fun differentLengthIsComparedAsZeroPadded() {
        assertFalse(VersionNumbers.isNewer("2.5", "2.5.0"))
        assertTrue(VersionNumbers.isNewer("2.5.1", "2.5"))
        assertFalse(VersionNumbers.isNewer("", "2.5.8"))
    }

    @Test
    fun updateInfoRequiresApkAsset() {
        val withoutAsset = UpdateInfo(
            tag = "v2.5.8",
            versionName = "2.5.8",
            notes = "修复若干问题",
            title = "GJ comic 2.5.8",
            asset = null,
            publishedAt = ""
        )
        assertFalse(withoutAsset.hasApk)

        val withAsset = withoutAsset.copy(
            asset = UpdateAsset(
                name = "GJ comic_v2.5.8_release.apk",
                url = "https://github.com/Go-Jerry/GJ-comic/releases/download/v2.5.8/app.apk",
                size = 13_219_276L
            )
        )
        assertTrue(withAsset.hasApk)
    }
}
