package com.armageddon.play.ui

import android.content.Intent
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.LocaleListCompat
import com.armageddon.play.BuildConfig
import com.armageddon.play.R
import com.armageddon.play.data.*

@Composable
private fun Set(title: String, content: @Composable () -> Unit) = Card(Modifier.fillMaxWidth().padding(start = 14.dp, end = if (LocalTv.current) 34.dp else 14.dp, top = 7.dp, bottom = 7.dp)) { Text(title, Modifier.padding(start = 18.dp, top = 14.dp, bottom = 4.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold); content() }

@Composable
fun SettingsScreen(vm: Vm) {
    val s by vm.prefs.state.collectAsState()
    val c = LocalContext.current; val tv = LocalTv.current
    var pick by remember { mutableStateOf("") }
    val live by vm.app.live.all.collectAsState(); val addons by vm.app.addons.all.collectAsState(); val repos by vm.app.repos.all.collectAsState(); val locks by vm.app.locks.state.collectAsState(); val gates by vm.app.gate.state.collectAsState(); val people by vm.app.people.state.collectAsState(); val me = rememberMe(vm); val latest by vm.app.updater.latest.collectAsState()
    val themes = listOf(ThemeMode.SYSTEM to stringResource(R.string.system), ThemeMode.LIGHT to stringResource(R.string.light), ThemeMode.DARK to stringResource(R.string.dark))
    val langs = listOf("" to stringResource(R.string.system), "tr" to "Türkçe", "en" to "English")
    val lang = AppCompatDelegate.getApplicationLocales().toLanguageTags().take(2)
    val tvs = listOf(TvMode.AUTO to stringResource(R.string.automatic), TvMode.ON to stringResource(R.string.on), TvMode.OFF to stringResource(R.string.off))
    val close = { pick = "" }
    when (pick) {
        "theme" -> Choice(stringResource(R.string.theme), themes, s.theme, close) { t -> vm.prefs.update { it.copy(theme = t) } }
        "lang" -> Choice(stringResource(R.string.language), langs, lang, close) { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(it)) }
        "tv" -> Choice(stringResource(R.string.tv_view), tvs, s.tv, close) { v -> vm.prefs.update { it.copy(tv = v) }; c.activity()?.recreate() }
        "with" -> Choice(stringResource(R.string.default_player), listOf(PlayWith.OWN to "Armageddon Play", PlayWith.VLC to "VLC", PlayWith.ASK to stringResource(R.string.ask_each)), s.playWith, close) { v -> vm.prefs.update { it.copy(playWith = v) } }
        "off0", "off1" -> { val film = pick == "off1"; if (vm.app.locks.shut(film)) PinAsk(close, vm.app.locks::wait, { vm.app.locks.check(film, it) }) { close(); vm.app.locks.clear(film); vm.app.say(R.string.lock_removed) } else Box2(stringResource(R.string.remove_lock), close, { MainBtn(stringResource(R.string.remove_lock), { close(); vm.app.locks.clear(film); vm.app.say(R.string.lock_removed) }) }) { Text(stringResource(R.string.remove_lock_sub, stringResource(profileName(film))), fontSize = 16.sp, lineHeight = 22.sp) } }
        "clear" -> Box2(stringResource(R.string.clear_history), close, { MainBtn(stringResource(R.string.delete), { close(); vm.app.watch.clear() }, danger = true) }) { Text(stringResource(R.string.clear_history_sub), fontSize = 16.sp, lineHeight = 22.sp) }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
        item { TopBar(stringResource(R.string.settings), { vm.back() }) }
        item {
            Set(stringResource(R.string.appearance)) {
                SettingRow(I.DarkMode, stringResource(R.string.theme), themes.first { it.first == s.theme }.second, onClick = { pick = "theme" })
                SettingRow(I.Language, stringResource(R.string.language), langs.firstOrNull { it.first == lang }?.second ?: langs[0].second, onClick = { pick = "lang" })
                SettingRow(I.Tv, stringResource(R.string.tv_view), tvs.first { it.first == s.tv }.second, onClick = { pick = "tv" })
            }
            Set(stringResource(R.string.profiles)) {
                Row(Modifier.fillMaxWidth().clickable { vm.open(Screen.Who) }.heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Face(vm, me.icon, me.anim, 42.dp, RoundedCornerShape(12.dp)); Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(personName(me), color = ak.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1); Text(stringResource(R.string.change_person), color = ak.dim, fontSize = 14.sp) }; Text("›", color = ak.dim, fontSize = 22.sp)
                }
                SettingRow(I.Edit, stringResource(R.string.edit_profile), sub = stringResource(R.string.edit_profile_sub), onClick = { vm.editPerson(me) })
                if (people.size < People.MAX) SettingRow(I.Add, stringResource(R.string.add_person), onClick = { vm.editPerson(null) })
                if (people.size > 1) SettingRow(I.HelpOutline, stringResource(R.string.ask_start), sub = stringResource(R.string.ask_start_sub), onClick = { vm.prefs.update { it.copy(askWho = !it.askWho) } }) { Toggle(s.askWho) }
                if (gates.isNotEmpty() && (c.activity() as? com.armageddon.play.MainActivity)?.canFinger == true) SettingRow(I.Fingerprint, stringResource(R.string.use_finger), onClick = { vm.prefs.update { it.copy(finger = !it.finger) } }) { Toggle(s.finger) }
            }
            Set(stringResource(R.string.sections)) {
                if (addons.isNotEmpty() || repos.isNotEmpty()) SettingRow(profileIcon(vm.film), stringResource(R.string.go_other, stringResource(profileName(!vm.film))), onClick = { vm.profile(!vm.film) })
                if (addons.isNotEmpty() || repos.isNotEmpty()) SettingRow(I.ViewList, stringResource(R.string.home_layout), sub = stringResource(R.string.home_layout_sub), onClick = { vm.open(Screen.HomeLayout) })
                (if (addons.isNotEmpty() || repos.isNotEmpty()) listOf(false, true) else listOf(false)).forEach { f -> SettingRow(if (f in locks) I.Lock else I.LockOpen, stringResource(R.string.lock_of, stringResource(profileName(f))), stringResource(if (f in locks) R.string.on else R.string.off), onClick = { if (f in locks) pick = if (f) "off1" else "off0" else vm.open(Screen.PinSet(f)) }) }
                if (locks.isNotEmpty() && gates.isEmpty() && (c.activity() as? com.armageddon.play.MainActivity)?.canFinger == true) SettingRow(I.Fingerprint, stringResource(R.string.use_finger), onClick = { vm.prefs.update { it.copy(finger = !it.finger) } }) { Toggle(s.finger) }
            }
            Set(stringResource(R.string.playback)) {
                if (vm.hasVlc || s.playWith != PlayWith.OWN) SettingRow(I.OpenInNew, stringResource(R.string.default_player), when (s.playWith) { PlayWith.OWN -> "Armageddon Play"; PlayWith.VLC -> "VLC"; PlayWith.ASK -> stringResource(R.string.ask_each) }, onClick = { pick = "with" })
                SettingRow(I.Subtitles, stringResource(R.string.sub_look), onClick = { vm.open(Screen.SubStyle) })
                SettingRow(I.Equalizer, stringResource(R.string.equalizer), stringResource(if (s.eqOn) R.string.on else R.string.off), onClick = { vm.open(Screen.Equalizer) })
                SettingRow(I.SkipNext, stringResource(R.string.auto_next), sub = stringResource(R.string.auto_next_sub), onClick = { vm.prefs.update { it.copy(autoNext = !it.autoNext) } }) { Toggle(s.autoNext) }
                SettingRow(I.SwapHoriz, stringResource(R.string.auto_source), sub = stringResource(R.string.auto_source_sub), onClick = { vm.prefs.update { it.copy(autoSource = !it.autoSource) } }) { Toggle(s.autoSource) }
                SettingRow(I.RecordVoiceOver, stringResource(R.string.track_langs), sub = stringResource(R.string.track_langs_sub), onClick = { vm.open(Screen.Languages) })
                if (!tv) SettingRow(I.Audiotrack, stringResource(R.string.background_sound), sub = stringResource(R.string.background_sub), onClick = { vm.prefs.update { it.copy(background = !it.background) } }) { Toggle(s.background) }
                SettingRow(I.Key, stringResource(R.string.net_subs), stringResource(if (vm.app.opensubs.ready) R.string.on else R.string.off), onClick = { vm.open(Screen.SubAccount) })
                SettingRow(I.Memory, stringResource(R.string.hardware), sub = stringResource(R.string.hardware_sub), onClick = { vm.prefs.update { it.copy(hardware = !it.hardware) } }) { Toggle(s.hardware) }
                SettingRow(I.History, stringResource(R.string.clear_history), onClick = { pick = "clear" })
            }
            Set(stringResource(R.string.my_sources)) {
                SettingRow(I.LiveTv, stringResource(R.string.my_lists), if (live.isEmpty()) stringResource(R.string.add) else live.size.toString(), stringResource(R.string.my_lists_sub), { if (live.isEmpty()) vm.addLive = true else vm.open(Screen.LiveLists) })
                if (live.isNotEmpty()) SettingRow(I.CalendarMonth, stringResource(R.string.programme_guide), sub = stringResource(R.string.programme_guide_sub), onClick = { vm.prefs.update { it.copy(epg = !it.epg) } }) { Toggle(s.epg) }
                SettingRow(I.Extension, stringResource(R.string.my_addons), if (addons.isEmpty() && repos.isEmpty()) stringResource(R.string.add) else (addons.size + repos.size).toString(), stringResource(R.string.my_addons_sub), { if (addons.isEmpty() && repos.isEmpty()) vm.addAddon = true else vm.open(Screen.Addons) })
                SettingRow(I.QrCode2, stringResource(R.string.web), sub = stringResource(R.string.web_sub), onClick = { vm.open(Screen.Web) })
                SettingRow(I.Sync, stringResource(R.string.sync), sub = stringResource(R.string.sync_row), onClick = { vm.open(Screen.SyncPage) })
                if (!tv) SettingRow(I.Computer, stringResource(R.string.computer), sub = stringResource(R.string.computer_sub), onClick = { vm.open(Screen.Computers) })
            }
            Set(stringResource(R.string.help)) {
                SettingRow(I.SystemUpdateAlt, stringResource(R.string.updates), latest?.version ?: BuildConfig.VERSION_NAME, if (latest != null) stringResource(R.string.update_ready, latest!!.version) else null, { vm.open(Screen.Updates) })
                SettingRow(I.NewReleases, stringResource(R.string.whats_new), onClick = { vm.open(Screen.News) })
                SettingRow(I.RecordVoiceOver, stringResource(R.string.show_guide), sub = stringResource(R.string.show_guide_sub), onClick = { vm.guidePage = 0; vm.open(Screen.Guide) })
                SettingRow(I.Policy, stringResource(R.string.privacy_policy), onClick = { vm.open(Screen.Privacy) })
                SettingRow(I.Info, stringResource(R.string.licenses), onClick = { vm.open(Screen.Licenses) })
                Text("Armageddon Play ${BuildConfig.VERSION_NAME}", Modifier.padding(start = 18.dp, top = 6.dp, bottom = 16.dp), color = ak.dim, fontSize = 14.sp)
            }
        }
    }
}

