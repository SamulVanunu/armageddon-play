package com.armageddon.play.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Watched(val item: Item, val position: Long, val duration: Long, val at: Long) {
    val fraction get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val left get() = (duration - position).coerceAtLeast(0)
}

/** Bir kişinin yarım kalan videoları. */
class Watch(c: Context, id: String = "") {
    private val sp = c.mine("watch", id)
    private val seen = c.mine("seen", id)
    val version = MutableStateFlow(0)
    private fun parse(s: String) = runCatching { JSONObject(s).run { Watched(Item.of(getJSONObject("i")), getLong("p"), getLong("d"), getLong("t")) } }.getOrNull()
    fun get(key: String): Watched? = sp.getString(key, null)?.let(::parse)
    fun save(i: Item, position: Long, duration: Long, now: Long = System.currentTimeMillis()) {
        if (i.live || i.audio || duration < 60_000) return
        // Başı ve sonu yarım kalmış sayılmaz.
        if (position < 15_000 || position > duration * 95 / 100) {
            if (film(i.key) && position > duration * 95 / 100) seen.edit().putLong(i.key, now).apply()
            sp.edit().remove(i.key).apply(); version.value++; return
        }
        val e = sp.edit().putString(i.key, JSONObject().put("i", i.toJson()).put("p", position).put("d", duration).put("t", now).toString())
        if (sp.all.size > 80) all().drop(60).forEach { e.remove(it.item.key) }
        e.apply(); version.value++
    }
    fun put(w: Watched) { sp.edit().putString(w.item.key, JSONObject().put("i", w.item.toJson()).put("p", w.position).put("d", w.duration).put("t", w.at).toString()).apply(); version.value++ }
    fun allSeen(): Map<String, Long> = seen.all.mapNotNull { (k, v) -> (v as? Long)?.let { k.removePrefix("tv:") to it } }.toMap()
    fun setSeen(add: Map<String, Long>, drop: List<String>) { seen.edit().apply { add.forEach { (k, v) -> putLong(k, v) }; drop.forEach { remove(it) } }.apply(); version.value++ }
    fun all() = sp.all.values.mapNotNull { (it as? String)?.let(::parse) }.sortedByDescending { it.at }
    /** [film] true ise yalnız eklentilerden, false ise yalnız kendi videolarından, boşsa hepsi. */
    fun recent(n: Int, film: Boolean? = null) = all().filter { film == null || film(it.item.key) == film }.filter { val u = it.item.url; !u.startsWith("/") || java.io.File(u).isFile }.take(n)
    companion object { /** Eklentiden açılan film ya da bölüm. */ fun film(key: String) = key.removePrefix("tv:").startsWith("a:") }
    fun forget(key: String) { sp.edit().remove(key).apply(); version.value++ }
    /** Sonuna kadar izlenen film ya da bölüm; izlenme zamanı ya da 0. */
    fun seen(key: String) = seen.getLong(key, 0)
    fun clear(film: Boolean? = null) { if (film == null) sp.edit().clear().apply() else sp.edit().apply { all().forEach { if (film(it.item.key) == film) remove(it.item.key) } }.apply(); if (film != false) seen.edit().clear().apply(); version.value++ }
}

data class Playlist(val id: String, val name: String, val tracks: List<Long>)

class Playlists(c: Context) {
    private val sp = c.getSharedPreferences("playlists", Context.MODE_PRIVATE)
    val state = MutableStateFlow(load())
    private fun load() = JSONArray(sp.getString("l", "[]")).objects().map { Playlist(it.getString("id"), it.getString("n"), it.getJSONArray("t").let { a -> List(a.length()) { i -> a.getLong(i) } }) }
    private fun set(l: List<Playlist>) {
        state.value = l
        sp.edit().putString("l", JSONArray().apply { l.forEach { put(JSONObject().put("id", it.id).put("n", it.name).put("t", JSONArray(it.tracks))) } }.toString()).apply()
    }
    fun create(name: String, first: List<Long> = emptyList()) = set(state.value + Playlist(UUID.randomUUID().toString(), name, first))
    fun rename(id: String, name: String) = set(state.value.map { if (it.id == id) it.copy(name = name) else it })
    fun remove(id: String) = set(state.value.filter { it.id != id })
    fun add(id: String, t: List<Long>) = set(state.value.map { if (it.id == id) it.copy(tracks = (it.tracks + t).distinct()) else it })
    fun drop(id: String, t: Long) = set(state.value.map { if (it.id == id) it.copy(tracks = it.tracks - t) else it })
}

/** Bilgisayar parolaları ve eşleşme anahtarları cihazın anahtar kasasıyla şifrelenir. */
object Secrets {
    private const val A = "armageddon-play"
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(A, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(A, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes("GCM").setEncryptionPaddings("NoPadding").setKeySize(256).build())
        }.generateKey()
    }
    fun seal(s: String): String { if (s.isEmpty()) return ""; val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }; return Base64.encodeToString(c.iv + c.doFinal(s.toByteArray()), Base64.NO_WRAP) }
    fun open(s: String): String = if (s.isEmpty()) "" else runCatching { val b = Base64.decode(s, Base64.NO_WRAP); String(Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)) }.doFinal(b, 12, b.size - 12)) }.getOrDefault("")
}
