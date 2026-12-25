package com.armageddon.play.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.armageddon.play.R
import com.armageddon.play.data.*
import com.armageddon.play.play.EQ_FREQ
import com.armageddon.play.play.EQ_PRESETS
import com.armageddon.play.play.MusicService
import kotlinx.coroutines.delay

private val Cyan = Color(0xFF17A9E6)

@Composable
fun SongLine(vm: Vm, t: Track, onClick: () -> Unit, playlist: String? = null, modifier: Modifier = Modifier) {
    var sheet by remember { mutableStateOf(false) }
    val on = vm.app.music.current?.key == "f:" + t.path
    Line(t.title, listOf(t.artist, clock(t.duration)).filter { it.isNotEmpty() }.joinToString(" • "), onClick, modifier, { sheet = true }, on, { if (!LocalTv.current) Ic(I.MoreVert, stringResource(R.string.more_for, t.title), { sheet = true }, ak.dim) }) { Art(t.cover, I.MusicNote, Modifier.size(48.dp).clip(R12), iconSize = 24.dp, tint = Cyan) }
    if (sheet) SongSheet(vm, t, playlist) { sheet = false }
}

@Composable
private fun SongSheet(vm: Vm, t: Track, playlist: String?, onClose: () -> Unit) {
    var add by remember { mutableStateOf(false) }
    if (add) { AddToPlaylist(vm, listOf(t.id)) { add = false; onClose() }; return }
    SheetBox(onClose) {
        Text(t.title, Modifier.padding(horizontal = 12.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
        Text(listOf(t.artist, t.album).filter { it.isNotEmpty() }.joinToString(" • "), Modifier.padding(start = 12.dp, end = 12.dp, top = 3.dp, bottom = 10.dp), color = ak.dim, fontSize = 14.sp)
        SheetRow(I.PlayArrow, stringResource(R.string.play), { onClose(); vm.songs(listOf(t), 0) })
        SheetRow(I.PlaylistAdd, stringResource(R.string.add_to_playlist), { add = true })
        if (playlist != null) SheetRow(I.Close, stringResource(R.string.remove_from_playlist), { onClose(); vm.app.playlists.drop(playlist, t.id) })
        if (t.album.isNotEmpty()) SheetRow(I.Album, stringResource(R.string.go_album), { onClose(); vm.open(Screen.Songs(Group.ALBUM, t.albumId.toString(), t.album)) })
        if (t.artist.isNotEmpty()) SheetRow(I.Person, stringResource(R.string.go_artist), { onClose(); vm.open(Screen.Songs(Group.ARTIST, t.artist, t.artist)) })
        if (!LocalTv.current) SheetRow(I.Cast, stringResource(R.string.play_on_tv), { onClose(); vm.open(Screen.Send(t.item())) })
    }
}

@Composable
private fun AddToPlaylist(vm: Vm, ids: List<Long>, onClose: () -> Unit) {
    val l by vm.app.playlists.state.collectAsState()
    var name by remember { mutableStateOf("") }
    Box2(stringResource(R.string.add_to_playlist), onClose, { MainBtn(stringResource(R.string.create), { vm.app.playlists.create(name.trim(), ids); onClose() }, enabled = name.isNotBlank()) }) {
        l.forEach { p -> SheetRow(I.QueueMusic, p.name, { vm.app.playlists.add(p.id, ids); vm.app.say(R.string.added_to, p.name); onClose() }) }
        Field(name, stringResource(R.string.new_playlist), { name = it })
    }
}

@Composable
fun MusicScreen(vm: Vm, onGrant: () -> Unit) {
    val tracks = vm.tracks
    val lists by vm.app.playlists.state.collectAsState()
    var new by remember { mutableStateOf(false) }
    if (new) NameDialog(stringResource(R.string.new_playlist), "", { new = false }) { vm.app.playlists.create(it) }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.tab_music), null) { if (!LocalTv.current) Ic(I.Search, stringResource(R.string.search), { vm.open(Screen.Search) }); Ic(I.Equalizer, stringResource(R.string.equalizer), { vm.open(Screen.Equalizer) }) }
        LazyRow(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(start = 16.dp, end = sideEnd)) {
            listOf(R.string.songs, R.string.albums, R.string.artists, R.string.playlists).forEachIndexed { i, n -> item { Chip(stringResource(n), vm.musicPage == i, { vm.musicPage = i }) } }
        }
        when {
            !vm.canAudio -> NeedAccess(onGrant)
            tracks == null -> Loading()
            vm.musicPage == 3 -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp, end = if (LocalTv.current) 24.dp else 0.dp)) {
                item { Line(stringResource(R.string.new_playlist), "", { new = true }) { Tile(I.Add, ak.blueText) } }
                items(lists, key = { it.id }) { p -> Line(p.name, pluralStringResource(R.plurals.songs_n, p.tracks.size, p.tracks.size), { vm.open(Screen.Songs(Group.PLAYLIST, p.id, p.name)) }) { Tile(I.QueueMusic, Cyan) } }
            }
            tracks.isEmpty() -> Empty(I.MusicNote, stringResource(R.string.no_music), stringResource(R.string.no_music_sub))
            vm.musicPage == 1 -> {
                val a = remember(tracks) { tracks.groupBy { it.albumId }.values.sortedWith { x, y -> natural(x[0].album, y[0].album) } }
                LazyVerticalGrid(GridCells.Adaptive(140.dp), contentPadding = PaddingValues(start = 16.dp, end = sideEnd, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(a, key = { it[0].albumId }) { l -> PosterSquare(l[0].album.ifEmpty { stringResource(R.string.unknown_album) }, l[0].artist, l[0].cover) { vm.open(Screen.Songs(Group.ALBUM, l[0].albumId.toString(), l[0].album)) } }
                }
            }
            vm.musicPage == 2 -> {
                val a = remember(tracks) { tracks.groupBy { it.artist }.entries.sortedWith { x, y -> natural(x.key, y.key) } }
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp, end = if (LocalTv.current) 24.dp else 0.dp)) { items(a, key = { it.key }) { (n, l) -> Line(n.ifEmpty { stringResource(R.string.unknown_artist) }, pluralStringResource(R.plurals.songs_n, l.size, l.size), { vm.open(Screen.Songs(Group.ARTIST, n, n)) }) { Tile(I.Person, Cyan) } } }
            }
            else -> SongList(vm, tracks)
        }
    }
}

