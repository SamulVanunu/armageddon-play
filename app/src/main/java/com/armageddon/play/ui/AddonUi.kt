package com.armageddon.play.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.play.R
import com.armageddon.play.data.*
import com.armageddon.play.plug.*
import kotlinx.coroutines.*

@Composable
fun AddAddonDialog(vm: Vm, start: String, onClose: () -> Unit) {
    var url by remember { mutableStateOf(start) }
    var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf<String?>(null) }; var page by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<Any?>(null) }
    val scope = rememberCoroutineScope(); val c = LocalContext.current; val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val look = { busy = true; error = null; page = null; scope.launch { runCatching { withContext(Dispatchers.IO) { vm.find(url) } }.onSuccess { found = it; keyboard?.hide() }.onFailure { if (it is NeedsSetup) page = it.page else error = vm.app.why(it) }; busy = false }; Unit }
    LaunchedEffect(Unit) { if (start.isNotEmpty()) look() }
    val a = found as? Addon; val r = found as? Repo; val x = found as? Extra
    Box2(stringResource(R.string.add_addon), onClose, { if (r != null) MainBtn(stringResource(R.string.add), { onClose(); vm.addRepo(r) }) else if (x != null) MainBtn(stringResource(R.string.add), { onClose(); vm.add(x) }) else if (a != null) MainBtn(stringResource(R.string.add), { onClose(); vm.add(a) }) else MainBtn(stringResource(R.string.find), look, enabled = url.isNotBlank() && !busy) }, keep = true) {
        if (r != null) {
            Text(r.name, color = ak.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold); if (r.about.isNotEmpty()) Text(r.about, Modifier.padding(top = 4.dp), fontSize = 15.sp, lineHeight = 21.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
            Text((if (r.kind == Kind.NUVIO) "Nuvio" else "CloudStream") + " • " + pluralStringResource(R.plurals.n_plugs, r.plugs.size, r.plugs.size), Modifier.padding(top = 6.dp), color = ak.blueText, fontSize = 15.sp)
            Text(stringResource(if (r.kind == Kind.NUVIO) R.string.nuvio_warning else R.string.cloud_warning), Modifier.padding(top = 12.dp), fontSize = 14.sp, lineHeight = 20.sp)
        } else if (x != null) {
            Text(x.name, color = ak.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis); Text(extraKind(x), Modifier.padding(top = 6.dp), color = ak.blueText, fontSize = 15.sp)
            Text(stringResource(if (x.shelves.isNotEmpty()) R.string.shelves_note else R.string.badges_note), Modifier.padding(top = 12.dp), fontSize = 14.sp, lineHeight = 20.sp)
        } else if (a != null) {
            Text(a.name, color = ak.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold); if (a.about.isNotEmpty()) Text(a.about, Modifier.padding(top = 4.dp), fontSize = 15.sp, lineHeight = 21.sp, maxLines = 6)
            Text(stringResource(R.string.addon_warning), Modifier.padding(top = 12.dp), fontSize = 14.sp, lineHeight = 20.sp)
        } else {
            Text(stringResource(R.string.add_addon_sub), fontSize = 15.sp, lineHeight = 21.sp)
            Field(url, stringResource(R.string.addon_url), { url = it; error = null }, KeyboardType.Uri, hint = "https://…", focus = start.isEmpty(), onDone = { if (url.isNotBlank()) look() })
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            error?.let { Text(it, Modifier.padding(vertical = 6.dp), color = Danger, fontSize = 15.sp) }
            page?.let { p -> Text(stringResource(R.string.needs_setup), Modifier.padding(vertical = 6.dp), fontSize = 15.sp, lineHeight = 21.sp); TextBtn(stringResource(R.string.open_setup), { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p))) }.onFailure { vm.app.say(R.string.no_browser) } }) }
            if (LocalTv.current) Text(stringResource(R.string.tv_type_tip), Modifier.padding(top = 4.dp), fontSize = 14.sp, lineHeight = 19.sp)
        }
    }
}

@Composable
private fun extraKind(x: Extra) = if (x.shelves.isNotEmpty()) pluralStringResource(R.plurals.n_tiles, x.shelves.sumOf { it.folders.size }, x.shelves.sumOf { it.folders.size }) else pluralStringResource(R.plurals.n_badges, x.badges.size, x.badges.size)

