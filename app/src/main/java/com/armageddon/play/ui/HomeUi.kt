package com.armageddon.play.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.play.R
import com.armageddon.play.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun left(ms: Long): String { val m = (ms / 60_000).toInt().coerceAtLeast(1); return if (m >= 60) stringResource(R.string.hour_left, m / 60, m % 60) else stringResource(R.string.min_left, m) }
@Composable
fun size(b: Long) = sizeText(b, LocalConfiguration.current.locales[0])

@Composable
fun Loading() = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(42.dp)) }

@Composable
fun NeedAccess(onGrant: () -> Unit) = Empty(I.Lock, stringResource(R.string.need_access), stringResource(R.string.need_access_sub)) { MainBtn(stringResource(R.string.allow), onGrant) }

@Composable
fun HomeScreen(vm: Vm, onGrant: () -> Unit) {
    val film = hasFilm(vm)
    val v by vm.app.watch.version.collectAsState()
    val watched by produceState(emptyList<Watched>(), v, vm.screen, film) { value = withContext(Dispatchers.IO) { vm.app.watch.recent(12, if (film) false else null) } }
    val live by vm.app.live.lists.collectAsState()
    val fav by vm.app.live.favorites.collectAsState()
    val channels by produceState(emptyList<Item>(), live, fav) { value = withContext(Dispatchers.IO) { if (fav.isEmpty()) emptyList() else live.flatMap { vm.app.live.items(it.id) }.filter { it.key in fav }.distinctBy { it.key } } }
    HomeContent(vm, watched, vm.clips, vm.tracks, channels, vm.canVideo || vm.canAudio, onGrant)
}

