package com.armageddon.play.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.play.R
import com.armageddon.play.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val FAV = "\u0000fav"

@Composable
fun LiveScreen(vm: Vm) {
    val lists by vm.app.live.lists.collectAsState()
    var id by remember { mutableStateOf(vm.lastFocus["list"]) }
    val l = lists.firstOrNull { it.id == id } ?: lists.firstOrNull() ?: return
    val items by produceState<List<Item>?>(null, l) { value = withContext(Dispatchers.IO) { vm.app.live.items(l.id) } }
    LaunchedEffect(l.id, l.updated) { withContext(Dispatchers.IO) { if (vm.prefs.value.epg) vm.app.live.loadGuide(l) } }
    LiveContent(vm, lists, l, items) { id = it; vm.lastFocus["list"] = it }
}

@Composable
fun LiveContent(vm: Vm, lists: List<LiveList>, l: LiveList, items: List<Item>?, onList: (String) -> Unit) {
    val fav by vm.app.live.favorites.collectAsState()
    val guide by vm.app.live.guide.collectAsState()
    var group by remember(l.id) { mutableStateOf(vm.lastFocus["group" + l.id] ?: "") }
    var q by remember { mutableStateOf<String?>(null) }
    var pick by remember { mutableStateOf(false) }
    val all = items.orEmpty()
    val groups = remember(items) { all.map { it.group }.filter { it.isNotEmpty() }.distinct() }
    val shown = remember(items, group, fav, q) { val k = q?.let { foldText(it.trim()) }; if (!k.isNullOrEmpty()) all.filter { foldText(it.title).contains(k) } else when (group) { "" -> all; FAV -> all.filter { it.key in fav }; else -> all.filter { it.group == group } } }
    // Program ilerledikçe çubuk da ilerlesin.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    if (pick) Choice(stringResource(R.string.my_lists), lists.map { it.id to it.name }, l.id, { pick = false }) { onList(it) }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.tab_live), null) {
            if (lists.size > 1) TextBtn(l.name, { pick = true })
            Ic(if (q == null) I.Search else I.Close, stringResource(R.string.search), { q = if (q == null) "" else null }); Ic(I.Edit, stringResource(R.string.my_lists), { vm.open(Screen.LiveLists) })
        }
        if (q != null) Box(Modifier.padding(start = 16.dp, end = sideEnd)) { Field(q.orEmpty(), stringResource(R.string.search_channel), { q = it }, focus = true, onDone = {}) }
        else LazyRow(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(start = 16.dp, end = sideEnd)) {
            item { Chip(stringResource(R.string.all), group == "", { group = ""; vm.lastFocus["group" + l.id] = "" }) }
            if (all.any { it.key in fav }) item { Chip(stringResource(R.string.favorites), group == FAV, { group = FAV; vm.lastFocus["group" + l.id] = FAV }, I.Star) }
            items(groups) { g -> Chip(g, group == g, { group = g; vm.lastFocus["group" + l.id] = g }) }
        }
        if (items == null) Loading() else {
            val st = rememberLazyListState(remember(l.id, group) { shown.indexOfFirst { it.key == vm.lastFocus["channel"] }.coerceAtLeast(0) })
            LazyColumn(state = st, contentPadding = PaddingValues(bottom = 24.dp, end = if (LocalTv.current) 24.dp else 0.dp)) {
                itemsIndexed(shown, key = { i, c -> c.key + i }) { n, c ->
                    val p = remember(guide, now, c.key) { vm.app.live.now(c, now) }
                    Line(c.title, p?.title ?: c.group, { vm.lastFocus["channel"] = c.key; vm.play(shown, n) }, if (c.key == vm.lastFocus["channel"] || (n == 0 && vm.lastFocus["channel"] == null)) Modifier.firstFocus() else Modifier, { vm.app.live.toggle(c.key) }, false, {
                        if (p != null) Bar((now - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1), Modifier.width(54.dp))
                        Ic(if (c.key in fav) I.Star else I.StarBorder, stringResource(if (c.key in fav) R.string.unfavorite else R.string.favorite), { vm.app.live.toggle(c.key) }, if (c.key in fav) androidx.compose.ui.graphics.Color(0xFFF2B33B) else ak.dim)
                    }) { Art(c.art, I.LiveTv, Modifier.size(64.dp, 46.dp).clip(R12), ContentScale.Fit, 24.dp) }
                }
            }
        }
    }
}

