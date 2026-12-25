package com.armageddon.play.plug

import android.content.Context
import android.util.Base64
import android.util.Log
import com.armageddon.play.data.*
import com.dokar.quickjs.binding.asyncFunction
import com.dokar.quickjs.binding.define
import com.dokar.quickjs.binding.function
import com.dokar.quickjs.quickJs
import kotlinx.coroutines.*
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Nuvio eklentilerini çalıştırır: her biri getStreams(tmdbId, tür, sezon, bölüm) veren bir JavaScript dosyasıdır.
 * Betik QuickJS içinde kapalı çalışır; dosyalara ve ayarlara ulaşamaz, yalnız ağdan sayfa isteyebilir.
 * Betiğin beklediği arayüz NuvioTV projesinden (GPL-3.0) uyarlandı.
 */
class Nuvio(private val c: Context) {
    private val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 ArmageddonPlay/" + com.armageddon.play.BuildConfig.VERSION_NAME
    private val http by lazy { Net.http.newBuilder().callTimeout(40, TimeUnit.SECONDS).build() }
    private fun asset(n: String) = c.assets.open("nuvio/$n").use { String(it.readBytes()) }
    private val polyfill by lazy { asset("polyfill.js") }
    private val crypto by lazy { asset("crypto-js.js") }
    private val start by lazy { asset("call.js") }

    suspend fun streams(plug: Plug, code: String, tmdb: String, movie: Boolean, season: Int?, episode: Int?): Streams = withContext(Dispatchers.IO) {
        val json = withTimeout(60_000) { run(plug.id, code, JSONObject().put("tmdbId", tmdb).put("mediaType", if (movie) "movie" else "tv").put("season", season ?: JSONObject.NULL).put("episode", episode ?: JSONObject.NULL).toString()) }
        parse(json, plug.name)
    }

    private suspend fun run(id: String, code: String, args: String): String {
        val calls = ConcurrentHashMap.newKeySet<Call>()
        val waits = ConcurrentHashMap.newKeySet<Long>()
        val nodes = ConcurrentHashMap<String, Element>(); var next = 0L
        fun put(e: Element) = "e${next++}".also { nodes[it] = e }
        fun list(l: List<Element>) = JSONArray(l.map { put(it) }).toString()
        fun css(s: String) = s.replace(Regex(""":contains\(["']([^"']+)["']\)"""), ":contains($1)")
        var result = "[]"; var done = false
        val end = currentCoroutineContext()[Job]?.invokeOnCompletion { calls.forEach { it.cancel() } }
        try {
            quickJs(Dispatchers.IO) {
                memoryLimit = 128L shl 20
                define("console") { listOf("log", "error", "warn", "info", "debug").forEach { k -> function(k) { a -> Log.d("ArmageddonPlay", "nuvio $id: " + a.joinToString(" ").take(500)); null } } }
                function("__user_agent") { ua }
                function("__native_fetch") { a -> fetch(a[0].toString(), a[1].toString(), a[2].toString(), a[3].toString(), a[4].toString(), a.getOrNull(5) != false, calls) }
                function("__parse_url") { a -> url(a.getOrNull(0).toString()) }
                asyncFunction("__sleep") { a -> val t = (a[0] as Number).toLong(); var left = (a[1] as Number).toLong().coerceAtMost(20_000); waits += t; while (left > 0 && !done && t in waits) { delay(minOf(left, 50)); left -= 50 }; waits -= t; null }
                function("__cancel_sleep") { a -> waits -= (a[0] as Number).toLong(); null }
                function("__cheerio_load") { a -> put(Jsoup.parse(a.getOrNull(0)?.toString().orEmpty())) }
                function("__cheerio_select") { a -> runCatching { list(nodes[a[0].toString()]!!.select(css(a[1].toString()))) }.getOrDefault("[]") }
                function("__cheerio_find") { a -> runCatching { list(nodes[a[1].toString()]!!.select(css(a[2].toString()))) }.getOrDefault("[]") }
                function("__cheerio_text") { a -> a[1].toString().split(',').mapNotNull { nodes[it]?.text() }.joinToString(" ") }
                function("__cheerio_html") { a -> (nodes[a[1].toString()] ?: nodes[a[0].toString()])?.html().orEmpty() }
                function("__cheerio_inner_html") { a -> nodes[a[1].toString()]?.html().orEmpty() }
                function("__cheerio_attr") { a -> nodes[a[1].toString()]?.attr(a[2].toString())?.ifEmpty { null } ?: "__UNDEFINED__" }
                function("__cheerio_next") { a -> nodes[a[1].toString()]?.nextElementSibling()?.let { put(it) } ?: "__NONE__" }
                function("__cheerio_prev") { a -> nodes[a[1].toString()]?.previousElementSibling()?.let { put(it) } ?: "__NONE__" }
                function("__capture_result") { a -> result = a.getOrNull(0)?.toString() ?: "[]"; done = true; null }
                function("__get_scraper_id") { id }
                function("__get_scraper_settings") { "{}" }
                function("__get_tmdb_api_key") { "" }
                function("__get_call_args") { args }
                evaluate<Any?>(polyfill, "polyfill.js")
                evaluate<Any?>(crypto, "crypto-js.js")
                evaluate<Any?>("var module = { exports: {} };\nvar exports = module.exports;\n(function() {\n$code\n})();", "plugin.js")
                evaluate<Any?>(start, "call.js")
            }
        } finally { end?.dispose(); calls.forEach { it.cancel() }; nodes.clear() }
        return result
    }

