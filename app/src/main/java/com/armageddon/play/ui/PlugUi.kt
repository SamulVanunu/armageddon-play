package com.armageddon.play.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.play.R
import com.armageddon.play.data.*
import com.armageddon.play.plug.*
import com.lagradost.cloudstream3.MainPageRequest
import kotlinx.coroutines.launch

/** Bir bölümün devamı, sayfa sayfa. */
@Composable
fun CloudAllScreen(vm: Vm, s: Screen.CloudAll) {
    val list by vm.app.cloud.providers.collectAsState(); val p = list.firstOrNull { it.name == s.provider }
    val k = "grid|cs|" + s.provider + "|" + s.name + "|" + s.data; val page = vm.keep("sayfa|$k") { intArrayOf(0) }
    Column(Modifier.fillMaxSize()) {
        TopBar(s.name.ifEmpty { s.provider }, { vm.back() })
        if (p == null) Loading() else PosterGrid(vm, vm.keep(k) { Grid() }, k) { n -> if (n == 0) page[0] = 0; page[0]++; vm.app.cloud.page(p, MainPageRequest(s.name, s.data, s.wide), page[0]).flatMap { it.items } }
    }
}

/** Bir deponun eklentileri: kur, kaldır, güncelle. */
@Composable
fun RepoScreen(vm: Vm, s: Screen.RepoPage) {
    val repos by vm.app.repos.all.collectAsState()
    val r = repos.firstOrNull { it.url == s.url }
    if (r == null) { LaunchedEffect(Unit) { vm.back() }; return }
    val broken by vm.app.cloud.broken.collectAsState()
    var del by remember { mutableStateOf(false) }; var q by remember { mutableStateOf("") }
    val c = LocalContext.current; val tv = LocalTv.current
    if (del) Box2(stringResource(R.string.remove_repo), { del = false }, { MainBtn(stringResource(R.string.delete), { del = false; vm.removeRepo(r) }, danger = true) }) { Text(stringResource(R.string.remove_repo_sub, r.name), fontSize = 16.sp, lineHeight = 22.sp); SharedNote(vm) }
    val off = r.plugs.filter { !it.on && !it.down }
    val shown = remember(r, q) { val k = foldText(q.trim()); r.plugs.filter { k.isEmpty() || foldText(it.name + " " + it.about + " " + it.lang).contains(k) }.sortedByDescending { it.on } }
    Column(Modifier.fillMaxSize()) {
        TopBar(r.name, { vm.back() }) {
            Ic(I.Refresh, stringResource(R.string.refresh), { vm.refresh(r) })
            if (!tv) Ic(I.Cast, stringResource(R.string.send_to_tv), { vm.open(Screen.Send(null, "addon", org.json.JSONObject().put("url", r.url).toString())) })
            Ic(I.Delete, stringResource(R.string.delete), { del = true })
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "bas") {
                Column(Modifier.padding(start = 20.dp, end = sideEnd + 4.dp, bottom = 8.dp)) {
                    Text((if (r.kind == Kind.NUVIO) "Nuvio" else "CloudStream") + " • " + stringResource(R.string.plugs_on, r.plugs.count { it.on }, r.plugs.size), color = ak.blueText, fontSize = 15.sp)
                    Text(stringResource(if (r.kind == Kind.NUVIO) R.string.nuvio_repo_note else R.string.cloud_repo_note), Modifier.padding(top = 6.dp), color = ak.dim, fontSize = 14.sp, lineHeight = 20.sp)
                    if (r.adult > 0) Text(pluralStringResource(R.plurals.adult_hidden, r.adult, r.adult), Modifier.padding(top = 4.dp), color = ak.dim, fontSize = 14.sp)
                    if (off.size > 1) MainBtn(stringResource(R.string.install_all, off.size), { vm.install(r, off) }, Modifier.padding(top = 12.dp), icon = I.Add)
                    if (r.plugs.size > 12) Field(q, stringResource(R.string.search), { q = it })
                }
            }
            items(shown, key = { it.id }) { p ->
                val busy = vm.installing[r.url + p.id] == true
                val path = remember(r.url, p.id) { vm.app.repos.file(r, p).path }
                val bad = broken[path]
                val lang = p.lang.split(", ").filter { it.isNotEmpty() }.joinToString(", ") { l -> java.util.Locale.forLanguageTag(l).getDisplayLanguage(c.resources.configuration.locales[0]).ifEmpty { l } }
                val info = if (p.down) stringResource(R.string.plug_down) else if (p.on && bad != null) stringResource(R.string.plug_broken) else listOf(lang, p.about).filter { it.isNotEmpty() }.joinToString(" • ").ifEmpty { p.types.take(3).map { typeName(vm, if (it.lowercase() in listOf("tv", "tvseries")) "series" else it.lowercase()) }.distinct().joinToString(", ") }
                Card(Modifier.fillMaxWidth().padding(start = 16.dp, end = sideEnd, top = 5.dp, bottom = 5.dp)) {
                    Row(Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Art(p.icon, I.Extension, Modifier.size(44.dp).clip(R12), ContentScale.Fit, 24.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(p.name, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); if (info.isNotEmpty()) Text(info, color = if (p.down || (p.on && bad != null)) Danger else ak.dim, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        when {
                            busy -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp) }
                            p.on -> { val set = if (r.kind == Kind.CLOUDSTREAM && !tv) vm.app.cloud.settings(path) else null; if (set != null) Ic(I.Settings, stringResource(R.string.settings), { runCatching { set(c) }.onFailure { vm.app.say(R.string.plug_no_settings) } }, ak.dim); Ic(I.Delete, stringResource(R.string.remove_named, p.name), { vm.uninstall(r, p) }, ak.dim) }
                            !p.down -> TextBtn(stringResource(R.string.install), { vm.install(r, listOf(p)) })
                        }
                    }
                }
            }
        }
    }
}
