package com.armageddon.play.plug

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.AssetManager
import android.content.res.Resources
import android.util.Log
import com.armageddon.play.data.*
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.extractorApis
import dalvik.system.PathClassLoader
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import com.armageddon.play.data.Episode as Ep

/** Bir CloudStream kaynağı: kendi ana sayfası, araması ve oynatma bağlantıları olan site eklentisi. */
class Provider(val api: MainAPI, val file: String) {
    val name: String get() = api.name
    val live get() = TvType.Live in api.supportedTypes
    /** Yalnız canlı yayın veren kaynak; içindeki her şey kanaldır. */
    val onlyLive get() = live && api.supportedTypes.all { it == TvType.Live }
    val rows: List<MainPageRequest> get() = if (!api.hasMainPage) emptyList() else api.mainPage.map { MainPageRequest(it.name, it.data, it.horizontalImages) }
}
class Row(val name: String, val items: List<Poster>)

/**
 * CloudStream eklentilerini yükler ve çalıştırır. Eklenti, uygulamanın içinde çalışan koddur ve uygulamanın izinlerini kullanır;
 * bu yüzden yalnız kullanıcının tek tek kurduğu eklentiler yüklenir.
 */
class Cloud(private val c: Context, private val from: () -> Repos) {
    /** Kullanan kişinin depoları. */
    private val repos get() = from()
    private val lock = Mutex()
    private val loaded = HashMap<String, Pair<Long, BasePlugin>>()
    private val failed = HashSet<String>()
    val providers = MutableStateFlow<List<Provider>>(emptyList())
    /** Yüklenemeyen eklentiler; depoda "çalışmadı" diye gösterilir. */
    val broken = MutableStateFlow<Map<String, String>>(emptyMap())
    private var ready = false

    private fun prepare() {
        if (ready) return
        ready = true
        AcraApplication.context = c
        com.lagradost.cloudstream3.app.baseClient = Net.http.newBuilder().callTimeout(0, TimeUnit.SECONDS).cookieJar(Cookies()).cache(okhttp3.Cache(File(c.cacheDir, "eklenti-http"), 40L shl 20)).build()
    }

    /** Kurulu eklentilerle yüklü olanları eşitler. */
    suspend fun sync() = withContext(Dispatchers.IO) { lock.withLock {
        val want = repos.active(Kind.CLOUDSTREAM).associate { (r, p) -> repos.file(r, p).let { it.path to it } }
        if (want.isEmpty() && loaded.isEmpty()) return@withLock
        prepare()
        loaded.keys.toList().filter { k -> want[k]?.lastModified() != loaded[k]!!.first }.forEach { unload(it) }
        failed.retainAll(want.keys)
        want.forEach { (path, f) -> if (path !in loaded && path + f.lastModified() !in failed) load(f) }
        publish()
    } }
    private fun publish() {
        val l = synchronized(APIHolder.allProviders) { APIHolder.allProviders.toList() }
        providers.value = l.filter { it.sourcePlugin in loaded && !Repos.isAdult(it.supportedTypes.map { t -> t.name }.let { t -> if (t.all { x -> x == "NSFW" }) t else emptyList() }) }.distinctBy { it.name }.map { Provider(it, it.sourcePlugin!!) }.sortedBy { foldText(it.name) }
    }

