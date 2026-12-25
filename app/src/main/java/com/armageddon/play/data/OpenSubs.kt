package com.armageddon.play.data

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

class NeedsKey : IOException("no api key")
class BadKey : IOException("bad api key")
class Quota : IOException("quota")
data class FoundSub(val file: Long, val name: String, val lang: String, val exact: Boolean, val downloads: Int, val machine: Boolean, val hearing: Boolean)

/** opensubtitles.com araması. Anahtarı kullanıcı kendi hesabından alır; uygulamada hazır anahtar yoktur. */
class OpenSubs(c: Context) {
    private val sp = c.getSharedPreferences("opensubs", Context.MODE_PRIVATE)
    val key get() = Secrets.open(sp.getString("k", "")!!); val user get() = sp.getString("u", "")!!
    val ready get() = !sp.getString("k", "").isNullOrEmpty()
    private var token = ""; private var host = HOST
    fun save(key: String, user: String, pass: String?) { sp.edit().putString("k", Secrets.seal(key.trim())).putString("u", user.trim()).apply { if (pass != null) putString("p", Secrets.seal(pass)) }.apply(); token = ""; host = HOST }

    private fun call(path: String, body: JSONObject? = null, auth: Boolean = false): JSONObject {
        val k = key.ifEmpty { throw NeedsKey() }
        val r = Request.Builder().url("https://$host/api/v1/$path").header("Api-Key", k).header("User-Agent", "ArmageddonPlay v" + com.armageddon.play.BuildConfig.VERSION_NAME).header("Accept", "application/json")
        if (auth && token.isNotEmpty()) r.header("Authorization", "Bearer $token")
        if (body != null) r.post(body.toString().toRequestBody("application/json".toMediaType()))
        Net.http.newCall(r.build()).execute().use { a ->
            val t = a.body!!.source().let { it.request(2L shl 20); it.buffer.readUtf8() }
            when (a.code) { 401, 403 -> throw BadKey(); 406, 429 -> throw Quota() }
            if (!a.isSuccessful) throw HttpError(a.code)
            return JSONObject(t)
        }
    }
    private fun login() {
        if (token.isNotEmpty() || user.isEmpty()) return
        val o = call("login", JSONObject().put("username", user).put("password", Secrets.open(sp.getString("p", "")!!)))
        token = o.optString("token"); o.text("base_url")?.takeIf { it.endsWith("opensubtitles.com") }?.let { host = it }
    }
    /** Anahtar ve hesap çalışıyor mu. */
    fun test() { token = ""; if (user.isNotEmpty()) login() else call("infos/formats") }

    fun search(query: String, langs: List<String>, imdb: String? = null, season: Int? = null, episode: Int? = null, hash: String? = null): List<FoundSub> {
        // Adres parametreleri alfabetik ve küçük harfli olmalı; değilse sunucu yönlendirir.
        val p = sortedMapOf<String, String>()
        p["languages"] = langs.sorted().joinToString(",")
        val tt = imdb?.let { Regex("tt0*(\\d+)").find(it)?.groupValues?.get(1) }
        if (tt != null) p[if (season != null) "parent_imdb_id" else "imdb_id"] = tt else p["query"] = query.trim().lowercase()
        season?.let { p["season_number"] = it.toString() }; episode?.let { p["episode_number"] = it.toString() }; hash?.let { p["moviehash"] = it }
        return parse(call("subtitles?" + p.entries.joinToString("&") { it.key + "=" + java.net.URLEncoder.encode(it.value, "UTF-8") }), langs)
    }
    fun download(s: FoundSub): ByteArray {
        login()
        val link = call("download", JSONObject().put("file_id", s.file), true).text("link") ?: throw Quota()
        return Net.bytes(link, 8L shl 20)
    }

    companion object {
        private const val HOST = "api.opensubtitles.com"
        fun parse(o: JSONObject, langs: List<String>): List<FoundSub> = o.optJSONArray("data").objects().mapNotNull { d ->
            val a = d.optJSONObject("attributes") ?: return@mapNotNull null; val f = a.optJSONArray("files").objects().firstOrNull() ?: return@mapNotNull null
            FoundSub(f.optLong("file_id").takeIf { it > 0 } ?: return@mapNotNull null, a.text("release") ?: f.text("file_name") ?: "?", a.optString("language"), a.optBoolean("moviehash_match"), a.optInt("download_count"), a.optBoolean("machine_translated") || a.optBoolean("ai_translated"), a.optBoolean("hearing_impaired"))
        }.sortedWith(compareBy<FoundSub> { langs.indexOf(it.lang).let { i -> if (i < 0) 9 else i } }.thenByDescending { it.exact }.thenBy { it.machine }.thenByDescending { it.downloads })

        /** Dosyayı tanıtan özet: boyu ile ilk ve son 64 KB'ının toplamı. */
        fun hash(f: File): String? = runCatching {
            val n = f.length(); if (n < 131072) return null
            RandomAccessFile(f, "r").use { r ->
                fun sum(at: Long): Long { val b = ByteArray(65536); r.seek(at); r.readFully(b); val l = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asLongBuffer(); var s = 0L; while (l.hasRemaining()) s += l.get(); return s }
                "%016x".format(n + sum(0) + sum(n - 65536))
            }
        }.getOrNull()
        /** "Film.Adi.2023.1080p.WEB" → "film adi 2023"; dizide sezon ve bölüm ayrılır. */
        class Guess(val name: String, val season: Int?, val episode: Int?)
        fun guess(title: String): Guess {
            val t = title.replace(Regex("[._]+"), " "); val e = Regex("(?i)\\bs(\\d{1,2}) ?e(\\d{1,3})\\b|\\b(\\d{1,2})x(\\d{1,3})\\b").find(t)
            val cut = listOfNotNull(e?.range?.first, Regex("(?i)\\b(2160p|1080p|720p|480p|4k|web|bluray|brrip|hdtv|x26[45]|hevc|dvdrip)\\b").find(t)?.range?.first).minOrNull() ?: t.length
            val g = e?.groupValues; return Guess(t.take(cut).trim(' ', '-', '•', '(', '[').ifEmpty { t }, (g?.get(1)?.ifEmpty { g[3] })?.toIntOrNull(), (g?.get(2)?.ifEmpty { g[4] })?.toIntOrNull())
        }
    }
}
