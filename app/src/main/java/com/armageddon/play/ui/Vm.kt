package com.armageddon.play.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.armageddon.play.App
import com.armageddon.play.R
import com.armageddon.play.data.*
import com.armageddon.play.plug.Kind
import com.armageddon.play.plug.Plug
import com.armageddon.play.plug.Repo
import com.armageddon.play.plug.Repos
import com.armageddon.play.plug.Cloud
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** [film]: Film ve Dizi bölümünün sekmeleri; ötekiler Kitaplığım'ın. */
enum class Tab(val label: Int, val film: Boolean = false) {
    HOME(R.string.tab_home), VIDEO(R.string.tab_video), MUSIC(R.string.tab_music), LIVE(R.string.tab_live),
    FHOME(R.string.tab_home, true), FILMS(R.string.movies, true), SERIES(R.string.series, true), FLIVE(R.string.tab_live, true), MYLIST(R.string.my_list, true), FIND(R.string.tab_find, true),
}
enum class Group { ALBUM, ARTIST, PLAYLIST }

sealed interface Screen {
    data object Main : Screen
    data object Player : Screen
    data object Now : Screen
    data object Search : Screen
    data object Settings : Screen
    data object SubStyle : Screen
    data object Equalizer : Screen
    data object LiveLists : Screen
    data object Addons : Screen
    data object Computers : Screen
    data object Receive : Screen
    data object Remote : Screen
    data object Guide : Screen
    /** Tercih edilen ses ve altyazı dilleri. */
    data object Languages : Screen
    /** Film ana sayfasındaki sıralar. */
    data object HomeLayout : Screen
    data object Privacy : Screen
    data object Licenses : Screen
    /** Kim izliyor? */
    data object Who : Screen
    /** Profil ekleme ve düzenleme; bilgiler [Vm.draft] içinde durur. */
    data object PersonEdit : Screen
    /** Bölüme ya da [film] boşsa [who] kişisine şifre koyma. */
    data class PinSet(val film: Boolean?, val who: String = "") : Screen
    /** Telefonda Canlı TV sekmesi varken arama ayrı sayfada açılır. */
    data object Find : Screen
    data object Updates : Screen
    data object News : Screen
    /** Tarayıcıdan ekleme sayfasının adresi ve şifresi. */
    data object Web : Screen
    data object SyncPage : Screen
    data object SubAccount : Screen
    data class Folder(val path: String, val name: String) : Screen
    /** [computer] boşsa bu cihazdaki klasör. */
    data class Browse(val computer: String?, val path: String, val name: String) : Screen
    data class Songs(val group: Group, val id: String, val title: String) : Screen
    data class Details(val type: String, val id: String, val name: String) : Screen
    /** Film ya da bölüm için kaynak seçimi. */
    data class Sources(val type: String, val id: String, val name: String, val video: String) : Screen
    data class All(val catalog: Catalog, val title: String) : Screen
    /** Koleksiyondaki bir karo. */
    data class Shelf(val url: String, val shelf: String, val tile: String) : Screen
    /** Bir CloudStream kaynağının bütün bölümleri. */
    data class CloudPage(val provider: String) : Screen
    /** Bir CloudStream kaynağının ana sayfa bölümü. */
    data class CloudAll(val provider: String, val name: String, val data: String, val wide: Boolean) : Screen
    /** Nuvio ya da CloudStream deposu. */
    data class RepoPage(val url: String) : Screen
    /** [item] boşsa yalnız kumanda ya da liste gönderme için bağlanır. */
    data class Send(val item: Item?, val command: String = "play", val data: String = "") : Screen
}

