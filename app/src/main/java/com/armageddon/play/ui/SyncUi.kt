package com.armageddon.play.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.play.R
import com.armageddon.play.data.*
import com.armageddon.play.plug.Repo
import kotlinx.coroutines.*

@Composable
fun ago(t: Long): String { val l = LocalConfiguration.current.locales[0]; if (t <= 0) return ""; val m = (System.currentTimeMillis() - t) / 60_000; return if (m < 1) stringResource(R.string.just_now) else if (m < 60) stringResource(R.string.min_ago, m.toInt()) else java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT, l).format(java.util.Date(t)) }

/** Telefon ile TV'nin eşitlenmesi ve yedek. */
@Composable
fun SyncScreen(vm: Vm) {
    val s by vm.prefs.state.collectAsState(); val tv = LocalTv.current; val c = LocalContext.current; val scope = rememberCoroutineScope(); val link = LocalLink.current
    var pin by remember { mutableStateOf<String?>(null) }; var n by remember { mutableIntStateOf(0) }
    val paired = remember(n) { if (tv) link?.paired ?: 0 else vm.app.caster.link.paired }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> if (u != null) vm.work({ c.contentResolver.openOutputStream(u)!!.use { it.write(Backup.save(vm.app).toByteArray()) } }) { if (Backup.skipped(vm.app).isEmpty()) vm.app.say(R.string.backup_saved) else vm.app.say(R.string.backup_partly) } }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.work({ Backup.load(vm.app, c.contentResolver.openInputStream(u)!!.use { String(it.readBytes()) }) }) { k -> vm.stale(); vm.app.say(R.string.backup_loaded, k); scope.launch { vm.app.cloud.sync() } } }
    // Kilitli profilin bilgisi başka yere ancak şifreyle gider.
    fun guarded(what: String, go: () -> Unit) { if (vm.app.locks.state.value.any { vm.app.locks.shut(it) }) pin = what else go() }
    fun run(what: String) { when (what) { "film" -> vm.prefs.update { it.copy(syncFilm = !it.syncFilm) }; "save" -> runCatching { save.launch("armageddon-play-yedek.json") }.onFailure { vm.app.say(R.string.no_picker) }; "load" -> runCatching { load.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }.onFailure { vm.app.say(R.string.no_picker) } } }
    pin?.let { w -> val l = vm.app.locks; PinAsk({ pin = null }, l::wait, { v -> l.state.value.filter { l.shut(it) }.all { l.check(it, v) } }) { pin = null; run(w) } }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.sync), { vm.back() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = sideEnd, bottom = 24.dp)) {
            Text(stringResource(if (tv) R.string.sync_sub_tv else R.string.sync_sub), Modifier.padding(horizontal = 4.dp, vertical = 6.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 22.sp)
            Card(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                SettingRow(I.Sync, stringResource(R.string.sync_on), sub = if (paired == 0) stringResource(R.string.not_paired) else vm.syncNote?.let { stringResource(R.string.synced_with, it.first, ago(it.second)) } ?: stringResource(R.string.waiting_first), onClick = { vm.prefs.update { it.copy(sync = !it.sync) }; if (!tv) vm.syncNow() }) { Toggle(s.sync) }
                SettingRow(I.Movie, stringResource(R.string.sync_film), sub = stringResource(R.string.sync_film_sub), onClick = { if (s.syncFilm) run("film") else guarded("film") { run("film") } }) { Toggle(s.syncFilm) }
                SettingRow(I.Extension, stringResource(R.string.sync_sources), sub = stringResource(R.string.sync_sources_sub), onClick = { vm.prefs.update { it.copy(syncSources = if (it.syncSources == 1) 2 else 1) }; if (!tv) vm.syncNow() }) { Toggle(s.syncSources == 1) }
                if (!tv) SettingRow(I.Tv, stringResource(if (paired == 0) R.string.pair_tv else R.string.pair_other), onClick = { vm.open(Screen.Send(null)) }) else SettingRow(I.PhoneAndroid, stringResource(R.string.from_phone), sub = stringResource(R.string.pair_here), onClick = { vm.open(Screen.Receive) })
                if (!tv && paired > 0) SettingRow(I.Refresh, stringResource(R.string.sync_now), if (vm.syncBusy) "…" else null, onClick = { vm.syncNow(); vm.app.say(R.string.sync_started) })
                if (!tv && paired > 0) SettingRow(I.LockReset, stringResource(R.string.reset_tv_lock), sub = stringResource(R.string.reset_tv_lock_sub), onClick = { vm.open(Screen.Send(null, "resetlock", "{}")) })
                if (paired > 0) SettingRow(I.Delete, stringResource(R.string.forget_pairs), onClick = { if (tv) link?.forgetAll() else vm.app.caster.link.forget(); n++ })
            }
            SectionTitle(stringResource(R.string.backup))
            Text(stringResource(R.string.backup_sub), Modifier.padding(horizontal = 4.dp).padding(bottom = 10.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 22.sp)
            Card(Modifier.fillMaxWidth()) {
                if (tv) SettingRow(I.QrCode2, stringResource(R.string.web), sub = stringResource(R.string.backup_tv), onClick = { vm.open(Screen.Web) })
                else { SettingRow(I.Save, stringResource(R.string.backup_save), onClick = { guarded("save") { run("save") } }); SettingRow(I.Restore, stringResource(R.string.backup_load), onClick = { run("load") }) }
            }
        }
    }
}
/** Kısa şifre sorusu. */
@Composable
fun PinAsk(onClose: () -> Unit, wait: () -> Long, check: (String) -> Boolean, onOk: () -> Unit) {
    var v by remember { mutableStateOf("") }; var bad by remember { mutableStateOf(false) }; val scope = rememberCoroutineScope()
    val go = { scope.launch { val ok = withContext(Dispatchers.Default) { check(v) }; if (ok) onOk() else { bad = true; v = "" } }; Unit }
    Box2(stringResource(R.string.pin_type), onClose, { MainBtn(stringResource(R.string.go_on), go, enabled = v.length == 4) }, keep = true) { Field(v, stringResource(R.string.pin), { x -> v = x.filter { it.isDigit() }.take(4) }, androidx.compose.ui.text.input.KeyboardType.NumberPassword, true, { if (v.length == 4) go() }, focus = true); if (bad) Text(if (wait() > 0) stringResource(R.string.pin_wait, (wait() / 1000).toInt() + 1) else stringResource(R.string.pin_wrong), color = Danger, fontSize = 15.sp) }
}

