package com.armageddon.play.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.regex.Pattern

/** Bir kişinin "Listem"i ya da [file] "channels" ise favori kanalları. */
class MyList(c: Context, id: String = "", file: String = "mylist") {
    private val sp = c.mine(file, id)
    val state = MutableStateFlow(JSONArray(sp.getString("l", "[]")).objects().map(::of))
    private fun set(l: List<Poster>) { state.value = l; sp.edit().putString("l", JSONArray().apply { l.forEach { put(json(it)) } }.toString()).apply() }
    fun apply(add: List<Poster>, drop: Set<String>) = set(add.filter { a -> state.value.none { it.type == a.type && it.id == a.id } } + state.value.filter { it.type + "|" + it.id !in drop })
    fun clear() = set(emptyList())
    fun has(type: String, id: String) = state.value.any { it.type == type && it.id == id }
    /** Listedeyse çıkarır, değilse başa ekler; eklendiyse true. */
    fun toggle(p: Poster): Boolean {
        val had = has(p.type, p.id)
        val l = state.value.filterNot { it.type == p.type && it.id == p.id }.let { if (had) it else listOf(p) + it }
        set(l)
        return !had
    }
    companion object {
        fun json(p: Poster): JSONObject = JSONObject().put("t", p.type).put("id", p.id).put("n", p.name).putOpt("p", p.poster).put("i", p.info).put("w", p.wide).putOpt("k", p.kind)
        fun of(o: JSONObject) = Poster(o.getString("t"), o.getString("id"), o.getString("n"), o.text("p"), o.optString("i"), o.optBoolean("w"), o.text("k"))
    }
}

/** Koleksiyondaki bir karo, bir ya da birkaç kataloğa açılır. */
data class ShelfTile(val id: String, val title: String, val cover: String?, val hero: String?, val emoji: String, val wide: Boolean, val hideTitle: Boolean, val parts: List<Part>)
data class Part(val addon: String, val type: String, val catalog: String, val genre: String?, val title: String)
data class Shelf(val id: String, val title: String, val pin: Boolean, val folders: List<ShelfTile>)
/** Kaynağın adında ya da açıklamasında [rule] geçerse gösterilen rozet. */
class Badge(val name: String, val rule: Pattern, val color: Long?)

/** Kullanıcının eklediği koleksiyon ya da rozet dosyası. */
class Extra(val url: String, val raw: String, val at: Long) {
    val shelves: List<Shelf> = if (raw.startsWith("[")) JSONArray(raw).objects().mapNotNull(::shelf) else emptyList()
    private val o = if (raw.startsWith("{")) JSONObject(raw) else null
    val badges: List<Badge> = o?.optJSONArray("filters").objects().filter { it.optBoolean("isEnabled", true) }.take(400).mapNotNull { f ->
        val n = f.text("name") ?: return@mapNotNull null
        val p = runCatching { Pattern.compile(f.getString("pattern")) }.getOrNull() ?: return@mapNotNull null
        Badge(n, p, color(f.text("tagColor")) ?: color(f.text("textColor")))
    }
    val host = runCatching { java.net.URI(url).host }.getOrNull() ?: url
    val name: String = o?.text("name") ?: shelves.joinToString(", ") { it.title }.ifEmpty { host }

    private fun shelf(c: JSONObject): Shelf? {
        val l = c.optJSONArray("folders").objects().mapNotNull { f ->
            val parts = f.optJSONArray("sources").objects().filter { it.optString("provider", "addon") == "addon" }.mapNotNull { s -> Part(s.text("addonId") ?: return@mapNotNull null, s.text("type") ?: return@mapNotNull null, s.text("catalogId") ?: return@mapNotNull null, s.text("genre"), s.text("title").orEmpty()) }
            if (parts.isEmpty()) null else ShelfTile(f.text("id") ?: f.optString("title"), f.optString("title"), f.text("coverImageUrl"), f.text("heroBackdropUrl"), f.text("coverEmoji").orEmpty(), f.optString("tileShape").equals("LANDSCAPE", true), f.optBoolean("hideTitle"), parts)
        }
        return if (l.isEmpty()) null else Shelf(c.text("id") ?: c.optString("title"), c.optString("title"), c.optBoolean("pinToTop"), l)
    }
    companion object {
        private fun color(s: String?): Long? = s?.removePrefix("#")?.takeIf { it.length == 6 || it.length == 8 }?.toLongOrNull(16)?.let { if (s.removePrefix("#").length == 6) it or 0xFF000000 else it }
        fun load(url: String): Extra {
            if (!Net.ok(url)) throw NotAnAddon()
            return parse(url, Net.text(url, 2L shl 20)) ?: throw NotAnAddon()
        }
        fun parse(url: String, text: String): Extra? = runCatching { Extra(url, text.trim().removePrefix("\uFEFF"), System.currentTimeMillis()) }.getOrNull()?.takeIf { it.shelves.isNotEmpty() || it.badges.isNotEmpty() }
    }
}