class Vm(a: Application) : AndroidViewModel(a) {
    val app = a as App
    val prefs get() = app.prefs
    val stack = mutableStateListOf<Screen>(Screen.Main)
    val screen get() = stack.last()
    /** Eklenti ya da depo eklenmeden Film ve Dizi bölümü yoktur. */
    fun hasFilm() = app.addons.all.value.isNotEmpty() || app.repos.all.value.isNotEmpty()
    var film by mutableStateOf(prefs.value.film && hasFilm())
    val start get() = if (film) Tab.FHOME else Tab.HOME
    var tab by mutableStateOf(start)
    fun profile(f: Boolean) { val x = f && hasFilm(); prefs.update { it.copy(film = x, chosen = true) }; if (x != film) film = x; home() }
    /** Düzenlenen profil. */
    var draft by mutableStateOf<Draft?>(null)
    /** Bölüm seçme penceresi. */
    var sections by mutableStateOf(false)
    /** Başka kişiye geçer. Şifresi varsa önce o sorulur. */
    fun be(id: String) {
        app.engine.save(); app.me.film = film; tune?.cancel(); now = null; zap = null; filmNew = false
        if (id != app.me.id) app.be(id)
        lastFocus.clear(); stale(); val f = app.me.film && hasFilm()
        prefs.update { it.copy(film = f, chosen = true) }; film = f; home(); syncClouds()
    }
    /** Eklentilerdeki canlı kanallar: gezinilen liste, açılmakta olan kanal ve işi. */
    var zap by mutableStateOf<Zap?>(null); var opening by mutableStateOf<Poster?>(null); var tune: kotlinx.coroutines.Job? = null; var tuneAt = 0
    /** İlk eklenti eklendi; ikinci bölüm bir kez tanıtılır. */
    var filmNew by mutableStateOf(false)
    val work get() = viewModelScope
    /** Uygulama yeni açıldı; seçme ekranı ve yenilikler yalnız o zaman sorulur. */
    var cold = true
    /** 1.3.0'dan eski sürümden gelen kullanıcı. */
    val upgraded = prefs.value.guideDone
    var now by mutableStateOf<Now?>(null)
    /** VLC'de açılacak video; etkinlik görünce gönderir. */
    var toVlc by mutableStateOf<Pair<Item, Long>?>(null)
    var askPlayer by mutableStateOf<Triple<List<Item>, Int, Long?>?>(null)
    val hasVlc get() = runCatching { app.packageManager.getPackageInfo(VLC, 0) }.isSuccess
    /** Öteki cihazdan gelip onay bekleyen kaynaklar: cihazın adı ve içerik. */
    var syncAsk by mutableStateOf<Pair<String, JSONObject>?>(null)
    var installUpdate by mutableStateOf<android.content.Intent?>(null)
    /** TV'de "şifremi unuttum" açıkken eşleşmiş telefon kilidi kaldırabilir. */
    var forgot by mutableStateOf(false)
    val fromNotice = mutableStateOf(false)
    init { app.engine.onFail = { i -> nextSource(i) }; app.engine.onEnd = { if (now?.next != null && now?.stay == false && prefs.value.autoNext) goNext() } }
    var musicPage by mutableIntStateOf(0)
    var clips by mutableStateOf<List<Clip>?>(null)
    var tracks by mutableStateOf<List<Track>?>(null)
    var canVideo by mutableStateOf(app.library.canVideo)
    var canAudio by mutableStateOf(app.library.canAudio)
    var roots by mutableStateOf<List<Root>>(emptyList())
    var pip by mutableStateOf(false)
    /** Bir bağlantıdan gelen eklenti adresi; kullanıcı onaylamadan eklenmez. */
    var askAddon by mutableStateOf<String?>(null)
    var addLive by mutableStateOf(false)
    var addAddon by mutableStateOf(false)
    var guidePage by mutableIntStateOf(0)
    val lastFocus = HashMap<Any, String>()
    /** Ekranların kaydırma konumu ve seçimleri; ayrıntıdan dönünce liste yerinde durur. */
    private val kept = HashMap<String, Any>()
    @Suppress("UNCHECKED_CAST") fun <T : Any> keep(k: String, make: () -> T): T = kept.getOrPut(k, make) as T
    fun forget(prefix: String) { kept.keys.removeAll { it.startsWith(prefix) } }

