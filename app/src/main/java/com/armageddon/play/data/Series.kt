package com.armageddon.play.data

import android.content.Context
import org.json.JSONObject

/** Bir dizide ya da klasörde seçilen ses, altyazı, hız ve girişin yeri; sonraki bölümde de geçerli olur. */
class SeriesPrefs(c: Context, id: String = "") {
    data class S(val audio: String? = null, val text: String? = null, val speed: Float = 1f, val from: Long = -1, val to: Long = -1)
    private val sp = c.mine("series", id)
    fun get(k: String): S = runCatching { JSONObject(sp.getString(k, null) ?: return S()).run { S(text("a"), text("t"), optDouble("s", 1.0).toFloat(), optLong("f", -1), optLong("e", -1)) } }.getOrDefault(S())
    fun set(k: String, f: (S) -> S) { val s = f(get(k)); sp.edit().putString(k, JSONObject().putOpt("a", s.audio).putOpt("t", s.text).put("s", s.speed.toDouble()).put("f", s.from).put("e", s.to).toString()).apply(); if (sp.all.size > 400) sp.edit().remove(sp.all.keys.first { it != k }).apply() }
    fun export() = JSONObject().apply { sp.all.forEach { (k, v) -> put(k, v as? String) } }
    fun import(o: JSONObject) = sp.edit().apply { o.keys().forEach { k -> if (!sp.contains(k)) putString(k, o.optString(k)) } }.apply()
    companion object {
        /** Dizinin ya da klasörün adı; film ve canlı yayında boştur. */
        fun key(i: Item): String? = if (i.live || i.audio) null else Meta.parse(i.meta)?.let { (t, id, v) -> if (t == "movie" || v == id) null else "$t|$id" } ?: if (i.meta != null) null else if (i.url.startsWith("/") || i.url.startsWith("smb:")) "k:" + i.url.substringBeforeLast('/') else null
    }
}

/** Kullanıcının bir videoya seçtiği altyazı dosyası; video yeniden açılınca kendiliğinden gelir. */
class SubMemory(private val c: Context, id: String = "") {
    private val sp = c.mine("submem", id)
    private val dir get() = java.io.File(c.filesDir, "altyazi").apply { mkdirs() }
    fun get(key: String): Sub? = runCatching { JSONObject(sp.getString(key.removePrefix("tv:"), null) ?: return null).run { Sub(getString("n"), getString("p"), text("l")) }.takeIf { java.io.File(it.url).isFile } }.getOrNull()
    /** Dosyayı uygulamanın kendi yerine alır ve videoya bağlar. */
    fun put(key: String, s: Sub, data: ByteArray): Sub {
        val ext = extOf(s.name).takeIf { it in SUB_EXT } ?: "srt"
        val f = java.io.File(dir, "%08x_%08x.%s".format(key.hashCode(), s.name.hashCode(), ext)); f.writeBytes(data)
        val r = s.copy(url = f.path)
        sp.edit().putString(key.removePrefix("tv:"), JSONObject().put("n", s.name).put("p", f.path).putOpt("l", s.lang).toString()).apply()
        dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(200).forEach { it.delete() }
        return r
    }
    fun forget(key: String) = sp.edit().remove(key.removePrefix("tv:")).apply()
}