class ExtraStore(c: Context, id: String = "") {
    private val sp = c.mine("extras", id)
    val state = MutableStateFlow(JSONArray(sp.getString("l", "[]")).objects().mapNotNull { o -> runCatching { Extra(o.getString("u"), o.getString("r"), o.optLong("t")) }.getOrNull() })
    @Synchronized private fun set(l: List<Extra>) { state.value = l; sp.edit().putString("l", JSONArray().apply { l.forEach { put(JSONObject().put("u", it.url).put("r", it.raw).put("t", it.at)) } }.toString()).apply() }
    fun put(e: Extra) = set(if (state.value.any { it.url == e.url }) state.value.map { if (it.url == e.url) e else it } else state.value + e)
    fun remove(e: Extra) = set(state.value.filter { it.url != e.url })
    /** Günde bir kez, sessizce. */
    fun refreshOld() = state.value.filter { System.currentTimeMillis() - it.at > 86_400_000 }.forEach { e -> runCatching { put(Extra.load(e.url)) } }
}

/** Kaynağın adından ve açıklamasından okunan özellikler. */
data class Marks(val quality: Int, val hdr: Boolean, val vision: Boolean, val trAudio: Boolean, val trSub: Boolean, val size: Long, val cam: Boolean, val dub: Boolean = false) {
    /** Büyük olan iyidir: çözünürlük, Türkçe ses, HDR, Türkçe altyazı, dosya boyu. */
    val score: Long get() = (if (cam) 0L else 1L shl 50) + quality.toLong() * (1L shl 32) + (if (trAudio) 1L shl 31 else 0) + (if (hdr || vision) 1L shl 30 else 0) + (if (trSub) 1L shl 29 else 0) + (size / 1_000_000).coerceAtMost(1L shl 28)

