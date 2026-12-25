package com.armageddon.play.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.play.R
import com.armageddon.play.data.*
import kotlinx.coroutines.*
import java.io.File

@Composable
fun ComputersScreen(vm: Vm) {
    val l by vm.app.computers.state.collectAsState()
    var edit by remember { mutableStateOf<Computer?>(null) }
    var del by remember { mutableStateOf<Computer?>(null) }
    edit?.let { ComputerDialog(vm, it) { edit = null } }
    del?.let { c -> Box2(stringResource(R.string.remove_computer), { del = null }, { MainBtn(stringResource(R.string.delete), { del = null; vm.app.computers.remove(c) }, danger = true) }) { Text(stringResource(R.string.remove_computer_sub, c.name), fontSize = 16.sp) } }
    val fresh = { edit = Computer(name = "", host = "") }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.computer), { vm.back() }) { Ic(I.Add, stringResource(R.string.add_computer), fresh) }
        if (l.isEmpty()) Empty(I.Computer, stringResource(R.string.no_computers), stringResource(R.string.no_computers_sub)) { MainBtn(stringResource(R.string.add_computer), fresh) }
        else LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(l, key = { it.id }) { c -> Card(Modifier.fillMaxWidth().padding(start = 16.dp, end = sideEnd, top = 5.dp, bottom = 5.dp)) { SettingRow(I.Computer, c.name, sub = c.host, onClick = { vm.open(Screen.Browse(c.id, c.path, c.name)) }) { Row { Ic(I.Edit, stringResource(R.string.edit), { edit = c }, ak.dim); Ic(I.Delete, stringResource(R.string.delete), { del = c }, ak.dim) } } } }
        }
    }
}

@Composable
private fun ComputerDialog(vm: Vm, c: Computer, onClose: () -> Unit) {
    var host by remember { mutableStateOf(c.host) }; var user by remember { mutableStateOf(c.user) }; var pass by remember { mutableStateOf(c.password) }; var name by remember { mutableStateOf(c.name) }; var path by remember { mutableStateOf(c.path) }
    val h = host.trim().removePrefix("smb://").trim('/')
    val ok = h.isNotEmpty() && h.all { it.isLetterOrDigit() || it in ".-_:" } && (':' !in h || h.substringAfter(':').toIntOrNull() in 1..65535)
    Box2(stringResource(R.string.computer), onClose, { MainBtn(stringResource(R.string.save), { vm.app.computers.save(c.copy(name = name.trim().ifEmpty { h.substringBefore(':') }, host = h.substringBefore(':'), port = h.substringAfter(':', "445").toIntOrNull() ?: 445, user = user.trim(), password = pass, path = "/" + path.trim().trim('/'))); onClose() }, enabled = ok) }, keep = true) {
        Text(stringResource(R.string.add_computer_sub), fontSize = 15.sp, lineHeight = 21.sp)
        Field(host, stringResource(R.string.host), { host = it }, KeyboardType.Uri, hint = "192.168.1.20", focus = true)
        Field(user, stringResource(R.string.user), { user = it }); Field(pass, stringResource(R.string.password), { pass = it }, KeyboardType.Password, true)
        Field(path, stringResource(R.string.start_folder), { path = it }, KeyboardType.Uri); Field(name, stringResource(R.string.name_optional), { name = it })
    }
}

/** Hem bu cihazdaki klasörler hem bilgisayardaki paylaşımlar. */
@Composable
fun BrowseScreen(vm: Vm, s: Screen.Browse) {
    var l by remember { mutableStateOf<List<Entry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }; var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(s, again) {
        error = null; l = null
        runCatching { withContext(Dispatchers.IO) {
            if (s.computer == null) File(s.path).listFiles().orEmpty().filter { !it.name.startsWith(".") }.map { Entry(it.name, it.path, it.isDirectory, it.length(), it.lastModified()) }
            else Smb(vm.app.computers.get(s.computer)!!).use { it.list(s.path) }
        } }.onSuccess { r -> l = r.filter { it.dir || isVideo(it.name) || isAudio(it.name) }.sortedWith(compareByDescending<Entry> { it.dir }.thenComparator { a, b -> natural(a.name, b.name) }) }.onFailure { error = vm.app.why(it) }
    }
    BrowseContent(vm, s, l, error) { again++ }
}