    private fun fetch(url: String, method: String, headers: String, kind: String, body: String, follow: Boolean, calls: MutableSet<Call>): String = try {
        val h = runCatching { JSONObject(headers) }.getOrDefault(JSONObject())
        val b = Request.Builder().url(url)
        // Sıkıştırmayı OkHttp kendisi açsın diye bu başlık geçirilmez.
        h.keys().forEach { k -> if (!k.equals("Accept-Encoding", true) && !h.isNull(k)) runCatching { b.header(k, h.get(k).toString()) } }
        if (h.keys().asSequence().none { it.equals("User-Agent", true) }) b.header("User-Agent", ua)
        val type = h.keys().asSequence().firstOrNull { it.equals("Content-Type", true) }?.let { h.optString(it) }
        val data = when (kind) { "base64" -> Base64.decode(body, Base64.DEFAULT); "text" -> body.toByteArray(); else -> ByteArray(0) }
        val m = method.uppercase()
        when (m) { "GET", "HEAD" -> b.method(m, null); else -> b.method(m, if (m == "DELETE" && data.isEmpty()) null else data.toRequestBody((type ?: if (m == "POST") "application/x-www-form-urlencoded" else "application/json").toMediaTypeOrNull())) }
        val call = (if (follow) http else http.newBuilder().followRedirects(false).followSslRedirects(false).build()).newCall(b.build())
        calls += call
        try {
            call.execute().use { r ->
                val s = r.body!!.source(); s.request(4L shl 20); val bytes = s.buffer.readByteArray(minOf(s.buffer.size, 4L shl 20))
                JSONObject().put("ok", r.isSuccessful).put("status", r.code).put("statusText", r.message).put("url", r.request.url.toString())
                    .put("body", String(bytes, r.body!!.contentType()?.charset() ?: Charsets.UTF_8)).put("bodyBase64", Base64.encodeToString(bytes, Base64.NO_WRAP))
                    .put("headers", JSONObject().apply { r.headers.toMultimap().forEach { (k, v) -> put(k.lowercase(), v.joinToString(",")) } }).toString()
            }
        } finally { calls -= call }
    } catch (e: Exception) { JSONObject().put("ok", false).put("status", 0).put("statusText", e.message ?: "fetch").put("url", url).put("body", "").put("bodyBase64", "").put("headers", JSONObject()).toString() }

    private fun url(u: String): String {
        val x = runCatching { java.net.URL(u) }.getOrNull()
        return JSONObject().put("protocol", x?.let { it.protocol + ":" }.orEmpty()).put("host", x?.let { if (it.port > 0) "${it.host}:${it.port}" else it.host }.orEmpty()).put("hostname", x?.host.orEmpty()).put("port", x?.port?.takeIf { it > 0 }?.toString().orEmpty())
            .put("pathname", x?.path?.ifEmpty { null } ?: "/").put("search", x?.query?.let { "?$it" }.orEmpty()).put("hash", x?.ref?.let { "#$it" }.orEmpty()).toString()
    }

    companion object {
        fun parse(json: String, plug: String): Streams {
            var torrents = 0
            val l = runCatching { JSONArray(json) }.getOrNull().objects().mapNotNull { o ->
                fun t(k: String) = o.text(k)?.takeIf { "[object" !in it }
                if (t("infoHash") != null || t("url").orEmpty().startsWith("magnet:")) { torrents++; return@mapNotNull null }
                val u = (o.optJSONObject("url")?.text("url") ?: t("url"))?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return@mapNotNull null
                val h = o.optJSONObject("headers") ?: o.optJSONObject("behaviorHints")?.optJSONObject("proxyHeaders")?.optJSONObject("request")
                val head = h?.keys()?.asSequence()?.associateWith { h.optString(it) }.orEmpty()
                stream(plug, listOfNotNull(t("name") ?: t("title") ?: plug, t("quality")?.takeIf { it !in t("name").orEmpty() }).joinToString(" • "), listOfNotNull(t("title")?.takeIf { it != t("name") }, t("size"), t("language")).joinToString(" • "), u, head,
                    o.optJSONArray("subtitles").objects().mapNotNull { s -> s.text("url")?.let { Sub(s.text("language") ?: s.text("lang") ?: plug, it, s.text("lang") ?: s.text("language")) } })
            }
            return Streams(l, torrents)
        }
    }
}

/** Tarayıcı kimliği ve gönderen sayfa oynatıcıya doğrudan verilir; kalan başlıklar yerel sunucudan eklenir. */
fun stream(addon: String, name: String, text: String, url: String, head: Map<String, String>, subs: List<Sub>): Stream {
    fun of(n: String) = head.entries.firstOrNull { it.key.equals(n, true) }?.value?.ifEmpty { null }
    val rest = head.filter { (k, v) -> v.isNotEmpty() && listOf("User-Agent", "Referer", "Range", "Host", "Accept-Encoding", "Connection").none { it.equals(k, true) } }
    return Stream(addon, name, text, url, of("User-Agent"), of("Referer"), subs, false, rest)
}
