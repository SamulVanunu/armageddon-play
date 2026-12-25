package com.armageddon.play.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.armageddon.play.R
import com.armageddon.play.data.*
import kotlinx.coroutines.*

private val TONES = listOf(0xFFB3261E, 0xFF0F68E8, 0xFF8E2F55, 0xFF2F5E3C, 0xFFA66A22, 0xFF6A5BD0, 0xFF0F6B68, 0xFF39424F, 0xFF17324E).map { Color(it) }
/** "Haber 24" → "H24", "Mavi TV" → "M". */
fun initials(name: String): String {
    val w = name.split(' ', '-', '_', '.').filter { it.isNotEmpty() && it.lowercase() !in setOf("tv", "hd", "fhd", "uhd", "sd", "4k", "kanal", "channel") }.ifEmpty { listOf(name) }
    return (w[0].take(1).uppercase() + w.drop(1).firstOrNull { it.all(Char::isDigit) }.orEmpty().take(2)).ifEmpty { "•" }
}
/** Kanalın simgesi; yoksa ya da açılmazsa adının baş harfi. */
@Composable
fun ChannelArt(p: Poster, modifier: Modifier, letter: Int = 17) = Box(modifier.background(if (ak.dark) Color(0xFF111827) else ak.cardHi), contentAlignment = Alignment.Center) {
    var ok by remember(p.poster) { mutableStateOf(false) }
    if (!ok) Text(initials(p.name), Modifier.clearAndSetSemantics {}.clip(RoundedCornerShape(11.dp)).background(TONES[(p.name.hashCode() and 0x7fffffff) % TONES.size]).widthIn(min = 38.dp).padding(horizontal = 9.dp, vertical = 7.dp), color = Color.White, fontSize = letter.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1)
    if (p.poster != null) AsyncImage(ImageRequest.Builder(LocalContext.current).data(p.poster).size(320).build(), null, Modifier.fillMaxSize().padding(9.dp), onSuccess = { ok = true }, contentScale = ContentScale.Fit)
}
@Composable
fun ChannelTile(p: Poster, fav: Boolean, onClick: () -> Unit, onLong: (() -> Unit)?, modifier: Modifier = Modifier) {
    val src = remember { MutableInteractionSource() }; val on by src.collectIsFocusedAsState(); val tv = LocalTv.current; val hot = tv && on
    Column(modifier.clip(R16).then(if (hot) Modifier.background(TvBlue).border(3.dp, Color.White, R16) else Modifier).combinedClickable(src, if (tv) null else LocalIndication.current, onLongClick = onLong, onClick = onClick).padding(if (tv) 6.dp else 0.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(if (tv) 78.dp else 72.dp)) {
            ChannelArt(p, Modifier.fillMaxSize().clip(R12).border(1.dp, ak.line, R12))
            if (fav) Icon(I.Star, stringResource(R.string.favorites), Modifier.align(Alignment.TopEnd).padding(6.dp).size(17.dp), tint = Color(0xFFF2C14B))
        }
        Text(p.name, Modifier.padding(horizontal = 3.dp, vertical = 6.dp), color = if (hot) Color.White else ak.text, fontSize = 14.sp, lineHeight = 18.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
@Composable
fun ChannelRow(vm: Vm, l: List<Poster>) { val tv = LocalTv.current; LazyRow(horizontalArrangement = Arrangement.spacedBy(if (tv) 6.dp else 11.dp), contentPadding = PaddingValues(start = if (tv) 10.dp else 16.dp, end = sideEnd)) { itemsIndexed(l) { n, p -> ChannelTile(p, false, { vm.channel(l, n) }, null, Modifier.width(if (tv) 132.dp else 112.dp)) } } }

/** Kanal veren bir katalog ya da site bölümü. */
class LiveSource(val key: String, val name: String, val from: String, val genres: List<String>, /** Türsüz içerik vermez. */ val must: Boolean = false, val load: suspend (String?, Int) -> List<Poster>)

@Composable
fun FilmLiveScreen(vm: Vm) {
    val addons by vm.app.addons.state.collectAsState(); val clouds by vm.app.cloud.providers.collectAsState(); val fav by vm.app.channels.state.collectAsState()
    val l = remember(addons, clouds) {
        addons.flatMap { a -> a.catalogs.filter(::liveCatalog).map { c -> LiveSource(c.addon + "|" + c.type + "|" + c.id, c.name, a.name, c.genres, c.byGenre) { g, n -> if (n == 0) vm.row(a, c, g) else if (!c.skip) emptyList() else withContext(Dispatchers.IO) { runCatching { AddonApi.catalog(a, c, genre = g, skip = n) }.getOrDefault(emptyList()) } } } } +
        clouds.filter { it.live }.flatMap { p -> p.rows.take(14).map { r -> LiveSource("cs|" + p.name + "|" + r.name + "|" + r.data, r.name.ifEmpty { p.name }, p.name, emptyList()) { _, n -> if (n > 0) emptyList() else cloudRow(vm, p.name, r).flatMap { it.items }.filter { p.onlyLive || it.isLive }.map { it.copy(kind = "live") } } } }
    }
    FilmLiveContent(vm, l, fav)
}

@Composable
fun FilmLiveContent(vm: Vm, all: List<LiveSource>, fav: List<Poster>) {
    val tv = LocalTv.current; val tr = stringResource(R.string.lang_code) == "tr"
    // "" hepsi, "k|" bir katalog, "t|" bir tür.
    var pick by vm.keep("canlı seç") { mutableStateOf("") }; var sheet by remember { mutableStateOf<Poster?>(null) }
    val genres = remember(all) { all.flatMap { it.genres }.distinctBy { foldText(it) }.take(40) }
    val show: List<Pair<LiveSource, String?>> = remember(all, pick) { when {
        pick.startsWith("k|") -> all.filter { it.key == pick.drop(2) }.map { it to it.genres.firstOrNull().takeIf { _ -> it.must } }
        pick.startsWith("t|") -> all.mapNotNull { s -> s.genres.firstOrNull { foldText(it) == foldText(pick.drop(2)) }?.let { s to it } }
        else -> emptyList()
    }.ifEmpty { all.map { it to it.genres.firstOrNull().takeIf { _ -> it.must } } } }
    val some = pick.isNotEmpty(); val single = show.size == 1
    fun grid(s: LiveSource, g: String?) = vm.keep("kanal|" + s.key + "|" + g) { Grid() }
    val scope = rememberCoroutineScope()
    fun next(s: LiveSource, g: String?) { val x = grid(s, g); if (x.busy || x.done) return; x.busy = true; vm.work.launch { try { val old = x.list; val r = s.load(g, old.size); x.list = (old + r).distinctBy { it.type + it.id }; x.done = x.list.size == old.size } finally { x.busy = false } } }
    LaunchedEffect(show) { show.forEach { (s, g) -> val x = grid(s, g); if (x.list.isEmpty() && !x.busy) { x.done = false; next(s, g) } } }
    fun isFav(p: Poster) = fav.any { it.type == p.type && it.id == p.id }
    sheet?.let { p -> ChannelSheet(vm, p, isFav(p)) { sheet = null } }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.tab_live), null) { if (!tv) Ic(I.Search, stringResource(R.string.search), { vm.find(false) }) }
        val names = if (all.size > 1) all.map { it.key to it.name } else emptyList()
        if (names.size + genres.size > 0) LazyRow(Modifier.padding(bottom = 10.dp), vm.keep("sıra|canlı") { LazyListState() }, horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(start = 16.dp, end = sideEnd)) {
            item { Chip(stringResource(R.string.all_of), !some, { pick = "" }) }
            items(genres, key = { "t|$it" }) { g -> Chip(genreName(g, tr), pick == "t|$g", { pick = "t|$g" }) }
            items(names, key = { "k|" + it.first }) { (k, n) -> Chip(if (names.count { it.second == n } > 1) n + " • " + all.first { it.key == k }.from else n, pick == "k|$k", { pick = "k|$k" }) }
        }
        val grids = show.map { (s, g) -> Triple(s, g, grid(s, g)) }
        if (grids.all { it.third.list.isEmpty() } && (some || fav.isEmpty())) { if (grids.any { it.third.busy || !it.third.done }) Loading() else Empty(I.LiveTv, stringResource(R.string.no_channels), stringResource(R.string.no_channels_sub)) { MainBtn(stringResource(R.string.try_again), { grids.forEach { it.third.done = false; next(it.first, it.second) } }) }; return@Column }
        LazyVerticalGrid(GridCells.Adaptive(if (tv) 132.dp else 96.dp), state = vm.keep("list|canlı|$pick") { LazyGridState() }, contentPadding = PaddingValues(start = if (tv) 10.dp else 16.dp, end = sideEnd, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(if (tv) 6.dp else 11.dp), verticalArrangement = Arrangement.spacedBy(if (tv) 4.dp else 8.dp)) {
            fun head(k: String, t: String, from: String = "", all: (() -> Unit)? = null) = item(key = "b|$k", span = { GridItemSpan(maxLineSpan) }) { Row(Modifier.padding(start = if (tv) 10.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t, Modifier.weight(1f, false).semantics { heading() }, color = ak.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(from, Modifier.weight(1f).padding(start = 10.dp, top = 12.dp, bottom = 12.dp), color = ak.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (all != null) TextBtn(stringResource(R.string.all) + "  →", all)
            } }
            fun tiles(k: String, l: List<Poster>, full: List<Poster>, more: (() -> Unit)? = null) = itemsIndexed(l, key = { _, p -> k + p.type + "|" + p.id }) { n, p ->
                if (more != null && n > l.size - 12) LaunchedEffect(l.size) { more() }
                val here = "kanal$k" + p.id
                ChannelTile(p, isFav(p), { vm.lastFocus["poster"] = here; vm.channel(full, n) }, { sheet = p }, if (vm.lastFocus["poster"] == here) Modifier.firstFocus() else Modifier)
            }
            if (!some) { if (fav.isNotEmpty()) { head("fav", vm.app.loc.getString(R.string.favorites)); tiles("fav", fav, fav) } else item(key = "ipucu", span = { GridItemSpan(maxLineSpan) }) { Text(stringResource(if (tv) R.string.fav_hint_tv else R.string.fav_hint), Modifier.padding(start = if (tv) 10.dp else 4.dp, bottom = 4.dp), color = ak.dim, fontSize = 14.sp, lineHeight = 19.sp) } }
            grids.forEach { (s, g, x) ->
                if (x.list.isEmpty() && !x.busy) return@forEach
                val cut = if (single) x.list else x.list.take(if (tv) 18 else 12); val more = cut.size < x.list.size
                head(s.key + g, s.name, if (foldText(s.name) == foldText(s.from)) "" else s.from, if (more) ({ pick = "k|" + s.key }) else null)
                if (x.list.isEmpty()) item(key = "y|" + s.key + g, span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.height(80.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp) } }
                else tiles(s.key + g, cut, x.list, if (single) ({ next(s, g) }) else null)
            }
        }
    }
}

@Composable
private fun ChannelSheet(vm: Vm, p: Poster, fav: Boolean, onClose: () -> Unit) = SheetBox(onClose) {
    Text(p.name, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp), color = ak.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Box(Modifier.firstFocus()) { SheetRow(if (fav) I.Star else I.StarBorder, stringResource(if (fav) R.string.unfavorite else R.string.favorite), { vm.app.channels.toggle(p); onClose() }) }
    SheetRow(I.PlayArrow, stringResource(R.string.watch), { onClose(); vm.channel(listOf(p), 0) })
    if (p.type == "tv") SheetRow(I.ViewList, stringResource(R.string.sources), { onClose(); vm.open(Screen.Sources(p.type, p.id, p.name, p.id)) })
}
/** Kanal aranırken görünen küçük pencere. */
@Composable
fun BoxScope.TuningCard(vm: Vm) { val p = vm.opening ?: return
    androidx.activity.compose.BackHandler { vm.stopTuning() }
    Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = if (LocalTv.current) 30.dp else 92.dp).widthIn(max = 480.dp).clip(R16).background(ak.cardHi).border(1.dp, ak.line, R16).padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp); Text(stringResource(R.string.channel_opening, p.name), Modifier.weight(1f, false).padding(horizontal = 14.dp, vertical = 12.dp), color = ak.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!LocalTv.current) TextBtn(stringResource(R.string.cancel), { vm.stopTuning() })
    }
}