    private val rows = HashMap<String, Deferred<List<Poster>>>(); private var rowsAt = 0L
    /** Kataloğun ilk sayfası; aynı satır bir kez istenir, üç saatte bir yenilenir. */
    suspend fun row(a: Addon, c: Catalog, genre: String? = null): List<Poster> {
        val now = System.currentTimeMillis(); if (now - rowsAt > 3 * 3_600_000L) { rows.clear(); rowsAt = now }
        val k = c.addon + "|" + c.type + "|" + c.id + "|" + genre
        val l = rows.getOrPut(k) { viewModelScope.async(Dispatchers.IO) { runCatching { AddonApi.catalog(a, c, genre = genre) }.getOrDefault(emptyList()) } }.await()
        if (l.isEmpty()) rows.remove(k)
        return l
    }
    private val metas = object : LinkedHashMap<String, Deferred<MetaInfo?>>(32, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Deferred<MetaInfo?>>?) = size > 40 }
    suspend fun meta(type: String, id: String): MetaInfo? {
        val k = "$type|$id"
        val m = metas.getOrPut(k) { viewModelScope.async { if (type.startsWith(Cloud.PRE)) { app.cloud.sync(); app.cloud.meta(type, id) } else withContext(Dispatchers.IO) { AddonApi.meta(app.addons.state.value, type, id, app.lang == "tr") } } }.await()
        if (m == null) metas.remove(k)
        return m
    }
    /** Eklentiler değişince eski sonuçlar atılır. */
    fun stale() { rows.clear(); metas.clear(); cloudRows.clear(); kept.clear() }
    /** Canlı kanalın ayrıntı sayfası yoktur, hemen oynar. */
    fun open(p: Poster) { if (p.isLive) channel(listOf(p), 0) else open(Screen.Details(p.type, p.id, p.name)) }
    val cloudRows = HashMap<String, List<com.armageddon.play.plug.Row>>()
    /** Şu an indirilen eklentiler. */
    val installing = mutableStateMapOf<String, Boolean>()
    fun install(r: Repo, l: List<Plug>) { l.filter { installing[r.url + it.id] == null }.also { x -> x.forEach { installing[r.url + it.id] = true } }.let { x ->
        viewModelScope.launch {
            var bad = 0; var last: Throwable? = null
            x.forEach { p -> withContext(Dispatchers.IO) { runCatching { app.repos.install(r, p) } }.onFailure { bad++; last = it }; installing.remove(r.url + p.id) }
            app.cloud.sync()
            if (bad == 0) app.say(if (x.size == 1) R.string.plug_installed else R.string.plugs_installed, if (x.size == 1) x[0].name else x.size) else if (x.size == 1) app.messages.tryEmit(app.why(last!!)) else app.say(R.string.plugs_failed, bad)
        }
    } }
    fun uninstall(r: Repo, p: Plug) = viewModelScope.launch { withContext(Dispatchers.IO) { app.repos.uninstall(r, p) }; app.cloud.sync() }
    fun refresh(r: Repo) = work({ app.repos.refresh(r) }) { n -> viewModelScope.launch { app.cloud.sync() }; if (n > 0) app.say(R.string.plugs_updated, n) else app.say(R.string.repo_fresh) }
    /** Depoyu ekler. Nuvio betikleri kapalı ortamda çalıştığı için hemen açılır; CloudStream'de kullanıcı seçer. */
    fun addRepo(r: Repo, show: Boolean = true) { val first = !hasFilm(); app.repos.put(r); stale(); if (first && prefs.value.guideDone) filmNew = true else app.say(R.string.addon_added, r.name); if (show) open(Screen.RepoPage(r.url)); if (r.kind == Kind.NUVIO) install(r, r.plugs.filter { !it.down }) }
    fun removeRepo(r: Repo) = viewModelScope.launch { withContext(Dispatchers.IO) { app.repos.remove(r) }; app.cloud.sync(); stack.removeAll { it == Screen.RepoPage(r.url) } }

    fun syncClouds() { viewModelScope.launch { app.cloud.sync() } }
    fun checkAll() { work({ app.health.all() }) { stale(); syncClouds() } }
    fun checkOne(x: Any) { work({ when (x) { is Addon -> app.health.addon(x); is Repo -> app.health.repo(x); is Extra -> app.health.extra(x) } }) { stale(); syncClouds() } }
    /** Tarayıcı sayfasından: ekran değişmeden ekler. */
    fun addQuiet(x: Any) { if (x is Repo) addRepo(x, false) else add(x, false) }
    /** [find] ne bulduysa ekler. */
    fun add(x: Any?, show: Boolean = true) { when (x) {
        is Repo -> addRepo(x, show)
        is Addon -> { val first = !hasFilm(); app.addons.put(x); stale(); if (first && prefs.value.guideDone) filmNew = true else app.say(R.string.addon_added, x.name) }
        is Extra -> { app.extras.put(x); app.say(R.string.addon_added, x.name) }
    } }

    /** Canlı TV yalnız kullanıcı liste ekleyince görünür. */
    fun tabs(live: List<LiveList>, film: Boolean = this.film, channels: Boolean = false, tv: Boolean = false) = Tab.entries.filter { it.film == film && (it != Tab.LIVE || live.isNotEmpty()) && (it != Tab.FLIVE || channels) && (it != Tab.FIND || !channels || tv) }
    /** Eklentilerde arama: sekmesi varsa sekme, yoksa sayfa. */
    fun find(tv: Boolean) { if (tv || !hasLive()) home(Tab.FIND) else open(Screen.Find) }
    fun hasLive() = app.addons.state.value.any { a -> a.catalogs.any(::liveCatalog) } || app.cloud.providers.value.any { it.live && it.rows.isNotEmpty() }

    fun open(s: Screen) { if (screen != s) stack.add(s) }
    fun back() {
        if (screen == Screen.Player) app.engine.stop()
        if (stack.size > 1) stack.removeAt(stack.lastIndex) else tab = start
    }
    val canGoBack get() = stack.size > 1 || tab != start
    fun home(t: Tab = start, s: Screen? = null) { if (screen == Screen.Player) app.engine.stop(); while (stack.size > 1) stack.removeAt(stack.lastIndex); tab = t; if (s != null) stack.add(s) }

    fun reload() = viewModelScope.launch {
        canVideo = app.library.canVideo; canAudio = app.library.canAudio
        val c = withContext(Dispatchers.IO) { app.library.videos() }; if (c != clips) clips = c
        val t = withContext(Dispatchers.IO) { app.library.tracks() }; if (t != tracks) tracks = t
        roots = withContext(Dispatchers.IO) { runCatching { app.library.roots(app.loc.getString(R.string.internal_storage)) }.getOrDefault(emptyList()) }
    }

    fun play(list: List<Item>, at: Int, from: Long? = null) {
        val i = list.getOrNull(at) ?: return
        if (i.audio) { app.music.play(list.filter { it.audio }, list.filter { it.audio }.indexOf(i)); open(Screen.Now); return }
        if (!i.live && !screenIsVlcProof(i) && hasVlc) when (prefs.value.playWith) { PlayWith.VLC -> { vlc(i, from); return }; PlayWith.ASK -> { askPlayer = Triple(list, at, from); return }; else -> {} }
        playHere(list, i, from)
    }
    private fun screenIsVlcProof(i: Item) = i.key.startsWith("tv:")
    fun vlc(i: Item, from: Long? = null) { app.music.pause(); toVlc = i to (from ?: app.watch.get(i.key)?.position ?: 0) }
    fun playHere(list: List<Item>, i: Item, from: Long?) {
        app.music.pause()
        app.engine.open(list.filter { !it.audio }, list.filter { !it.audio }.indexOf(i), from)
        open(Screen.Player); follow(i)
        if (!i.live) Meta.parse(i.meta)?.let { (t, _, v) -> findSubs(i, t, v) }
    }
    /** Aynı klasördeki videolar sıraya girer; bölümler birbirini izler. */
    fun playClip(c: Clip) { val l = clips.orEmpty().filter { it.folderPath == c.folderPath }.sortedWith { a, b -> natural(a.title, b.title) }.ifEmpty { listOf(c) }; play(l.map { it.item() }, l.indexOfFirst { it.id == c.id }.coerceAtLeast(0)) }
    fun play(w: Watched) = (clips?.firstOrNull { it.path == w.item.url }?.let { playClip(it) } ?: play(listOf(w.item), 0))
    fun songs(list: List<Track>, at: Int, mix: Boolean = false) { app.music.play(list.map { it.item() }, at, mix) }

    /** Eklentilerin altyazıları film açıldıktan sonra listeye gelir. */
    fun findSubs(i: Item, type: String, id: String) = viewModelScope.launch {
        if (app.engine.item?.key == i.key) app.engine.awaitSubs()
        val l = withContext(Dispatchers.IO) { AddonApi.subtitles(app.addons.state.value, type, id) }
        if (app.engine.item?.key == i.key) app.engine.offerSubs(l)
    }

    fun openUri(u: Uri, mime: String?) {
        if (u.scheme == "stremio" || u.scheme == "cloudstreamrepo") { askAddon = u.toString(); return }
        val name = runCatching { if (u.scheme == "content") app.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } else null }.getOrNull() ?: u.lastPathSegment?.substringAfterLast('/') ?: u.toString()
        val sound = mime?.startsWith("audio/") == true && !mime.contains("mpegurl") || (mime == null && isAudio(name))
        // Galeriden gelen video kitaplıktaki dosyadır; yolu bilinince yanındaki altyazı ve kaldığın yer de bulunur.
        val path = if (u.scheme == "file") u.path else if (u.authority == android.provider.MediaStore.AUTHORITY) runCatching { app.contentResolver.query(u, arrayOf("_data"), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()?.takeIf { java.io.File(it).canRead() } else null
        val url = path ?: u.toString()
        play(listOf(Item("f:$url", name.substringBeforeLast('.'), url, audio = sound, art = if (sound || u.scheme?.startsWith("http") == true) null else u.toString())), 0)
    }

    /** TV'de telefondan gelen komutlar. */
    fun command(o: JSONObject) {
        val e = app.engine
        when (o.optString("c")) {
            "play" -> {
                val i = Item.of(o)
                // Telefon yalnız ağ adresi oynatabilir; bu cihazın dosyalarına erişemez.
                if (i.online) { app.music.pause(); e.open(listOf(i.copy(key = "tv:" + i.key, audio = false, subs = i.subs.filter { it.url.startsWith("http") })), 0, o.optLong("pos")); stack.remove(Screen.Player); stack.add(Screen.Player); follow(e.item) }
            }
            "toggle" -> e.toggle(); "seek" -> e.seek(o.optLong("v")); "skip" -> e.seek(e.position + o.optLong("v"))
            "sub" -> { val u = o.optString("url"); if (u.startsWith("http") && e.item != null) viewModelScope.launch { val i = e.item!!; runCatching { withContext(Dispatchers.IO) { app.submem.put(i.key, Sub(o.optString("name").ifEmpty { "altyazi.srt" }, ""), Net.bytes(u, 8L shl 20)) } }.onSuccess { s -> if (e.item === i) { e.addSub(s); app.say(R.string.sub_added) } }.onFailure { app.say(R.string.sub_failed) } } }
            "resetlock" -> if (forgot) { app.locks.clear(true); app.locks.clear(false); app.clearPin(app.me.id); forgot = false; app.say(R.string.lock_removed) }
            "stop" -> if (screen == Screen.Player) back()
            "list" -> work({ app.live.add(o.optString("name"), o.getString("url")) }) { app.say(R.string.list_added, it.name) }
            "addon" -> work({ find(o.getString("url")) }) { add(it, screen != Screen.Player) }
        }
    }
    /** Yazılan adreste ne olduğunu içeriğinden anlar: [Repo], Stremio [Addon] ya da koleksiyon ve rozet dosyası [Extra]. */
    fun find(input: String): Any {
        if (input.trim().startsWith("stremio://", true)) return AddonApi.load(input)
        if (Repos.isCode(input) || input.trim().startsWith("cloudstreamrepo", true)) return Repos.load(input)
        val u = if ("://" in input) input.trim() else "https://" + input.trim()
        runCatching { return Repos.load(u) }
        val path = u.substringBefore('?').substringBefore('#')
        if (path.endsWith(".json", true) && !path.endsWith("/manifest.json", true)) return Extra.load(u)
        return AddonApi.load(input)
    }
    fun <T> work(f: suspend () -> T, done: (T) -> Unit) = viewModelScope.launch { runCatching { withContext(Dispatchers.IO) { f() } }.onSuccess(done).onFailure { app.messages.tryEmit(app.why(it)) } }

    // Telefon-TV eşitlemesi: telefon başlatır, TV yanıtlar.
    private var loop: kotlinx.coroutines.Job? = null
    private val syncLink by lazy { PhoneLink(app) }
    var syncNote by mutableStateOf<Pair<String, Long>?>(app.getSharedPreferences("sync", 0).let { p -> p.getString("who", null)?.let { it to p.getLong("when", 0) } }); private set
    var syncBusy by mutableStateOf(false); private set
    private fun mayFilm() = prefs.value.syncFilm
    private fun noted(who: String) { val t = System.currentTimeMillis(); app.getSharedPreferences("sync", 0).edit().putString("who", who).putLong("when", t).apply(); app.mainExecutorCompat.execute { syncNote = who to t } }
    private fun taken(n: Int) { if (n > 0) viewModelScope.launch { stale(); app.cloud.sync() } }
    private fun hold(who: String): (JSONObject) -> Unit = { d -> if (prefs.value.syncSources == 0) app.mainExecutorCompat.execute { syncAsk = who to d } }
    /** TV tarafı. */
    fun onSync(o: JSONObject): JSONObject {
        if (!prefs.value.sync) return JSONObject()
        val film = mayFilm() && o.optBoolean("film", true)
        // İkinci tur: yalnız eksik profil resimleri gider gelir.
        if (o.has("files")) { app.sync.takeFiles(o.optJSONObject("files")); return JSONObject().put("files", app.sync.files(o.optJSONArray("want").strings())) }
        val new = o.optInt("v") >= 2
        if (new || o.has("data")) taken(app.sync.unpack(o, System.currentTimeMillis() - o.optLong("now"), film, prefs.value.syncSources == 1, hold(o.optString("name"))))
        noted(o.optString("name"))
        return app.sync.pack(film).put("now", System.currentTimeMillis()).put("film", film)
    }
    private fun syncWith(d: TvDevice) {
        val name = syncLink.connect(d.host, d.port, d.id, null)
        try {
            val r = syncLink.sync(app.sync.pack(mayFilm()).put("name", android.os.Build.MODEL).put("now", System.currentTimeMillis()).put("film", mayFilm()))
            if (r.has("now")) {
                taken(app.sync.unpack(r, System.currentTimeMillis() - r.optLong("now"), mayFilm() && r.optBoolean("film", true), prefs.value.syncSources == 1, hold(name)))
                val theirs = r.optJSONArray("want").strings(); val mine = app.sync.missing()
                if (r.optInt("v") >= 2 && (theirs.isNotEmpty() || mine.isNotEmpty())) app.sync.takeFiles(syncLink.sync(JSONObject().put("files", app.sync.files(theirs)).put("want", org.json.JSONArray(mine))).optJSONObject("files"))
                noted(name)
            }
        } finally { syncLink.close() }
    }
    fun answerSync(yes: Boolean) { val x = syncAsk ?: return; syncAsk = null; prefs.update { it.copy(syncSources = if (yes) 1 else 2) }; if (yes) work({ app.sync.merge(x.second, 0, true, true, x.second.optString("who")) {} }) { taken(1); app.say(R.string.sources_taken) } }
    fun awake() {
        if (loop?.isActive == true || app.isTv) return
        loop = viewModelScope.launch {
            if (!prefs.value.sync || syncLink.paired == 0) return@launch
            val finder = TvFinder(app); finder.start()
            try {
                var last = 0L; var seen = -1
                while (true) {
                    val v = app.watch.version.value; val t = System.currentTimeMillis()
                    val d = finder.found.value.firstOrNull { syncLink.knows(it.id) }
                    if (d != null && app.caster.item == null && (t - last > 90_000 || (v != seen && t - last > 15_000)) && app.engine.playing.not()) { syncBusy = true; val ok = runCatching { withContext(Dispatchers.IO) { syncWith(d) } }.isSuccess; syncBusy = false; last = System.currentTimeMillis() - if (ok) 0 else 60_000; seen = app.watch.version.value }
                    kotlinx.coroutines.delay(4000)
                }
            } finally { finder.stop() }
        }
    }
    fun asleep() { loop?.cancel(); loop = null; Thread { runCatching { app.sync.mark() } }.start() }
    fun syncNow() { asleep(); awake() }
    override fun onCleared() { app.engine.onFail = null; app.engine.onEnd = null }
    companion object { const val VLC = "org.videolan.vlc" }
}