@Composable
fun BrowseContent(vm: Vm, s: Screen.Browse, l: List<Entry>?, error: String?, onRetry: () -> Unit) {
    var sheet by remember { mutableStateOf<Item?>(null) }
    val c = s.computer?.let { vm.app.computers.get(it) }
    fun item(e: Entry): Item { val u = if (c == null) e.path else Smb.url(c, e.path); return Item((if (c == null) "f:" else "") + u, e.name.substringBeforeLast('.'), u, s.name, audio = isAudio(e.name) && c == null, art = if (c == null) e.path else null) }
    Column(Modifier.fillMaxSize()) {
        TopBar(s.name, { vm.back() })
        when {
            error != null -> Empty(I.Error, stringResource(R.string.cannot_open), error) { MainBtn(stringResource(R.string.try_again), onRetry) }
            l == null -> Loading()
            l.isEmpty() -> Empty(I.Folder, stringResource(R.string.no_media_here), stringResource(R.string.no_media_here_sub))
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp, end = if (LocalTv.current) 24.dp else 0.dp)) {
                items(l, key = { it.path }) { e ->
                    Line(if (e.dir) e.name else e.name.substringBeforeLast('.'), if (e.dir) "" else extOf(e.name).uppercase() + " • " + size(e.size), {
                        vm.lastFocus[s.path] = e.path
                        if (e.dir) vm.open(Screen.Browse(s.computer, e.path, e.name)) else { val same = l.filter { !it.dir && isAudio(it.name) == isAudio(e.name) }; vm.play(same.map(::item), same.indexOf(e)) }
                    }, if (vm.lastFocus[s.path] == e.path) Modifier.firstFocus() else Modifier, if (e.dir) null else ({ sheet = item(e) })) {
                        if (e.dir) Tile(I.Folder, ak.blueText) else if (c == null && isVideo(e.name)) Art(File(e.path), I.Movie, Modifier.size(76.dp, 46.dp).clip(R12), iconSize = 24.dp) else Tile(if (isAudio(e.name)) I.MusicNote else I.Movie, if (isAudio(e.name)) Color(0xFF17A9E6) else Color(0xFF8C9DFF))
                    }
                }
            }
        }
    }
    sheet?.let { i -> ItemSheet(vm, i) { sheet = null } }
}

/** Telefon: TV'yi bul, gerekirse kod sor, gönder. */
@Composable
fun SendScreen(vm: Vm, s: Screen.Send) {
    val finder = remember { TvFinder(vm.app) }
    DisposableEffect(Unit) { finder.start(); onDispose { finder.stop() } }
    val found by finder.found.collectAsState()
    var pick by remember { mutableStateOf<TvDevice?>(null) }
    var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val go: (TvDevice, String?) -> Unit = { d, code ->
        busy = true; error = null
        scope.launch {
            runCatching { withContext(Dispatchers.IO) {
                val cast = vm.app.caster
                if (code != null || !cast.link.open) cast.connect(d, code)
                when { s.item != null -> cast.play(s.item, vm.app.watch.get(s.item.key)?.position ?: 0); s.data.isNotEmpty() -> { cast.link.send(s.command, org.json.JSONObject(s.data)); cast.link.close() }; else -> cast.link.close() }
            } }.onSuccess { vm.app.engine.pause(); vm.back(); if (s.item != null) vm.open(Screen.Remote) else vm.app.say(if (s.data.isNotEmpty()) R.string.sent_to_tv else R.string.tv_ready, d.name) }
                .onFailure { if (it is WrongCode && code == null) pick = d else error = vm.app.why(it) }
            busy = false
        }
    }
    SendContent(vm, s, found, pick, busy, error, { d -> error = null; if (vm.app.caster.link.knows(d.id)) go(d, null) else pick = d }, { pick = null }) { d, c -> go(d, c) }
}

