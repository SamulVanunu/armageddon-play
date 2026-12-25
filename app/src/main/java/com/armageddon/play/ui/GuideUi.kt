package com.armageddon.play.ui

import android.speech.tts.TextToSpeech
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.play.R
import com.armageddon.play.data.Purpose
import com.armageddon.play.data.TvMode
import java.util.Locale

/** Telefonun kendi seslendirmesiyle okur; ses hiçbir yere gönderilmez. */
class Narrator(c: android.content.Context, private val lang: String) {
    var ready by mutableStateOf(false); private set
    var on by mutableStateOf(false); private set
    private var text = ""
    private var tts: TextToSpeech? = null
    init {
        tts = runCatching { TextToSpeech(c.applicationContext) { s ->
            val t = tts
            if (s == TextToSpeech.SUCCESS && t != null) { val r = runCatching { t.setLanguage(Locale.forLanguageTag(lang)) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED); ready = r >= TextToSpeech.LANG_AVAILABLE; if (ready) t.setSpeechRate(.96f) }
        } }.getOrNull()
    }
    fun toggle() { on = !on; if (on) speak() else tts?.stop() }
    fun page(t: String) { text = t; if (on) speak() }
    private fun speak() { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "guide") }
    fun close() { runCatching { tts?.stop(); tts?.shutdown() }; tts = null }
}

private class Tip(val icon: ImageVector, val text: Int)
private class Page(val title: Int, val text: Int, val icon: ImageVector, val tips: List<Tip> = emptyList())

/** Anlatıcı: ilk açılışta uygulamayı adım adım gösterir ve listeni sorar. */
@Composable
fun GuideScreen(vm: Vm, onGrant: () -> Unit) {
    val c = LocalContext.current
    val lang = LocalConfiguration.current.locales[0].language
    val n = remember { Narrator(c, if (lang == "tr") "tr-TR" else "en-US") }
    DisposableEffect(Unit) { onDispose { n.close() } }
    val done = { vm.prefs.update { it.copy(guideDone = true) }; if (vm.cold && vm.hasFilm() && vm.prefs.value.purpose == com.armageddon.play.data.Purpose.FILM) vm.profile(true); if (vm.stack.size > 1) vm.stack.removeAt(vm.stack.lastIndex); Unit }
    GuideContent(vm, vm.guidePage, { vm.guidePage = it }, n.ready, n.on, { n.toggle() }, { n.page(it) }, onGrant, done)
}

