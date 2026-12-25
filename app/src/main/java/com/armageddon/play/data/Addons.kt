package com.armageddon.play.data

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

class NotAnAddon : IOException("not an addon")
class NeedsSetup(val page: String) : IOException("needs setup")

data class Catalog(val addon: String, val type: String, val id: String, val name: String, val search: Boolean, val needs: Boolean, val skip: Boolean, val genres: List<String>, /** Yalnız tür seçilince içerik verir. */ val byGenre: Boolean = false)
class Addon(val url: String, val raw: JSONObject) {
    val base = url.substringBefore("/manifest.json")
    val id: String = raw.optString("id")
    val name: String = raw.text("name") ?: id
    val about: String = raw.text("description").orEmpty()
    val logo: String? = raw.text("logo")
    val setup: String? = if (raw.optJSONObject("behaviorHints")?.optBoolean("configurable") == true) "$base/configure" else null
    val catalogs: List<Catalog> = raw.optJSONArray("catalogs").objects().map { c ->
        val extra = c.optJSONArray("extra").objects()
        val old = c.optJSONArray("extraSupported").strings(); val must = c.optJSONArray("extraRequired").strings()
        val names = extra.map { it.optString("name") } + old
        Catalog(url, c.optString("type"), c.optString("id"), c.text("name") ?: name, "search" in names, extra.any { it.optBoolean("isRequired") } || must.isNotEmpty(), "skip" in names,
            extra.firstOrNull { it.optString("name") == "genre" }?.optJSONArray("options").strings(),
            (extra.filter { it.optBoolean("isRequired") }.map { it.optString("name") } + must).distinct() == listOf("genre"))
    }
    /** Eklentinin bu türü ve kimliği karşılayıp karşılamadığı manifestinde yazar. */
    fun serves(res: String, type: String, itemId: String): Boolean {
        val list = raw.optJSONArray("resources") ?: return false
        val types = raw.optJSONArray("types").strings(); val pre = raw.optJSONArray("idPrefixes").strings()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i)
            val n = o?.optString("name") ?: list.optString(i)
            if (n != res) continue
            val t = o?.optJSONArray("types")?.strings() ?: types; val p = (if (o != null && o.has("idPrefixes")) o.optJSONArray("idPrefixes").strings() else pre)
            if (type in t && (p.isEmpty() || p.any { itemId.startsWith(it) })) return true
        }
        return false
    }
}
data class Poster(val type: String, val id: String, val name: String, val poster: String?, val info: String, val wide: Boolean, /** "movie" ya da "series"; CloudStream kaynağında tür kaynağın adıdır, ne olduğu burada yazar. */ val kind: String? = null) {
    val isLive get() = type == "tv" || type == "channel" || kind == "live"
    val isSeries get() = !isLive && (kind ?: type) != "movie"
}
data class Episode(val id: String, val title: String, val season: Int, val no: Int, val thumb: String?, val text: String, val released: String)
data class MetaInfo(val type: String, val id: String, val name: String, val poster: String?, val background: String?, val text: String, val info: List<String>, val genres: List<String>, val cast: List<String>, val episodes: List<Episode>, val defaultVideo: String?, val live: Boolean = false, val torrentOnly: Boolean = false, val tmdb: String? = null)
data class Stream(val addon: String, val name: String, val text: String, val url: String, val ua: String?, val referer: String?, val subs: List<Sub>, val external: Boolean, val headers: Map<String, String> = emptyMap(), val file: String = "", val size: Long = 0)
class Streams(val list: List<Stream>, val torrents: Int)

/**
 * Stremio uyumlu eklentilerin açık HTTP arayüzü: adres sorulur, JSON gelir. Cihaza program indirilmez, eklenti kodu çalıştırılmaz.
 * Uygulama hazır eklenti içermez ve önermez. Torrent yayınları açılmaz.
 */
