package com.armageddon.play.data

import android.content.SharedPreferences
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Bölümlere (T = Boolean) ve kişilere (T = String) konan 4 haneli şifre. Şifrenin kendisi değil, özeti saklanır. */
class Locks<T : Any>(private val sp: SharedPreferences, private val k: (T) -> String, of: (String) -> T?) {
    val state = MutableStateFlow(sp.all.keys.mapNotNull(of).toSet())
    /** Şu an açık olan kilitler; bellekte durur, uygulama kapanınca silinir. */
    val open = MutableStateFlow(emptySet<T>())

    private fun digest(pin: String, salt: String) = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(PBEKeySpec(pin.toCharArray(), salt.toByteArray(), 20_000, 160)).encoded.joinToString("") { "%02x".format(it) }
    fun has(x: T) = x in state.value
    fun shut(x: T) = has(x) && x !in open.value
    fun set(x: T, pin: String) { val s = ByteArray(12).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }; sp.edit().putString(k(x), s + ":" + digest(pin, s)).remove("bad").apply(); state.value += x; open.value += x; touch() }
    fun clear(x: T) { sp.edit().remove(k(x)).apply(); state.value -= x; open.value -= x }
    /** Arka arkaya yanlış denemede bekleme uzar. Kalan süre, milisaniye. */
    fun wait(): Long = (sp.getLong("until", 0) - System.currentTimeMillis()).coerceIn(0, 3_600_000)
    fun check(x: T, pin: String): Boolean {
        if (wait() > 0) return false
        val (s, h) = (sp.getString(k(x), null) ?: return true).split(':')
        if (MessageDigest.isEqual(digest(pin, s).toByteArray(), h.toByteArray())) { sp.edit().remove("bad").remove("until").apply(); unlock(x); return true }
        val bad = sp.getInt("bad", 0) + 1
        sp.edit().putInt("bad", bad).apply { if (bad >= 5) putLong("until", System.currentTimeMillis() + 30_000L * (1 shl (bad - 5).coerceAtMost(6))) }.commit()
        return false
    }
    fun unlock(x: T) { open.value += x; touch() }
    fun shutAll() { if (open.value.isNotEmpty()) open.value = emptySet() }
    /** Eşleşmiş cihaza giden özet; şifre bu cihazda da aynı olur. */
    fun raw(x: T): String = sp.getString(k(x), null).orEmpty()
    fun setRaw(x: T, v: String) { if (v == raw(x) || (v.isNotEmpty() && !v.matches(Regex("[0-9a-f]{8,64}:[0-9a-f]{40}")))) return; if (v.isEmpty()) clear(x) else { sp.edit().putString(k(x), v).apply(); state.value += x } }
    companion object {
        @Volatile private var touched = SystemClock.elapsedRealtime()
        fun touch() { touched = SystemClock.elapsedRealtime() }
        val idle get() = SystemClock.elapsedRealtime() - touched
    }
}