    @SuppressLint("DiscouragedPrivateApi")
    private fun load(f: File) {
        try {
            f.setReadOnly()
            val cl = PathClassLoader(f.path, c.classLoader)
            val m = JSONObject(cl.getResourceAsStream("manifest.json")!!.use { String(it.readBytes()) })
            val p = cl.loadClass(m.getString("pluginClassName")).getDeclaredConstructor().newInstance() as BasePlugin
            p.filename = f.path
            if (m.optBoolean("requiresResources") && p is Plugin) {
                val a = AssetManager::class.java.getDeclaredConstructor().newInstance()
                AssetManager::class.java.getMethod("addAssetPath", String::class.java).invoke(a, f.path)
                @Suppress("DEPRECATION") p.resources = Resources(a, c.resources.displayMetrics, c.resources.configuration)
            }
            loaded[f.path] = f.lastModified() to p
            if (p is Plugin) p.load(c) else p.load()
            synchronized(APIHolder.allProviders) { APIHolder.allProviders.filter { it.sourcePlugin == f.path }.forEach { runCatching { it.init() } } }
            broken.value = broken.value - f.path
        } catch (t: Throwable) {
            Log.w("ArmageddonPlay", "eklenti yüklenemedi: ${f.name}", t)
            failed += f.path + f.lastModified()
            // Yarım yüklenen eklentinin kaydettikleri kullanılabilir; hiçbir şey kaydetmediyse kaldırılır.
            if (synchronized(APIHolder.allProviders) { APIHolder.allProviders.none { it.sourcePlugin == f.path } }) { unload(f.path); broken.value = broken.value + (f.path to (t.message ?: t.javaClass.simpleName).take(160)) }
        }
    }
    private fun unload(path: String) {
        val p = loaded.remove(path)?.second ?: return
        runCatching { p.beforeUnload() }
        synchronized(APIHolder.apis) { APIHolder.apis.filter { it.sourcePlugin == path }.forEach { APIHolder.removePluginMapping(it) } }
        synchronized(APIHolder.allProviders) { APIHolder.allProviders.removeAll { it.sourcePlugin == path } }
        runCatching { extractorApis.removeAll { it.sourcePlugin == path } }
    }
    /** Eklentinin kendi ayar penceresi varsa. */
    fun settings(path: String): ((Context) -> Unit)? = (loaded[path]?.second as? Plugin)?.openSettings

    fun find(type: String): Provider? = type.removePrefix(PRE).let { n -> providers.value.firstOrNull { it.name == n } }
    private val pages = HashMap<String, Mutex>()

    suspend fun page(p: Provider, r: MainPageRequest, page: Int = 1): List<Row> = guard(45_000) {
        val get = suspend { p.api.getMainPage(page, r)?.items.orEmpty().map { l -> Row(l.name.ifEmpty { r.name }, l.list.map { poster(p, it, l.isHorizontalImages || r.horizontalImages) }) } }
        // Bazı siteler aynı anda gelen istekleri geri çevirir.
        if (p.api.sequentialMainPage) synchronized(pages) { pages.getOrPut(p.name) { Mutex() } }.withLock { delay(p.api.sequentialMainPageDelay.coerceAtMost(3000)); get() } else get()
    }.orEmpty()
    suspend fun search(p: Provider, q: String): List<Poster> = guard(30_000) { p.api.search(q, 1)?.items.orEmpty().map { poster(p, it, false) } }.orEmpty()

    suspend fun meta(type: String, url: String): MetaInfo? { val p = find(type) ?: return null; return guard(45_000) { p.api.load(url)?.let { meta(type, url, it) } } }

    /** Bağlantılar geldikçe [add] çağrılır. */
    suspend fun links(type: String, data: String, add: (Streams) -> Unit) {
        val p = find(type) ?: return
        val subs = java.util.Collections.synchronizedList(ArrayList<Sub>())
        guard(90_000) {
            p.api.loadLinks(data, false, { s -> subs += Sub(s.lang, s.url, runCatching { s.langTag }.getOrNull()) }, { l -> add(link(p.name, l, subs)) })
        }
    }

    private suspend fun <T> guard(ms: Long, f: suspend () -> T?): T? = withContext(Dispatchers.IO) {
        try { withTimeoutOrNull(ms) { f() } } catch (e: CancellationException) { throw e } catch (t: Throwable) { Log.w("ArmageddonPlay", "eklenti hatası: $t"); null }
    }