@Composable
private fun SongList(vm: Vm, l: List<Track>, playlist: String? = null) = LazyColumn(contentPadding = PaddingValues(bottom = 24.dp, end = if (LocalTv.current) 24.dp else 0.dp)) {
    item { Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { MainBtn(stringResource(R.string.play), { vm.songs(l, 0) }, icon = I.PlayArrow); MainBtn(stringResource(R.string.shuffle), { vm.songs(l, l.indices.random(), true) }, icon = I.Shuffle) } }
    itemsIndexed(l, key = { _, t -> t.id }) { n, t -> SongLine(vm, t, { vm.songs(l, n) }, playlist) }
}

@Composable
fun NameDialog(title: String, start: String, onClose: () -> Unit, onOk: (String) -> Unit) {
    var n by remember { mutableStateOf(start) }
    val ok = { if (n.isNotBlank()) { onClose(); onOk(n.trim()) } }
    Box2(title, onClose, { MainBtn(stringResource(R.string.save), ok, enabled = n.isNotBlank()) }, keep = true) { Field(n, stringResource(R.string.name), { n = it }, onDone = ok, focus = true) }
}

@Composable
fun SongsScreen(vm: Vm, s: Screen.Songs) {
    val lists by vm.app.playlists.state.collectAsState()
    val all = vm.tracks.orEmpty()
    val l = remember(all, lists) {
        when (s.group) {
            Group.ALBUM -> all.filter { it.albumId.toString() == s.id }.sortedBy { it.no }
            Group.ARTIST -> all.filter { it.artist == s.id }.sortedWith(compareBy<Track> { it.album }.thenBy { it.no })
            Group.PLAYLIST -> all.associateBy { it.id }.let { m -> lists.firstOrNull { it.id == s.id }?.tracks.orEmpty().mapNotNull { m[it] } }
        }
    }
    var rename by remember { mutableStateOf(false) }; var del by remember { mutableStateOf(false) }
    val name = if (s.group == Group.PLAYLIST) lists.firstOrNull { it.id == s.id }?.name ?: s.title else s.title.ifEmpty { stringResource(if (s.group == Group.ALBUM) R.string.unknown_album else R.string.unknown_artist) }
    if (rename) NameDialog(stringResource(R.string.rename), name, { rename = false }) { vm.app.playlists.rename(s.id, it) }
    if (del) Box2(stringResource(R.string.delete_playlist), { del = false }, { MainBtn(stringResource(R.string.delete), { del = false; vm.back(); vm.app.playlists.remove(s.id) }, danger = true) }) { Text(stringResource(R.string.delete_playlist_sub, name), fontSize = 16.sp) }
    Column(Modifier.fillMaxSize()) {
        TopBar(name, { vm.back() }) { if (s.group == Group.PLAYLIST) { Ic(I.Edit, stringResource(R.string.rename), { rename = true }); Ic(I.Delete, stringResource(R.string.delete), { del = true }) } }
        if (l.isEmpty()) Empty(I.QueueMusic, stringResource(R.string.empty_playlist), stringResource(R.string.empty_playlist_sub)) else SongList(vm, l, s.id.takeIf { s.group == Group.PLAYLIST })
    }
}

