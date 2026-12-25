package com.armageddon.play.data

import android.content.Context
import android.util.Xml
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.zip.GZIPInputStream

class NotAList : IOException("not m3u")

data class LiveList(val id: String, val name: String, val url: String, val epg: String, val updated: Long, val count: Int)
class M3u(val items: List<Item>, val epg: String)
data class Programme(val title: String, val start: Long, val stop: Long, val text: String)

/** Kullanıcının kendi listesini okur. Uygulama hiçbir liste ya da kanal içermez. */
object M3uParser {
    private val attr = Regex("""([A-Za-z0-9_-]+)\s*=\s*"([^"]*)"""")
    private val vod = setOf("mp4", "mkv", "avi", "mov", "m4v", "webm", "mpg", "wmv", "flv")

    fun decode(b: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString()
    } catch (e: java.nio.charset.CharacterCodingException) { String(b, Charset.forName("windows-1254")) }

    fun parse(text: String): M3u {
        val out = ArrayList<Item>(); var epg = ""
        var name: String? = null; var logo: String? = null; var group = ""; var id: String? = null; var ua: String? = null; var ref: String? = null
        fun reset() { name = null; logo = null; group = ""; id = null; ua = null; ref = null }
        text.removePrefix("\uFEFF").lineSequence().forEach { raw ->
            val l = raw.trim()
            when {
                l.isEmpty() -> {}
                l.startsWith("#EXTM3U", true) -> attr.findAll(l).forEach { if (it.groupValues[1].lowercase() in listOf("url-tvg", "x-tvg-url", "tvg-url")) epg = it.groupValues[2].split(',').first().trim() }
                l.startsWith("#EXTINF", true) -> {
                    reset()
                    var end = 0
                    attr.findAll(l).forEach { m ->
                        end = m.range.last + 1; val v = m.groupValues[2].trim()
                        when (m.groupValues[1].lowercase()) {
                            "tvg-id" -> id = v.ifEmpty { null }
                            "tvg-logo" -> logo = v.takeIf { it.startsWith("http") }
                            "group-title" -> group = v
                            "user-agent", "http-user-agent" -> ua = v.ifEmpty { null }
                        }
                    }
                    name = l.substring(end).substringAfter(',', "").trim().ifEmpty { attr.findAll(l).firstOrNull { it.groupValues[1].equals("tvg-name", true) }?.groupValues?.get(2) }
                }
                l.startsWith("#EXTGRP:", true) -> if (group.isEmpty()) group = l.substringAfter(':').trim()
                l.startsWith("#EXTVLCOPT:", true) -> {
                    val (k, v) = l.substringAfter(':').split('=', limit = 2).let { it[0].trim().lowercase() to it.getOrElse(1) { "" }.trim().trim('"') }
                    if (k == "http-user-agent") ua = v else if (k == "http-referrer" || k == "http-referer") ref = v
                }
                l.startsWith("#") -> {}
                else -> {
                    val url = l.substringBefore('|')
                    // Kodi biçimi: adres|User-Agent=...&Referer=...
                    if ('|' in l) l.substringAfter('|').split('&').forEach { p ->
                        val v = runCatching { java.net.URLDecoder.decode(p.substringAfter('=', ""), "UTF-8") }.getOrDefault("")
                        when (p.substringBefore('=').lowercase()) { "user-agent" -> ua = v; "referer", "referrer" -> ref = v }
                    }
                    if (Regex("^(https?|rtsp|rtmps?|rtmpe|rtp|udp|mms|srt)://", RegexOption.IGNORE_CASE).containsMatchIn(url)) {
                        val film = extOf(url.substringBefore('?')) in vod
                        val title = name?.ifEmpty { null } ?: url.substringBefore('?').substringAfterLast('/')
                        out += Item("l:$url", title, url, live = !film, art = logo, ua = ua, referer = ref, group = group.substringBefore(';').trim(), epg = id)
                    }
                    reset()
                }
            }
        }
        return M3u(out, epg)
    }
}

object Epg {
    private val f = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
    private val fz = DateTimeFormatter.ofPattern("yyyyMMddHHmmss XX")
    fun time(s: String?): Long {
        val t = s?.trim() ?: return 0
        return runCatching {
            if (t.length > 14) OffsetDateTime.parse(t.substring(0, 14) + " " + t.substring(14).trim(), fz).toInstant().toEpochMilli()
            else LocalDateTime.parse(t.padEnd(14, '0'), f).toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrDefault(0)
    }

    /** Yalnız listede bulunan kanalların yakın programlarını tutar; büyük dosyalar belleği doldurmasın. */
    fun parse(input: InputStream, ids: Set<String>, names: Map<String, String>, now: Long = System.currentTimeMillis()): Map<String, List<Programme>> {
        val b = input.buffered(1 shl 16); b.mark(4)
        val gz = b.read() == 0x1f && b.read() == 0x8b; b.reset()
        val x = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false); setInput(if (gz) GZIPInputStream(b, 1 shl 16) else b, null) }
        val out = HashMap<String, ArrayList<Programme>>()
        // Listede kimliği olmayan kanallar adlarından eşleşir.
        val alias = HashMap<String, HashSet<String>>()
        var channel: String? = null
        while (true) {
            val e = try { x.next() } catch (t: Exception) { break }
            if (e == XmlPullParser.END_DOCUMENT) break
            if (e != XmlPullParser.START_TAG) continue
            when (x.name) {
                "channel" -> channel = x.getAttributeValue(null, "id")
                "display-name" -> { val c = channel; val n = runCatching { foldText(x.nextText().trim()) }.getOrDefault(""); names[n]?.let { if (c != null) alias.getOrPut(c) { HashSet() } += it } }
                "programme" -> {
                    val c = x.getAttributeValue(null, "channel") ?: continue
                    val to = HashSet<String>(alias[c].orEmpty()).apply { if (c in ids) add(c) }
                    val s = time(x.getAttributeValue(null, "start")); val en = time(x.getAttributeValue(null, "stop"))
                    if (to.isEmpty() || en < now - 3_600_000 || s > now + 30 * 3_600_000L) continue
                    var title = ""; var text = ""
                    try {
                        while (!(x.next() == XmlPullParser.END_TAG && x.name == "programme")) if (x.eventType == XmlPullParser.START_TAG) when (x.name) {
                            "title" -> { val v = x.nextText().trim(); if (title.isEmpty()) title = v }
                            "desc" -> { val v = x.nextText().trim(); if (text.isEmpty()) text = v.take(600) }
                        }
                    } catch (t: Exception) { break }
                    val p = Programme(title, s, en, text)
                    to.forEach { out.getOrPut(it) { ArrayList() } += p }
                }
            }
        }
        return out.mapValues { it.value.sortedBy { p -> p.start } }
    }
}

