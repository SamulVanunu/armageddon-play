package com.armageddon.play.ui

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.play.R
import com.armageddon.play.data.*
import com.armageddon.play.plug.*
import kotlinx.coroutines.*

/** CloudStream bölüm verisi her açılışta değişebilir; kaldığın yer sayfa adresi ve bölüm numarasıyla saklanır. */
fun watchKey(m: MetaInfo, e: Episode?, v: String?) = if (m.type.startsWith(Cloud.PRE)) "a:${m.type}|${m.id}|" + (e?.let { "${it.season}x${it.no}" } ?: "") else "a:${m.type}|$v"
private fun bare(type: String, id: String, name: String) = MetaInfo(type, id, name, null, null, "", emptyList(), emptyList(), emptyList(), emptyList(), null)

@Composable
private fun rememberMeta(vm: Vm, type: String, id: String, name: String): MetaInfo? {
    val m by produceState<MetaInfo?>(null, type, id) {
        value = vm.meta(type, id)?.let { it.copy(name = shownName(it.name, name, vm.app.lang == "tr")) } ?: bare(type, id, name)
    }
    return m
}

/** Resmin üstündeki yuvarlak geri düğmesi. */
@Composable
private fun RoundBack(vm: Vm) { if (!LocalTv.current) Box(Modifier.statusBarsPadding().padding(start = 12.dp, top = 8.dp).size(48.dp).clip(CircleShape).background(Color(0xB305080F)).clickable(role = Role.Button) { vm.back() }, contentAlignment = Alignment.Center) { Icon(I.ArrowBack, stringResource(R.string.back), tint = Color.White) } }

@Composable
fun DetailsScreen(vm: Vm, s: Screen.Details) {
    val x = rememberMeta(vm, s.type, s.id, s.name)
    if (x == null) Column { TopBar(s.name, { vm.back() }); Loading() } else DetailsContent(vm, x, s)
}