@Composable
fun MiniPlayer(vm: Vm, bottom: Boolean) {
    val m = vm.app.music; val c = m.current ?: return
    LaunchedEffect(m.playing) { while (m.playing) { m.tick(); delay(500) } }
    Column(Modifier.fillMaxWidth().background(ak.card).clickable { vm.open(Screen.Now) }.then(if (bottom) Modifier.navigationBarsPadding() else Modifier)) {
        Bar(if (m.duration > 0) m.position.toFloat() / m.duration else 0f, Modifier.fillMaxWidth(), 3.dp)
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Art(c.art, I.MusicNote, Modifier.size(46.dp).clip(R12), iconSize = 24.dp, tint = Cyan)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text(c.title, color = ak.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(c.sub, color = ak.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Ic(if (m.playing) I.Pause else I.PlayArrow, stringResource(if (m.playing) R.string.pause else R.string.play), { m.toggle() })
            Ic(I.SkipNext, stringResource(R.string.next), { m.next() })
            Ic(I.Close, stringResource(R.string.stop), { m.stop() }, ak.dim)
        }
    }
}

@Composable
fun NowScreen(vm: Vm) {
    val m = vm.app.music; val c = m.current
    LaunchedEffect(c == null) { if (c == null) { delay(2500); if (m.current == null && vm.screen == Screen.Now) vm.back() } }
    LaunchedEffect(m.playing) { while (true) { m.tick(); delay(500) } }
    NowContent(vm, c, m.playing, m.position, m.duration)
}

@Composable
fun NowContent(vm: Vm, c: Item?, playing: Boolean, position: Long, duration: Long) {
    val m = vm.app.music
    var list by remember { mutableStateOf(false) }; var sleep by remember { mutableStateOf(false) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val wide = LocalTv.current || androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    if (sleep) SleepDialog(vm, false) { sleep = false }
    val controls: @Composable ColumnScope.() -> Unit = {
        Text(c?.title.orEmpty(), color = ak.text, fontSize = 23.sp, lineHeight = 29.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(c?.sub.orEmpty(), Modifier.padding(top = 4.dp, bottom = 14.dp), color = ak.dim, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Seek(drag ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f, { drag = it }, Modifier.fillMaxWidth(), { drag?.let { m.seek((it * duration).toLong()) }; drag = null })
        Row { Text(clock(drag?.let { (it * duration).toLong() } ?: position), Modifier.weight(1f), color = ak.dim, fontSize = 14.sp); Text(clock(duration), color = ak.dim, fontSize = 14.sp) }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Ic(I.Shuffle, stringResource(R.string.shuffle), { m.mix() }, if (m.shuffle) ak.blueText else ak.dim)
            Ic(I.SkipPrevious, stringResource(R.string.previous), { m.prev() })
            BigPlay(playing, 68.dp, Modifier.firstFocus()) { m.toggle() }
            Ic(I.SkipNext, stringResource(R.string.next), { m.next() })
            Ic(if (m.repeat == Player.REPEAT_MODE_ONE) I.RepeatOne else I.Repeat, stringResource(R.string.repeat), { m.loop() }, if (m.repeat != Player.REPEAT_MODE_OFF) ak.blueText else ak.dim)
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            Ic(I.QueueMusic, stringResource(R.string.queue), { list = true }, ak.dim); Ic(I.Equalizer, stringResource(R.string.equalizer), { vm.open(Screen.Equalizer) }, if (vm.prefs.value.eqOn) ak.blueText else ak.dim)
            Ic(I.Bedtime, stringResource(R.string.sleep_timer), { sleep = true }, if (vm.app.sleep.on) ak.blueText else ak.dim)
            if (!LocalTv.current && c != null) Ic(I.Cast, stringResource(R.string.play_on_tv), { m.pause(); vm.open(Screen.Send(c)) }, ak.dim)
        }
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(if (ak.dark) Color(0xFF0C2352) else Color(0xFFD5E5FF), ak.bg), endY = 1100f))) {
        Column(Modifier.fillMaxSize()) {
            TopBar(stringResource(R.string.now_playing), { vm.back() })
            if (wide) Row(Modifier.weight(1f).padding(horizontal = 40.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Art(c?.art, I.MusicNote, Modifier.fillMaxHeight(.86f).aspectRatio(1f).clip(R16), iconSize = 96.dp, tint = Cyan)
                Column(Modifier.weight(1f).padding(start = 40.dp), verticalArrangement = Arrangement.Center, content = controls)
            } else Column(Modifier.weight(1f).padding(horizontal = 28.dp)) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Art(c?.art, I.MusicNote, Modifier.fillMaxWidth().aspectRatio(1f, false).clip(R16), iconSize = 110.dp, tint = Cyan) }
                Spacer(Modifier.height(18.dp)); controls(); Spacer(Modifier.navigationBarsPadding().height(18.dp))
            }
        }
    }
    if (list) SheetBoxList({ list = false }, stringResource(R.string.queue)) {
        val st = rememberLazyListState(m.index.coerceAtLeast(0))
        LazyColumn(state = st) { itemsIndexed(m.queue) { i, q -> Line(q.title, q.sub, { m.jump(i) }, if (i == m.index) Modifier.firstFocus() else Modifier, on = i == m.index) { Text("${i + 1}", Modifier.width(34.dp), color = ak.dim, fontSize = 14.sp) } } }
    }
}