@Composable
fun SubStyleScreen(vm: Vm) {
    val s by vm.prefs.state.collectAsState()
    val sets = listOf("" to stringResource(R.string.charset_auto), "Windows-1254" to stringResource(R.string.charset_tr), "UTF-8" to "UTF-8", "Windows-1252" to stringResource(R.string.charset_west), "Windows-1251" to stringResource(R.string.charset_cyr), "Windows-1256" to stringResource(R.string.charset_ar))
    var pick by remember { mutableStateOf(false) }
    if (pick) Choice(stringResource(R.string.charset), sets, s.subCharset, { pick = false }) { v -> vm.prefs.update { it.copy(subCharset = v) } }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.sub_look), { vm.back() })
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) { item {
            Box(Modifier.padding(start = 16.dp, end = sideEnd, top = 6.dp, bottom = 16.dp).fillMaxWidth().aspectRatio(if (LocalTv.current) 3.2f else 16 / 9f).clip(R16)) {
                Mountains(Modifier.fillMaxSize(), GuideFar, GuideNear, .5f, .3f)
                val fs = when (s.subSize) { SubSize.SMALL -> 14; SubSize.NORMAL -> 18; SubSize.LARGE -> 23; SubSize.HUGE -> 30 }
                Text(stringResource(R.string.sub_sample), Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp).then(if (s.subBox) Modifier.background(Color(0xA0000000)).padding(horizontal = 8.dp, vertical = 2.dp) else Modifier), color = Color(0xFF000000 or s.subColor.toLong()), style = TextStyle(fontSize = fs.sp, fontWeight = FontWeight.Bold, shadow = Shadow(Color.Black, blurRadius = 6f)))
            }
            SectionTitle(stringResource(R.string.sub_size))
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) { SubSize.entries.forEach { z -> Chip(stringResource(sizeName(z)), s.subSize == z, { vm.prefs.update { it.copy(subSize = z) } }) } }
            SectionTitle(stringResource(R.string.sub_color)); Colors(s.subColor) { v -> vm.prefs.update { it.copy(subColor = v) } }
            Spacer(Modifier.height(16.dp))
            Card(Modifier.fillMaxWidth().padding(start = 16.dp, end = sideEnd)) {
                SettingRow(I.FormatColorText, stringResource(R.string.sub_box), onClick = { vm.prefs.update { it.copy(subBox = !it.subBox) } }) { Toggle(s.subBox) }
                SettingRow(I.TextFields, stringResource(R.string.charset), sets.first { it.first == s.subCharset }.second, stringResource(R.string.charset_sub), { pick = true })
            }
        } }
    }
}