@Composable
fun AddonsScreen(vm: Vm) {
    val l by vm.app.addons.all.collectAsState(); val repos by vm.app.repos.all.collectAsState(); val pulse by vm.app.health.state.collectAsState(); val offA by vm.app.addons.off.collectAsState(); val offR by vm.app.repos.off.collectAsState(); var sheet by remember { mutableStateOf<Any?>(null) }
    val extras by vm.app.extras.state.collectAsState()
    var delX by remember { mutableStateOf<Extra?>(null) }
    delX?.let { x -> Box2(stringResource(R.string.remove_addon), { delX = null }, { MainBtn(stringResource(R.string.delete), { delX = null; vm.app.extras.remove(x) }, danger = true) }) { Text(stringResource(R.string.remove_addon_sub, x.name), fontSize = 16.sp); SharedNote(vm) } }
    var del by remember { mutableStateOf<Addon?>(null) }
    sheet?.let { SourceSheet(vm, it, { x -> del = x }, { x -> delX = x }) { sheet = null } }
    val c = LocalContext.current
    del?.let { a -> Box2(stringResource(R.string.remove_addon), { del = null }, { MainBtn(stringResource(R.string.delete), { del = null; vm.app.addons.remove(a); vm.stale() }, danger = true) }) { Text(stringResource(R.string.remove_addon_sub, a.name), fontSize = 16.sp); SharedNote(vm) } }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.my_addons), { vm.back() }) { if (l.isNotEmpty() || repos.isNotEmpty() || extras.isNotEmpty()) Ic(I.Refresh, stringResource(R.string.check_all), { vm.checkAll() }, enabled = pulse.values.none { it.pulse == Pulse.BUSY }); if (LocalTv.current) Ic(I.QrCode2, stringResource(R.string.web), { vm.open(Screen.Web) }); Ic(I.Add, stringResource(R.string.add_addon), { vm.addAddon = true }) }
        if (l.isEmpty() && repos.isEmpty() && extras.isEmpty()) Empty(I.Extension, stringResource(R.string.no_addons), stringResource(R.string.no_addons_sub)) { MainBtn(stringResource(R.string.add_addon), { vm.addAddon = true }) }
        else LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(repos, key = { "depo " + it.url }) { r ->
                Card(Modifier.fillMaxWidth().padding(start = 16.dp, end = sideEnd, top = 5.dp, bottom = 5.dp), { vm.open(Screen.RepoPage(r.url)) }) {
                    Row(Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Tile(I.Extension, if (r.kind == Kind.NUVIO) Color(0xFFB07CFF) else Color(0xFF3CC98A), 44.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(r.name, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text((if (r.kind == Kind.NUVIO) "Nuvio" else "CloudStream") + " • " + stringResource(R.string.plugs_on, r.plugs.count { it.on }, r.plugs.size), color = ak.dim, fontSize = 13.sp); PulseLine(pulse[r.url], r.url in offR) }
                        Ic(I.MoreVert, stringResource(R.string.more), { sheet = r }, ak.dim)
                    }
                }
            }
            items(l, key = { it.url }) { a ->
                Card(Modifier.fillMaxWidth().padding(start = 16.dp, end = sideEnd, top = 5.dp, bottom = 5.dp)) {
                    Row(Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Art(a.logo, I.Extension, Modifier.size(44.dp).clip(R12), androidx.compose.ui.layout.ContentScale.Fit, 24.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(a.name, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); if (a.about.isNotEmpty()) Text(a.about, color = ak.dim, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis); PulseLine(pulse[a.url], a.url in offA) }
                        Ic(I.MoreVert, stringResource(R.string.more), { sheet = a }, ak.dim)
                    }
                }
            }
            items(extras, key = { "ek " + it.url }) { x ->
                Card(Modifier.fillMaxWidth().padding(start = 16.dp, end = sideEnd, top = 5.dp, bottom = 5.dp)) {
                    Row(Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Tile(if (x.shelves.isNotEmpty()) I.ViewList else I.Star, Color(0xFFE8B93F), 44.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(x.name, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(extraKind(x) + " • " + x.host, color = ak.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); PulseLine(pulse[x.url], false) }
                        Ic(I.MoreVert, stringResource(R.string.more), { sheet = x }, ak.dim)
                    }
                }
            }
        }
    }
}

