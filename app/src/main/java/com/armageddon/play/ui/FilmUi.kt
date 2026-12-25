package com.armageddon.play.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.play.R
import com.armageddon.play.data.*
import com.armageddon.play.plug.Cloud
import com.armageddon.play.plug.Row as CloudRow
import com.lagradost.cloudstream3.MainPageRequest
import kotlinx.coroutines.*

@Composable
fun hasFilm(vm: Vm): Boolean { val a by vm.app.addons.all.collectAsState(); val r by vm.app.repos.all.collectAsState(); return a.isNotEmpty() || r.isNotEmpty() }

@Composable
fun SoftBtn(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) = Row(modifier.clip(RoundedCorner14).background(if (ak.dark) Color(0xFF1C2333) else ak.cardHi).tvRing(RoundedCorner14).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 16.dp), Arrangement.Center, Alignment.CenterVertically) {
    if (icon != null) { Icon(icon, null, Modifier.size(20.dp), tint = ak.text); Spacer(Modifier.width(8.dp)) }
    Text(text, color = ak.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
private val RoundedCorner14 = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
@Composable
fun SoftIcon(icon: ImageVector, label: String, onClick: () -> Unit, on: Boolean = false) = Box(Modifier.size(52.dp, 48.dp).clip(RoundedCorner14).background(if (ak.dark) Color(0xFF1C2333) else ak.cardHi).tvRing(RoundedCorner14).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) { Icon(icon, label, tint = if (on) ak.blueText else ak.text) }

/** "8.1" yanındaki süre ve tür gibi bilgileri uygulamanın dilinde yazar. */
@Composable
fun infoLine(m: MetaInfo, genres: Int = 1): String {
    val tr = stringResource(R.string.lang_code) == "tr"
    val l = m.info.map { s ->
        val n = Regex("^(\\d+) ?(min|dk|mins|minutes)\\.?$", RegexOption.IGNORE_CASE).find(s.trim())?.groupValues?.get(1)?.toIntOrNull()
        if (n != null) duration(n) else if (tr) s.replace(Regex("(\\d)\\.(\\d)$"), "$1,$2") else s
    }
    val g = m.genres.take(genres).map { genreName(it, tr) }
    val at = l.indexOfFirst { it.startsWith("IMDb") || it.startsWith("★") }
    return (if (at < 0) l + g else l.take(at) + g + l.drop(at)).joinToString("  •  ")
}
@Composable
fun duration(min: Int) = if (min >= 60) stringResource(R.string.dur_hm, min / 60, min % 60) else stringResource(R.string.dur_m, min)
@Composable
fun genre(g: String) = genreName(g, stringResource(R.string.lang_code) == "tr")

/** Satır başlığı; katalog adında tür zaten yazıyorsa yinelenmez. */
fun rowName(vm: Vm, c: Catalog): String { val f = foldText(c.name); return if (listOf("film", "dizi", "movie", "series", "show", "anime", "tv").any { it in f }) c.name else c.name + " • " + typeName(vm, c.type) }
private val TYPE_WORD = Regex("\\s*\\b(film(ler)?i?|dizi(ler)?i?|movies?|series|tv shows?|shows?)$", RegexOption.IGNORE_CASE)
/** Filmler ve Diziler sekmesinde kategori adı: "Popüler Filmler" yerine "Popüler". */
fun chipName(s: String) = s.replace(TYPE_WORD, "").trim(' ', '•', '-').ifEmpty { s }

class HeroPick(val poster: Poster, val meta: MetaInfo?)
/** Koleksiyondaki karonun açabildiği kataloglar; eklentisi kurulu değilse boş kalır. */
fun ShelfTile.open(all: List<Addon>) = parts.mapNotNull { p -> val a = all.firstOrNull { it.id == p.addon } ?: return@mapNotNull null; p to (a to (a.catalogs.firstOrNull { it.type == p.type && it.id == p.catalog } ?: Catalog(a.url, p.type, p.catalog, p.title, false, false, true, emptyList()))) }

@Composable
fun FilmHomeScreen(vm: Vm) {
    val addons by vm.app.addons.state.collectAsState(); val extras by vm.app.extras.state.collectAsState(); val clouds by vm.app.cloud.providers.collectAsState()
    val v by vm.app.watch.version.collectAsState()
    val watched by produceState(emptyList<Watched>(), v, vm.screen) { value = withContext(Dispatchers.IO) { vm.app.watch.recent(15, true) } }
    val rows = remember(addons) { addons.flatMap { a -> a.catalogs.filter { !it.needs && !liveCatalog(it) }.map { a to it } } }
    val shelves = remember(addons, extras) { extras.flatMap { e -> e.shelves.mapNotNull { s -> s.copy(folders = s.folders.filter { it.open(addons).isNotEmpty() }).takeIf { it.folders.isNotEmpty() }?.let { e.url to it } } } }
    val hero by produceState(vm.keep("hero") { arrayOfNulls<HeroPick>(1) }[0], rows, clouds) {
        if (value != null) return@produceState
        // Her gün listenin başındakilerden bir başkası; geniş resmi olan bulunana dek birkaç listeye bakılır.
        val day = (System.currentTimeMillis() / 86_400_000).toInt(); var best: HeroPick? = null
        suspend fun look(l: List<Poster>) { val top = l.filter { it.poster != null }.take(6); for (i in 0 until minOf(2, top.size)) { val p = top[(day + i) % top.size]; val m = vm.meta(p.type, p.id); if (best == null) best = HeroPick(p, m); if (m?.background != null) { best = HeroPick(p, m); return } } }
        for ((a, c) in rows.filter { it.second.type == "movie" || it.second.type == "series" }.take(4)) { look(vm.row(a, c)); if (best?.meta?.background != null) break }
        if (best == null) for (p in clouds.take(3)) { p.rows.firstOrNull()?.let { r -> cloudRow(vm, p.name, r).firstOrNull { it.items.isNotEmpty() }?.let { look(it.items) } }; if (best != null) break }
        if (best == null) return@produceState
        vm.app.getSharedPreferences("hero", 0).edit().putString("art", best!!.meta?.background ?: best!!.poster.poster).apply()
        value = best; vm.keep("hero") { arrayOfNulls<HeroPick>(1) }[0] = best
    }
    FilmHomeContent(vm, hero, watched, shelves, rows, clouds.filter { !it.onlyLive }.map { it.name to it.rows.take(3) }) { a, c -> vm.row(a, c) }
}
suspend fun cloudRow(vm: Vm, provider: String, r: MainPageRequest): List<CloudRow> {
    val k = provider + "|" + r.name + "|" + r.data
    vm.cloudRows[k]?.let { return it }
    val p = vm.app.cloud.providers.value.firstOrNull { it.name == provider } ?: return emptyList()
    return vm.app.cloud.page(p, r).also { if (it.any { x -> x.items.isNotEmpty() }) vm.cloudRows[k] = it }
}

@Composable
fun FilmHomeContent(vm: Vm, hero: HeroPick?, watched: List<Watched>, shelves: List<Pair<String, Shelf>>, rows: List<Pair<Addon, Catalog>>, clouds: List<Pair<String, List<MainPageRequest>>>, load: suspend (Addon, Catalog) -> List<Poster>) {
    val tv = LocalTv.current
    var sheet by remember { mutableStateOf<Item?>(null) }; val channels by vm.app.channels.state.collectAsState(); val live = hasLive(vm)
    val state = vm.keep("list|fhome") { LazyListState() }
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = if (tv) 40.dp else 18.dp)) {
        item(key = "hero") { if (tv) TvHero(vm, hero, rows.isEmpty() && clouds.isEmpty()) else PhoneHero(vm, hero) }
        item(key = "haber") { UpdateStrip(vm) }
        val cast = vm.app.caster.item
        if (cast != null) item(key = "cast") { Card(Modifier.fillMaxWidth().padding(start = 16.dp, end = sideEnd, bottom = 14.dp), { vm.open(Screen.Remote) }) { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(I.CastConnected, null, tint = ak.blueText); Column(Modifier.padding(start = 16.dp)) { Text(cast.title, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(stringResource(R.string.playing_on, vm.app.caster.tv ?: "TV"), color = ak.dim, fontSize = 14.sp) } } } }
        if (watched.isNotEmpty()) item(key = "watched") {
            SectionTitle(stringResource(R.string.where_left))
            LazyRow(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(start = 16.dp, end = sideEnd)) { items(watched, key = { it.item.key }) { w -> LeftCard(w, { vm.play(w) }) { sheet = w.item } } }
        }
        if (channels.isNotEmpty()) item(key = "kanallar") {
            SectionTitle(stringResource(R.string.fav_channels), stringResource(R.string.all)) { vm.tab = Tab.FLIVE }
            LazyRow(Modifier.padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(11.dp), contentPadding = PaddingValues(start = 16.dp, end = sideEnd)) { itemsIndexed(channels, key = { _, p -> p.type + "|" + p.id }) { n, p -> ChannelTile(p, false, { vm.channel(channels, n) }, null, Modifier.width(if (tv) 132.dp else 112.dp)) } }
        }
        if (rows.isEmpty() && clouds.isEmpty() && !live) item(key = "none") { Column(Modifier.padding(start = 20.dp, end = sideEnd, top = 14.dp)) { Text(stringResource(R.string.no_catalogs), color = ak.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold); Text(stringResource(R.string.no_catalogs_sub), Modifier.padding(top = 6.dp, bottom = 14.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 21.sp); MainBtn(stringResource(R.string.add_addon), { vm.addAddon = true }) } }
        val pinned = shelves.filter { it.second.pin }; val rest = shelves.filter { !it.second.pin }
        fun shelf(l: List<Pair<String, Shelf>>) = items(l, key = { "raf|" + it.first + "|" + it.second.id }) { (u, s) -> ShelfRow(vm, u, s) }
        shelf(pinned)
        val head = rows.take(3)
        fun cats(l: List<Pair<Addon, Catalog>>) = items(l, key = { (_, c) -> c.addon + "|" + c.type + "|" + c.id }) { (a, c) -> CatalogRow(vm, a, c, load) }
        cats(head); shelf(rest); cats(rows.drop(3))
        if (clouds.isNotEmpty()) item(key = "siteler") { SectionTitle(stringResource(R.string.sites)); LazyRow(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(start = 16.dp, end = sideEnd)) { items(clouds, key = { it.first }) { (n, _) -> Chip(n, false, { vm.open(Screen.CloudPage(n)) }) } } }
        clouds.forEach { (n, l) -> items(l, key = { "cs|" + n + "|" + it.name + "|" + it.data }) { r -> CloudRows(vm, n, r, { r.name.ifEmpty { it } + " • " + n }) } }
    }
    StatusShade(state)
    sheet?.let { i -> ItemSheet(vm, i) { sheet = null } }
}

@Composable
private fun AddToList(vm: Vm, p: Poster, modifier: Modifier) { val l by vm.app.mylist.state.collectAsState(); val on = l.any { it.type == p.type && it.id == p.id }; SoftBtn(stringResource(if (on) R.string.in_my_list else R.string.add_to_list), { vm.app.mylist.toggle(p) }, modifier, if (on) I.Check else I.Add) }

@Composable
private fun PhoneHero(vm: Vm, h: HeroPick?) = Box(Modifier.fillMaxWidth().height(if (h != null) 480.dp else 190.dp)) {
    val art = h?.meta?.background ?: h?.poster?.poster
    if (h == null) { if (!LocalBack.current) Mountains(Modifier.fillMaxSize(), HomeFar, HomeNear, .82f, .46f) }
    else {
        Art(art, I.Movie, Modifier.fillMaxSize().melt(.45f to 1f, .8f to .14f, 1f to 0f), iconSize = 1.dp, px = 1280)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to ak.bg.copy(alpha = .78f), .3f to ak.bg.copy(alpha = .12f), .52f to ak.bg.copy(alpha = .1f), .8f to ak.bg.copy(alpha = if (LocalBack.current) .3f else .86f), 1f to if (LocalBack.current) Color.Transparent else ak.bg)))
    }
    Column(Modifier.statusBarsPadding()) {
        Row(Modifier.padding(start = 20.dp, end = 6.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Logo(46.dp)
            Column(Modifier.weight(1f).padding(start = 13.dp)) { Text("Armageddon", color = ak.text, fontSize = capped(19), lineHeight = capped(22), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); SectionName(vm) }
            if (hasLive(vm)) Ic(I.Search, stringResource(R.string.search), { vm.find(false) }); FaceButton(vm); Ic(I.Settings, stringResource(R.string.settings), { vm.open(Screen.Settings) })
        }
    }
    if (h != null) Column(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 20.dp, bottom = 18.dp)) {
        Text(h.meta?.name?.ifEmpty { null } ?: h.poster.name, Modifier.semantics { heading() }, color = ak.text, fontSize = capped(30), lineHeight = capped(35), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(h.meta?.let { infoLine(it) } ?: h.poster.info, Modifier.padding(top = 6.dp, bottom = 14.dp), color = if (ak.dark) Color(0xFFC5CDDC) else ak.dim, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { MainBtn(stringResource(R.string.watch), { watch(vm, h) }, Modifier.weight(1f), icon = I.PlayArrow); AddToList(vm, h.poster, Modifier.weight(1.45f)) }
    }
}
/** Filmde doğrudan kaynaklar, dizide bölüm listesi açılır. */
private fun watch(vm: Vm, h: HeroPick) { val m = h.meta; val v = if (m == null || m.episodes.isNotEmpty() || h.poster.type == "series") null else m.defaultVideo ?: h.poster.id.takeIf { !h.poster.type.startsWith(Cloud.PRE) }; vm.open(if (v != null) Screen.Sources(h.poster.type, h.poster.id, m!!.name, v) else Screen.Details(h.poster.type, h.poster.id, h.poster.name)) }

@Composable
private fun TvHero(vm: Vm, h: HeroPick?, none: Boolean) = Box(Modifier.fillMaxWidth().height(if (none) 60.dp else 316.dp)) {
    if (h != null) {
        Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(.78f).fillMaxHeight()) {
            Art(h.meta?.background ?: h.poster.poster, I.Movie, Modifier.fillMaxSize().melt(.55f to 1f, 1f to 0f, side = true), iconSize = 1.dp, px = 1280)
            if (!LocalBack.current) { Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to ak.bg, .55f to ak.bg.copy(alpha = .3f), 1f to Color.Transparent))); Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.55f to Color.Transparent, 1f to ak.bg))) }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 26.dp).width(430.dp)) {
            Text(h.meta?.name?.ifEmpty { null } ?: h.poster.name, color = ak.text, fontSize = 33.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(h.meta?.let { infoLine(it) } ?: h.poster.info, Modifier.padding(top = 8.dp), color = ak.dim, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            h.meta?.text?.takeIf { it.isNotEmpty() }?.let { Text(it, Modifier.padding(top = 8.dp), color = if (ak.dark) Color(0xFFC5CDDC) else ak.dim, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val first = vm.keep("hero focus") { booleanArrayOf(true) }
                MainBtn(stringResource(R.string.watch), { watch(vm, h) }, (if (first[0]) Modifier.firstFocus() else Modifier).widthIn(min = 128.dp), icon = I.PlayArrow); AddToList(vm, h.poster, Modifier)
                DisposableEffect(Unit) { onDispose { first[0] = false } }
            }
        }
    }
}

/** "Kaldığın yer" kartı: küçük afiş, bölüm, kalan süre. */
@Composable
private fun LeftCard(w: Watched, onClick: () -> Unit, onLong: () -> Unit) {
    val m = Regex("^(.*) • S0*(\\d+) E0*(\\d+)$").find(w.item.title)
    val title = m?.groupValues?.get(1) ?: w.item.title
    val sub = listOfNotNull(m?.let { stringResource(R.string.ep_short, it.groupValues[2].toInt(), it.groupValues[3].toInt()) }, left(w.left)).joinToString(" • ")
    Row(Modifier.width(246.dp).clip(R16).background(ak.card).border(1.dp, ak.line, R16).combinedClickable(onLongClick = onLong, onClick = onClick).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Art(w.item.poster ?: w.item.art, I.Movie, Modifier.size(48.dp, 68.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(9.dp)))
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 6.dp)) {
            Text(title, color = ak.text, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, Modifier.padding(top = 2.dp, bottom = 9.dp), color = ak.dim, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Bar(w.fraction, Modifier.fillMaxWidth())
        }
    }
}

