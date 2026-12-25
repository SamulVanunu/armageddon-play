package com.armageddon.play.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.play.BuildConfig
import com.armageddon.play.R
import com.armageddon.play.data.*

@Composable
fun NotesView(n: Notes, first: Modifier = Modifier) = Column(first) {
    listOf(Triple(R.string.n_added, n.added, Color(0xFF3CC98A)), Triple(R.string.n_changed, n.changed, ak.blueText), Triple(R.string.n_fixed, n.fixed, Color(0xFFE0A93B))).filter { it.second.isNotEmpty() }.forEach { (t, l, c) ->
        Text(stringResource(t), Modifier.padding(top = 18.dp, bottom = 6.dp).semantics { heading() }, color = c, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        l.forEach { x -> Row(Modifier.padding(vertical = 5.dp)) { Box(Modifier.padding(top = 8.dp).size(6.dp).clip(CircleShape).background(c)); Text(x, Modifier.padding(start = 12.dp), color = ak.text, fontSize = 16.sp, lineHeight = 23.sp) } }
    }
}

/** Yeni sürüm: ne eklendi, ne değişti; güncelle ya da sonra. */
@Composable
fun UpdatesScreen(vm: Vm) {
    val u = vm.app.updater; val r by u.latest.collectAsState(); val p by u.progress.collectAsState(); var busy by remember { mutableStateOf(false) }
    val check = { busy = true; vm.work({ runCatching { u.check() } }) { x -> busy = false; x.onFailure { vm.app.messages.tryEmit(if (it is HttpError && it.code == 404) vm.app.loc.getString(R.string.up_to_date) else vm.app.why(it)) } }; Unit }
    LaunchedEffect(Unit) { if (r == null && System.currentTimeMillis() - u.checkedAt > 60_000) check() }
    UpdatesContent(vm, r, p, busy, check, { x -> vm.work({ u.fetch(x) }) { vm.installUpdate = it } }) { r?.let { u.hidden = it.version }; vm.back() }
}
@Composable
fun UpdatesContent(vm: Vm, r: Release?, progress: Int, busy: Boolean, onCheck: () -> Unit, onGet: (Release) -> Unit, onLater: () -> Unit) {
    val tr = LocalConfiguration.current.locales[0].language == "tr"; val tv = LocalTv.current; val s by vm.prefs.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.updates), { vm.back() })
        val sc = rememberScrollState()
        Column(Modifier.weight(1f).verticalScroll(sc).padding(start = 20.dp, end = if (tv) 40.dp else 20.dp, bottom = 16.dp)) {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(58.dp).clip(R16).background(ak.blue.copy(alpha = .18f)), contentAlignment = Alignment.Center) { Icon(if (r != null) I.SystemUpdateAlt else I.Check, null, Modifier.size(28.dp), tint = ak.blueText) }
                Column(Modifier.padding(start = 16.dp)) { Text(if (r != null) stringResource(R.string.update_ready, r.version) else if (busy) stringResource(R.string.checking) else stringResource(R.string.up_to_date), color = ak.text, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold); Text(stringResource(R.string.version_now, BuildConfig.VERSION_NAME) + if (r != null && r.size > 0) " • " + size(r.size) else "", color = ak.dim, fontSize = 14.sp) }
            }
            if (progress >= 0) { LinearProgressIndicator({ progress / 100f }, Modifier.fillMaxWidth().padding(top = 18.dp)); Text(if (progress >= 100) stringResource(R.string.verifying) else stringResource(R.string.downloading, progress), Modifier.padding(top = 8.dp), color = ak.dim, fontSize = 14.sp) }
            if (tv && r != null) Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { MainBtn(stringResource(R.string.update_now), { onGet(r) }, Modifier.firstFocus(), progress < 0); SoftBtn(stringResource(R.string.later), onLater) }
            if (r != null) { val n = remember(r, tr) { r.notes(tr) }; if (!n.empty) NotesView(n) else Text(stringResource(R.string.no_notes), Modifier.padding(top = 18.dp), color = ak.dim, fontSize = 15.sp); Text(stringResource(R.string.update_how), Modifier.padding(top = 20.dp), color = ak.dim, fontSize = 14.sp, lineHeight = 20.sp) }
            else MainBtn(stringResource(R.string.check_now), onCheck, Modifier.padding(top = 18.dp).firstFocus(), !busy)
            Card(Modifier.fillMaxWidth().padding(top = 22.dp)) {
                SettingRow(I.Refresh, stringResource(R.string.auto_check), sub = stringResource(R.string.auto_check_sub), onClick = { vm.prefs.update { it.copy(updates = !it.updates) }; vm.app.updater.schedule() }) { Toggle(s.updates) }
                SettingRow(I.NewReleases, stringResource(R.string.whats_new), onClick = { vm.open(Screen.News) })
            }
        }
        if (r != null && !tv) Row(Modifier.navigationBarsPadding().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { SoftBtn(stringResource(R.string.later), onLater, Modifier.weight(1f)); MainBtn(stringResource(R.string.update_now), { onGet(r) }, Modifier.weight(1.6f), progress < 0) }
    }
}

/** Bütün sürümlerin yenilikleri; güncellemeden sonraki ilk açılışta kendiliğinden gelir. */
@Composable
fun NewsScreen(vm: Vm) {
    val tr = LocalConfiguration.current.locales[0].language == "tr"; val c = LocalContext.current
    val l = remember(tr) { Updater.history(c, tr) }; val state = rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.whats_new), { vm.back() })
        LazyColumn(Modifier.weight(1f).tvScroll(state), state, contentPadding = PaddingValues(start = 20.dp, end = if (LocalTv.current) 40.dp else 20.dp, bottom = 30.dp)) {
            itemsIndexed(l) { i, (v, n) -> Row(Modifier.padding(top = if (i == 0) 4.dp else 30.dp), verticalAlignment = Alignment.CenterVertically) { Text(v, color = ak.text, fontSize = 24.sp, fontWeight = FontWeight.Bold); if (v == BuildConfig.VERSION_NAME) Text(stringResource(R.string.this_version), Modifier.padding(start = 12.dp).clip(CircleShape).background(ak.blue).padding(horizontal = 11.dp, vertical = 4.dp), color = Color.White, fontSize = 13.sp) }; NotesView(n) }
        }
        if (!LocalTv.current) MainBtn(stringResource(R.string.ok_fine), { vm.back() }, Modifier.navigationBarsPadding().fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp))
    }
}

/** Ana sayfadaki ince haber şeridi. "Sonra" denen sürüm için bir daha çıkmaz. */
@Composable
fun UpdateStrip(vm: Vm) {
    val r by vm.app.updater.latest.collectAsState(); val x = r ?: return
    var gone by remember(x.version) { mutableStateOf(vm.app.updater.hidden == x.version) }; if (gone) return
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = sideEnd, bottom = 12.dp).clip(R16).background(ak.blue.copy(alpha = .16f)).border(1.dp, ak.blue.copy(alpha = .5f), R16).clickable { vm.open(Screen.Updates) }.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(I.SystemUpdateAlt, null, Modifier.size(22.dp), tint = ak.blueText); Text(stringResource(R.string.update_ready, x.version), Modifier.weight(1f).padding(horizontal = 12.dp), color = ak.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Ic(I.Close, stringResource(R.string.later), { vm.app.updater.hidden = x.version; gone = true }, ak.dim)
    }
}