@Composable
fun HomeContent(vm: Vm, watched: List<Watched>, clips: List<Clip>?, tracks: List<Track>?, channels: List<Item>, access: Boolean, onGrant: () -> Unit) {
    val tv = LocalTv.current
    val cardW = if (tv) 214.dp else 216.dp
    val t = remember(tracks) { tracks.orEmpty().sortedByDescending { it.added }.distinctBy { it.albumId }.take(15) }
    var sheet by remember { mutableStateOf<Item?>(null) }
    val state = vm.keep("list|home") { androidx.compose.foundation.lazy.LazyListState() }
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(top = if (tv) 26.dp else 0.dp, bottom = if (tv) 40.dp else 18.dp)) {
        if (!tv) item {
            Box {
                val film = hasFilm(vm)
                if (!LocalBack.current) Mountains(Modifier.fillMaxWidth().height(if (film) 190.dp else 212.dp), HomeFar, HomeNear, .82f, .46f)
                Column(Modifier.statusBarsPadding()) { Row(Modifier.padding(start = 20.dp, end = 6.dp, top = if (film) 14.dp else 22.dp, bottom = if (film) 58.dp else 74.dp), verticalAlignment = Alignment.CenterVertically) {
                    Logo(if (film) 46.dp else 54.dp)
                    Column(Modifier.weight(1f).padding(start = 13.dp)) { Text("Armageddon", color = ak.text, fontSize = capped(19), lineHeight = capped(22), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); if (film) SectionName(vm) else Text("Play", color = ak.blueText, fontSize = capped(16), lineHeight = capped(20), maxLines = 1) }
                    Ic(I.Search, stringResource(R.string.search), { vm.open(Screen.Search) }); FaceButton(vm); Ic(I.Settings, stringResource(R.string.settings), { vm.open(Screen.Settings) })
                } }
            }
        }
        item { UpdateStrip(vm) }
        val cast = vm.app.caster.item
        if (cast != null) item { Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp), { vm.open(Screen.Remote) }) { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(I.CastConnected, null, tint = ak.blueText); Column(Modifier.padding(start = 16.dp)) { Text(cast.title, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(stringResource(R.string.playing_on, vm.app.caster.tv ?: "TV"), color = ak.dim, fontSize = 14.sp) } } } }
        if (watched.isNotEmpty()) row(R.string.continue_watching) { items(watched, key = { it.item.key }) { w -> WideCard(w.item.title, left(w.left), w.item.art, { vm.play(w) }, cardW, w.fraction, onLong = { sheet = w.item }) } }
        if (channels.isNotEmpty()) row(R.string.fav_channels) { itemsIndexed(channels, key = { _, c -> c.key }) { n, c -> WideCard(c.title, vm.app.live.now(c)?.title ?: c.group, c.art, { vm.play(channels, n) }, if (tv) 170.dp else 160.dp, icon = I.LiveTv, contain = true) } }
        if (!access) item { Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { Column(Modifier.padding(18.dp)) { Text(stringResource(R.string.need_access), fontSize = 17.sp, fontWeight = FontWeight.SemiBold); Text(stringResource(R.string.need_access_sub), Modifier.padding(top = 6.dp, bottom = 14.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 21.sp); MainBtn(stringResource(R.string.allow), onGrant) } } }
        else {
            val c = clips.orEmpty()
            if (c.isNotEmpty()) row(R.string.new_videos, { vm.tab = Tab.VIDEO }) { items(c.take(15), key = { it.id }) { x -> WideCard(x.title, x.folder, x.uri, { vm.playClip(x) }, cardW, duration = x.duration, onLong = { sheet = x.item() }) } }
            if (t.isNotEmpty()) row(R.string.new_music, { vm.tab = Tab.MUSIC }) { items(t, key = { it.albumId }) { x -> PosterSquare(x.album.ifEmpty { x.title }, x.artist, x.cover) { vm.open(Screen.Songs(Group.ALBUM, x.albumId.toString(), x.album)) } } }
            if (clips != null && tracks != null && c.isEmpty() && t.isEmpty()) item { Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) { Text(stringResource(R.string.nothing_yet), color = ak.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold); Text(stringResource(R.string.nothing_yet_sub), Modifier.padding(top = 6.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 21.sp) } }
        }
        item {
            SectionTitle(stringResource(R.string.places))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(start = sideStart, end = sideEnd)) {
                if (tv) item { Chip(stringResource(R.string.search), false, { vm.open(Screen.Search) }, I.Search) }
                items(vm.roots) { r -> Chip(r.name, false, { vm.open(Screen.Browse(null, r.path, r.name)) }, if (r.usb) I.Usb else I.Folder) }
                item { Chip(stringResource(R.string.computer), false, { vm.open(Screen.Computers) }, I.Computer) }
                if (!tv) item { Chip(stringResource(R.string.tv_connect), false, { vm.open(if (vm.app.caster.item != null) Screen.Remote else Screen.Send(null)) }, I.Cast) }
            }
        }
    }
    StatusShade(state)
    sheet?.let { i -> ItemSheet(vm, i) { sheet = null } }
}

private fun LazyListScope.row(title: Int, onAll: (() -> Unit)? = null, body: LazyListScope.() -> Unit) = item {
    SectionTitle(stringResource(title), if (onAll != null) stringResource(R.string.all) else null) { onAll?.invoke() }
    LazyRow(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(if (LocalTv.current) 8.dp else 14.dp), contentPadding = PaddingValues(start = sideStart, end = sideEnd), content = body)
}

