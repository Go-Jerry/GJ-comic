package com.gcomic.app.data.online

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 图源账号密码保险箱（供「token 过期自动重登」使用）。
 *
 * 只保存用户在图源登录页显式勾选「记住账号密码」的图源；密码先用 Android Keystore 里的
 * AES/GCM 密钥加密，落盘后 SharedPreferences 里只有密文（`iv + ciphertext` 的 Base64），
 * 密钥本身不出 TEE，App 卸载即失效。
 *
 * 边界：
 * - 只覆盖有 App 内账号密码直连接口的图源（见 [NativeLogin.providers]），网页登录类图源不保存；
 * - 解密失败（换机、恢复备份、密钥被系统重置）一律按「未保存」处理，绝不抛给调用方；
 * - 账号明文只在本地用于界面回显，密码永远不以可读形式落盘、不进日志、不进任何上报。
 */
object SourceCredential {

    private const val TAG = "SourceCredential"
    private const val PREF = "source_credential"
    private const val KEY_ITEMS = "items"
    private const val KEY_ALIAS = "gj_source_credential"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORM = "AES/GCM/NoPadding"
    private const val IV_LEN = 12
    private const val TAG_BITS = 128

    /** 账号密码之间的分隔符（\u0000 不会出现在正常输入里） */
    private const val SEP = '\u0000'

    private val lock = Any()

    /**
     * 保存某图源的账号密码（覆盖旧值）。
     * @return 写入成功返回 true；参数不合法或加密失败返回 false
     */
    fun save(context: Context, sourceId: String, account: String, password: String): Boolean {
        val acc = account.trim()
        if (sourceId.isBlank() || acc.isEmpty() || password.isEmpty()) return false
        val enc = runCatching { encrypt(acc + SEP + password) }.getOrElse { e ->
            Log.w(TAG, "encrypt fail: ${e.javaClass.simpleName} ${e.message}")
            return false
        }
        synchronized(lock) {
            val prefs = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            val all = items(prefs)
            all.put(
                sourceId,
                JSONObject()
                    .put("c", enc)
                    .put("a", acc)
                    .put("t", System.currentTimeMillis())
            )
            prefs.edit().putString(KEY_ITEMS, all.toString()).apply()
        }
        return true
    }

    /** 读取某图源已保存的账号密码；未保存或解密失败返回 null */
    fun load(context: Context, sourceId: String): Pair<String, String>? {
        val enc = synchronized(lock) {
            items(context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE))
                .optJSONObject(sourceId)?.optString("c").orEmpty()
        }
        if (enc.isBlank()) return null
        val plain = runCatching { decrypt(enc) }.getOrNull() ?: run {
            Log.w(TAG, "decrypt fail for $sourceId")
            return null
        }
        val at = plain.indexOf(SEP)
        if (at <= 0 || at >= plain.length - 1) return null
        val account = plain.substring(0, at)
        val password = plain.substring(at + 1)
        if (account.isBlank() || password.isBlank()) return null
        return account to password
    }

    fun has(context: Context, sourceId: String): Boolean = load(context, sourceId) != null

    /** 已保存的账号（仅供界面回显，不返回密码） */
    fun account(context: Context, sourceId: String): String? = synchronized(lock) {
        items(context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE))
            .optJSONObject(sourceId)?.optString("a")?.takeIf { it.isNotBlank() }
    }

    /** 保存时间（毫秒）；未保存返回 0 */
    fun savedAt(context: Context, sourceId: String): Long = synchronized(lock) {
        items(context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE))
            .optJSONObject(sourceId)?.optLong("t", 0L) ?: 0L
    }

    /** 清除某图源的账号密码（退出登录 / 用户取消勾选时调用） */
    fun clear(context: Context, sourceId: String) {
        synchronized(lock) {
            val prefs = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            val all = items(prefs)
            if (!all.has(sourceId)) return
            all.remove(sourceId)
            prefs.edit().putString(KEY_ITEMS, all.toString()).apply()
        }
    }

    private fun items(prefs: android.content.SharedPreferences): JSONObject = runCatching {
        JSONObject(prefs.getString(KEY_ITEMS, null) ?: "{}")
    }.getOrDefault(JSONObject())

    // ------------------------------------------------------------------ 加解密

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val out = ByteArray(iv.size + body.size)
        System.arraycopy(iv, 0, out, 0, iv.size)
        System.arraycopy(body, 0, out, iv.size, body.size)
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(token: String): String {
        val raw = Base64.decode(token, Base64.NO_WRAP)
        if (raw.size <= IV_LEN) throw IllegalArgumentException("密文长度不足")
        val iv = raw.copyOfRange(0, IV_LEN)
        val body = raw.copyOfRange(IV_LEN, raw.size)
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
        return String(cipher.doFinal(body), Charsets.UTF_8)
    }
}