object AddonApi {
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun address(input: String): String {
        var u = input.trim()
        if (u.startsWith("stremio://", true)) u = "https://" + u.substring(10)
        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) u = "https://$u"
        u = u.substringBefore('#').trimEnd('/').removeSuffix("/configure")
        return if (u.substringBefore('?').endsWith("manifest.json")) u else "$u/manifest.json"
    }
    fun load(input: String): Addon {
        val first = address(input)
        if ("://" in input) return read(first)
        // Adres yalın yazılmışsa önce https, olmazsa http denenir (evdeki sunucular).
        return try { read(first) } catch (e: java.net.UnknownHostException) { throw e } catch (e: HttpError) { throw e } catch (e: NeedsSetup) { throw e } catch (e: IOException) { read(first.replaceFirst("https://", "http://")) }
    }
    private fun read(u: String): Addon {
        if (!Net.ok(u)) throw NotAnAddon()
        val o = try { JSONObject(Net.text(u, 2L shl 20)) } catch (e: org.json.JSONException) { throw NotAnAddon() }
        if (o.text("id") == null || !o.has("resources")) throw NotAnAddon()
        val a = Addon(u, o)
        if (o.optJSONObject("behaviorHints")?.optBoolean("configurationRequired") == true) throw NeedsSetup(a.base + "/configure")
        return a
    }
    private fun get(a: Addon, path: String) = JSONObject(Net.text(a.base + path + ".json"))

    fun catalog(a: Addon, c: Catalog, search: String? = null, genre: String? = null, skip: Int = 0): List<Poster> {
        val extra = listOfNotNull(search?.let { "search=" + enc(it) }, (genre ?: c.genres.firstOrNull()?.takeIf { c.byGenre })?.let { "genre=" + enc(it) }, if (skip > 0) "skip=$skip" else null).joinToString("&")
        return posters(get(a, "/catalog/${enc(c.type)}/${enc(c.id)}" + if (extra.isEmpty()) "" else "/$extra"))
    }
    fun posters(o: JSONObject) = o.optJSONArray("metas").objects().mapNotNull { m ->
        val id = m.text("id") ?: return@mapNotNull null
        Poster(m.optString("type"), id, m.text("name").orEmpty(), m.text("poster"), listOfNotNull(m.text("releaseInfo"), m.text("imdbRating")).joinToString(" • "), m.optString("posterShape") == "landscape")
    }

    /** Bilgi veren eklentilerin hepsine aynı anda sorar. [tr] istenirse Türkçe açıklama öne geçer, eksikleri ötekiler tamamlar. */
    suspend fun meta(all: List<Addon>, type: String, id: String, tr: Boolean): MetaInfo? {
        val from = all.filter { it.serves("meta", type, id) }.take(5)
        val got = arrayOfNulls<MetaInfo>(from.size); val done = java.util.concurrent.atomic.AtomicInteger()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        from.forEachIndexed { i, a -> scope.launch { runCatching { got[i] = parseMeta(get(a, "/meta/${enc(type)}/${enc(id)}").getJSONObject("meta"), type) }; done.incrementAndGet() } }
        // İlk yanıttan sonra yavaş eklenti en çok üç saniye beklenir.
        var left = 60
        while (done.get() < from.size && left > 0) { delay(50); if (got.any { it != null && (!tr || isTurkish(it.text)) && it.background != null }) break; if (got.any { it != null }) left-- }
        return merge(got.filterNotNull().sortedBy { it.id != id }, tr)
    }
    fun merge(l: List<MetaInfo>, tr: Boolean): MetaInfo? {
        val a = (if (tr) l.firstOrNull { isTurkish(it.text) } else null) ?: l.firstOrNull { it.text.isNotEmpty() } ?: l.firstOrNull() ?: return null
        return l.filter { it !== a }.fold(a) { x, y -> x.copy(name = x.name.ifEmpty { y.name }, poster = x.poster ?: y.poster, background = x.background ?: y.background, text = x.text.ifEmpty { y.text }, info = x.info.ifEmpty { y.info }, genres = x.genres.ifEmpty { y.genres }, cast = x.cast.ifEmpty { y.cast },
            episodes = if (x.episodes.isEmpty()) y.episodes else x.episodes.map { e -> if (e.thumb != null) e else e.copy(thumb = y.episodes.firstOrNull { it.season == e.season && it.no == e.no }?.thumb) }, defaultVideo = x.defaultVideo ?: y.defaultVideo, tmdb = x.tmdb ?: y.tmdb) }
    }
    fun parseMeta(m: JSONObject, type: String): MetaInfo {
        val links = m.optJSONArray("links").objects()
        fun names(k: String, cat: String) = m.optJSONArray(k).strings().ifEmpty { links.filter { it.optString("category").equals(cat, true) }.mapNotNull { it.text("name") } }
        val eps = m.optJSONArray("videos").objects().mapNotNull { v ->
            val id = v.text("id") ?: return@mapNotNull null
            Episode(id, v.text("title") ?: v.text("name").orEmpty(), v.optInt("season", 0), v.optInt("episode", v.optInt("number", 0)), v.text("thumbnail"), v.text("overview") ?: v.text("description").orEmpty(), v.text("released").orEmpty().take(10))
        }.sortedWith(compareBy({ if (it.season == 0) Int.MAX_VALUE else it.season }, { it.no }))
        return MetaInfo(type, m.optString("id"), m.text("name").orEmpty(), m.text("poster"), m.text("background"), m.text("description").orEmpty(),
            listOfNotNull(m.text("releaseInfo"), m.text("runtime"), m.text("imdbRating")?.let { "IMDb $it" }), names("genres", "Genres"), names("cast", "Cast").take(6), eps, m.optJSONObject("behaviorHints")?.text("defaultVideoId"), tmdb = m.text("moviedb_id") ?: m.text("tmdb_id"))
    }

    fun streams(a: Addon, type: String, id: String): Streams = parseStreams(get(a, "/stream/${enc(type)}/${enc(id)}"), a.name)
    fun parseStreams(o: JSONObject, addon: String): Streams {
        var torrents = 0
        val l = o.optJSONArray("streams").objects().mapNotNull { s ->
            if (s.text("infoHash") != null || s.text("url").orEmpty().startsWith("magnet:")) { torrents++; return@mapNotNull null }
            val h = s.optJSONObject("behaviorHints")?.optJSONObject("proxyHeaders")?.optJSONObject("request")
            val url = s.text("url") ?: s.text("externalUrl") ?: s.text("ytId")?.let { "https://www.youtube.com/watch?v=$it" } ?: return@mapNotNull null
            if (!url.startsWith("http://") && !url.startsWith("https://") && !url.startsWith("rtmp") && !url.startsWith("rtsp")) return@mapNotNull null
            val subs = s.optJSONArray("subtitles").objects().mapNotNull { x -> x.text("url")?.let { Sub(x.text("lang") ?: "?", it, x.text("lang")) } }
            val head = h?.keys()?.asSequence()?.associateWith { h.optString(it) }.orEmpty()
            com.armageddon.play.plug.stream(addon, s.text("name") ?: addon, s.text("description") ?: s.text("title").orEmpty(), url, head, subs).copy(external = s.text("url") == null, file = s.optJSONObject("behaviorHints")?.text("filename").orEmpty(), size = s.optJSONObject("behaviorHints")?.optLong("videoSize") ?: 0)
        }
        return Streams(l, torrents)
    }
    fun subtitles(all: List<Addon>, type: String, id: String): List<Sub> = all.filter { it.serves("subtitles", type, id) }.flatMap { a ->
        runCatching { get(a, "/subtitles/${enc(type)}/${enc(id)}").optJSONArray("subtitles").objects().mapNotNull { x -> x.text("url")?.let { Sub(a.name, it, x.text("lang")) } } }.getOrDefault(emptyList())
    }
}