@Composable
fun DetailsContent(vm: Vm, m: MetaInfo, s: Screen.Details) {
    val tv = LocalTv.current; val list by vm.app.mylist.state.collectAsState(); val v by vm.app.watch.version.collectAsState()
    val seasons = remember(m) { m.episodes.map { it.season }.distinct() }
    // Yarım kalan bölüm, yoksa son izlenenin ardından gelen, yoksa ilk bölüm.
    val half = remember(m, v) { m.episodes.mapNotNull { e -> vm.app.watch.get(watchKey(m, e, e.id))?.let { e to it } }.maxByOrNull { it.second.at } }
    val target = remember(m, v) {
        val last = m.episodes.map { it to vm.app.watch.seen(watchKey(m, it, it.id)) }.filter { it.second > 0 }.maxByOrNull { it.second }
        if (half != null && half.second.at >= (last?.second ?: 0)) half.first else last?.let { l -> m.episodes.getOrNull(m.episodes.indexOf(l.first) + 1)?.takeIf { it.season > 0 } } ?: m.episodes.firstOrNull()
    }
    val only = m.defaultVideo ?: s.id.takeIf { !m.type.startsWith(Cloud.PRE) }
    val film = remember(m, v) { if (m.episodes.isEmpty()) vm.app.watch.get(watchKey(m, null, only)) else null }
    var season by vm.keep("sezon|" + s.type + s.id) { mutableIntStateOf(target?.season ?: seasons.firstOrNull() ?: 0) }
    val sources = { video: String -> vm.lastFocus["ep" + s.id] = video; vm.open(Screen.Sources(s.type, s.id, m.name, video)) }
    val card = Poster(s.type, s.id, m.name, m.poster, listOfNotNull(m.info.firstOrNull { it.take(4).all(Char::isDigit) }, m.info.lastOrNull { it.startsWith("IMDb") }?.removePrefix("IMDb ")).joinToString(" • "), false, if (m.episodes.isNotEmpty()) "series" else "movie")
    val saved = list.any { it.type == s.type && it.id == s.id }
    val alike by produceState(emptyList<Poster>(), m) { value = vm.similar(m, s.type, s.id) }
    val state = vm.keep("list|ayrıntı|" + s.type + s.id) { androidx.compose.foundation.lazy.LazyListState() }
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 30.dp)) {
        item(key = "üst") {
            Box(Modifier.fillMaxWidth()) {
                val art = m.background ?: m.poster
                if (tv) Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(.72f).height(290.dp)) { Art(art, I.Movie, Modifier.fillMaxSize(), iconSize = 1.dp, px = 1280); Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to ak.bg, .6f to ak.bg.copy(alpha = .3f), 1f to Color.Transparent))); Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.5f to Color.Transparent, 1f to ak.bg))) }
                else { Art(art, I.Movie, Modifier.fillMaxWidth().height(320.dp), iconSize = 1.dp, px = 1280); Box(Modifier.fillMaxWidth().height(321.dp).background(Brush.verticalGradient(.3f to Color.Transparent, .78f to ak.bg.copy(alpha = .75f), 1f to ak.bg))) }
                Column(Modifier.then(if (tv) Modifier.width(520.dp) else Modifier.fillMaxWidth()).padding(start = 20.dp, end = 20.dp, top = if (tv) 64.dp else 236.dp)) {
                    Text(m.name, Modifier.semantics { heading() }, color = ak.text, fontSize = 29.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    val n = seasons.count { it > 0 }
                    Text(listOfNotNull(infoLine(m, if (n > 1) 1 else 2).ifEmpty { null }, if (n > 1) pluralStringResource(R.plurals.n_seasons, n, n) else null).joinToString("  •  "), Modifier.padding(top = 6.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 20.sp)
                    if (m.text.isNotEmpty()) { var open by remember { mutableStateOf(false) }; val long = m.text.length > 160; Text(m.text, Modifier.padding(top = 12.dp).then(if (long) Modifier.clip(R12).clickable { open = !open } else Modifier), color = if (ak.dark) Color(0xFFC5CDDC) else ak.text, fontSize = 15.sp, lineHeight = 22.sp, maxLines = if (open) 40 else 4, overflow = TextOverflow.Ellipsis) }
                    if (m.cast.isNotEmpty()) Text(m.cast.joinToString(", "), Modifier.padding(top = 8.dp), color = ak.dim, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.padding(top = 16.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        val wide = (if (tv) Modifier.widthIn(min = 220.dp) else Modifier.weight(1f)).firstFocus()
                        if (target != null) {
                            val name = if (seasons.count { it > 0 } > 1) stringResource(R.string.ep_short, target.season, target.no) else stringResource(R.string.ep_n, target.no)
                            val w = half?.takeIf { it.first == target }?.second
                            MainBtn(stringResource(if (w != null) R.string.resume_ep else R.string.watch_ep, name), { if (w != null) vm.play(w) else sources(target.id) }, wide, icon = I.PlayArrow)
                        } else if (film != null) {
                            MainBtn(stringResource(R.string.resume), { vm.play(film) }, wide, icon = I.PlayArrow); SoftIcon(I.ViewList, stringResource(R.string.sources), { sources(only!!) })
                        } else if (only != null && !m.torrentOnly) MainBtn(stringResource(R.string.watch), { sources(only) }, wide, icon = I.PlayArrow)
                        else Text(stringResource(if (m.torrentOnly) R.string.only_torrents else R.string.page_failed), Modifier.weight(1f), color = ak.dim, fontSize = 15.sp, lineHeight = 21.sp)
                        SoftIcon(if (saved) I.Bookmark else I.Add, stringResource(if (saved) R.string.in_my_list else R.string.add_to_list), { vm.app.mylist.toggle(card) }, saved)
                    }
                    (film ?: half?.takeIf { it.first == target }?.second)?.let { w -> Row(Modifier.padding(bottom = 10.dp).then(if (tv) Modifier.width(300.dp) else Modifier.fillMaxWidth()), verticalAlignment = Alignment.CenterVertically) { Bar(w.fraction, Modifier.weight(1f)); Text(left(w.left), Modifier.padding(start = 12.dp), color = ak.dim, fontSize = 14.sp) } }
                }
                RoundBack(vm)
            }
        }
        if (m.episodes.isNotEmpty()) {
            if (seasons.size > 1) item(key = "sezonlar") { LazyRow(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(start = 16.dp, end = sideEnd)) { items(seasons) { n -> Chip(if (n == 0) stringResource(R.string.specials) else stringResource(R.string.season_n, n), n == season, { season = n }) } } }
            items(m.episodes.filter { it.season == season }, key = { "b" + it.id }) { e ->
                val w = remember(e.id, v) { vm.app.watch.get(watchKey(m, e, e.id)) }; val seen = remember(e.id, v) { vm.app.watch.seen(watchKey(m, e, e.id)) > 0 }
                Row((if (vm.lastFocus["ep" + s.id] == e.id) Modifier.firstFocus() else Modifier).fillMaxWidth().padding(start = 8.dp, end = if (tv) 34.dp else 8.dp, top = 2.dp, bottom = 2.dp).clip(R16).background(if (e == target) ak.blue.copy(alpha = .14f) else Color.Transparent).clickable { sources(e.id) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(116.dp, 66.dp).clip(R12)) {
                        Art(e.thumb ?: m.background, I.Movie, Modifier.fillMaxSize())
                        if (w != null || seen) Bar(w?.fraction ?: 1f, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp), track = Color(0x99FFFFFF))
                    }
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(epTitle(e), color = ak.text, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val sub = if (w != null) left(w.left) else listOf(if (seen) stringResource(R.string.watched) else "", day(e.released)).filter { it.isNotEmpty() }.joinToString(" • ")
                        if (sub.isNotEmpty()) Text(sub, Modifier.padding(top = 3.dp), color = ak.dim, fontSize = 14.sp)
                    }
                }
            }
        }
        if (alike.isNotEmpty()) item(key = "benzer") { Column(Modifier.padding(top = 14.dp)) { SectionTitle(stringResource(R.string.similar)); Posters(vm, alike, "benzer" + s.id) } }
    }
    StatusShade(state)
}
@Composable
private fun day(s: String): String { val l = LocalConfiguration.current.locales[0]; return remember(s) { runCatching { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).parse(s)?.let { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, l).format(it) } }.getOrNull().orEmpty() } }

