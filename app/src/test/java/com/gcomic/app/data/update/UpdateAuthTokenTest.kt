package com.gcomic.app.data.update

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 构建期注入值是 Base64 而非明文，运行时必须能正确还原；
 * 同时对「注入值本来就是明文」的旧构建保持兼容，不能因为解码失败就让更新功能挂掉。
 */
class UpdateAuthTokenTest {

    @Test
    fun decodesBase64InjectedValue() {
        val plain = "ghp_exampleToken1234567890"
        val encoded = java.util.Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8))
        assertEquals(plain, decodeToken(encoded))
    }

    @Test
    fun emptyValueMeansNotConfigured() {
        assertEquals("", decodeToken(""))
        assertEquals("", decodeToken("   "))
    }

    @Test
    fun plainTextFallsBackInsteadOfBreaking() {
        // ghp_ 里的下划线不在标准 Base64 字母表内，解码必然失败，应回退为原值
        val plain = "ghp_plainTextToken"
        assertEquals(plain, decodeToken(plain))
    }

    @Test
    fun surroundingWhitespaceIsIgnored() {
        val plain = "ghp_exampleToken1234567890"
        val encoded = java.util.Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8))
        assertEquals(plain, decodeToken("  $encoded  "))
    }
}