class LiveStore(private val c: Context, private val favs: () -> Favs) {
    private val sp = c.getSharedPreferences("live", Context.MODE_PRIVATE)
    private val dir get() = File(c.filesDir, "live").apply { mkdirs() }
    /** Eklenenlerin hepsi; [lists] yalnız açık olanlardır. */
    val all = MutableStateFlow(load())
    val off = MutableStateFlow(sp.getStringSet("off", emptySet())!!.toSet())
    val lists = MutableStateFlow(all.value.filter { it.id !in off.value })
    fun turn(l: LiveList, on: Boolean) { off.value = if (on) off.value - l.id else off.value + l.id; sp.edit().putStringSet("off", off.value).apply(); lists.value = all.value.filter { it.id !in off.value } }
    fun raw(id: String): ByteArray? = File(dir, "$id.m3u").takeIf { it.isFile }?.readBytes()
    /** Favoriler kişiye özeldir, listeler ortaktır. */
    val favorites get() = favs().state
    val guide = MutableStateFlow<Map<String, List<Programme>>>(emptyMap())
    private val cache = HashMap<String, M3u>()

    private fun load() = JSONArray(sp.getString("lists", "[]")).objects().map { LiveList(it.getString("id"), it.getString("n"), it.optString("u"), it.optString("e"), it.optLong("t"), it.optInt("c")) }
    private fun set(l: List<LiveList>) {
        all.value = l; lists.value = l.filter { it.id !in off.value }
        sp.edit().putString("lists", JSONArray().apply { l.forEach { put(JSONObject().put("id", it.id).put("n", it.name).put("u", it.url).put("e", it.epg).put("t", it.updated).put("c", it.count)) } }.toString()).apply()
    }

    /** Listeyi indirir ya da dosyadan alır, okur ve saklar. */
    fun add(name: String, url: String, data: ByteArray? = null, epg: String = "", id: String = UUID.randomUUID().toString()): LiveList {
        val b = data ?: Net.bytes(url.trim(), 64L shl 20)
        val m = M3uParser.parse(M3uParser.decode(b))
        if (m.items.isEmpty()) throw NotAList()
        File(dir, "$id.m3u").writeBytes(b)
        synchronized(cache) { cache[id] = m }
        val l = LiveList(id, name.trim().ifEmpty { guessName(url) }, if (data == null) url.trim() else "", epg.trim(), System.currentTimeMillis(), m.items.size)
        set(if (all.value.any { it.id == id }) all.value.map { if (it.id == id) l else it } else all.value + l)
        return l
    }
    private fun guessName(url: String) = runCatching { java.net.URI(url.trim()).host.removePrefix("www.") }.getOrNull() ?: "M3U"
    fun refresh(l: LiveList) = if (l.url.isEmpty()) l else add(l.name, l.url, null, l.epg, l.id)
    fun remove(l: LiveList) { File(dir, l.id + ".m3u").delete(); File(c.cacheDir, "epg_${l.id}").delete(); synchronized(cache) { cache.remove(l.id) }; set(all.value.filter { it.id != l.id }) }
    fun edit(l: LiveList) = set(all.value.map { if (it.id == l.id) l else it })

    fun items(id: String): List<Item> = m3u(id).items
    private fun m3u(id: String): M3u = synchronized(cache) { cache.getOrPut(id) { File(dir, "$id.m3u").let { if (it.isFile) M3uParser.parse(M3uParser.decode(it.readBytes())) else M3u(emptyList(), "") } } }

    fun toggle(key: String) = favs().toggle(key)

    /** Yayın akışı günde iki kez tazelenir. */
    fun loadGuide(l: LiveList) {
        val m = m3u(l.id); val url = l.epg.ifEmpty { m.epg }
        if (url.isEmpty() || !Net.ok(url)) return
        val f = File(c.cacheDir, "epg_${l.id}")
        if (!f.isFile || System.currentTimeMillis() - f.lastModified() > 12 * 3_600_000L) runCatching { Net.file(url, f, 200L shl 20) }
        if (!f.isFile) return
        val ids = m.items.mapNotNull { it.epg }.toHashSet()
        val names = m.items.filter { it.live }.associate { foldText(it.title) to (it.epg ?: foldText(it.title)) }
        val g = runCatching { f.inputStream().use { Epg.parse(it, ids, names) } }.getOrDefault(emptyMap())
        guide.value = guide.value + g
    }
    fun programmes(i: Item): List<Programme> = guide.value.let { g -> i.epg?.let { g[it] } ?: g[foldText(i.title)] }.orEmpty()
    fun now(i: Item, t: Long = System.currentTimeMillis()): Programme? = programmes(i).firstOrNull { t >= it.start && t < it.stop }
}
