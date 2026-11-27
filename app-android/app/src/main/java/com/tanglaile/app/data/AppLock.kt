package com.tanglaile.app.data

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

// 应用锁：4 位数字密码，只存加盐哈希（不存明文），指纹可选。
// 它是界面门禁，不是数据加密——数据本身仍由 Keystore 口令 + SQLCipher 保护，
// 所以界面上不许写「密码错数据就解不开」这种话。
object AppLock {
    private const val PREFS = "meta"
    private const val K_ENABLED = "lock_enabled"
    private const val K_SALT = "lock_salt"
    private const val K_HASH = "lock_hash"
    private const val K_BIO = "lock_biometric"
    private const val K_FAILS = "lock_fails"
    private const val K_UNTIL = "lock_until"
    private const val ITERATIONS = 120_000

    /** 前 5 次输错不罚，之后逐步等待 */
    const val FREE_TRIES = 5

    fun enabled(context: Context): Boolean =
        prefs(context).getBoolean(K_ENABLED, false)

    fun biometric(context: Context): Boolean =
        enabled(context) && prefs(context).getBoolean(K_BIO, false)

    fun setBiometric(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(K_BIO, on).apply()
    }

    fun setPin(context: Context, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs(context).edit()
            .putBoolean(K_ENABLED, true)
            .putString(K_SALT, b64(salt))
            .putString(K_HASH, b64(hash(pin, salt)))
            .putInt(K_FAILS, 0)
            .putLong(K_UNTIL, 0L)
            .apply()
    }

    fun disable(context: Context) {
        prefs(context).edit()
            .putBoolean(K_ENABLED, false)
            .putBoolean(K_BIO, false)
            .remove(K_SALT)
            .remove(K_HASH)
            .putInt(K_FAILS, 0)
            .putLong(K_UNTIL, 0L)
            .apply()
    }

    fun verify(context: Context, pin: String): Boolean {
        val p = prefs(context)
        val salt = p.getString(K_SALT, null)?.let { Base64.decode(it, Base64.NO_WRAP) } ?: return false
        val want = p.getString(K_HASH, null)?.let { Base64.decode(it, Base64.NO_WRAP) } ?: return false
        val ok = pin.length == 4 && MessageDigest.isEqual(hash(pin, salt), want)
        if (ok) p.edit().putInt(K_FAILS, 0).putLong(K_UNTIL, 0L).apply()
        return ok
    }

    /** 还要等多少毫秒才能再试；0 表示现在就能试 */
    fun waitLeftMillis(context: Context): Long =
        (prefs(context).getLong(K_UNTIL, 0L) - System.currentTimeMillis()).coerceAtLeast(0L)

    // 输错次数写进偏好，重启应用也不清零
    fun noteFail(context: Context) {
        val p = prefs(context)
        val fails = p.getInt(K_FAILS, 0) + 1
        p.edit()
            .putInt(K_FAILS, fails)
            .putLong(K_UNTIL, System.currentTimeMillis() + lockoutMillis(fails))
            .apply()
    }

    /** 第 n 次输错后要等多久：前 5 次不问，之后 30 秒起翻倍，封顶 4 分钟 */
    internal fun lockoutMillis(fails: Int): Long =
        if (fails < FREE_TRIES) 0L
        else 30_000L shl (fails - FREE_TRIES).coerceAtMost(3)

    private fun hash(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
}
