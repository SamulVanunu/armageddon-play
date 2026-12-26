package com.armageddon.play.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.play.R
import com.armageddon.play.data.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

val LocalLink = staticCompositionLocalOf<TvLink?> { null }
val Tab.icon: ImageVector get() = when (this) { Tab.HOME -> I.Home; Tab.VIDEO -> I.Movie; Tab.MUSIC -> I.MusicNote; Tab.LIVE -> I.LiveTv; Tab.FHOME -> I.Home; Tab.FILMS -> I.Movie; Tab.SERIES -> I.Tv; Tab.FLIVE -> I.LiveTv; Tab.MYLIST -> I.BookmarkBorder; Tab.FIND -> I.Search }

@Composable
fun Root(vm: Vm, onGrant: () -> Unit) {
    val tv = LocalTv.current
    val snack = remember { SnackbarHostState() }
    val s by vm.prefs.state.collectAsState()
    LaunchedEffect(Unit) { vm.app.messages.collectLatest { snack.showSnackbar(it, duration = SnackbarDuration.Short) } }
    LaunchedEffect(Unit) { if (!vm.prefs.value.guideDone && vm.screen == Screen.Main) vm.open(Screen.Guide) }
    BackHandler(vm.canGoBack) { vm.back() }
    val live by vm.app.live.lists.collectAsState()
    val any = hasFilm(vm); val tabs = vm.tabs(live, vm.film, hasLive(vm), tv); val me = rememberMe(vm); val people by vm.app.people.state.collectAsState()
    LaunchedEffect(any) { if (!any && vm.film) { val s = vm.screen; vm.profile(false); if (s != Screen.Main) vm.open(s) } }
    val locked by vm.app.locks.state.collectAsState(); val opened by vm.app.locks.open.collectAsState()
    val gates by vm.app.gate.state.collectAsState(); val gateOpen by vm.app.gate.open.collectAsState()
    val act = LocalContext.current.activity() as? com.armageddon.play.MainActivity
    // İlk açılışta: kim izliyor, bu sürümde ne var.
    LaunchedEffect(s.guideDone) {
        if (!s.guideDone || !vm.cold) return@LaunchedEffect
        vm.cold = false; val u = vm.app.updater; val old = u.seenCode; u.seenCode = com.armageddon.play.BuildConfig.VERSION_CODE
        if (vm.screen != Screen.Main) return@LaunchedEffect
        if (people.size > 1 && s.askWho) vm.open(Screen.Who)
        if (old < com.armageddon.play.BuildConfig.VERSION_CODE && (old > 0 || vm.upgraded)) vm.open(Screen.News) else if (!u.askedNotify) { u.askedNotify = true; act?.askNotify() }
    }
    LaunchedEffect(vm.screen) { if (vm.screen == Screen.Main && s.guideDone && !vm.cold && !vm.app.updater.askedNotify) { vm.app.updater.askedNotify = true; act?.askNotify() } }
    LaunchedEffect(Unit) { while (true) { delay(15_000); if (Locks.idle > 300_000 && vm.screen != Screen.Player) vm.app.shut() } }
    LaunchedEffect(vm.toVlc) { vm.toVlc?.let { (i, p) -> vm.toVlc = null; act?.openVlc(i, p) } }
    LaunchedEffect(vm.installUpdate) { vm.installUpdate?.let { i -> vm.installUpdate = null; act?.install(i) } }
    LaunchedEffect(Unit) { vm.app.cloud.sync(); if (kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { vm.app.extras.refreshOld(); vm.app.repos.refreshOld() } > 0) vm.app.cloud.sync() }
    LaunchedEffect(tabs) { if (vm.tab !in tabs) vm.tab = vm.start }

    Box(Modifier.freshOk { vm.screen }.fillMaxSize().background(ak.bg)) {
        val c = vm.screen
        val free = c == Screen.Who || c == Screen.PersonEdit || c == Screen.Guide || c is Screen.PinSet
        val who = !free && me.id in gates && me.id !in gateOpen
        val gate = if (free) null else guard(vm, c)?.takeIf { it in locked && it !in opened }
        val shut = who || gate != null; val back = !shut && c == Screen.Main && me.back.isNotEmpty()
        if (back) Backdrop(vm, me.back)
        val body: @Composable () -> Unit = { when (c) {
            Screen.Who -> WhoScreen(vm)
            Screen.PersonEdit -> PersonScreen(vm)
            is Screen.PinSet -> PinSetScreen(vm, c.film, c.who)
            Screen.Find -> FindScreen(vm, true)
            Screen.Updates -> UpdatesScreen(vm)
            Screen.News -> NewsScreen(vm)
            Screen.Web -> WebScreen(vm)
            Screen.SyncPage -> SyncScreen(vm)
            Screen.SubAccount -> SubAccountScreen(vm)
            Screen.Main -> when (vm.tab) { Tab.HOME -> HomeScreen(vm, onGrant); Tab.VIDEO -> VideosScreen(vm, onGrant); Tab.MUSIC -> MusicScreen(vm, onGrant); Tab.LIVE -> LiveScreen(vm); Tab.FHOME -> FilmHomeScreen(vm); Tab.FILMS -> BrowseFilmsScreen(vm, false); Tab.SERIES -> BrowseFilmsScreen(vm, true); Tab.FLIVE -> FilmLiveScreen(vm); Tab.MYLIST -> MyListScreen(vm); Tab.FIND -> FindScreen(vm) }
            Screen.Player -> PlayerScreen(vm)
            Screen.Now -> NowScreen(vm)
            Screen.Search -> SearchScreen(vm)
            Screen.Settings -> SettingsScreen(vm)
            Screen.SubStyle -> SubStyleScreen(vm)
            Screen.Languages -> LanguagesScreen(vm)
            Screen.HomeLayout -> HomeLayoutScreen(vm)
            Screen.Equalizer -> EqualizerScreen(vm)
            Screen.LiveLists -> LiveListsScreen(vm)
            Screen.Addons -> AddonsScreen(vm)
            Screen.Computers -> ComputersScreen(vm)
            Screen.Receive -> ReceiveScreen(vm)
            Screen.Remote -> RemoteScreen(vm)
            Screen.Guide -> GuideScreen(vm, onGrant)
            Screen.Privacy -> LongText(vm, stringResource(R.string.privacy_policy), stringResource(R.string.privacy_text))
            Screen.Licenses -> LongText(vm, stringResource(R.string.licenses), stringResource(R.string.licenses_text))
            is Screen.Folder -> FolderScreen(vm, c)
            is Screen.Browse -> BrowseScreen(vm, c)
            is Screen.Songs -> SongsScreen(vm, c)
            is Screen.Details -> DetailsScreen(vm, c)
            is Screen.Sources -> SourcesScreen(vm, c)
            is Screen.Shelf -> ShelfScreen(vm, c)
            is Screen.CloudPage -> CloudPageScreen(vm, c)
            is Screen.All -> AllScreen(vm, c)
            is Screen.CloudAll -> CloudAllScreen(vm, c)
            is Screen.RepoPage -> RepoScreen(vm, c)
            is Screen.Send -> SendScreen(vm, c)
        } }
        val full = c == Screen.Player || c == Screen.Guide || c == Screen.Now || c == Screen.Remote || c == Screen.Who || c == Screen.PersonEdit || c is Screen.PinSet
        // Kişi değişince bütün ekranlar baştan kurulur.
        key(vm.app.me.id) { CompositionLocalProvider(LocalBack provides back) { when {
            who -> LockScreen(vm, null)
            gate != null -> LockScreen(vm, gate)
            full -> body()
            tv -> TvFrame(vm, tabs, body)
            else -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) { body() }
                MiniPlayer(vm, c != Screen.Main)
                if (c == Screen.Main) NavBar(tabs, vm.tab) { vm.tab = it }
            }
        } } }
        if (vm.opening != null && c != Screen.Player) TuningCard(vm)
        if (vm.sections && any && !shut) SectionPicker(vm)
        if (!vm.pip) SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (tv) 24.dp else 84.dp).widthIn(max = 560.dp)) { d -> Snackbar(d, containerColor = if (ak.dark) ak.cardHi else ak.text, contentColor = Color.White, shape = RoundedCornerShape(14.dp)) }
        if (vm.addLive) AddLiveDialog(vm) { vm.addLive = false }
        if (vm.addAddon) AddAddonDialog(vm, "") { vm.addAddon = false }
        if (vm.filmNew && !shut) FilmNewSheet(vm)
        if (vm.syncAsk != null && c != Screen.Player && !shut && !(true in locked && true !in opened)) SyncAsk(vm)
        vm.askPlayer?.let { (l, n, p) -> Box2(stringResource(R.string.open_with), { vm.askPlayer = null }, cancel = null) { Pick("Armageddon Play", false, { vm.askPlayer = null; vm.playHere(l, l[n], p) }, Modifier.firstFocus()); Pick("VLC", false, { vm.askPlayer = null; vm.vlc(l[n], p) }) } }
        vm.askAddon?.let { a -> AddAddonDialog(vm, a) { vm.askAddon = null } }
    }
}

