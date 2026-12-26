package com.armageddon.play.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.armageddon.play.R
import com.armageddon.play.data.*
import com.armageddon.play.plug.Cloud
import kotlinx.coroutines.*

/** Bir film ya da bölüm için bulunan kaynaklar. Aramadan çıkılsa da sürer, oynatıcı da buradan okur. */
class Found {
    var streams by mutableStateOf<List<Stream>>(emptyList()); var torrents by mutableIntStateOf(0); var busy by mutableStateOf(false); private var at = 0L; private var job: Job? = null
    /** Bağlantıların ömrü kısa olabildiği için on dakika sonra yeniden aranır. */
    fun start(scope: CoroutineScope, again: Boolean = false, find: suspend ((Streams) -> Unit) -> Unit) {
        if (job?.isActive == true || (!again && streams.isNotEmpty() && System.currentTimeMillis() - at < 600_000)) return
        streams = emptyList(); torrents = 0; busy = true
        job = scope.launch { try { find { r -> streams = (streams + r.list).distinctBy { it.url }; torrents += r.torrents } } finally { busy = false; at = System.currentTimeMillis() } }
    }
}
/** Oynayan film ya da bölüm: bilgisi, öteki kaynakları, sonraki bölümü. */
class Now(val type: String, val id: String, val video: String, val meta: MetaInfo, val found: Found) {
    val tried = HashSet<String>()
    val episode = meta.episodes.firstOrNull { it.id == video }
    val next: Episode? = episode?.let { e -> meta.episodes.getOrNull(meta.episodes.indexOf(e) + 1)?.takeIf { it.season > 0 } }
    /** Kullanıcı bu bölüm için geçişi iptal etti. */
    var stay by mutableStateOf(false)
}
fun epName(e: Episode) = "S%02d E%02d".format(java.util.Locale.ROOT, e.season, e.no)
fun filmItem(m: MetaInfo, type: String, id: String, video: String, st: Stream): Item {
    val ep = m.episodes.firstOrNull { it.id == video }
    return Item(watchKey(m, ep, video), if (ep != null) m.name + " • " + epName(ep) else m.name, st.url, ep?.title ?: m.info.firstOrNull().orEmpty(), live = m.type == "tv" || m.live, group = if (m.live) m.info.firstOrNull().orEmpty() else "", headers = st.headers, art = ep?.thumb ?: m.background ?: m.poster, ua = st.ua, referer = st.referer, subs = st.subs, meta = Meta.of(type, id, video), poster = m.poster, speech = if (Marks.of(st).trAudio) "tr" else null)
}
/** Sonraki bölümde şimdikine en çok benzeyen kaynak: aynı eklenti, aynı görüntü ve ses. */
fun alike(now: Stream?, l: List<Stream>): Stream? {
    val r = ranked(l).filter { !it.stream.external }; if (now == null) return r.firstOrNull()?.stream
    val m = Marks.of(now); fun name(s: Stream) = foldText(s.name).filter { it.isLetter() }
    return r.maxByOrNull { x -> (if (x.stream.addon == now.addon) 8 else 0) + (if (x.marks.quality == m.quality) 4 else 0) + (if (x.marks.trAudio == m.trAudio) 6 else 0) + (if (name(x.stream) == name(now)) 3 else 0) - (if (x.marks.cam) 9 else 0) }?.stream
}

fun Vm.found(type: String, id: String, video: String): Found = keep("kaynak|$type$id$video") { Found() }
fun Vm.search(n: Now, again: Boolean = false) = n.found.start(work, again) { add -> findStreams(this, n.type, n.id, n.meta, n.video, add) }

/** Eklentiden gelen bir şey açılınca bilgisi arkadan hazırlanır. */
fun Vm.follow(i: Item?) {
    val p = Meta.parse(i?.meta); if (p == null) { now = null; return }
    if (now?.type == p[0] && now?.id == p[1] && now?.video == p[2]) return
    now = null
    work.launch { val m = meta(p[0], p[1]) ?: return@launch; if (app.engine.item?.meta == i!!.meta) now = Now(p[0], p[1], p[2], m, found(p[0], p[1], p[2])).also { it.tried += i.url } }
}
/** Kaynak açılmadı: sıradakini dener. En çok altı kaynak denenir. */
fun Vm.nextSource(i: Item): Boolean {
    if (!prefs.value.autoSource || Meta.parse(i.meta) == null) return false
    work.launch {
        repeat(60) { if (now == null && app.engine.item === i) delay(250) }
        val n = now
        if (n == null || app.engine.item !== i) { if (app.engine.item === i) app.engine.giveUp(); return@launch }
        n.tried += i.url
        if (n.tried.size > 6) { app.engine.giveUp(); return@launch }
        search(n)
        // Türkçe dublaj seçildiyse yerine önce başka bir dublaj denenir.
        val voice = n.found.streams.firstOrNull { it.url == i.url }?.let { Pickable(it, Marks.of(it)).voice }
        var s: Stream? = null
        for (k in 0 until 120) { s = ranked(n.found.streams).filter { !it.stream.external && it.stream.url !in n.tried }.let { l -> l.firstOrNull { it.voice == voice } ?: l.firstOrNull() }?.stream; if (app.engine.item !== i || (s != null && (k > 8 || !n.found.busy)) || !n.found.busy) break; delay(250) }
        if (app.engine.item !== i) return@launch
        if (s == null) { app.engine.giveUp(); return@launch }
        app.say(R.string.trying_next); n.tried += s.url; app.engine.swap(filmItem(n.meta, n.type, n.id, n.video, s))
    }
    return true
}
fun Vm.pickSource(s: Stream) { val n = now ?: return; n.tried += s.url; app.engine.swap(filmItem(n.meta, n.type, n.id, n.video, s)) }