@Composable
fun SendContent(vm: Vm, s: Screen.Send, found: List<TvDevice>, pick: TvDevice?, busy: Boolean, error: String?, onTv: (TvDevice) -> Unit, onCancel: () -> Unit, onCode: (TvDevice, String) -> Unit) {
    var manual by remember { mutableStateOf(false) }; var host by remember { mutableStateOf("") }; var code by remember(pick) { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(if (s.item != null) R.string.play_on_tv else if (s.data.isNotEmpty()) R.string.send_to_tv else R.string.tv_connect), { vm.back() })
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp)) {
            s.item?.let { Text(it.title, Modifier.padding(bottom = 8.dp), color = ak.dim, fontSize = 15.sp, maxLines = 2) }
            Text(stringResource(R.string.send_help), color = ak.text, fontSize = 16.sp, lineHeight = 23.sp)
            Spacer(Modifier.height(16.dp))
            if (found.isEmpty()) Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp); Text(stringResource(R.string.looking_tv), Modifier.padding(start = 14.dp), color = ak.dim, fontSize = 15.sp) }
            found.forEach { d -> Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), { onTv(d) }) { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(I.Tv, null, tint = ak.blueText); Column(Modifier.padding(start = 16.dp)) { Text(d.name, fontSize = 16.sp, fontWeight = FontWeight.Medium); Text(if (vm.app.caster.link.knows(d.id)) stringResource(R.string.paired) else d.host, color = ak.dim, fontSize = 14.sp) } } } }
            Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), { manual = !manual }) { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(I.Edit, null, tint = ak.blueText); Column(Modifier.padding(start = 16.dp)) { Text(stringResource(R.string.type_address), fontSize = 16.sp, fontWeight = FontWeight.Medium); Text(stringResource(R.string.type_address_sub), color = ak.dim, fontSize = 14.sp) } } }
            if (manual) { val h = host.trim(); val ok = h.isNotEmpty() && h.all { it.isLetterOrDigit() || it in ".:-" }; val next = { if (ok) onTv(TvDevice(h, h.substringBefore(':'), h.substringAfter(':', "").toIntOrNull() ?: TvLink.PORT, null)) }; Field(host, stringResource(R.string.tv_address), { host = it }, KeyboardType.Uri, hint = "192.168.1.34", onDone = next, focus = true); MainBtn(stringResource(R.string.go_on), next, Modifier.fillMaxWidth(), ok) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 14.dp))
            if (pick == null) error?.let { Text(it, Modifier.padding(vertical = 12.dp), color = Danger, fontSize = 15.sp, lineHeight = 21.sp) }
        }
    }
    if (pick != null) Box2(stringResource(R.string.code_on_tv), onCancel, { MainBtn(stringResource(R.string.connect), { onCode(pick, code) }, enabled = code.length == 6 && !busy) }, keep = true) {
        Text(stringResource(R.string.code_on_tv_sub, pick.name), fontSize = 15.sp, lineHeight = 21.sp)
        Field(code, stringResource(R.string.code), { v -> code = v.filter { it.isDigit() }.take(6) }, KeyboardType.Number, focus = true, onDone = { if (code.length == 6 && !busy) onCode(pick, code) })
        error?.let { Text(it, Modifier.padding(top = 6.dp), color = Danger, fontSize = 15.sp) }
    }
}

/** Telefon kumanda ekranı. */
@Composable
fun RemoteScreen(vm: Vm) { val c = vm.app.caster; val i = c.item; LaunchedEffect(i == null) { if (i == null && vm.screen == Screen.Remote) vm.back() }; if (i != null) RemoteContent(vm, i, c.tv ?: "TV", c.state) }

