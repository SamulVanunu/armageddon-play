package com.armageddon.play.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.play.MainActivity
import com.armageddon.play.R
import kotlinx.coroutines.*

fun profileIcon(film: Boolean): ImageVector = if (film) I.Movie else I.VideoLibrary
fun profileName(film: Boolean) = if (film) R.string.profile_film else R.string.profile_main

/** İlk eklenti eklenince bir kez. */
@Composable
fun FilmNewSheet(vm: Vm) = SheetBox({ vm.filmNew = false }) {
    Box(Modifier.fillMaxWidth().height(130.dp).clip(R16)) { Mountains(Modifier.fillMaxSize(), GuideFar, GuideNear, .7f, .4f); Icon(I.Movie, null, Modifier.align(Alignment.Center).size(54.dp), tint = Color(0xFF9CC4FF)) }
    Text(stringResource(R.string.film_open_title), Modifier.padding(start = 6.dp, top = 18.dp), color = ak.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Text(stringResource(if (LocalTv.current) R.string.film_open_tv else R.string.film_open_sub), Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp, bottom = 20.dp), color = ak.dim, fontSize = 16.sp, lineHeight = 23.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { SoftBtn(stringResource(R.string.later), { vm.filmNew = false }, Modifier.weight(1f)); MainBtn(stringResource(R.string.go_now), { vm.filmNew = false; vm.profile(true) }, Modifier.weight(1.6f).firstFocus()) }
}

/** Dört haneli şifre tuşları. Kumandada rakam tuşları da çalışır. */
@Composable
fun PinPad(title: String, note: String?, bad: Boolean, enabled: Boolean, count: Int, onFinger: (() -> Unit)?, top: (@Composable () -> Unit)? = null, below: @Composable ColumnScope.() -> Unit = {}, onPin: (String) -> Unit) {
    val tv = LocalTv.current; var pin by remember(count) { mutableStateOf("") }
    fun add(d: Char) { if (enabled && pin.length < 4) { pin += d; if (pin.length == 4) onPin(pin) } }
    val digits = Modifier.onPreviewKeyEvent { k -> val n = k.nativeKeyEvent.keyCode.let { if (it in 7..16) it - 7 else if (it in 144..153) it - 144 else -1 }; if (n < 0) false else { if (k.type == KeyEventType.KeyDown) add('0' + n); true } }
    val words: @Composable ColumnScope.() -> Unit = {
        if (top != null) top() else Icon(I.Lock, null, Modifier.size(38.dp), tint = ak.blueText)
        Text(title, Modifier.padding(top = 14.dp).semantics { heading() }, color = ak.text, fontSize = 23.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(note ?: " ", Modifier.padding(top = 8.dp), color = if (bad) Danger else ak.dim, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
        Row(Modifier.padding(vertical = 22.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) { for (n in 0..3) Box(Modifier.size(16.dp).clip(CircleShape).background(if (n < pin.length) ak.blue else Color.Transparent).border(2.dp, if (n < pin.length) ak.blue else ak.dim, CircleShape)) }
    }
    val pad: @Composable () -> Unit = {
        val s = if (tv) 62.dp else 74.dp
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { listOf("123", "456", "789", "f0x").forEach { r -> Row(horizontalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 22.dp)) { r.forEach { d ->
            if (d == 'f' && onFinger == null) Spacer(Modifier.size(s)) else Box((if (d == '5' && tv) Modifier.firstFocus() else Modifier).size(s).clip(CircleShape).background(if (d.isDigit()) ak.card else Color.Transparent).then(if (d.isDigit()) Modifier.border(1.dp, ak.line, CircleShape) else Modifier).clickable(role = Role.Button) { when (d) { 'f' -> onFinger?.invoke(); 'x' -> pin = pin.dropLast(1); else -> add(d) } }, contentAlignment = Alignment.Center) {
                when (d) { 'f' -> Icon(I.Fingerprint, stringResource(R.string.fingerprint), Modifier.size(32.dp), tint = ak.blueText); 'x' -> Icon(I.Backspace, stringResource(R.string.erase), Modifier.size(26.dp), tint = ak.dim); else -> Text(d.toString(), color = ak.text, fontSize = 26.sp, fontWeight = FontWeight.Medium) }
            }
        } } } }
    }
    if (tv) Row(Modifier.fillMaxSize().then(digits).padding(horizontal = 40.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) { Column(Modifier.width(340.dp), horizontalAlignment = Alignment.CenterHorizontally) { words(); below() }; pad() }
    else Column(Modifier.fillMaxSize().then(digits).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) { words(); pad(); Spacer(Modifier.height(16.dp)); below() }
}

/** Kilitli bölümün ya da [film] boşsa kilitli kişinin önünde duran ekran. */
@Composable
fun LockScreen(vm: Vm, film: Boolean?) {
    val a = LocalContext.current.activity() as? MainActivity; val tv = LocalTv.current; val me = rememberMe(vm); val people by vm.app.people.state.collectAsState()
    val scope = rememberCoroutineScope(); val s by vm.prefs.state.collectAsState(); val app = vm.app
    val wait0 = { if (film != null) app.locks.wait() else app.gate.wait() }; val clear = { if (film != null) app.locks.clear(film) else app.clearPin(me.id) }
    var bad by remember { mutableStateOf(false) }; var count by remember { mutableIntStateOf(0) }; var wait by remember { mutableLongStateOf(wait0()) }; var forgot by remember { mutableStateOf(false) }; var wipe by remember { mutableStateOf(false) }
    LaunchedEffect(count) { while (wait0() > 0) { wait = wait0(); delay(500) }; wait = 0 }
    val finger = if (s.finger && a?.canFinger == true) ({ a.finger { if (film != null) app.locks.unlock(film) else app.gate.unlock(me.id) } }) else null
    LaunchedEffect(Unit) { finger?.invoke() }
    DisposableEffect(forgot) { vm.forgot = forgot && tv; onDispose { vm.forgot = false } }
    BackHandler { if (vm.stack.size > 1) vm.back() else if (film == null && people.size > 1) vm.open(Screen.Who) else a?.moveTaskToBack(true) }
    Box(Modifier.fillMaxSize().background(ak.bg)) {
        PinPad(if (film != null) stringResource(R.string.locked_title, stringResource(profileName(film))) else personName(me), if (wait > 0) stringResource(R.string.pin_wait, (wait / 1000).toInt() + 1) else if (bad) stringResource(R.string.pin_wrong) else stringResource(R.string.pin_type), bad || wait > 0, wait <= 0, count, finger, top = if (film == null) ({ Face(vm, me.icon, me.anim, 84.dp, RoundedCornerShape(20.dp)) }) else null, below = {
            if (film == null && people.size > 1) TextBtn(stringResource(R.string.other_person), { vm.open(Screen.Who) })
            if (film != null && vm.stack.size == 1 && hasFilm(vm)) TextBtn(stringResource(R.string.go_other, stringResource(profileName(!film))), { vm.profile(!film) })
            TextBtn(stringResource(R.string.forgot_pin), { if (tv || a?.deviceLock { clear(); app.say(R.string.lock_removed) } != true) forgot = true }, ak.dim)
        }) { p -> scope.launch { val ok = withContext(Dispatchers.Default) { if (film != null) app.locks.check(film, p) else app.gate.check(me.id, p) }; bad = !ok; if (!ok) count++ } }
    }
    val what = stringResource(if (film != null) R.string.wipe_profile else R.string.wipe_person)
    if (forgot) Box2(stringResource(R.string.forgot_pin), { forgot = false }, { TextBtn(what, { forgot = false; wipe = true }, Danger) }) { Text(stringResource(if (tv) R.string.forgot_tv else R.string.forgot_nolock), fontSize = 16.sp, lineHeight = 22.sp) }
    if (wipe) Box2(what, { wipe = false }, { MainBtn(stringResource(R.string.delete), { wipe = false; if (film != null) vm.wipe(film) else vm.wipePerson() }, danger = true) }) { Text(stringResource(if (film == null) (if (me.id.isNotEmpty()) R.string.wipe_person_sub else if (people.size > 1) R.string.wipe_first_sub else R.string.wipe_all_sub) else if (film) R.string.wipe_film_sub else R.string.wipe_main_sub), fontSize = 16.sp, lineHeight = 22.sp) }
}

/** Kilit koyma: şifre iki kez girilir. */
@Composable
fun PinSetScreen(vm: Vm, film: Boolean?, who: String = "") {
    var first by remember { mutableStateOf<String?>(null) }; var bad by remember { mutableStateOf(false) }; var count by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    BackHandler { if (first != null) { first = null; count++ } else vm.back() }
    Box(Modifier.fillMaxSize().background(ak.bg)) {
        PinPad(stringResource(if (first == null) R.string.pin_new else R.string.pin_again), if (bad) stringResource(R.string.pin_differ) else if (film == null) stringResource(R.string.pin_person_sub) else stringResource(R.string.pin_new_sub, stringResource(profileName(film))), bad, true, count, null, below = { TextBtn(stringResource(R.string.cancel), { vm.back() }, ak.dim) }) { p ->
            if (first == null) { first = p; bad = false; count++ } else if (first != p) { first = null; bad = true; count++ }
            else scope.launch { withContext(Dispatchers.Default) { if (film != null) vm.app.locks.set(film, p) else vm.app.setPin(who, p) }; if (film == true) vm.prefs.update { it.copy(syncFilm = false) }; vm.app.say(R.string.lock_set); vm.back() }
        }
    }
}