/** Bölüm bitmeye yakın sonrakinin kaynakları aranmaya başlar. */
fun Vm.prepareNext() { val n = now ?: return; val e = n.next ?: return; val f = found(n.type, n.id, e.id); f.start(work) { add -> findStreams(this, n.type, n.id, n.meta, e.id, add) } }
fun Vm.goNext() {
    val n = now ?: return; val e = n.next ?: return; val i = app.engine.item ?: return
    if (app.engine.duration > 0) app.watch.save(i, app.engine.duration, app.engine.duration)
    val f = found(n.type, n.id, e.id); val like = n.found.streams.firstOrNull { it.url == i.url }
    prepareNext(); n.stay = true; app.engine.pause(); app.say(R.string.next_loading)
    work.launch {
        for (k in 0 until 100) { if (!f.busy || (k > 24 && f.streams.any { !it.external })) break; delay(250) }
        if (app.engine.item !== i || screen != Screen.Player) return@launch
        val s = alike(like, f.streams)
        if (s == null) { back(); open(Screen.Sources(n.type, n.id, n.meta.name, e.id)); return@launch }
        val x = filmItem(n.meta, n.type, n.id, e.id, s); now = Now(n.type, n.id, e.id, n.meta, f).also { it.tried += s.url }
        lastFocus["ep" + n.id] = e.id
        // Bölümlere geri dönülünce kaynak sayfası da yeni bölümün olur.
        val at = stack.indexOfLast { it is Screen.Sources }; if (at >= 0) stack[at] = Screen.Sources(n.type, n.id, n.meta.name, e.id)
        app.engine.open(listOf(x), 0, null); findSubs(x, n.type, e.id)
    }
}

/** Eklentilerden gelen kanalların listesi; yukarı ve aşağı tuşları bunun içinde gezer. */
class Zap(val list: List<Poster>, val at: Int)
/** Canlı kanal veren katalog. */
fun liveCatalog(c: Catalog) = (c.type == "tv" || c.type == "channel") && (!c.needs || c.byGenre)
@Composable
fun hasLive(vm: Vm): Boolean { val a by vm.app.addons.state.collectAsState(); val c by vm.app.cloud.providers.collectAsState(); return remember(a, c) { a.any { x -> x.catalogs.any(::liveCatalog) } || c.any { it.live && it.rows.isNotEmpty() } } }

/** Kanalı arar ve ilk çalışan kaynağı hemen oynatır. Oynatıcıdayken yeni kanal bulunana kadar eskisi sürer. */
fun Vm.channel(l: List<Poster>, at: Int) {
    val p = l.getOrNull(at) ?: return; val inside = screen == Screen.Player; val from = screen
    tune?.cancel(); opening = p; tuneAt = at
    tune = work.launch {
        try {
            // Tuşa art arda basılınca aradaki kanallar aranmaz.
            if (inside) delay(350)
            val cloud = p.type.startsWith(Cloud.PRE)
            val m = if (p.type == "tv") null else meta(p.type, p.id)
            if (m != null && m.episodes.isNotEmpty() && !cloud) { if (inside) back(); open(Screen.Details(p.type, p.id, p.name)); return@launch }
            val video = m?.defaultVideo ?: if (cloud) { app.say(R.string.channel_off, p.name); return@launch } else p.id
            val info = MetaInfo(p.type, p.id, p.name, p.poster ?: m?.poster, null, "", listOfNotNull(if (cloud) p.type.removePrefix(Cloud.PRE) else null), emptyList(), emptyList(), emptyList(), video, live = true)
            val f = found(p.type, p.id, video); f.start(this@channel.work) { add -> findStreams(this@channel, p.type, p.id, info, video, add) }
            var s: Stream? = null
            for (k in 0 until 200) { s = ranked(f.streams).firstOrNull { !it.stream.external }?.stream; if ((s != null && k >= 3) || !f.busy) break; delay(250) }
            if (s == null) { if (!inside && f.streams.isNotEmpty()) open(Screen.Sources(p.type, p.id, p.name, video)) else app.say(R.string.channel_off, p.name); return@launch }
            // Beklerken başka sayfaya geçildiyse kanal kendiliğinden açılmaz.
            if (screen != from) return@launch
            val i = filmItem(info, p.type, p.id, video, s)
            now = Now(p.type, p.id, video, info, f).also { it.tried += s.url }; zap = Zap(l, at)
            if (inside) app.engine.open(listOf(i), 0, 0) else playHere(listOf(i), i, 0)
        } finally { if (opening === p) opening = null }
    }
}
fun Vm.stopTuning() { tune?.cancel(); opening = null }
/** Şu an oynayan, eklentiden gelen kanallardan biri mi. */
fun Vm.zapping(i: Item?): Zap? = zap?.takeIf { i?.live == true && i.meta != null && it.list.size > 1 }
/** Açılmayan kanalın üstünden geçilebilsin diye son denenen yerden sürer. */
fun Vm.zapBy(d: Int) { val z = zap ?: return; val n = z.list.size; channel(z.list, (tuneAt + d + n) % n) }
fun Vm.poster(i: Item): Poster? = zap?.let { it.list.getOrNull(it.at) }?.takeIf { p -> Meta.parse(i.meta)?.get(1) == p.id }