@Composable
fun PosterSquare(title: String, sub: String, art: String?, onClick: () -> Unit) = Column(Modifier.width(134.dp)) {
    val tv = LocalTv.current
    Card(Modifier.fillMaxWidth(), onClick) { Art(art, I.Album, Modifier.fillMaxWidth().aspectRatio(1f)) }
    Text(title, Modifier.padding(start = 4.dp, top = 7.dp), color = ak.text, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(sub, Modifier.padding(start = 4.dp, bottom = if (tv) 6.dp else 0.dp), color = ak.dim, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Videoya uzun basınca. */
@Composable
fun ItemSheet(vm: Vm, i: Item, onClose: () -> Unit) {
    val w = remember(i.key) { vm.app.watch.get(i.key) }
    SheetBox(onClose) {
        Text(i.title, Modifier.padding(horizontal = 12.dp), color = ak.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(i.sub, Modifier.padding(start = 12.dp, end = 12.dp, top = 3.dp, bottom = 10.dp), color = ak.dim, fontSize = 14.sp)
        SheetRow(I.PlayArrow, if (w != null) stringResource(R.string.resume_from, clock(w.position)) else stringResource(R.string.play), { onClose(); vm.play(listOf(i), 0) })
        if (w != null) { SheetRow(I.Replay, stringResource(R.string.from_start), { onClose(); vm.play(listOf(i), 0, 0) }); SheetRow(I.Close, stringResource(R.string.forget_watch), { onClose(); vm.app.watch.forget(i.key) }) }
        if (vm.hasVlc) SheetRow(I.OpenInNew, stringResource(R.string.open_vlc), { onClose(); vm.vlc(i) })
        Meta.parse(i.meta)?.let { p -> SheetRow(I.Info, stringResource(R.string.details), { onClose(); vm.open(Screen.Details(p[0], p[1], i.title.substringBefore(" • S"))) }) }
        if (!LocalTv.current) SheetRow(I.Cast, stringResource(R.string.play_on_tv), { onClose(); vm.open(Screen.Send(i)) })
    }
}

private enum class Sort(val label: Int) { NEW(R.string.sort_new), NAME(R.string.sort_name), LONG(R.string.sort_long) }

@Composable
fun VideosScreen(vm: Vm, onGrant: () -> Unit) {
    val clips = vm.clips
    var page by remember { mutableIntStateOf(0) }
    var sort by remember { mutableStateOf(Sort.NEW) }
    var ask by remember { mutableStateOf(false) }
    if (ask) Choice(stringResource(R.string.sort), Sort.entries.map { it to stringResource(it.label) }, sort, { ask = false }) { sort = it }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.tab_video), null) { if (!LocalTv.current) Ic(I.Search, stringResource(R.string.search), { vm.open(Screen.Search) }); if (page == 1) Ic(I.ViewList, stringResource(R.string.sort), { ask = true }) }
        Row(Modifier.padding(start = 16.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Chip(stringResource(R.string.folders), page == 0, { page = 0 }); Chip(stringResource(R.string.all_videos), page == 1, { page = 1 }) }
        when {
            !vm.canVideo -> NeedAccess(onGrant)
            clips == null -> Loading()
            clips.isEmpty() -> Empty(I.Movie, stringResource(R.string.no_videos), stringResource(R.string.no_videos_sub))
            page == 0 -> {
                val folders = remember(clips) { clips.groupBy { it.folderPath }.map { (p, l) -> Triple(p, l.first().folder, l) }.sortedWith { a, b -> natural(a.second, b.second) } }
                LazyVerticalGrid(GridCells.Adaptive(if (LocalTv.current) 190.dp else 160.dp), contentPadding = PaddingValues(start = 16.dp, end = sideEnd, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(folders, key = { it.first }) { (p, n, l) -> WideCard(n, pluralStringResource(R.plurals.videos_n, l.size, l.size), l.first().uri, { vm.open(Screen.Folder(p, n)) }, icon = I.Folder) }
                }
            }
            else -> ClipGrid(vm, remember(clips, sort) { when (sort) { Sort.NEW -> clips; Sort.NAME -> clips.sortedWith { a, b -> natural(a.title, b.title) }; Sort.LONG -> clips.sortedByDescending { it.duration } } }, "all")
        }
    }
}

@Composable
fun FolderScreen(vm: Vm, s: Screen.Folder) = Column(Modifier.fillMaxSize()) {
    TopBar(s.name, { vm.back() })
    val l = remember(vm.clips) { vm.clips.orEmpty().filter { it.folderPath == s.path }.sortedWith { a, b -> natural(a.title, b.title) } }
    ClipGrid(vm, l, s.path)
}

@Composable
fun ClipGrid(vm: Vm, l: List<Clip>, key: String) {
    val v by vm.app.watch.version.collectAsState()
    var sheet by remember { mutableStateOf<Item?>(null) }
    val seen = remember(v, l) { vm.app.watch.all().associateBy { it.item.key } }
    val state = rememberLazyGridState(initialFirstVisibleItemIndex = remember { l.indexOfFirst { it.path == vm.lastFocus[key] }.coerceAtLeast(0) })
    LazyVerticalGrid(GridCells.Adaptive(if (LocalTv.current) 190.dp else 160.dp), state = state, contentPadding = PaddingValues(start = 16.dp, end = sideEnd, top = 4.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        items(l, key = { it.id }) { c ->
            val w = seen["f:" + c.path]
            WideCard(c.title, if (w != null) left(w.left) else size(c.size), c.uri, { vm.lastFocus[key] = c.path; vm.playClip(c) }, fraction = w?.fraction ?: -1f, duration = c.duration, onLong = { sheet = c.item() }, modifier = if (c.path == vm.lastFocus[key]) Modifier.firstFocus() else Modifier)
        }
    }
    sheet?.let { i -> ItemSheet(vm, i) { sheet = null } }
}

@Composable
fun SearchScreen(vm: Vm) {
    var q by remember { mutableStateOf("") }
    var k by remember { mutableStateOf("") }
    LaunchedEffect(q) { delay(250); k = foldText(q.trim()) }
    val lists by vm.app.live.lists.collectAsState()
    val clips = remember(k, vm.clips) { if (k.length < 2) emptyList() else vm.clips.orEmpty().filter { foldText(it.title).contains(k) || foldText(it.folder).contains(k) }.take(40) }
    val songs = remember(k, vm.tracks) { if (k.length < 2) emptyList() else vm.tracks.orEmpty().filter { foldText(it.title + " " + it.artist + " " + it.album).contains(k) }.take(40) }
    val channels by produceState(emptyList<Item>(), k, lists) { value = if (k.length < 2) emptyList() else withContext(Dispatchers.IO) { lists.flatMap { vm.app.live.items(it.id) }.filter { foldText(it.title).contains(k) }.take(40) } }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.search), { vm.back() })
        Box(Modifier.padding(start = 16.dp, end = sideEnd)) { Field(q, stringResource(R.string.search_hint), { q = it }, focus = true, onDone = {}) }
        LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (clips.isNotEmpty()) row(R.string.tab_video) { items(clips, key = { it.id }) { c -> WideCard(c.title, c.folder, c.uri, { vm.playClip(c) }, 200.dp, duration = c.duration) } }
            if (channels.isNotEmpty()) row(R.string.tab_live) { itemsIndexed(channels, key = { _, c -> c.key }) { n, c -> WideCard(c.title, c.group, c.art, { vm.play(channels, n) }, 160.dp, icon = I.LiveTv, contain = true) } }
            if (songs.isNotEmpty()) { item { SectionTitle(stringResource(R.string.tab_music)) }; itemsIndexed(songs, key = { _, c -> c.id }) { n, t -> SongLine(vm, t, { vm.songs(songs, n) }) } }
            if (k.length >= 2 && clips.isEmpty() && songs.isEmpty() && channels.isEmpty()) item { Text(stringResource(R.string.no_results), Modifier.padding(24.dp), color = ak.dim, fontSize = 16.sp) }
        }
    }
}
fun typeName(vm: Vm, t: String): String {
    if (t.startsWith(com.armageddon.play.plug.Cloud.PRE)) return t.removePrefix(com.armageddon.play.plug.Cloud.PRE)
    val n = when (t) { "movie" -> R.string.movies; "series" -> R.string.series; "channel" -> R.string.channels; "tv" -> R.string.tab_live; else -> return t.replaceFirstChar { it.uppercase() } }
    return vm.app.loc.getString(n)
}