@Composable
fun BigPlay(playing: Boolean, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(modifier.size(size).tvRing(CircleShape).clip(CircleShape).background(ak.blue).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Icon(if (playing) I.Pause else I.PlayArrow, stringResource(if (playing) R.string.pause else R.string.play), Modifier.size(size * .56f), tint = Color.White) }

/** İçinde kendi kayan listesi olan pencere. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetBoxList(onClose: () -> Unit, title: String, content: @Composable () -> Unit) {
    val inner: @Composable () -> Unit = { Text(title, Modifier.padding(start = 20.dp, bottom = 10.dp), color = ak.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold); content() }
    if (LocalTv.current) androidx.compose.ui.window.Dialog(onClose, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { Surface(Modifier.width(480.dp).padding(vertical = 16.dp), shape = R16, color = ak.card) { Column(Modifier.padding(vertical = 18.dp)) { inner() } } }
    else ModalBottomSheet(onClose, containerColor = ak.card, contentColor = ak.text) { inner() }
}

@Composable
fun SleepDialog(vm: Vm, video: Boolean, onClose: () -> Unit) {
    val s = vm.app.sleep
    Box2(stringResource(R.string.sleep_timer), onClose) {
        if (s.until > 0) Text(stringResource(R.string.sleep_left, left(s.left())), Modifier.padding(bottom = 8.dp), color = ak.blueText, fontSize = 15.sp)
        listOf(15, 30, 45, 60, 90).forEach { m -> Pick(stringResource(R.string.n_min, m), false, { s.set(m); vm.app.say(R.string.sleep_set, m); onClose() }) }
        if (video) Pick(stringResource(R.string.end_of_video), s.endOfVideo, { s.atEnd(); onClose() })
        if (s.on) Pick(stringResource(R.string.turn_off), false, { s.cancel(); onClose() })
    }
}

@Composable
fun EqualizerScreen(vm: Vm) {
    val s by vm.prefs.state.collectAsState()
    fun apply(f: (Settings) -> Settings) { vm.prefs.update(f); MusicService.self?.sound(); vm.app.engine.equalize() }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.equalizer), { vm.back() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) { SettingRow(I.Equalizer, stringResource(R.string.equalizer), sub = stringResource(R.string.eq_sub), onClick = { apply { it.copy(eqOn = !it.eqOn) } }) { Toggle(s.eqOn) } }
            LazyRow(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(start = 16.dp, end = sideEnd)) {
                itemsIndexed(EQ_PRESETS) { i, p -> Chip(stringResource(p.name), s.eqPreset == i && s.eqOn, { apply { it.copy(eqOn = true, eqPreset = i, eq = p.v.toList()) } }) }
            }
            EQ_FREQ.forEachIndexed { i, f ->
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = sideEnd), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (f >= 1000) "${f / 1000} kHz" else "$f Hz", Modifier.width(66.dp), color = ak.dim, fontSize = 14.sp)
                    Seek(s.eq[i], { v -> vm.prefs.update { it.copy(eqPreset = -1, eq = it.eq.toMutableList().also { l -> l[i] = (v * 2).toInt() / 2f }) } }, Modifier.weight(1f), { apply { it } }, s.eqOn, -12f..12f, mid = true)
                    Text(if (s.eq[i] == 0f) "0" else "%+.0f".format(s.eq[i]), Modifier.width(44.dp).padding(start = 10.dp), color = if (s.eqOn) ak.text else ak.dim, fontSize = 14.sp)
                }
            }
        }
    }
}