/** Kapakları olan yatay sıra. */
@Composable
fun Posters(vm: Vm, l: List<Poster>, spot: String) {
    val tv = LocalTv.current
    LazyRow(state = vm.keep("sıra|$spot") { LazyListState() }, horizontalArrangement = Arrangement.spacedBy(if (tv) 6.dp else 12.dp), contentPadding = PaddingValues(start = if (tv) 10.dp else 16.dp, end = sideEnd)) {
        items(l) { x -> PosterCard(x.name, x.info, x.poster, x.wide, { vm.lastFocus["poster"] = spot + x.id; vm.open(x) }, if (x.wide) 210.dp else if (tv) 128.dp else 118.dp, if (vm.lastFocus["poster"] == spot + x.id) Modifier.firstFocus() else Modifier) }
    }
}
@Composable
private fun CatalogRow(vm: Vm, a: Addon, c: Catalog, load: suspend (Addon, Catalog) -> List<Poster>) {
    val l by produceState<List<Poster>?>(null, c) { value = load(a, c) }
    val p = l; val name = rowName(vm, c)
    if (p == null) Column(Modifier.height(256.dp)) { SectionTitle(name) }
    else if (p.isNotEmpty()) Column(Modifier.padding(bottom = 10.dp)) {
        SectionTitle(name, stringResource(R.string.all)) { vm.open(Screen.All(c, name)) }
        Posters(vm, p.take(25), c.addon + c.type + c.id)
    }
}
@Composable
private fun ShelfRow(vm: Vm, url: String, s: Shelf) = Column(Modifier.padding(bottom = 14.dp)) {
    SectionTitle(s.title)
    LazyRow(state = vm.keep("sıra|raf" + s.id) { LazyListState() }, horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(start = 16.dp, end = sideEnd)) {
        items(s.folders, key = { it.id }) { f ->
            val here = "raf" + s.id + f.id
            Box((if (vm.lastFocus["poster"] == here) Modifier.firstFocus() else Modifier).height(98.dp).aspectRatio(if (f.wide) 16 / 9f else 1.35f).clip(R12).background(ak.cardHi).border(1.dp, ak.line, R12).tvRing(R12).clickable { vm.lastFocus["poster"] = here; vm.open(Screen.Shelf(url, s.id, f.id)) }) {
                if (f.cover != null) Art(f.cover, I.Movie, Modifier.fillMaxSize(), iconSize = 1.dp)
                if (!f.hideTitle || f.cover == null) {
                    if (f.cover != null) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.35f to Color.Transparent, 1f to Color(0xD905080F))))
                    Text(listOf(if (f.cover == null) f.emoji else "", f.title).filter { it.isNotEmpty() }.joinToString("  "), Modifier.align(Alignment.BottomStart).padding(10.dp), color = if (f.cover != null) Color.White else ak.text, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** CloudStream kaynağının ana sayfasındaki bir istek; bir ya da birkaç sıra döner. */
@Composable
fun CloudRows(vm: Vm, provider: String, r: MainPageRequest, name: (String) -> String = { it }, only: Boolean? = null, onEmpty: () -> Unit = {}, load: suspend (MainPageRequest) -> List<CloudRow> = { cloudRow(vm, provider, it) }) {
    val l by produceState<List<CloudRow>?>(null, provider, r, only) { value = load(r).map { x -> if (only == null) x else CloudRow(x.name, x.items.filter { !it.isLive && (it.kind == null || it.isSeries == only) }) }.filter { it.items.isNotEmpty() }; if (value!!.isEmpty()) onEmpty() }
    val x = l
    if (x == null) Column(Modifier.height(256.dp)) { SectionTitle(name(r.name.ifEmpty { provider })); Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp) } }
    else Column { x.forEach { row ->
        // Tek bölüm dönen satırın devamı sayfa sayfa açılabilir.
        if (x.size == 1) SectionTitle(name(row.name), stringResource(R.string.all)) { vm.open(Screen.CloudAll(provider, r.name, r.data, r.horizontalImages)) } else SectionTitle(row.name)
        Posters(vm, row.items.take(30), provider + r.data + row.name); Spacer(Modifier.height(10.dp))
    } }
}
@Composable
fun CloudPageScreen(vm: Vm, s: Screen.CloudPage) {
    val list by vm.app.cloud.providers.collectAsState(); val p = list.firstOrNull { it.name == s.provider }
    Column(Modifier.fillMaxSize()) { TopBar(s.provider, { vm.back() }); if (p == null) Loading() else CloudBody(vm, p.name, p.rows, null) }
}
@Composable
fun CloudBody(vm: Vm, name: String, rows: List<MainPageRequest>, only: Boolean?, load: suspend (MainPageRequest) -> List<CloudRow> = { cloudRow(vm, name, it) }) {
    var empty by remember(name, only) { mutableIntStateOf(0) }
    if (rows.isEmpty() || empty >= rows.size) Empty(I.Movie, name, stringResource(if (rows.isEmpty()) R.string.only_search else R.string.site_silent)) { LocalTv.current.let { tv -> MainBtn(stringResource(R.string.search), { vm.find(tv) }) } }
    else LazyColumn(state = vm.keep("list|cs|$name|$only") { LazyListState() }, contentPadding = PaddingValues(bottom = 24.dp)) { items(rows, key = { it.name + "|" + it.data }) { r -> CloudRows(vm, name, r, only = only, onEmpty = { empty++ }, load = load) } }
}

/** Ekrandan çıkıp dönünce kaybolmayan afiş listesi. */
class Grid { var list by mutableStateOf<List<Poster>>(emptyList()); var busy by mutableStateOf(false); var done by mutableStateOf(false); val state = LazyGridState() }
@Composable
fun PosterGrid(vm: Vm, g: Grid, spot: String, more: suspend (Int) -> List<Poster>) {
    val scope = rememberCoroutineScope(); val tv = LocalTv.current
    fun next() { if (g.busy || g.done) return; g.busy = true; scope.launch { try { val old = g.list; val r = more(old.size); g.list = (old + r).distinctBy { it.type + it.id }; g.done = g.list.size == old.size } finally { g.busy = false } } }
    LaunchedEffect(g) { if (g.list.isEmpty()) { g.done = false; g.busy = false; next() } }
    if (g.list.isEmpty()) { if (g.busy || !g.done) Loading() else Empty(I.Movie, stringResource(R.string.no_results), stringResource(R.string.empty_catalog)); return }
    val wide = g.list.first().wide
    LazyVerticalGrid(GridCells.Adaptive(if (wide) 170.dp else if (tv) 124.dp else 96.dp), state = g.state, contentPadding = PaddingValues(start = if (tv) 10.dp else 16.dp, end = sideEnd, top = 4.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(if (tv) 6.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(g.list, key = { _, p -> p.type + "|" + p.id }) { i, p ->
            if (i > g.list.size - 12 && !g.done && !g.busy) LaunchedEffect(g.list.size) { next() }
            PosterCard(p.name, p.info, p.poster, p.wide, { vm.lastFocus["poster"] = spot + p.id; vm.open(p) }, null, if (vm.lastFocus["poster"] == spot + p.id) Modifier.firstFocus() else Modifier)
        }
    }
}
@Composable
fun CatalogGrid(vm: Vm, a: Addon, c: Catalog, genre: String?) {
    val k = "grid|" + c.addon + "|" + c.type + "|" + c.id + "|" + genre
    PosterGrid(vm, vm.keep(k) { Grid() }, k) { n -> if (n == 0) vm.row(a, c, genre) else if (!c.skip) emptyList() else withContext(Dispatchers.IO) { runCatching { AddonApi.catalog(a, c, genre = genre, skip = n) }.getOrDefault(emptyList()) } }
}

@Composable
private fun GenrePick(list: List<String>, now: String?, must: Boolean, onPick: (String?) -> Unit) {
    var ask by remember { mutableStateOf(false) }
    Row(Modifier.clip(CircleShape).tvRing(CircleShape).clickable(role = Role.Button) { ask = true }.heightIn(min = 44.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) { Text(now?.let { genre(it) } ?: stringResource(R.string.all_genres), color = ak.blueText, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1); Icon(I.KeyboardArrowDown, null, Modifier.padding(start = 4.dp).size(20.dp), tint = ak.blueText) }
    if (ask) SheetBox({ ask = false }) { if (!must) Pick(stringResource(R.string.all_genres), now == null, { ask = false; onPick(null) }); list.forEach { g -> Pick(genre(g), now == g, { ask = false; onPick(g) }) } }
}

/** Filmler ve Diziler. */
@Composable
fun BrowseFilmsScreen(vm: Vm, series: Boolean) {
    val addons by vm.app.addons.state.collectAsState(); val clouds by vm.app.cloud.providers.collectAsState()
    val cats = remember(addons, series) { addons.flatMap { a -> a.catalogs.filter { (!it.needs || it.byGenre) && if (series) it.type !in listOf("movie", "tv", "channel") else it.type == "movie" }.map { a to it } } }
    BrowseFilmsContent(vm, series, cats, clouds.filter { it.rows.isNotEmpty() && !it.onlyLive }.map { it.name to it.rows }) { a, c, g -> CatalogGrid(vm, a, c, g) }
}
@Composable
fun BrowseFilmsContent(vm: Vm, series: Boolean, cats: List<Pair<Addon, Catalog>>, clouds: List<Pair<String, List<MainPageRequest>>>, grid: @Composable (Addon, Catalog, String?) -> Unit) = Column(Modifier.fillMaxSize()) {
    fun key(c: Catalog) = c.addon + "|" + c.type + "|" + c.id
    var pick by vm.keep("seç|$series") { mutableStateOf("") }
    val cloud = clouds.firstOrNull { "cs|" + it.first == pick }; val cat = if (cloud != null) null else cats.firstOrNull { key(it.second) == pick } ?: cats.firstOrNull()
    val site = cloud ?: if (cat == null) clouds.firstOrNull() else null
    var genre by vm.keep("tür|" + cat?.let { key(it.second) }) { mutableStateOf(cat?.second?.takeIf { it.byGenre }?.genres?.firstOrNull()) }
    TopBar(stringResource(if (series) R.string.series else R.string.movies), null) { if (cat != null && cat.second.genres.isNotEmpty()) GenrePick(cat.second.genres, genre, cat.second.byGenre) { genre = it }; if (!LocalTv.current && hasLive(vm)) Ic(I.Search, stringResource(R.string.search), { vm.find(false) }) }
    if (cat == null && site == null) { Empty(I.Movie, stringResource(R.string.no_catalogs), stringResource(R.string.no_catalogs_sub)) { MainBtn(stringResource(R.string.add_addon), { vm.addAddon = true }) }; return@Column }
    if (cats.size + clouds.size > 1) LazyRow(Modifier.padding(bottom = 10.dp), vm.keep("sıra|seç$series") { LazyListState() }, horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(start = 16.dp, end = sideEnd)) {
        val names = cats.map { chipName(it.second.name) }
        items(cats.indices.toList(), key = { key(cats[it].second) }) { i -> val (a, c) = cats[i]; Chip(if (names.count { it == names[i] } > 1) names[i] + " • " + a.name else names[i], cat?.second == c, { pick = key(c) }) }
        items(clouds, key = { "cs|" + it.first }) { (n, _) -> Chip(n, site?.first == n, { pick = "cs|$n" }) }
    }
    Box(Modifier.weight(1f)) { if (cat != null) key(key(cat.second), genre) { grid(cat.first, cat.second, genre) } else CloudBody(vm, site!!.first, site.second, series) }
}

/** Bir kataloğun tamamı. */
@Composable
fun AllScreen(vm: Vm, s: Screen.All) {
    val addons by vm.app.addons.state.collectAsState(); val a = addons.firstOrNull { it.url == s.catalog.addon }
    var genre by vm.keep("tür|hepsi|" + s.catalog.addon + s.catalog.type + s.catalog.id) { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        TopBar(s.title, { vm.back() }) { if (s.catalog.genres.isNotEmpty()) GenrePick(s.catalog.genres, genre, false) { genre = it } }
        if (a == null) Empty(I.Movie, stringResource(R.string.no_results)) else key(genre) { CatalogGrid(vm, a, s.catalog, genre) }
    }
}
/** Koleksiyondaki karonun içi. */
@Composable
fun ShelfScreen(vm: Vm, s: Screen.Shelf) {
    val addons by vm.app.addons.state.collectAsState(); val extras by vm.app.extras.state.collectAsState()
    val f = extras.firstOrNull { it.url == s.url }?.shelves?.firstOrNull { it.id == s.shelf }?.folders?.firstOrNull { it.id == s.tile }
    val l = remember(f, addons) { f?.open(addons).orEmpty() }
    var at by vm.keep("raf|" + s.shelf + "|" + s.tile) { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        TopBar(f?.title.orEmpty(), { vm.back() })
        val now = l.getOrNull(at) ?: l.firstOrNull()
        if (l.size > 1) LazyRow(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(start = 16.dp, end = sideEnd)) { items(l.indices.toList()) { i -> Chip(l[i].first.title.ifEmpty { typeName(vm, l[i].first.type) }, l[i] === now, { at = i }) } }
        if (now == null) Empty(I.Movie, stringResource(R.string.no_results)) else key(now) { CatalogGrid(vm, now.second.first, now.second.second, now.first.genre) }
    }
}

@Composable
fun MyListScreen(vm: Vm) {
    val l by vm.app.mylist.state.collectAsState()
    var kind by vm.keep("listem tür") { mutableStateOf<Boolean?>(null) }
    val tv = LocalTv.current
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.my_list), null)
        if (l.isEmpty()) { Empty(I.BookmarkBorder, stringResource(R.string.my_list_empty), stringResource(R.string.my_list_empty_sub)); return@Column }
        val both = l.any { it.isSeries } && l.any { !it.isSeries }
        if (both) Row(Modifier.padding(start = 16.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { listOf(null to R.string.all_of, false to R.string.movies, true to R.string.series).forEach { (k, t) -> Chip(stringResource(t), kind == k, { kind = k }) } }
        LazyVerticalGrid(GridCells.Adaptive(if (tv) 124.dp else 96.dp), state = vm.keep("listem") { LazyGridState() }, contentPadding = PaddingValues(start = if (tv) 10.dp else 16.dp, end = sideEnd, top = 4.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(if (tv) 6.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(l.filter { !both || kind == null || it.isSeries == kind }, key = { it.type + "|" + it.id }) { p -> PosterCard(p.name, p.info, p.poster, false, { vm.lastFocus["poster"] = "listem" + p.id; vm.open(p) }, null, if (vm.lastFocus["poster"] == "listem" + p.id) Modifier.firstFocus() else Modifier) }
        }
    }
}

/** Film ve Dizi bölümünde arama: yalnız eklentilerde arar. */
@Composable
fun FindScreen(vm: Vm, page: Boolean = false) {
    val addons by vm.app.addons.state.collectAsState(); val clouds by vm.app.cloud.providers.collectAsState()
    var q by vm.keep("ara") { mutableStateOf("") }
    val hits = vm.keep("ara sonuç") { mutableStateMapOf<String, List<Poster>>() }
    var asked by vm.keep("ara son") { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    LaunchedEffect(q, addons, clouds) {
        val text = q.trim(); val k = foldText(text)
        if (k.length < 2) { hits.clear(); asked = ""; return@LaunchedEffect }
        if (asked == k && hits.isNotEmpty()) return@LaunchedEffect
        delay(550); hits.clear(); asked = k; busy = true
        try { coroutineScope {
            clouds.forEach { p -> launch { val r = vm.app.cloud.search(p, text); if (r.isNotEmpty()) hits["3" + p.name] = r.take(30) } }
            // Aynı film iki eklentiden gelirse bir kez görünür.
            addons.forEach { a -> a.catalogs.filter { it.search }.forEach { c -> launch { val r = withContext(Dispatchers.IO) { runCatching { AddonApi.catalog(a, c, search = text) }.getOrDefault(emptyList()) }; if (r.isNotEmpty()) { val g = if (c.type == "movie") "0" else if (c.type == "tv" || c.type == "channel") "2" else "1"; hits[g] = (hits[g].orEmpty() + r).distinctBy { it.id }.sortedBy { !foldText(it.name).contains(k) } } } } }
        } } finally { busy = false }
    }
    FindContent(vm, q, { q = it }, hits, busy, asked.isNotEmpty(), page)
}
@Composable
fun FindContent(vm: Vm, q: String, onQ: (String) -> Unit, hits: Map<String, List<Poster>>, busy: Boolean, asked: Boolean, page: Boolean = false) = Column(Modifier.fillMaxSize()) {
    TopBar(stringResource(R.string.tab_find), if (page) ({ vm.back() }) else null) { if (busy) CircularProgressIndicator(Modifier.padding(end = 14.dp).size(22.dp), strokeWidth = 2.dp) }
    Box(Modifier.padding(start = 16.dp, end = sideEnd, bottom = 6.dp)) { Field(q, stringResource(R.string.find_hint), onQ, focus = q.isEmpty(), onDone = {}) }
    LazyColumn(Modifier.fillMaxSize().imePadding(), vm.keep("list|ara") { LazyListState() }, contentPadding = PaddingValues(bottom = 24.dp)) {
        items(hits.keys.sorted(), key = { it }) { k -> SectionTitle(when (k) { "0" -> stringResource(R.string.movies); "1" -> stringResource(R.string.series); "2" -> stringResource(R.string.tab_live); else -> k.drop(1) }); if (k == "2") ChannelRow(vm, hits[k].orEmpty()) else Posters(vm, hits[k].orEmpty(), "ara$k"); Spacer(Modifier.height(10.dp)) }
        if (asked && !busy && hits.isEmpty()) item { Text(stringResource(R.string.no_results), Modifier.padding(24.dp), color = ak.dim, fontSize = 16.sp) }
    }
}