    companion object {
        private val Q4 = Regex("\\b(2160p?|4k|uhd)\\b"); private val Q2 = Regex("\\b(1440p?|2k|qhd)\\b"); private val Q1 = Regex("\\b(1080[pi]?|fhd|full ?hd)\\b"); private val Q7 = Regex("\\b(720p?|hd)\\b"); private val Q4L = Regex("\\b(480p?|576p?|sd)\\b"); private val Q3 = Regex("\\b(360p?|240p?)\\b")
        private val HDR = Regex("\\bhdr(10)?(\\+|plus)?(\\b|\\s|$)"); private val DV = Regex("dolby.?vision|\\bdo?vi?\\b"); private val CAM = Regex("\\b(cam|hdcam|camrip|telesync|hdts)\\b")
        private const val TR = "(?:🇹🇷|\\bturkce\\b|\\bturkish\\b|\\btur\\b|\\btr\\b)"
        private const val ALT = "(?:alt ?yazi\\w*|\\balt\\b|\\bsub(?:title)?s?\\b|\\bsubbed\\b)"
        private val SUB = Regex("$TR[\\s._:&+/-]*$ALT|$ALT[\\s._:-]*$TR|\\balt ?yazili\\b")
        private val AUDIO = Regex("$TR|\\bdublaj\\w*|\\byerli\\b"); private val DUB = Regex("\\bdublaj\\w*|\\byerli\\b"); private val OTHER = Regex("\\b(ingilizce|english|eng|arabic|german|french)[\\s._:-]*$ALT")
        private val SIZE = Regex("(\\d+(?:[.,]\\d+)?)\\s*(gb|gib|mb|mib)\\b")

        fun of(s: Stream): Marks {
            // Eklentinin kendi adındaki "TR" ya da "HD" kaynağın özelliği sayılmaz.
            val t = foldText((s.name + " \n " + s.text + " \n " + s.file).replace(s.addon, " ").take(1200))
            val q = when { Q4.containsMatchIn(t) -> 2160; Q2.containsMatchIn(t) -> 1440; Q1.containsMatchIn(t) -> 1080; Q7.containsMatchIn(t) -> 720; Q4L.containsMatchIn(t) -> 480; Q3.containsMatchIn(t) -> 360; else -> 0 }
            val rest = t.replace(OTHER, " "); val sub = SUB.containsMatchIn(rest)
            val size = if (s.size > 0) s.size else SIZE.findAll(t).firstOrNull()?.let { m -> (m.groupValues[1].replace(',', '.').toDouble() * if (m.groupValues[2].startsWith("g")) 1e9 else 1e6).toLong() } ?: 0
            val audioText = rest.replace(SUB, " ")
            return Marks(q, HDR.containsMatchIn(t), DV.containsMatchIn(t), AUDIO.containsMatchIn(audioText), sub || s.subs.any { x -> foldText((x.lang ?: x.name)).let { it.startsWith("tr") || it.startsWith("tur") } }, size, CAM.containsMatchIn(t), DUB.containsMatchIn(audioText))
        }
    }
}
/** Kaynak listesindeki gruplar. */
enum class Voice(val label: Int) { TURKISH(com.armageddon.play.R.string.voice_tr), SUBTITLED(com.armageddon.play.R.string.voice_sub), OTHER(com.armageddon.play.R.string.voice_other), SITE(com.armageddon.play.R.string.voice_site) }
class Pickable(val stream: Stream, val marks: Marks) { val voice get() = if (stream.external) Voice.SITE else if (marks.trAudio) Voice.TURKISH else if (marks.trSub) Voice.SUBTITLED else Voice.OTHER }
/** En iyi kaynak üstte; sitede açılanlar en sonda. */
fun ranked(l: List<Stream>): List<Pickable> = l.map { Pickable(it, Marks.of(it)) }.sortedWith(compareBy<Pickable> { it.stream.external }.thenByDescending { it.marks.score })
/** Kullanıcının rozet dosyasından bu kaynağa uyanlar. */
fun badges(s: Stream, all: List<Badge>, max: Int = 4): List<Badge> { if (all.isEmpty()) return emptyList(); val t = (s.name + "\n" + s.text + "\n" + s.file).take(800); return all.asSequence().filter { b -> runCatching { b.rule.matcher(t).find() }.getOrDefault(false) }.distinctBy { it.name }.take(max).toList() }

/** Metin Türkçe mi; birden çok bilgi eklentisi varsa Türkçesi seçilir. */
fun isTurkish(t: String) = t.isNotEmpty() && (t.any { it in "ğışĞİŞ" } || Regex("\\b(ve|bir|için|ile|bu)\\b", RegexOption.IGNORE_CASE).findAll(t).take(2).count() == 2)

private val GENRES = mapOf("action" to "Aksiyon", "adventure" to "Macera", "animation" to "Animasyon", "biography" to "Biyografi", "comedy" to "Komedi", "crime" to "Suç", "documentary" to "Belgesel", "drama" to "Dram", "family" to "Aile", "fantasy" to "Fantastik", "history" to "Tarih", "horror" to "Korku", "kids" to "Çocuk", "music" to "Müzik", "musical" to "Müzikal", "mystery" to "Gizem", "romance" to "Romantik", "sci-fi" to "Bilim kurgu", "science fiction" to "Bilim kurgu", "short" to "Kısa film", "sport" to "Spor", "sports" to "Spor", "thriller" to "Gerilim", "war" to "Savaş", "western" to "Vahşi Batı", "reality-tv" to "Yarışma", "reality" to "Yarışma", "talk-show" to "Söyleşi", "talk" to "Söyleşi", "news" to "Haber", "politics" to "Politika", "soap" to "Pembe dizi", "fantastic" to "Fantastik", "tv movie" to "TV filmi", "tv-movie" to "TV filmi", "game-show" to "Yarışma programı",
    // TMDB'nin dizilerde kullandığı birleşik türler.
    "action & adventure" to "Aksiyon & Macera", "sci-fi & fantasy" to "Bilim kurgu & Fantastik", "war & politics" to "Savaş & Politika")
/** Türü uygulamanın dilinde yaz. "Action & Adventure" gibi birleşik türleri parça parça çevirir. */
fun genreName(g: String, tr: Boolean): String {
    if (!tr) return g
    val t = g.trim(); GENRES[t.lowercase()]?.let { return it }
    return if ('&' in t) t.split("&").joinToString(" & ") { p -> p.trim().let { GENRES[it.lowercase()] ?: it } } else t
}
