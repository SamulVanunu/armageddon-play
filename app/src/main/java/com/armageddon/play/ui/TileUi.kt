package com.armageddon.play.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.play.R
import com.armageddon.play.data.*

/** Film ana sayfasının sıraları; ayarlardaki düzen bu adlarla saklanır. */
enum class HomeRow(val id: String, val label: Int) {
    LEFT("left", R.string.where_left), CHANNELS("channels", R.string.fav_channels), NEW(Tiles.NEW, R.string.row_new), PLATFORMS(Tiles.PLATFORMS, R.string.row_platforms), GENRES(Tiles.GENRES, R.string.row_genres),
    MINE("mine", R.string.row_mine), LISTS("lists", R.string.row_lists), SITES("sites", R.string.sites);
    companion object {
        /** Sonradan eklenen sıralar, eski düzeni olan kullanıcıda kendi yerinde çıkar. */
        fun order(saved: String): List<HomeRow> { val l = saved.split(',').mapNotNull { s -> entries.firstOrNull { it.id == s } }.distinct().toMutableList(); entries.forEach { e -> if (e !in l) l.add(entries.take(e.ordinal).lastOrNull { it in l }?.let { l.indexOf(it) + 1 } ?: 0, e) }; return l }
    }
}

@Composable
fun autoShelves(addons: List<Addon>, own: List<Shelf>): List<Pair<String, Shelf>> {
    val tr = stringResource(R.string.lang_code) == "tr"
    val names = mapOf(Tiles.NEW to stringResource(R.string.row_new), Tiles.PLATFORMS to stringResource(R.string.row_platforms), Tiles.GENRES to stringResource(R.string.row_genres), "movie" to stringResource(R.string.movies), "series" to stringResource(R.string.series))
    // Kullanıcının eklediği koleksiyonda aynı adlı sıra varsa ikincisi kurulmaz.
    return remember(addons, own, tr) { val had = own.map { foldText(it.title) }; Tiles.shelves(addons, tr, names).filter { foldText(it.title) !in had }.map { Tiles.AUTO to it } }
}

@Composable
fun ShelfRow(vm: Vm, url: String, s: Shelf, load: suspend (Addon, Catalog, String?) -> List<Poster> = { a, c, g -> vm.row(a, c, g) }) = Column(Modifier.padding(bottom = 14.dp)) {
    val tv = LocalTv.current; val h = if (tv) 128.dp else 126.dp
    SectionTitle(s.title)
    LazyRow(state = vm.keep("sıra|raf" + url + s.id) { LazyListState() }, horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(start = 16.dp, end = sideEnd)) {
        items(s.folders, key = { it.id }) { f ->
            val here = "raf" + s.id + f.id
            Box((if (vm.lastFocus["poster"] == here) Modifier.firstFocus() else Modifier).height(h).aspectRatio(if (f.wide) 16 / 9f else 1.35f).clip(R16).background(ak.cardHi).border(1.dp, ak.line, R16).tvRing(R16).clickable { vm.lastFocus["poster"] = here; vm.open(Screen.Shelf(url, s.id, f.id)) }) {
                if (f.cover != null) Art(f.cover, I.Movie, Modifier.fillMaxSize(), iconSize = 1.dp) else Collage(vm, f, load)
                if (!f.hideTitle || f.cover == null) {
                    if (f.cover != null) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.35f to Color.Transparent, 1f to Color(0xD905080F))))
                    Text(f.title, Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 14.dp, bottom = 11.dp), color = Color.White, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Kartın kendi listesindeki afişlerden eğik kapak. Afişler gelene ya da hiç gelmezse düz koyu zemin kalır. */
@Composable
private fun Collage(vm: Vm, f: ShelfTile, load: suspend (Addon, Catalog, String?) -> List<Poster>) {
    val addons by vm.app.addons.state.collectAsState()
    val art by produceState(emptyList<String>(), f.id, addons) {
        val lists = f.open(addons).take(2).map { (p, x) -> load(x.first, x.second, p.genre).mapNotNull { it.poster } }
        // Komşu türlerin kapakları aynı görünmesin diye başlangıç karta göre kayar.
        val l = (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }.distinct().take(24); val at = if (l.size > 15) (f.id.hashCode() and 0x7fffffff) % (l.size - 11) else 0
        value = l.drop(at).take(12)
    }
    // Eski Android'ler döndürülmüş resmi yuvarlak köşeden kesemez; önce ayrı bir katmana çizilir.
    Box(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.background(Brush.linearGradient(listOf(Color(0xFF16233D), Color(0xFF0B101B))))) {
        if (art.size >= 4) Row(Modifier.requiredSize(250.dp, 250.dp).align(Alignment.CenterEnd).offset(x = 26.dp).graphicsLayer { rotationZ = -14f }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(4) { col -> Column(Modifier.weight(1f).offset(y = if (col % 2 == 0) (-22).dp else 10.dp).wrapContentHeight(Alignment.CenterVertically, unbounded = true), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) { r -> Art(art[(col * 3 + r) % art.size], I.Movie, Modifier.fillMaxWidth().aspectRatio(2 / 3f).clip(R8), iconSize = 1.dp, px = 200) }
            } }
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xD905080F), .42f to Color(0x7305080F), .85f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.45f to Color.Transparent, 1f to Color(0xCC05080F))))
    }
}
private val R8 = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)

