package com.armageddon.play.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

/** Eklentideki film ya da bölümün "tür|kimlik|bölüm" adresi. CloudStream kimlikleri her karakteri içerebildiği için kodlanır. */
object Meta {
    private fun e(s: String) = s.replace("%", "%25").replace("|", "%7C")
    private fun d(s: String) = s.replace("%7C", "|").replace("%25", "%")
    fun of(type: String, id: String, video: String) = e(type) + "|" + e(id) + "|" + e(video)
    fun parse(m: String?): List<String>? = m?.split('|')?.takeIf { it.size == 3 }?.map { d(it) }
}

data class Sub(val name: String, val url: String, val lang: String? = null)

/**
 * Oynatılabilen tek şey. [url] dosya yolu, content:, http(s): ya da "smb:<bilgisayar>:/yol" olur.
 * [key] kaldığın yeri saklamak için değişmeyen addır. [meta] eklentiden gelen film ya da bölümün "tür|kimlik|bölüm" adresidir.
 */
data class Item(
    val key: String, val title: String, val url: String, val sub: String = "", val live: Boolean = false, val audio: Boolean = false, val art: String? = null,
    val ua: String? = null, val referer: String? = null, val subs: List<Sub> = emptyList(), val duration: Long = 0, val meta: String? = null, val group: String = "", val epg: String? = null,
    /** Tarayıcı kimliği ve gönderen sayfa dışında istenen başlıklar; yerel sunucudan eklenir. */
    val headers: Map<String, String> = emptyMap(),
    /** Film ya da dizinin dikey afişi. */
    val poster: String? = null,
    /** Kaynağın yazdığına göre konuşma dili; dosyada yazmıyorsa buna bakılır. */
    val speech: String? = null,
) {
    val online get() = url.startsWith("http://") || url.startsWith("https://") || url.startsWith("rtsp:") || url.startsWith("rtmp") || url.startsWith("udp:") || url.startsWith("rtp:")

    fun toJson(): JSONObject = JSONObject().put("k", key).put("t", title).put("u", url).put("s", sub).put("l", live).put("a", audio).putOpt("i", art).putOpt("po", poster).putOpt("sp", speech).putOpt("ua", ua).putOpt("r", referer)
        .put("d", duration).putOpt("m", meta).put("g", group).apply { if (headers.isNotEmpty()) put("h", JSONObject(headers)) }.put("subs", JSONArray().apply { subs.forEach { put(JSONObject().put("n", it.name).put("u", it.url).putOpt("l", it.lang)) } })

    companion object {
        private fun JSONObject.str(k: String) = if (isNull(k)) null else optString(k).ifEmpty { null }
        fun of(o: JSONObject) = Item(o.getString("k"), o.getString("t"), o.getString("u"), o.optString("s"), o.optBoolean("l"), o.optBoolean("a"), o.str("i"), o.str("ua"), o.str("r"),
            o.optJSONArray("subs").objects().map { Sub(it.optString("n"), it.getString("u"), it.str("l")) }, o.optLong("d"), o.str("m"), o.optString("g"), headers = o.optJSONObject("h")?.let { h -> h.keys().asSequence().associateWith { h.optString(it) } }.orEmpty(), poster = o.str("po"), speech = o.str("sp"))
    }
}

fun JSONArray?.objects(): List<JSONObject> = this?.let { a -> List(a.length()) { a.optJSONObject(it) }.filterNotNull() }.orEmpty()
fun JSONArray?.strings(): List<String> = this?.let { a -> List(a.length()) { a.optString(it) }.filter { it.isNotEmpty() } }.orEmpty()
fun JSONObject.text(k: String): String? = if (isNull(k)) null else optString(k).trim().ifEmpty { null }

val VIDEO_EXT = setOf("mp4", "mkv", "avi", "mov", "webm", "m4v", "3gp", "3g2", "ts", "m2ts", "mts", "mpg", "mpeg", "vob", "flv", "wmv", "asf", "ogv", "divx", "rmvb", "rm", "f4v", "mxf")
val AUDIO_EXT = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "wma", "amr", "aiff", "aif", "ape", "mka", "ac3", "dts", "mid")
val SUB_EXT = setOf("srt", "vtt", "ass", "ssa", "sub")

fun extOf(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
fun isVideo(name: String) = extOf(name) in VIDEO_EXT
fun isAudio(name: String) = extOf(name) in AUDIO_EXT

/** Arama için: büyük küçük harf ve aksan farkını kaldırır. "Işık" ile "isik" eşleşir. */
fun foldText(s: String): String = Normalizer.normalize(s.replace('ı', 'i').replace('İ', 'i'), Normalizer.Form.NFD).filter { it.category != CharCategory.NON_SPACING_MARK }.lowercase(Locale.ROOT)

/** "Bölüm 2" "Bölüm 10"dan önce gelir. */
fun natural(a: String, b: String): Int {
    var i = 0; var j = 0
    val x = foldText(a); val y = foldText(b)
    while (i < x.length && j < y.length) {
        if (x[i].isDigit() && y[j].isDigit()) {
            var p = i; var q = j
            while (p < x.length && x[p].isDigit()) p++
            while (q < y.length && y[q].isDigit()) q++
            val m = x.substring(i, p).trimStart('0'); val n = y.substring(j, q).trimStart('0')
            val c = if (m.length != n.length) m.length - n.length else m.compareTo(n)
            if (c != 0) return c
            i = p; j = q
        } else { val c = x[i].compareTo(y[j]); if (c != 0) return c; i++; j++ }
    }
    return (x.length - i) - (y.length - j)
}

fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(Locale.ROOT, s / 60, s % 60)
}

fun sizeText(b: Long, l: Locale): String = when {
    b >= 1_000_000_000 -> "%.1f GB".format(l, b / 1e9)
    b >= 1_000_000 -> "%.0f MB".format(l, b / 1e6)
    else -> "%.0f KB".format(l, b / 1e3)
}