/** Öteki cihazdan gelen kaynaklar ilk seferde sorulur. */
@Composable
fun SyncAsk(vm: Vm) { val (who, d) = vm.syncAsk ?: return; val names = remember(d) { d.each().flatMap { (_, x) -> x.each().map { (u, o) -> o.optJSONObject("v")?.let { v -> v.optJSONObject("m")?.text("name") ?: v.text("n") } ?: runCatching { java.net.URI(u).host }.getOrNull() ?: u } } }
    Box2(pluralStringResource(R.plurals.sources_from, names.size, names.size, who.ifEmpty { "Armageddon Play" }), { vm.syncAsk = null }, { MainBtn(stringResource(R.string.add), { vm.answerSync(true) }) }, cancel = null, keep = true) { Text(names.joinToString("\n") { "• $it" }, color = ak.text, fontSize = 16.sp, lineHeight = 24.sp); Text(stringResource(R.string.sources_from_sub), Modifier.padding(top = 12.dp), fontSize = 15.sp, lineHeight = 21.sp); TextBtn(stringResource(R.string.dont_take), { vm.answerSync(false) }, ak.dim) }
}

/** Tarayıcıdan ekleme: adres, karekod ve şifre. Ekran kapanınca sayfa da kapanır. */
@Composable
fun WebScreen(vm: Vm) {
    val a = remember { lanAddress() }
    if (a == null) { Column { TopBar(stringResource(R.string.web), { vm.back() }); Empty(I.QrCode2, stringResource(R.string.no_wifi), stringResource(R.string.no_wifi_sub)) }; return }
    val panel = remember { WebPanel(vm.app, a, object : WebPanel.Desk {
        private fun <T> main(f: () -> T): T = runBlocking(Dispatchers.Main) { f() }
        override fun find(url: String) = vm.find(url)
        override fun add(x: Any) { main { vm.addQuiet(x) } }
        override fun play(url: String, title: String) { main { val i = Item("f:$url", title.ifEmpty { url.substringBefore('?').substringAfterLast('/').ifEmpty { url } }, url); vm.playHere(listOf(i), i, null) } }
        override fun subtitle(name: String, data: ByteArray): Boolean = main { val i = vm.app.engine.item; if (i == null) false else { val s = vm.app.submem.put(i.key, Sub(name, ""), data); vm.app.engine.addSub(s); true } }
        override fun people() = listOfNotNull(vm.draft?.takeIf { it.id == null }?.let { Triple("+", it.name.ifBlank { vm.app.loc.getString(R.string.new_person) }, it.back.isNotEmpty()) }) + vm.app.people.state.value.sortedBy { it.id != (vm.draft?.id ?: vm.app.me.id) }.map { Triple(it.id, it.name.ifEmpty { vm.app.loc.getString(R.string.me) }, (if (vm.draft?.id == it.id) vm.draft!!.back else it.back).isNotEmpty()) }
        override fun face(id: String, back: Boolean, data: ByteArray?) {
            val h = if (data == null) "" to "" else if (back) vm.app.pics.back(data) to "" else vm.app.pics.face(data)
            main { val d = vm.draft
                if (d != null && id == (d.id ?: "+")) { if (back) d.back = h.first else if (data != null) { d.icon = h.first; d.anim = h.second }; vm.app.say(R.string.pic_taken) }
                else vm.app.people.get(id)?.let { p -> vm.app.people.put(if (back) p.copy(back = h.first) else if (data != null) p.copy(icon = h.first, anim = h.second) else p); vm.app.say(R.string.pic_taken) } }
        }
        override fun install(r: Repo, ids: List<String>, on: Boolean) { main { r.plugs.filter { it.id in ids }.let { l -> if (on) vm.install(r, l) else l.forEach { vm.uninstall(r, it) } } } }
    }) }
    DisposableEffect(Unit) { val t = Thread { runCatching { panel.start() } }.also { it.start() }; onDispose { t.interrupt(); Thread { panel.stop() }.start() } }
    val code by panel.code.collectAsState(); val port by panel.port.collectAsState(); val guest by panel.guest.collectAsState()
    WebContent(vm, if (port == 0) null else "http://${a.hostAddress}:$port", code, guest)
}
@Composable
fun WebContent(vm: Vm, url: String?, code: String, guest: String?) = Column(Modifier.fillMaxSize()) {
    val tv = LocalTv.current
    TopBar(stringResource(R.string.web), { vm.back() })
    val words: @Composable () -> Unit = {
        Text(stringResource(R.string.web_help), color = ak.dim, fontSize = 16.sp, lineHeight = 23.sp)
        Text(url ?: "…", Modifier.padding(top = 18.dp), color = ak.text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { code.forEach { Box(Modifier.size(44.dp, 58.dp).clip(R12).background(ak.card).border(1.dp, ak.line, R12), contentAlignment = Alignment.Center) { Text(it.toString(), color = ak.text, fontSize = 30.sp, fontWeight = FontWeight.SemiBold) } } }
        if (guest != null) Text(stringResource(R.string.web_guest, guest), Modifier.padding(bottom = 10.dp), color = Color(0xFF3CC98A), fontSize = 15.sp)
        Text(stringResource(R.string.web_warn), color = ak.dim, fontSize = 14.sp, lineHeight = 20.sp)
    }
    val qr: @Composable () -> Unit = { if (url != null) { val m = remember(url, code) { Qr.make("$url/#$code") }; val label = stringResource(R.string.qr_label); Canvas(Modifier.size(if (tv) 250.dp else 216.dp).clip(R16).background(Color.White).padding(if (tv) 18.dp else 16.dp).semantics { contentDescription = label }) { val k = size.width / m.size; m.forEachIndexed { y, r -> r.forEachIndexed { x, on -> if (on) drawRect(Color.Black, Offset(x * k, y * k), Size(k + .6f, k + .6f)) } } } } }
    if (tv) Row(Modifier.fillMaxSize().padding(start = 26.dp, end = 50.dp).tvStop(), Arrangement.spacedBy(40.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { words() }; qr() }
    else Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) { words(); Box(Modifier.fillMaxWidth().padding(top = 22.dp), contentAlignment = Alignment.Center) { qr() } }
}