/** IMDb kimliğini TMDB kimliğine çevirir; Nuvio eklentileri TMDB kimliği ister. */
object Ids {
    private val known = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun tmdb(id: String, movie: Boolean, hint: String?): String? {
        if (id.startsWith("tmdb:")) return id.split(':').getOrNull(1)?.takeIf { it.all(Char::isDigit) }
        hint?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.let { return it }
        val tt = Regex("tt\\d+").find(id)?.value ?: return null
        known[tt]?.let { return it.ifEmpty { null } }
        // Vikiveri'nin açık kaydı: P345 IMDb, P4947 TMDB filmi, P4983 TMDB dizisi.
        val q = "SELECT ?t WHERE { ?f wdt:P345 \"$tt\"; wdt:${if (movie) "P4947" else "P4983"} ?t } LIMIT 1"
        val t = JSONObject(Net.text("https://query.wikidata.org/sparql?format=json&query=" + URLEncoder.encode(q, "UTF-8"))).getJSONObject("results").getJSONArray("bindings").optJSONObject(0)?.getJSONObject("t")?.getString("value")
        known[tt] = t.orEmpty()
        return t
    }
}

/** [base] doluysa liste ortaktır; hangilerinin kapalı olduğu yine kişiye özeldir. */
class AddonStore(c: Context, id: String = "", private val base: AddonStore? = null) {
    private val sp = c.mine("addons", id)
    private val kids = java.util.concurrent.CopyOnWriteArrayList<AddonStore>()
    init { base?.kids?.add(this) }
    /** Eklenenlerin hepsi; [state] yalnız açık olanlardır. */
    val all: MutableStateFlow<List<Addon>> = base?.all ?: MutableStateFlow(JSONArray(sp.getString("l", "[]")).objects().map { Addon(it.getString("u"), it.getJSONObject("m")) })
    val off = MutableStateFlow(sp.getStringSet("off", emptySet())!!.toSet())
    val state = MutableStateFlow(all.value.filter { it.url !in off.value })
    fun turn(a: Addon, on: Boolean) { off.value = if (on) off.value - a.url else off.value + a.url; sp.edit().putStringSet("off", off.value).apply(); calc() }
    private fun calc() { state.value = all.value.filter { it.url !in off.value }; kids.forEach { it.calc() } }
    fun move(url: String, d: Int) { val l = all.value.toMutableList(); val i = l.indexOfFirst { it.url == url }; if (i < 0 || i + d !in l.indices) return; l.add(i + d, l.removeAt(i)); set(l) }
    @Synchronized private fun set(l: List<Addon>) { if (base != null) return base.set(l); all.value = l; calc(); sp.edit().putString("l", JSONArray().apply { l.forEach { put(JSONObject().put("u", it.url).put("m", it.raw)) } }.toString()).apply() }
    fun put(a: Addon) { val i = all.value.indexOfFirst { it.url == a.url || (it.id == a.id && it.base == a.base) }; set(if (i < 0) all.value + a else all.value.mapIndexed { n, x -> if (n == i) a else x }) }
    fun remove(a: Addon) { if (a.url in off.value) turn(a, true); set(all.value.filter { it.url != a.url }) }
}