@Composable
fun AddLiveDialog(vm: Vm, onClose: () -> Unit) {
    var url by remember { mutableStateOf("") }; var name by remember { mutableStateOf("") }; var epg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope(); val c = LocalContext.current
    val go: (ByteArray?, String) -> Unit = { data, n ->
        busy = true; error = null
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { if (data == null) { val u = url.trim().let { if ("://" in it) it else "http://$it" }; vm.app.live.add(name, u, null, epg) } else vm.app.live.add(name.ifBlank { n }, "", data, epg) } }
                .onSuccess { vm.app.say(R.string.list_added, it.name); onClose() }.onFailure { error = vm.app.why(it) }
            busy = false
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) scope.launch {
        val b = withContext(Dispatchers.IO) { runCatching { c.contentResolver.openInputStream(u)!!.use { it.readBytes() } }.getOrNull() }
        if (b == null) error = vm.app.loc.getString(R.string.err_connect) else go(b, u.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "M3U")
    } }
    Box2(stringResource(R.string.add_live), onClose, { MainBtn(stringResource(R.string.add), { go(null, "") }, enabled = url.isNotBlank() && !busy) }, keep = true) {
        Text(stringResource(R.string.add_live_sub), fontSize = 15.sp, lineHeight = 21.sp)
        Field(url, stringResource(R.string.list_url), { url = it; error = null }, KeyboardType.Uri, hint = "http://…/liste.m3u", focus = true)
        Field(name, stringResource(R.string.name_optional), { name = it })
        Field(epg, stringResource(R.string.epg_optional), { epg = it }, KeyboardType.Uri)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
        error?.let { Text(it, Modifier.padding(vertical = 6.dp), color = Danger, fontSize = 15.sp) }
        TextBtn(stringResource(R.string.from_file), { runCatching { pick.launch(arrayOf("*/*")) }.onFailure { vm.app.say(R.string.no_picker) } })
        if (LocalTv.current) Text(stringResource(R.string.tv_type_tip), Modifier.padding(top = 4.dp), fontSize = 14.sp, lineHeight = 19.sp)
    }
}

@Composable
fun LiveListsScreen(vm: Vm) {
    val lists by vm.app.live.all.collectAsState(); val off by vm.app.live.off.collectAsState(); val pulse by vm.app.health.state.collectAsState()
    var del by remember { mutableStateOf<LiveList?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    del?.let { l -> Box2(stringResource(R.string.remove_list), { del = null }, { MainBtn(stringResource(R.string.delete), { del = null; vm.app.live.remove(l); if (vm.app.live.lists.value.isEmpty() && vm.tab == Tab.LIVE) vm.home() }, danger = true) }) { Text(stringResource(R.string.remove_list_sub, l.name), fontSize = 16.sp, lineHeight = 22.sp) } }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.my_lists), { vm.back() }) { Ic(I.Add, stringResource(R.string.add_live), { vm.addLive = true }) }
        if (lists.isEmpty()) Empty(I.LiveTv, stringResource(R.string.no_lists), stringResource(R.string.no_lists_sub)) { MainBtn(stringResource(R.string.add_live), { vm.addLive = true }) }
        else LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(lists, key = { it.id }) { l ->
                Card(Modifier.fillMaxWidth().padding(start = 16.dp, end = sideEnd, top = 5.dp, bottom = 5.dp)) {
                    Row(Modifier.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(l.name, fontSize = 16.sp); Text(pluralStringResource(R.plurals.channels_n, l.count, l.count), color = ak.dim, fontSize = 14.sp); PulseLine(pulse[l.id], l.id in off) }
                        if (l.url.isNotEmpty()) Ic(I.Refresh, stringResource(R.string.refresh), { busy = l.id; scope.launch { withContext(Dispatchers.IO) { vm.app.health.live(l) }; busy = null } }, ak.dim, busy == null)
                        Ic(if (l.id in off) I.Check else I.Block, stringResource(if (l.id in off) R.string.turn_on_src else R.string.turn_off_src), { vm.app.live.turn(l, l.id in off) }, ak.dim)
                        if (l.url.isNotEmpty() && !LocalTv.current) Ic(I.Cast, stringResource(R.string.send_to_tv), { vm.open(Screen.Send(null, "list", org.json.JSONObject().put("name", l.name).put("url", l.url).toString())) }, ak.dim)
                        Ic(I.Delete, stringResource(R.string.delete), { del = l }, ak.dim)
                    }
                    if (busy == l.id) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
    }
}