/** Şifre unutulunca son çare: bölümün kendisi silinir, kilit kalkar. Telefondaki dosyalara dokunulmaz. */
fun Vm.wipe(film: Boolean) = work({ clean(film, app.people.state.value.size == 1 || app.me.own); app.locks.clear(film); app.sync.forget(app.me.id) }) { stale(); app.say(R.string.lock_removed) }
private fun Vm.clean(film: Boolean, sources: Boolean) {
    if (film) { if (sources) { app.addons.all.value.forEach { app.addons.remove(it) }; app.repos.all.value.forEach { app.repos.remove(it) }; app.extras.state.value.forEach { app.extras.remove(it) } }; app.mylist.clear(); app.channels.clear() }
    else { if (sources) { app.live.all.value.forEach { app.live.remove(it) }; app.computers.state.value.forEach { app.computers.remove(it) }; app.playlists.state.value.forEach { app.playlists.remove(it.id) } }; app.me.favs.clear() }
    app.watch.clear(film)
}
/** Profil şifresi unutuldu: kişinin kayıtları silinir. Başka profil de varsa ortak eklentiler ve listeler kalır. */
fun Vm.wipePerson() { val id = app.me.id; val only = app.people.state.value.size == 1
    if (id.isNotEmpty()) { be(""); app.drop(id); open(Screen.Who) } else work({ clean(true, only); clean(false, only); app.locks.clear(true); app.locks.clear(false); app.clearPin(""); app.sync.forget() }) { stale(); app.say(R.string.lock_removed) }
}
/** Düzenlenen profil; kaydedilene kadar yalnız burada durur. [id] boş değilse var olan, null ise yeni profildir. */
class Draft(val id: String?, p: Person) {
    var name by mutableStateOf(p.name); var icon by mutableStateOf(p.icon); var anim by mutableStateOf(p.anim); var back by mutableStateOf(p.back); var own by mutableStateOf(p.own); var pin by mutableStateOf(false)
    fun person(id: String) = Person(id, name.trim(), icon, anim, back, own && id.isNotEmpty())
}
fun Vm.editPerson(p: Person?) { draft = if (p != null) Draft(p.id, p) else Draft(null, Person("", "", app.people.state.value.map { it.icon }.let { used -> FACES.firstOrNull { it !in used } ?: FACES[0] })); open(Screen.PersonEdit) }
fun Vm.savePerson() {
    val d = draft ?: return; val new = d.id == null; val p = d.person(d.id ?: app.people.fresh())
    app.people.put(p); val b = app.box(p.id); val turned = b.own != p.own; b.own = p.own; draft = null; back()
    if (d.pin) open(Screen.PinSet(null, p.id))
    if (turned && p.id == app.me.id) { film = film && hasFilm(); prefs.update { it.copy(film = film) }; stale(); syncClouds(); if (vmTabGone()) tab = start }
    val used = app.people.state.value.flatMap { it.pictures }.toSet(); work.launch(Dispatchers.IO) { app.pics.sweep(used) }
    if (new) app.say(R.string.person_added, p.name)
}
private fun Vm.vmTabGone() = tab.film != film
fun Vm.removePerson(id: String) { val me = id == app.me.id; draft = null; if (me) { be(""); app.drop(id); open(Screen.Who) } else { app.drop(id); back() }; app.say(R.string.person_removed) }
