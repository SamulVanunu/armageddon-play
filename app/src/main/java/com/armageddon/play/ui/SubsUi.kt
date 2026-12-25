package com.armageddon.play.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.play.R
import com.armageddon.play.data.*
import com.armageddon.play.play.Engine
import kotlinx.coroutines.*
import java.io.File

/** Altyazı hesabı: anahtarı kullanıcı kendisi alır. */
@Composable
fun SubAccountScreen(vm: Vm) {
    val o = vm.app.opensubs; val c = LocalContext.current; val tv = LocalTv.current
    var key by remember { mutableStateOf(o.key) }; var user by remember { mutableStateOf(o.user) }; var pass by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var note by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val good = stringResource(R.string.key_works)
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.net_subs), { vm.back() })
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(start = 20.dp, end = if (tv) 40.dp else 20.dp, bottom = 24.dp)) {
            Text(stringResource(R.string.key_how), color = ak.dim, fontSize = 16.sp, lineHeight = 24.sp)
            if (!tv) TextBtn(stringResource(R.string.open_site), { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.opensubtitles.com/consumers"))) }.onFailure { vm.app.say(R.string.no_browser) } }) else TextBtn(stringResource(R.string.web), { vm.open(Screen.Web) })
            Field(key, stringResource(R.string.api_key), { key = it }); Field(user, stringResource(R.string.user_optional), { user = it }); Field(pass, stringResource(R.string.pass_optional), { pass = it }, KeyboardType.Password, true)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 10.dp))
            note?.let { (ok, t) -> Text(t, Modifier.padding(vertical = 8.dp), color = if (ok) Color(0xFF3CC98A) else Danger, fontSize = 15.sp, lineHeight = 21.sp) }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MainBtn(stringResource(R.string.save_test), { busy = true; note = null; vm.work({ runCatching { o.save(key, user, pass.ifEmpty { null }); o.test() } }) { r -> busy = false; note = r.isSuccess to (r.exceptionOrNull()?.let { vm.app.why(it) } ?: good) } }, enabled = key.isNotBlank() && !busy)
                if (o.ready) TextBtn(stringResource(R.string.delete), { o.save("", "", ""); key = ""; user = ""; pass = ""; note = null }, Danger)
            }
        }
    }
}

/** Oynatıcıdaki "İnternette ara" bölümü. */
@Composable
fun ColumnScope.FindSubs(vm: Vm, e: Engine, i: Item, onClose: () -> Unit) {
    val p = Meta.parse(i.meta); val n = vm.now; val g = remember(i.key) { OpenSubs.guess(if (n != null) n.meta.name else i.title) }
    val season = n?.episode?.season ?: g.season; val ep = n?.episode?.no ?: g.episode
    var q by remember(i.key) { mutableStateOf(g.name) }; var l by remember { mutableStateOf<List<FoundSub>?>(null) }; var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf<String?>(null) }; var typed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope(); val lang = vm.app.lang
    fun go() { busy = true; error = null; scope.launch {
        runCatching { withContext(Dispatchers.IO) { val h = if (i.url.startsWith("/")) OpenSubs.hash(File(i.url)) else null; vm.app.opensubs.search(q, listOf(lang, "en").distinct(), p?.get(1)?.takeIf { !typed && it.startsWith("tt") }, season, ep, h) } }.onSuccess { l = it }.onFailure { error = vm.app.why(it) }
        busy = false
    } }
    if (!vm.app.opensubs.ready) { Text(stringResource(R.string.key_needed), Modifier.padding(14.dp), color = Color.White, fontSize = 16.sp, lineHeight = 23.sp); MainBtn(stringResource(R.string.add_key), { e.pause(); onClose(); vm.back(); vm.open(Screen.SubAccount) }, Modifier.padding(horizontal = 14.dp).firstFocus()); return }
    LaunchedEffect(Unit) { go() }
    Box(Modifier.padding(horizontal = 12.dp)) { Field(q, stringResource(R.string.film_or_series), { q = it; typed = true }, onDone = { go() }) }
    Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { MainBtn(stringResource(R.string.search), { go() }, Modifier.firstFocus(), !busy); if (season != null && ep != null) Text(stringResource(R.string.ep_short, season, ep), color = Color.White, fontSize = 15.sp) }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(14.dp))
    error?.let { Text(it, Modifier.padding(14.dp), color = Danger, fontSize = 15.sp, lineHeight = 21.sp) }
    if (l?.isEmpty() == true && !busy) Text(stringResource(R.string.no_results), Modifier.padding(14.dp), color = ak.dim, fontSize = 15.sp)
    l?.take(40)?.forEach { s -> Pick(s.name, false, { busy = true; scope.launch {
        runCatching { withContext(Dispatchers.IO) { vm.app.submem.put(i.key, Sub(s.name.take(60) + ".srt", "", s.lang), vm.app.opensubs.download(s)) } }.onSuccess { x -> if (e.item?.key == i.key) e.addSub(x); vm.app.say(R.string.sub_added); onClose() }.onFailure { error = vm.app.why(it) }
        busy = false
    } }, sub = listOfNotNull(langName(s.lang), if (s.exact) stringResource(R.string.exact) else null, if (s.machine) stringResource(R.string.machine) else null).joinToString(" • ")) }
}

/** TV'de sistemin dosya seçicisi olmayabilir; klasörler burada gezilir. */
@Composable
fun ColumnScope.PickSubFile(vm: Vm, onPick: (File) -> Unit) {
    var at by remember { mutableStateOf<File?>(null) }
    val list by produceState(emptyList<File>(), at) { value = withContext(Dispatchers.IO) { val d = at; if (d == null) vm.roots.map { File(it.path) } else d.listFiles().orEmpty().filter { !it.name.startsWith(".") && (it.isDirectory || extOf(it.name) in SUB_EXT) }.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() }) } }
    val top = at?.let { a -> vm.roots.any { it.path == a.path } } == true
    if (at != null) SheetRow(I.ArrowBack, stringResource(R.string.up_folder), { at = if (top) null else at!!.parentFile }, color = Color.White)
    if (at != null && list.isEmpty()) Text(stringResource(R.string.no_subs_here), Modifier.padding(14.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 21.sp)
    list.forEachIndexed { n, f -> Box(if (n == 0) Modifier.firstFocus(at) else Modifier) { SheetRow(if (at == null || f.isDirectory) I.Folder else I.Subtitles, if (at == null) vm.roots.first { it.path == f.path }.name else f.name, { if (f.isDirectory) at = f else onPick(f) }, color = Color.White) } }
}
