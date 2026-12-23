package com.sahalikhon.yoink.feature

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * PIN + privacy toggles for beta.11 (app lock, private vault, floating button).
 * The PIN itself is never stored: only a salted SHA-256 hash in app-private
 * SharedPreferences. One PIN protects both the app lock and the vault, so the
 * user only has to remember one code.
 */
object PrivacyStore {
    private const val PREFS = "yoink_privacy"
    private const val KEY_SALT = "pin_salt"
    private const val KEY_HASH = "pin_hash"
    private const val KEY_LOCK = "app_lock_enabled"
    private const val KEY_FLOATING = "floating_enabled"
    private const val KEY_FAILS = "pin_fails"
    private const val KEY_LOCK_UNTIL = "pin_lock_until"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasPin(context: Context): Boolean = prefs(context).contains(KEY_HASH)

    fun setPin(context: Context, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs(context).edit()
            .putString(KEY_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_HASH, hash(salt, pin))
            .remove(KEY_FAILS).remove(KEY_LOCK_UNTIL)
            .apply()
    }

    /** Seconds left of brute-force lockout after repeated wrong PINs (0 = not locked). */
    fun pinLockSecondsLeft(context: Context): Long {
        val until = prefs(context).getLong(KEY_LOCK_UNTIL, 0L)
        val left = (until - System.currentTimeMillis() + 999) / 1000
        return if (left > 0) left else 0
    }

    fun checkPin(context: Context, pin: String): Boolean {
        val p = prefs(context)
        val saltB64 = p.getString(KEY_SALT, null) ?: return false
        val expected = p.getString(KEY_HASH, null) ?: return false
        val salt = runCatching { Base64.decode(saltB64, Base64.NO_WRAP) }.getOrNull() ?: return false
        if (pinLockSecondsLeft(context) > 0) return false
        val ok = MessageDigest.isEqual(
            hash(salt, pin).toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8)
        )
        val p2 = prefs(context)
        if (ok) {
            p2.edit().remove(KEY_FAILS).remove(KEY_LOCK_UNTIL).apply()
        } else {
            val fails = p2.getInt(KEY_FAILS, 0) + 1
            val edit = p2.edit().putInt(KEY_FAILS, fails)
            // 5 wrong tries -> 30s lock, doubling-ish after that (max 5 min),
            // so a 4-digit PIN cannot be brute-forced at the gate.
            if (fails >= 5) {
                val lockMs = minOf(30_000L shl minOf(fails - 5, 4), 300_000L)
                edit.putLong(KEY_LOCK_UNTIL, System.currentTimeMillis() + lockMs)
            }
            edit.apply()
        }
        return ok
    }

    fun clearPin(context: Context) {
        prefs(context).edit().remove(KEY_SALT).remove(KEY_HASH)
            .putBoolean(KEY_LOCK, false).apply()
    }

    fun appLockEnabled(context: Context): Boolean =
        hasPin(context) && prefs(context).getBoolean(KEY_LOCK, false)

    fun setAppLockEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_LOCK, enabled).apply()
    }

    fun floatingEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FLOATING, false)

    fun setFloatingEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FLOATING, enabled).apply()
    }

    private fun hash(salt: ByteArray, pin: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        digest.update(pin.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(digest.digest(), Base64.NO_WRAP)
    }
}