/** Kaynakları bütün eklentilerde aynı anda arar; bulundukça [add] çağrılır. */
suspend fun findStreams(vm: Vm, type: String, id: String, x: MetaInfo, v: String, add: (Streams) -> Unit) {
    if (type.startsWith(Cloud.PRE)) { if (x.torrentOnly) add(Streams(emptyList(), 1)) else vm.app.cloud.links(type, v) { r -> vm.app.mainExecutorCompat.execute { add(r) } }; delay(100); return }
    coroutineScope {
        val movie = type == "movie"; val e = x.episodes.firstOrNull { it.id == v }
        val plugs = if (type == "movie" || type == "series") vm.app.repos.active(Kind.NUVIO).filter { (_, p) -> p.types.any { t -> if (movie) t.equals("movie", true) else t.lowercase() in listOf("tv", "series", "show", "other") } } else emptyList()
        if (plugs.isNotEmpty()) launch {
            val tmdb = withContext(Dispatchers.IO) { runCatching { Ids.tmdb(id, movie, x.tmdb) }.getOrNull() } ?: return@launch
            plugs.forEach { (r, p) -> launch { runCatching { withContext(Dispatchers.IO) { vm.app.nuvio.streams(p, vm.app.repos.file(r, p).readText(), tmdb, movie, e?.season, e?.no) } }.onSuccess { add(it) }.onFailure { t -> if (t is CancellationException && t !is TimeoutCancellationException) throw t; Log.w("ArmageddonPlay", "nuvio ${p.name}: $t") } } }
        }
        vm.app.addons.state.value.filter { it.serves("stream", type, v) }.forEach { a -> launch { add(withContext(Dispatchers.IO) { runCatching { AddonApi.streams(a, type, v) }.getOrNull() } ?: Streams(emptyList(), 0)) } }
    }
}

@Composable
fun SourcesScreen(vm: Vm, s: Screen.Sources) {
    val x = rememberMeta(vm, s.type, s.id, s.name)
    if (x == null) Column { TopBar(s.name, { vm.back() }); Loading() } else SourcesContent(vm, x, s) { add -> findStreams(vm, s.type, s.id, x, s.video, add) }
}
private enum class Only(val label: Int) { ALL(R.string.all_of), UHD(R.string.q_4k), FHD(R.string.q_1080), TR(R.string.tr_audio) }