/** Kaynağın son denetimde ne durumda olduğu. */
@Composable
fun PulseLine(c: Check?, off: Boolean) {
    val (t, col) = if (off) R.string.p_off to ak.dim else when (c?.pulse) { null -> return; Pulse.BUSY -> R.string.p_busy to ak.blueText; Pulse.OK -> R.string.p_ok to (if (ak.dark) Color(0xFF3CC98A) else Color(0xFF0A7245)); Pulse.SLOW -> R.string.p_slow to (if (ak.dark) Color(0xFFE0A93B) else Color(0xFF7D5700)); Pulse.EMPTY -> R.string.p_empty to (if (ak.dark) Color(0xFFE0A93B) else Color(0xFF7D5700)); Pulse.DOWN -> R.string.p_down to Danger }
    val more = listOfNotNull(if (!off && c != null && c.updates > 0) stringResource(R.string.p_updates, c.updates) else null, if (!off && c != null && c.pulse != Pulse.BUSY) ago(c.at) else null)
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(col)); Text((listOf(stringResource(t)) + more).joinToString(" • "), Modifier.padding(start = 7.dp), color = col, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}
@Composable
private fun SourceSheet(vm: Vm, x: Any, onDel: (Addon) -> Unit, onDelX: (Extra) -> Unit, onClose: () -> Unit) = SheetBox(onClose) {
    val c = LocalContext.current; val tv = LocalTv.current
    val name = when (x) { is Addon -> x.name; is Repo -> x.name; is Extra -> x.name; else -> "" }; val url = when (x) { is Addon -> x.url; is Repo -> x.url; is Extra -> x.url; else -> "" }
    Text(name, Modifier.padding(horizontal = 12.dp), color = ak.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text(runCatching { java.net.URI(url).host }.getOrNull().orEmpty(), Modifier.padding(start = 12.dp, top = 2.dp, bottom = 8.dp), color = ak.dim, fontSize = 14.sp)
    Box(Modifier.firstFocus()) { SheetRow(I.Refresh, stringResource(R.string.check_this), { onClose(); vm.checkOne(x) }) }
    if (x is Repo) SheetRow(I.Extension, stringResource(R.string.show_plugs), { onClose(); vm.open(Screen.RepoPage(x.url)) })
    if (x is Addon) { val on = x.url !in vm.app.addons.off.value; SheetRow(if (on) I.Block else I.Check, stringResource(if (on) R.string.turn_off_src else R.string.turn_on_src), { onClose(); vm.app.addons.turn(x, !on); vm.stale() }); val l = vm.app.addons.all.value; if (l.size > 1 && l.first() !== x) SheetRow(I.KeyboardArrowUp, stringResource(R.string.move_up), { onClose(); vm.app.addons.move(x.url, -1); vm.stale() }) }
    if (x is Repo) { val on = x.url !in vm.app.repos.off.value; SheetRow(if (on) I.Block else I.Check, stringResource(if (on) R.string.turn_off_src else R.string.turn_on_src), { onClose(); vm.app.repos.turn(x, !on); vm.stale(); vm.syncClouds() }) }
    if (x is Addon && !tv) { x.setup?.let { p -> SheetRow(I.Settings, stringResource(R.string.open_setup), { onClose(); runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p))) }.onFailure { vm.app.say(R.string.no_browser) } }) }; SheetRow(I.Cast, stringResource(R.string.send_to_tv), { onClose(); vm.open(Screen.Send(null, "addon", org.json.JSONObject().put("url", x.url).toString())) }) }
    if (x is Repo && !tv) SheetRow(I.Cast, stringResource(R.string.send_to_tv), { onClose(); vm.open(Screen.Send(null, "addon", org.json.JSONObject().put("url", x.url).toString())) })
    SheetRow(I.Delete, stringResource(R.string.delete), { onClose(); when (x) { is Addon -> onDel(x); is Extra -> onDelX(x); is Repo -> vm.open(Screen.RepoPage(x.url)) } }, Danger, Danger)
}

/** Ortak eklentiyi silmek öteki profilleri de etkiler. */
@Composable
fun SharedNote(vm: Vm) { val l by vm.app.people.state.collectAsState(); if (vm.app.me.let { it.id.isEmpty() || !it.own } && l.any { it.id != vm.app.me.id && !it.own }) Text(stringResource(R.string.shared_note), Modifier.padding(top = 10.dp), fontSize = 15.sp, lineHeight = 21.sp) }