@Composable
fun GuideContent(vm: Vm, at: Int, go: (Int) -> Unit, canSpeak: Boolean, speaking: Boolean, onSpeak: () -> Unit, onText: (String) -> Unit, onGrant: () -> Unit, onDone: () -> Unit) {
    val tv = LocalTv.current
    val live by vm.app.live.lists.collectAsState(); val stremio by vm.app.addons.state.collectAsState(); val repos by vm.app.repos.state.collectAsState(); val set by vm.prefs.state.collectAsState(); val locks by vm.app.locks.state.collectAsState(); val gates by vm.app.gate.state.collectAsState(); val me = rememberMe(vm); val act = LocalContext.current
    val addons = stremio.map { it.name } + repos.map { it.name }
    val pages = remember(tv, set.purpose) { listOfNotNull(
        Page(R.string.g_hello, R.string.g_hello_text, I.PlayArrow),
        Page(R.string.g_lang, R.string.g_lang_text, I.Language),
        Page(R.string.g_where, R.string.g_where_text, if (tv) I.Tv else I.Smartphone),
        Page(R.string.g_purpose, R.string.g_purpose_text, I.Theaters),
        if (set.purpose != Purpose.FILM) Page(R.string.g_access, R.string.g_access_text, I.Folder) else null,
        if (set.purpose != Purpose.OWN) Page(R.string.g_addons, R.string.g_addons_text, I.Extension) else null,
        Page(R.string.g_live, R.string.g_live_text, I.LiveTv),
        Page(R.string.g_lock, R.string.g_lock_text, I.Person),
        if (tv) Page(R.string.g_player, R.string.g_player_tv, I.Tv, listOf(Tip(I.PlayArrow, R.string.g_tv_ok), Tip(I.Forward10, R.string.g_tv_side), Tip(I.Subtitles, R.string.g_tv_menu)))
        else Page(R.string.g_player, R.string.g_player_text, I.Movie, listOf(Tip(I.Forward10, R.string.g_tap), Tip(I.Bolt, R.string.g_hold), Tip(I.VolumeUp, R.string.g_sides), Tip(I.Subtitles, R.string.g_subs))),
        Page(R.string.g_tv, if (tv) R.string.g_tv_text_tv else R.string.g_tv_text, I.Cast, listOf(Tip(I.Computer, R.string.g_pc))),
        Page(R.string.g_end, R.string.g_end_text, I.Check),
    ) }
    val p = pages[at.coerceIn(pages.indices)]
    val spoken = stringResource(p.title) + ". " + stringResource(p.text) + " " + p.tips.map { stringResource(it.text) }.joinToString(" ") { "$it." }
    LaunchedEffect(at, spoken) { onText(spoken) }
    val next = { if (at >= pages.lastIndex) onDone() else go(at + 1) }
    BackHandler(at > 0) { go(at - 1) }
    val access = vm.canVideo && vm.canAudio
    val main: @Composable () -> Unit = {
        val m = (if (tv) Modifier.widthIn(min = 230.dp) else Modifier.fillMaxWidth()).firstFocus(at to access to live.size + addons.size)
        when (p.title) {
            R.string.g_access -> if (access) MainBtn(stringResource(R.string.go_on), next, m) else { MainBtn(stringResource(R.string.allow), onGrant, m); TextBtn(stringResource(R.string.later), next) }
            R.string.g_live -> if (live.isNotEmpty()) MainBtn(stringResource(R.string.go_on), next, m) else { MainBtn(stringResource(R.string.yes_add), { vm.addLive = true }, m); TextBtn(stringResource(R.string.no_skip), next) }
            R.string.g_addons -> if (addons.isNotEmpty()) MainBtn(stringResource(R.string.go_on), next, m) else TextBtn(stringResource(R.string.no_skip), next)
            else -> MainBtn(stringResource(if (at == 0) R.string.start else if (at == pages.lastIndex) R.string.finish else R.string.go_on), next, m)
        }
    }
    val words: @Composable ColumnScope.() -> Unit = {
        Text(stringResource(p.title), Modifier.semantics { heading() }, color = ak.text, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold)
        Text(stringResource(p.text), Modifier.padding(top = 12.dp), color = if (at == 0 || at == pages.lastIndex) ak.text else ak.dim, fontSize = 17.sp, lineHeight = 25.sp)
        val status = when (p.title) { R.string.g_access -> if (access) stringResource(R.string.access_ok) else null; R.string.g_live -> live.lastOrNull()?.let { stringResource(R.string.list_added, it.name) }; R.string.g_addons -> addons.lastOrNull()?.let { stringResource(R.string.addon_added, it) }; else -> null }
        if (status != null) Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(I.Check, null, tint = Color(0xFF3CC98A)); Text(status, Modifier.padding(start = 10.dp), color = ak.text, fontSize = 16.sp) }
        val pad = Modifier.padding(top = 18.dp)
        when (p.title) {
            R.string.g_lang -> { val now = LocalConfiguration.current.locales[0].language; Column(pad) { listOf("tr" to "Türkçe", "en" to "English").forEach { (k, n) -> Pick(n, now == k, { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(k)) }) } } }
            R.string.g_where -> Column(pad) { listOf(false to R.string.w_phone, true to R.string.w_tv).forEach { (k, n) -> Pick(stringResource(n), tv == k, { if (tv != k) { vm.prefs.update { it.copy(tv = if (k == vm.app.looksLikeTv) TvMode.AUTO else if (k) TvMode.ON else TvMode.OFF) }; act.activity()?.recreate() } }) } }
            R.string.g_purpose -> Column(pad) { listOf(Purpose.OWN to R.string.u_own, Purpose.FILM to R.string.u_film, Purpose.BOTH to R.string.u_both).forEach { (k, n) -> Pick(stringResource(n), set.purpose == k, { vm.prefs.update { it.copy(purpose = k) } }) } }
            R.string.g_addons -> if (addons.isEmpty()) Card(pad.fillMaxWidth()) { Box(if (tv) Modifier.firstFocus(at) else Modifier) { SettingRow(I.Add, stringResource(R.string.s_paste), onClick = { vm.addAddon = true }) }; SettingRow(I.QrCode2, stringResource(R.string.web), sub = stringResource(R.string.web_sub), onClick = { vm.open(Screen.Web) }); SettingRow(I.Sync, stringResource(R.string.s_other), sub = stringResource(R.string.s_other_sub), onClick = { vm.open(if (tv) Screen.Receive else Screen.Send(null)) }) }
            R.string.g_lock -> Card(pad.fillMaxWidth()) {
                SettingRow(I.Edit, stringResource(R.string.g_me), personName(me), stringResource(R.string.g_me_sub), { vm.editPerson(me) })
                SettingRow(if (me.id in gates) I.Lock else I.LockOpen, stringResource(R.string.person_pin), stringResource(if (me.id in gates) R.string.on else R.string.off), onClick = { if (me.id !in gates) vm.open(Screen.PinSet(null, me.id)) })
            }
        }
        if (p.tips.isNotEmpty()) Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { p.tips.forEach { t -> Row(verticalAlignment = Alignment.CenterVertically) { Tile(t.icon, ak.blueText, 42.dp); Text(stringResource(t.text), Modifier.padding(start = 14.dp), color = ak.text, fontSize = 16.sp, lineHeight = 21.sp) } } }
    }
    val head: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) { pages.indices.forEach { Box(Modifier.size(if (it == at) 18.dp else 6.dp, 6.dp).clip(CircleShape).background(if (it <= at) ak.blue else ak.track)) } }
            if (canSpeak) Row(Modifier.clip(CircleShape).background(if (speaking) ak.blue else ak.card).border(1.dp, if (speaking) ak.blue else ak.line, CircleShape).tvRing(CircleShape).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, if (tv) null else LocalIndication.current, onClick = onSpeak).padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) { Icon(if (speaking) I.VolumeUp else I.RecordVoiceOver, null, Modifier.size(19.dp), tint = if (speaking) Color.White else ak.blueText); Text(stringResource(if (speaking) R.string.silence else R.string.read_aloud), Modifier.padding(start = 8.dp), color = if (speaking) Color.White else ak.text, fontSize = 14.sp) }
            if (at < pages.lastIndex && at > 0) TextBtn(stringResource(R.string.skip_guide), onDone, ak.dim)
        }
    }
    val sign: @Composable () -> Unit = { if (at == 0) Logo(if (tv) 170.dp else 124.dp) else Box(Modifier.size(if (tv) 150.dp else 104.dp).clip(CircleShape).background(ak.blue.copy(alpha = .16f)).border(1.dp, ak.blue.copy(alpha = .5f), CircleShape), contentAlignment = Alignment.Center) { Icon(p.icon, null, Modifier.size(if (tv) 68.dp else 48.dp), tint = ak.blueText) } }
    Box(Modifier.fillMaxSize().background(ak.bg)) {
        if (at == 0 || at == pages.lastIndex) Mountains(Modifier.fillMaxWidth().height(if (tv) 540.dp else 330.dp), GuideFar, GuideNear, .5f, .42f)
        if (tv) Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 34.dp)) {
            head()
            Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.width(260.dp), contentAlignment = Alignment.Center) { sign() }; Column(Modifier.weight(1f).padding(start = 30.dp, end = 40.dp)) { words(); Row(Modifier.padding(top = 26.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { main() } } }
        } else Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 26.dp, vertical = 16.dp)) {
            head()
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = if (at == 0 || at == pages.lastIndex) 210.dp else 40.dp, bottom = 20.dp)) { sign(); Spacer(Modifier.height(30.dp)); words() }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) { main() }
        }
    }
}