    companion object {
        const val PRE = "cs:"
        fun poster(p: Provider, r: SearchResponse, wide: Boolean) = Poster(PRE + p.name, r.url, r.name, r.posterUrl, listOfNotNull(year(r)?.toString(), r.score?.toDouble(10)?.takeIf { it > 0 }?.let { "%.1f".format(java.util.Locale.ROOT, it) }).joinToString(" • "), wide, kind(r))
        private fun kind(r: SearchResponse) = when (r.type) { null -> null; TvType.Live -> "live"; TvType.Movie, TvType.AnimeMovie, TvType.Documentary, TvType.Torrent -> "movie"; else -> "series" }
        private fun year(r: SearchResponse) = when (r) { is MovieSearchResponse -> r.year; is TvSeriesSearchResponse -> r.year; is AnimeSearchResponse -> r.year; else -> null }

        fun meta(type: String, url: String, r: LoadResponse): MetaInfo {
            val dub = (r as? AnimeLoadResponse)?.episodes?.filter { it.value.isNotEmpty() }
            val eps: List<Pair<String, com.lagradost.cloudstream3.Episode>> = when (r) {
                is TvSeriesLoadResponse -> r.episodes.map { "" to it }
                is AnimeLoadResponse -> dub!!.flatMap { (d, l) -> l.map { (if (dub.size > 1) d.name else "") to it } }
                else -> emptyList()
            }
            val list = eps.mapIndexed { n, (d, e) -> Ep(e.data, listOf(e.name.orEmpty(), if (d == "Dubbed") "(Dub)" else if (d == "Subbed") "(Sub)" else "").filter { it.isNotEmpty() }.joinToString(" "), e.season ?: 1, e.episode ?: (n + 1), e.posterUrl, e.description.orEmpty(), "") }
                .distinctBy { it.id }.sortedWith(compareBy({ if (it.season == 0) Int.MAX_VALUE else it.season }, { it.no }))
            val one = when (r) { is MovieLoadResponse -> r.dataUrl; is LiveStreamLoadResponse -> r.dataUrl; else -> null }
            return MetaInfo(type, url, r.name, r.posterUrl, r.backgroundPosterUrl, r.plot.orEmpty().replace(Regex("<[^>]+>"), " ").trim(),
                listOfNotNull(r.year?.toString(), r.duration?.takeIf { it > 0 }?.let { "$it dk" }, r.score?.toDouble(10)?.takeIf { it > 0 }?.let { "★ %.1f".format(java.util.Locale.ROOT, it) }),
                r.tags.orEmpty(), r.actors.orEmpty().map { it.actor.name }.take(6), list, one, r is LiveStreamLoadResponse, r is TorrentLoadResponse || (one == null && list.isEmpty()))
        }
        fun link(addon: String, l: ExtractorLink, subs: List<Sub>): Streams {
            if (l.type == ExtractorLinkType.TORRENT || l.type == ExtractorLinkType.MAGNET) return Streams(emptyList(), 1)
            if (!l.url.startsWith("http://") && !l.url.startsWith("https://")) return Streams(emptyList(), 0)
            val q = Qualities.getStringByInt(l.quality)
            val head = l.headers + if (l.referer.isNotEmpty() && l.headers.keys.none { it.equals("referer", true) }) mapOf("Referer" to l.referer) else emptyMap()
            return Streams(listOf(stream(addon, listOf(l.name, q).filter { it.isNotEmpty() }.joinToString(" • "), if (l.source != l.name) l.source else "", l.url, head, subs)), 0)
        }
    }
}

/** Çerezler yalnız bellekte durur, uygulama kapanınca silinir. */
private class Cookies : okhttp3.CookieJar {
    private val m = java.util.concurrent.ConcurrentHashMap<String, okhttp3.Cookie>()
    override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) { cookies.forEach { m[it.domain + it.path + it.name] = it } }
    override fun loadForRequest(url: okhttp3.HttpUrl) = m.values.filter { it.expiresAt > System.currentTimeMillis() && it.matches(url) }
}