@Composable
fun HomeLayoutScreen(vm: Vm) {
    val s by vm.prefs.state.collectAsState(); val l = HomeRow.order(s.homeOrder)
    fun move(i: Int, d: Int) { val x = l.toMutableList(); x.add(i + d, x.removeAt(i)); vm.prefs.update { it.copy(homeOrder = x.joinToString(",") { r -> r.id }) } }
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.home_layout), { vm.back() })
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item { Text(stringResource(R.string.home_layout_help), Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 21.sp) }
            items(l, key = { it.id }) { r ->
                val i = l.indexOf(r); val on = r.id !in s.homeOff
                Row(Modifier.animateItem().fillMaxWidth().padding(start = 14.dp, end = sideEnd.coerceAtLeast(14.dp), top = 4.dp, bottom = 4.dp).clip(R16).background(ak.card).border(1.dp, ak.line, R16).padding(start = 18.dp, end = 10.dp).heightIn(min = 62.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(r.label), Modifier.weight(1f), color = if (on) ak.text else ak.dim, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 2)
                    Ic(I.KeyboardArrowUp, stringResource(R.string.move_up), { move(i, -1) }, ak.text, i > 0)
                    Ic(I.KeyboardArrowDown, stringResource(R.string.move_down), { move(i, 1) }, ak.text, i < l.lastIndex)
                    Box(Modifier.padding(start = 6.dp).clip(R12).tvRing(R12).clickable { vm.prefs.update { it.copy(homeOff = if (on) it.homeOff + r.id else it.homeOff - r.id) } }.padding(4.dp)) { Toggle(on) }
                }
            }
            if (s.homeOrder.isNotEmpty() || s.homeOff.isNotEmpty()) item { TextBtn(stringResource(R.string.reset_layout), { vm.prefs.update { it.copy(homeOrder = "", homeOff = emptySet()) } }, modifier = Modifier.padding(start = 12.dp, top = 8.dp)) }
        }
    }
}

/** Aynı türdeki yapımlar; bilgi sayfasında ve film bitince gösterilir. */
suspend fun Vm.similar(m: MetaInfo, type: String, id: String): List<Poster> {
    if (m.live || m.genres.isEmpty()) return emptyList()
    val l = Tiles.alike(app.addons.state.value, type, m.genres)
    return Tiles.blend(l.map { (a, c, g) -> row(a, c, g) }, id, m.name)
}