/** Oynatıcının kendiliğinden seçeceği ses ve altyazı dilleri. */
@Composable
fun LanguagesScreen(vm: Vm) {
    val s by vm.prefs.state.collectAsState(); var pick by remember { mutableIntStateOf(0) }; val app = vm.app.lang
    val own = stringResource(R.string.lang_app, Langs.name(app, app)); val never = stringResource(R.string.lang_never); val none = stringResource(R.string.lang_none)
    fun label(v: String, first: Boolean) = when (v) { "" -> if (first) Langs.name(app, app) else none; "-" -> never; else -> Langs.name(v, app) }
    val all = remember(app) { Langs.offered.map { it to Langs.name(it, app) }.sortedWith(compareByDescending<Pair<String, String>> { it.first == app }.thenByDescending { it.first == "en" || it.first == "tr" }.thenBy(java.text.Collator.getInstance(java.util.Locale.forLanguageTag(app))) { it.second }) }
    val titles = listOf(R.string.audio_lang1, R.string.audio_lang2, R.string.text_lang1, R.string.text_lang2); val now = listOf(s.audio1, s.audio2, s.text1, s.text2)
    if (pick > 0) { val n = pick - 1; val first = n % 2 == 0
        SheetBox({ pick = 0 }) { Text(stringResource(titles[n]), Modifier.padding(start = 12.dp, bottom = 8.dp), color = ak.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            (if (first) listOf("" to own, "-" to never) else listOf("" to none)).plus(all).forEach { (v, t) -> Pick(t, now[n] == v, { pick = 0; vm.prefs.update { when (n) { 0 -> it.copy(audio1 = v); 1 -> it.copy(audio2 = v); 2 -> it.copy(text1 = v); else -> it.copy(text2 = v) } } }, if (now[n] == v) Modifier.firstFocus() else Modifier) } }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.track_langs), { vm.back() })
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) { item {
            Text(stringResource(R.string.track_langs_help), Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 21.sp)
            listOf(R.string.audio_track to 0, R.string.subtitles to 2).forEach { (t, n) -> Set(stringResource(t)) {
                val icon = if (n == 0) I.Audiotrack else I.Subtitles
                SettingRow(icon, stringResource(R.string.lang_first), label(now[n], true), if (now[n] == "") stringResource(R.string.lang_same) else null, { pick = n + 1 }, modifier = if (n == 0) Modifier.firstFocus() else Modifier)
                if (now[n] != "-") SettingRow(I.Translate, stringResource(R.string.lang_second), label(now[n + 1], false), stringResource(R.string.lang_second_sub), { pick = n + 2 })
            } }
        } }
    }
}