@Composable
fun NavBar(tabs: List<Tab>, tab: Tab, onTab: (Tab) -> Unit) {
    val a = ak
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)).background(a.bar).drawBehind { drawLine(a.line, Offset.Zero, Offset(size.width, 0f), 2f) }.navigationBarsPadding().padding(horizontal = 4.dp)) {
        tabs.forEach { t ->
            val on = t == tab
            Column(
                Modifier.weight(1f).selectable(on, role = Role.Tab) { onTab(t) }
                    .drawBehind { if (on) { drawRect(Brush.verticalGradient(listOf(a.blue.copy(alpha = .22f), Color.Transparent))); drawLine(a.blue, Offset(size.width * .2f, 0f), Offset(size.width * .8f, 0f), 5f) } }
                    .heightIn(min = 62.dp).padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                Icon(t.icon, null, Modifier.size(25.dp), tint = if (on) a.blueText else a.dim)
                Text(stringResource(t.label), color = if (on) a.blueText else a.dim, fontSize = capped(12, 1.1f), fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Ekran hangi bölüme ait; kilidi varsa önce şifre sorulur. */
private fun guard(vm: Vm, c: Screen): Boolean? = when (c) {
    Screen.Main -> vm.film
    Screen.Addons, is Screen.RepoPage, is Screen.Details, is Screen.Sources, is Screen.All, is Screen.Shelf, is Screen.CloudAll, is Screen.CloudPage, Screen.Find, Screen.HomeLayout -> true
    Screen.LiveLists, Screen.Computers, Screen.Search, is Screen.Folder, is Screen.Browse, is Screen.Songs -> false
    Screen.Player -> vm.app.engine.item?.let { Watch.film(it.key) }?.takeIf { it }
    else -> null
}

private class RailItem(val label: Int, val icon: ImageVector, val tab: Tab?, val screen: Screen?)

/** TV çerçevesi: solda menü, sağda içerik. */
@Composable
fun TvFrame(vm: Vm, tabs: List<Tab>, content: @Composable () -> Unit) {
    val film = tabs.any { it.film }; val two = film || hasFilm(vm)
    val rail = tabs.map { RailItem(it.label, it.icon, it, null) } + (if (film) emptyList() else listOf(RailItem(R.string.computer, I.Computer, null, Screen.Computers), RailItem(R.string.from_phone, I.PhoneAndroid, null, Screen.Receive))) + RailItem(R.string.settings, I.Settings, null, Screen.Settings)
    fun at(s: Screen) = rail.indexOfFirst { it.screen == s }
    val under = vm.stack.getOrNull(1)
    val index = when (under) { Screen.Computers, Screen.Receive, Screen.Settings -> at(under); is Screen.Browse -> if (under.computer != null) at(Screen.Computers) else tabs.indexOf(vm.tab); else -> tabs.indexOf(vm.tab) }
    val home = vm.screen == Screen.Main && (vm.tab == Tab.HOME || vm.tab == Tab.FHOME)
    var railFocus by remember { mutableStateOf(false) }
    var hasFocus by remember { mutableStateOf(false) }
    // [hasFocus] her sayfa açılışında elle sıfırlanır; odağın gerçekte nerede olduğunu bu tutar.
    var inBody by remember { mutableStateOf(false) }
    val body = remember { FocusRequester() }
    val sel = remember { FocusRequester() }
    // Ekran değişince kumanda içeriğin ilk öğesinden başlasın.
    LaunchedEffect(vm.screen, vm.tab) { hasFocus = false; repeat(40) { if (hasFocus) return@LaunchedEffect; delay(60); runCatching { body.requestFocus() } } }
    Box(Modifier.fillMaxSize()) {
        val back = LocalBack.current; val me = rememberMe(vm)
        if (home && !film && !back) TvMountains(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(158.dp))
        Box(Modifier.fillMaxSize().padding(start = if (home) 201.dp else 84.dp).focusRequester(body).onFocusChanged { hasFocus = it.hasFocus; inBody = it.hasFocus }.focusGroup()) { content() }
        val open = home || railFocus
        val w by animateDpAsState(if (open) 201.dp else 84.dp, label = "menu")
        Column(
            Modifier.fillMaxHeight().width(w).then(if (home) Modifier else Modifier.background(if (railFocus) ak.card else if (back) ak.bg.copy(alpha = .45f) else ak.bg))
                .focusProperties { onEnter = { runCatching { if (inBody) sel.requestFocus() else body.requestFocus() } } }.onFocusChanged { railFocus = it.hasFocus }.focusGroup()
                .verticalScroll(rememberScrollState()).padding(start = if (open) 34.dp else 28.dp, end = 10.dp, top = 22.dp, bottom = 16.dp),
        ) {
            Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(36.dp)
                if (open) Column(Modifier.padding(start = 9.dp)) { Text("Armageddon", color = ak.text, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1); Text("Play", color = ak.blueText, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1) }
            }
            val label = stringResource(R.string.change_person) + ": " + personName(me)
            Row(Modifier.padding(bottom = 6.dp).fillMaxWidth().clip(R12).clickable(role = Role.Button) { vm.open(Screen.Who) }.semantics(mergeDescendants = true) { contentDescription = label }.heightIn(min = 44.dp).padding(horizontal = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Face(vm, me.icon, me.anim, 30.dp, androidx.compose.foundation.shape.CircleShape); if (open) Text(personName(me), Modifier.padding(start = 9.dp), color = ak.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (two) Row(Modifier.padding(bottom = 8.dp).fillMaxWidth().clip(R12).background(if (ak.dark) Color(0xFF12203C) else ak.cardHi).border(1.dp, ak.blue.copy(alpha = .5f), R12).clickable(role = Role.Button) { vm.sections = true }.heightIn(min = 44.dp).padding(start = 11.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(profileIcon(film), stringResource(R.string.change_section), Modifier.size(22.dp), tint = ak.blueText)
                if (open) { val t = stringResource(profileName(film)); Text(t, Modifier.weight(1f).padding(start = if (t.length > 12) 8.dp else 13.dp), color = ak.text, fontSize = if (t.length > 12) 12.sp else 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Icon(I.KeyboardArrowDown, null, Modifier.size(18.dp), tint = ak.blueText) }
            }
            rail.forEachIndexed { i, r ->
                val on = i == index
                Row(
                    Modifier.fillMaxWidth().then(if (on) Modifier.focusRequester(sel) else Modifier).clip(R12).background(if (on) Color(0xFF12203D).copy(alpha = if (ak.dark) 1f else .12f) else Color.Transparent)
                        .selectable(on, role = Role.Tab) { vm.home(r.tab ?: vm.start, r.screen) }.heightIn(min = 44.dp).padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(r.icon, if (open) null else stringResource(r.label), Modifier.size(22.dp), tint = if (on) ak.blueText else ak.dim)
                    if (open) Text(stringResource(r.label), Modifier.padding(start = 13.dp), color = if (on) ak.blueText else ak.text, fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val m = vm.app.music.current
            if (m != null) Row(Modifier.padding(top = 14.dp).fillMaxWidth().clip(R12).clickable { vm.open(Screen.Now) }.heightIn(min = 45.dp).padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(I.Equalizer, stringResource(R.string.now_playing), Modifier.size(22.dp), tint = ak.blueText)
                if (open) Text(m.title, Modifier.padding(start = 13.dp), color = ak.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Zayıf kutular için ışıksız, iki düz katman. */
@Composable
private fun TvMountains(modifier: Modifier) {
    val dark = ak.dark
    Canvas(modifier) {
        fun layer(c: Color, vararg y: Float) = drawPath(Path().apply { moveTo(0f, size.height); y.forEachIndexed { i, v -> lineTo(size.width * i / (y.size - 1), size.height * v) }; lineTo(size.width, size.height); close() }, c)
        layer(if (dark) Color(0xFF0A1838) else Color(0xFFD3E2FA), .81f, .62f, .72f, .44f, .64f, .4f, .6f, .29f, .53f, .19f, .5f, .28f, .46f)
        layer(if (dark) Color(0xFF0F2658) else Color(0xFFB9D0F5), .93f, .79f, .89f, .7f, .88f, .66f, .84f, .53f, .76f, .59f, .71f)
    }
}