@Composable
fun SourcesContent(vm: Vm, m: MetaInfo, s: Screen.Sources, find: suspend ((Streams) -> Unit) -> Unit) {
    val c = LocalContext.current; val tv = LocalTv.current
    val extras by vm.app.extras.state.collectAsState(); val rules = remember(extras) { extras.flatMap { it.badges } }
    val f = vm.found(s.type, s.id, s.video)
    LaunchedEffect(f) { f.start(vm.work, find = find) }
    var only by remember { mutableStateOf(Only.ALL) }; val voices = remember { vm.app.lang == "tr" || "tr" in vm.prefs.value.run { speech(vm.app.lang) + reading(vm.app.lang) } }
    val all by produceState(emptyList<Pair<Pickable, List<Badge>>>(), f.streams, rules) { val l = f.streams; value = withContext(Dispatchers.Default) { (if (voices) ranked(l).sortedBy { it.voice } else ranked(l)).map { it to badges(it.stream, rules) } } }
    fun fits(o: Only, x: Pickable) = when (o) { Only.ALL -> true; Only.UHD -> x.marks.quality >= 2160; Only.FHD -> x.marks.quality == 1080; Only.TR -> x.marks.trAudio }
    val list = all.filter { fits(only, it.first) }.ifEmpty { all }
    val ep = m.episodes.firstOrNull { it.id == s.video }
    val play: (Stream) -> Unit = { st ->
        if (st.external) runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(st.url))) }.onFailure { vm.app.say(R.string.no_browser) }
        else {
            val i = filmItem(m, s.type, s.id, s.video, st)
            vm.now = Now(s.type, s.id, s.video, m, f).also { it.tried += st.url }
            vm.lastFocus["kaynak"] = st.url; vm.play(listOf(i), 0)
        }
    }
    Box(Modifier.fillMaxSize()) {
        val art = ep?.thumb ?: m.background ?: m.poster
        val h = if (tv) 150.dp else 190.dp
        if (art != null) { Art(art, I.Movie, Modifier.fillMaxWidth().height(h), iconSize = 1.dp, px = 1280); Box(Modifier.fillMaxWidth().height(h + 1.dp).background(Brush.verticalGradient(listOf(ak.bg.copy(alpha = .35f), ak.bg)))) }
        val state = rememberLazyListState()
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(top = if (tv) 56.dp else if (art != null) 132.dp else 72.dp, bottom = 30.dp)) {
            item(key = "başlık") {
                Column(Modifier.padding(start = 20.dp, end = sideEnd)) {
                    Text(m.name, Modifier.semantics { heading() }, color = ak.text, fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (ep != null) Text(listOf(stringResource(R.string.ep_short, ep.season, ep.no), ep.title).filter { it.isNotEmpty() }.joinToString(" • "), Modifier.padding(top = 4.dp), color = ak.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val n = all.size
                    Text(if (f.busy) (if (n == 0) stringResource(R.string.finding) else stringResource(R.string.finding_n, n)) else if (n == 0) stringResource(if (f.torrents > 0) R.string.only_torrents else R.string.no_sources) else if (n == 1) stringResource(R.string.found_1) else stringResource(R.string.found_n, n), Modifier.padding(top = 5.dp, bottom = 12.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 21.sp)
                }
                if (f.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(start = 20.dp, end = sideEnd, bottom = 12.dp))
                val chips = Only.entries.filter { o -> o == Only.ALL || all.any { fits(o, it.first) } }
                if (chips.size > 1 && all.size > 1) LazyRow(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(start = 16.dp, end = sideEnd)) { items(chips) { o -> Chip(stringResource(o.label), only == o, { only = o }) } }
            }
            // Hepsi aynı gruptaysa başlık yazmaya gerek yoktur.
            val heads = voices && list.distinctBy { it.first.voice }.size > 1
            itemsIndexed(list, key = { _, x -> x.first.stream.url }) { i, (x, b) ->
                if (heads && (i == 0 || list[i - 1].first.voice != x.voice)) Text(stringResource(x.voice.label), Modifier.padding(start = 20.dp, end = sideEnd, top = if (i == 0) 4.dp else 18.dp, bottom = 6.dp).semantics { heading() }, color = ak.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                val start = vm.keep("ilk kaynak|" + s.type + s.id + s.video) { arrayOf(x.stream.url) }[0]
                val last = vm.lastFocus["kaynak"]?.takeIf { u -> all.any { it.first.stream.url == u } } ?: start
                SourceCard(vm, x, b, i == 0 && !x.stream.external, if (x.stream.url == last) Modifier.firstFocus() else Modifier, { vm.vlc(filmItem(m, s.type, s.id, s.video, x.stream)) }) { play(x.stream) }
            }
            if (!f.busy && list.isNotEmpty() && f.torrents > 0) item(key = "torrent") { Text(pluralStringResource(R.plurals.torrents_hidden, f.torrents, f.torrents), Modifier.padding(horizontal = 20.dp, vertical = 10.dp), color = ak.dim, fontSize = 14.sp) }
        }
        StatusShade(state); RoundBack(vm)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceCard(vm: Vm, x: Pickable, extra: List<Badge>, best: Boolean, modifier: Modifier, onVlc: () -> Unit, onClick: () -> Unit) {
    val s = x.stream; val k = x.marks; val dark = ak.dark; var sheet by remember { mutableStateOf(false) }
    if (sheet) SheetBox({ sheet = false }) { Text(s.name.replace('\n', ' '), Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp), color = ak.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2); Box(Modifier.firstFocus()) { SheetRow(I.PlayArrow, stringResource(R.string.play), { sheet = false; onClick() }) }; SheetRow(I.OpenInNew, stringResource(R.string.open_vlc), { sheet = false; onVlc() }) }
    val gold = if (dark) Color(0xFFEDC04B) else Color(0xFF7D5700); val green = if (dark) Color(0xFF63D69B) else Color(0xFF0A7245)
    val name = s.name.replace('\n', ' ').trim(); val text = s.text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && it != name && it != s.addon }
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = sideEnd, top = 5.dp, bottom = 5.dp).clip(R16).background(if (best) ak.blue.copy(alpha = .17f) else ak.card).border(if (best) 1.5.dp else 1.dp, if (best) ak.blue else ak.line, R16).combinedClickable(role = Role.Button, onLongClick = if (!s.external && vm.hasVlc) ({ sheet = true }) else null, onClick = onClick).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(if (best) ak.blue else if (dark) Color(0xFF1C2333) else ak.cardHi), contentAlignment = Alignment.Center) { Icon(if (s.external) I.OpenInNew else I.PlayArrow, null, Modifier.size(if (s.external) 20.dp else 25.dp), tint = if (best) Color.White else ak.text) }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name.ifEmpty { s.addon }, Modifier.weight(1f, false), color = ak.text, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!foldText(name).contains(foldText(s.addon))) Text(s.addon, Modifier.padding(start = 8.dp), color = ak.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (text != null) Text(text, Modifier.padding(top = 2.dp), color = ak.dim, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val own = listOfNotNull(when { k.quality >= 2160 -> "4K" to gold; k.quality > 0 -> "${k.quality}p" to ak.text; else -> null }, if (k.vision) "Dolby Vision" to gold else null, if (k.hdr) "HDR" to gold else null,
                if (k.dub) stringResource(R.string.dub) to green else if (k.trAudio) stringResource(R.string.tr_audio) to green else null, if (k.trSub) stringResource(R.string.tr_subs) to green else null, if (k.size > 0) size(k.size) to ak.text else null, if (k.cam) stringResource(R.string.cam) to Danger else null, if (s.external) stringResource(R.string.on_site) to ak.dim else null)
            val more = extra.filter { b -> own.none { foldText(it.first).replace(" ", "") == foldText(b.name).replace(" ", "") } }.map { b -> b.name to (b.color?.let { Color(it) }?.takeIf { dark && (it.red + it.green + it.blue) > .9f } ?: ak.dim) }
            if (own.isNotEmpty() || more.isNotEmpty()) FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (own + more).forEach { (t, col) -> Text(t, Modifier.clip(RoundedCornerShape(7.dp)).border(1.dp, if (col == ak.text) ak.track else col.copy(alpha = .55f), RoundedCornerShape(7.dp)).padding(horizontal = 8.dp, vertical = 3.dp), color = col, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1) }
            }
        }
    }
}