@Composable
fun RemoteContent(vm: Vm, i: Item, tv: String, st: TvState) {
    val c = vm.app.caster
    var drag by remember { mutableStateOf<Float?>(null) }
    val d = st.duration
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.on_tv), { vm.back() })
        Column(Modifier.weight(1f).padding(horizontal = 26.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Art(i.art, I.Tv, Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(R16), iconSize = 60.dp)
            Text(i.title, Modifier.padding(top = 22.dp), color = ak.text, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Row(Modifier.padding(top = 6.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) { Icon(I.CastConnected, null, Modifier.size(19.dp), tint = ak.blueText); Text(if (st.error) stringResource(R.string.tv_cannot_play) else stringResource(R.string.playing_on, tv), Modifier.padding(start = 8.dp), color = if (st.error) Danger else ak.dim, fontSize = 15.sp) }
            Seek(drag ?: if (d > 0) (st.position.toFloat() / d).coerceIn(0f, 1f) else 0f, { drag = it }, enabled = d > 0, onDone = { drag?.let { c.command("seek", (it * d).toLong()) }; drag = null })
            Row(Modifier.fillMaxWidth()) { Text(clock(drag?.let { (it * d).toLong() } ?: st.position), Modifier.weight(1f), color = ak.dim, fontSize = 14.sp); Text(clock(d), color = ak.dim, fontSize = 14.sp) }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Ic(I.Replay10, stringResource(R.string.back_10), { c.command("skip", -10_000) }); BigPlay(st.playing, 72.dp) { c.command("toggle") }; Ic(I.Forward10, stringResource(R.string.forward_10), { c.command("skip", 10_000) })
            }
            val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.work({ c.subtitle(u) }) { vm.app.say(R.string.sub_sent) } }
            TextBtn(stringResource(R.string.send_sub), { runCatching { pick.launch(arrayOf("*/*")) }.onFailure { vm.app.say(R.string.no_picker) } }, modifier = Modifier.padding(top = 14.dp))
            TextBtn(stringResource(R.string.stop_on_tv), { c.stop() }, Danger, Modifier.padding(top = 20.dp))
        }
    }
}

/** TV: telefonun yazacağı kod. */
@Composable
fun ReceiveScreen(vm: Vm) {
    val l = LocalLink.current
    if (l == null) { Column { TopBar(stringResource(R.string.from_phone), { vm.back() }); Empty(I.Tv, stringResource(R.string.only_tv), stringResource(R.string.only_tv_sub)) }; return }
    DisposableEffect(Unit) { l.newCode(); onDispose { l.hideCode() } }
    val code by l.code.collectAsState(); val port by l.port.collectAsState(); val phone by l.phone.collectAsState()
    var n by remember { mutableIntStateOf(0) }
    val paired = remember(n, phone) { l.paired }
    ReceiveContent(vm, code, remember(port) { lanAddress()?.hostAddress?.let { if (port == TvLink.PORT || port == 0) it else "$it:$port" } }, phone, paired, { l.newCode() }) { l.forgetAll(); n++ }
}

@Composable
fun ReceiveContent(vm: Vm, code: String, address: String?, phone: String?, paired: Int, onNew: () -> Unit, onForget: () -> Unit) = Column(Modifier.fillMaxSize()) {
    TopBar(stringResource(R.string.from_phone), { vm.back() })
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 26.dp, end = 40.dp)) {
        Text(stringResource(R.string.receive_help), Modifier.widthIn(max = 620.dp), color = ak.dim, fontSize = 16.sp, lineHeight = 23.sp)
        Row(Modifier.padding(vertical = 22.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { code.forEach { Box(Modifier.size(62.dp, 80.dp).clip(R12).background(ak.card).border(1.dp, ak.line, R12), contentAlignment = Alignment.Center) { Text(it.toString(), color = ak.text, fontSize = 42.sp, fontWeight = FontWeight.SemiBold) } } }
        if (address != null) Text(stringResource(R.string.receive_address, address), color = ak.dim, fontSize = 15.sp)
        if (phone != null) Text(stringResource(R.string.phone_connected, phone), Modifier.padding(top = 8.dp), color = ak.blueText, fontSize = 16.sp)
        Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { MainBtn(stringResource(R.string.new_code), onNew, Modifier.firstFocus()); if (paired > 0) TextBtn(stringResource(R.string.forget_phones, paired), onForget) }
    }
}
