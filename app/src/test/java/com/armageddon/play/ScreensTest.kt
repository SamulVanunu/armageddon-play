package com.armageddon.play

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import com.armageddon.play.data.*
import com.armageddon.play.ui.*
import com.armageddon.play.plug.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private val remoteMode = object : androidx.compose.ui.input.InputModeManager { override val inputMode = InputMode.Keyboard; override fun requestInputMode(inputMode: InputMode) = true }
private const val TVQ = "tr-w960dp-h540dp-land-television-xhdpi"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
@Config(sdk = [35], qualifiers = "tr-w393dp-h851dp-xhdpi", application = App::class)
class ScreensTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as App
    private lateinit var vm: Vm
    private fun clip(n: Int, t: String, f: String, min: Int) = Clip(n.toLong(), "content://x/$n", "/$f/$t.mkv", t, f, "/$f", min * 60_000L, min * 14_000_000L, 1000L - n, 1920, 1080)
    private fun track(n: Int, t: String, a: String, al: String) = Track(n.toLong(), "content://a/$n", "/m/$t.mp3", t, a, al, (n / 3).toLong(), 214_000L + n * 9000, n, n.toLong())

    @Before fun setup() {
        vm = Vm(app); vm.canVideo = true; vm.canAudio = true; app.prefs.update { it.copy(guideDone = true) }
        vm.clips = listOf(clip(1, "Köy evi", "Aile", 12), clip(2, "Tekne turu", "Kamera", 4), clip(3, "Kapadokya balonları", "Belgesel", 48), clip(4, "Bölüm 1", "Kıyı Yolu", 42), clip(5, "Bölüm 2", "Kıyı Yolu", 44), clip(6, "Doğum günü", "Kamera", 7))
        vm.tracks = listOf(track(1, "Akşam üstü", "Deniz Aral", "Kıyı"), track(2, "Bir yaz günü", "Deniz Aral", "Kıyı"), track(3, "Gece treni", "Mavi Hat", "Raylar"), track(4, "Işıklar", "Mavi Hat", "Raylar"), track(6, "Sabah", "Ela Tan", "Yol"))
        vm.roots = listOf(Root("Dahili hafıza", "/i", false), Root("USB", "/u", true))
    }
    private fun show(tv: Boolean = false, dark: Boolean = true, bg: Boolean = true, c: @Composable () -> Unit) = rule.setContent {
        val body: @Composable () -> Unit = { CompositionLocalProvider(LocalTv provides tv) { ArmageddonTheme(dark) { Box(Modifier.fillMaxSize().background(if (bg) ak.bg else Color(0xFF24344E))) { c() } } } }
        if (tv) CompositionLocalProvider(LocalInputModeManager provides remoteMode) { body() } else body()
    }
    private fun frame(tv: Boolean, tabs: List<Tab>, tab: Tab, c: @Composable () -> Unit): @Composable () -> Unit = { vm.tab = tab; if (tv) TvFrame(vm, tabs, c) else Column { Box(Modifier.weight(1f)) { c() }; NavBar(tabs, tab) {} } }
    private fun shot(name: String) {
        rule.waitForIdle()
        val views = rule.onAllNodes(isRoot()).fetchSemanticsNodes().map { (it.root as androidx.compose.ui.platform.ViewRootForTest).view }
        val w = views.maxOf { it.width }; val h = views.maxOf { it.height }; val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b)
        rule.runOnUiThread { views.forEachIndexed { i, v -> if (i > 0) c.drawColor(0x99000000.toInt()); c.save(); if (i > 0) c.translate((w - v.width) / 2f, (h - v.height) / 2f); v.draw(c); c.restore() } }
        File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private val some = listOf(Tab.HOME, Tab.VIDEO, Tab.MUSIC); private val all = some + Tab.LIVE; private val films = Tab.entries.filter { it.film && it != Tab.FLIVE }; private val filmsLive = Tab.entries.filter { it.film && it != Tab.FIND }
    private val watched get() = vm.clips!!.drop(2).take(3).mapIndexed { i, c -> Watched(c.item(), c.duration * (i + 2) / 7, c.duration, 0) }
    private val channels = listOf("Ulusal 1", "Belgesel HD", "Spor 2", "Haber 24", "Müzik TV", "Çocuk").mapIndexed { i, n -> Item("l:$i", n, "http://x/$i", live = true, group = if (i < 3) "Ulusal" else "Haber", epg = "k$i") }
    private fun guide() { val n = System.currentTimeMillis(); app.live.guide.value = mapOf("k0" to listOf(Programme("Ana Haber", n - 1_500_000, n + 1_200_000, ""), Programme("Hava Durumu", n + 1_200_000, n + 1_800_000, "")), "k1" to listOf(Programme("Derin Mavi", n - 600_000, n + 2_400_000, ""))) }
    private val lst = LiveList("a", "Benim listem", "http://x", "", 0, 6)
    private fun hidden() { rule.onAllNodesWithText("Canlı TV").assertCountEquals(0); rule.onAllNodesWithText("Keşfet").assertCountEquals(0) }

    @Test fun tabsFollowSources() {
        assertEquals(some, vm.tabs(emptyList())); assertEquals(some + Tab.LIVE, vm.tabs(listOf(lst)))
        // Eklenti yokken ikinci profil açılamaz.
        vm.profile(true); assertFalse(vm.film)
        app.addons.put(addon); vm.profile(true); assertTrue(vm.film); assertEquals(films, vm.tabs(listOf(lst))); assertEquals(Tab.FHOME, vm.tab); assertTrue(app.prefs.value.film)
        vm.tab = Tab.FIND; assertTrue(vm.canGoBack); vm.back(); assertEquals(Tab.FHOME, vm.tab); assertFalse(vm.canGoBack)
        assertTrue(Vm(app).film); vm.profile(false); assertEquals(Tab.HOME, vm.tab)
    }
    @Test fun home() { show(c = frame(false, some, Tab.HOME) { HomeContent(vm, watched, vm.clips, vm.tracks, emptyList(), true) {} }); hidden(); shot("01_ana") }
    @Test fun homeLight() { show(dark = false, c = frame(false, all, Tab.HOME) { HomeContent(vm, watched, vm.clips, vm.tracks, channels, true) {} }); shot("02_ana_acik") }
    @Test @Config(fontScale = 1.4f, qualifiers = "tr-w360dp-h740dp-xhdpi") fun homeBig() { show(c = frame(false, all, Tab.HOME) { HomeContent(vm, emptyList(), emptyList(), emptyList(), emptyList(), false) {} }); shot("03_ana_izinsiz_buyuk") }
    @Test fun videos() { show(c = frame(false, some, Tab.VIDEO) { VideosScreen(vm) {} }); shot("04_videolar") }
    @Test fun music() { show(c = frame(false, some, Tab.MUSIC) { MusicScreen(vm) {} }); shot("05_muzik") }
    @Test fun now() { show { NowContent(vm, vm.tracks!![0].item(), true, 72_000, 214_000) }; shot("06_caliyor") }
    @Test fun live() { guide(); show(c = frame(false, some + Tab.LIVE, Tab.LIVE) { LiveContent(vm, listOf(lst), lst, channels) {} }); shot("07_canli") }
    private val addon = Addon("https://a/manifest.json", JSONObject("""{"id":"x","name":"Açık Filmler","description":"Telifsiz filmler","resources":["catalog"],"types":["movie"],"catalogs":[{"type":"movie","id":"a","name":"Klasikler"},{"type":"series","id":"b","name":"Belgeseller"}]}"""))
    private val posters = listOf("Ay'a Yolculuk" to "1902", "Metropolis" to "1927", "Nosferatu" to "1922", "General" to "1926").map { Poster("movie", it.first, it.first, null, it.second, false) }
    private fun filmMode(m: MetaInfo = meta) { app.addons.put(addon); vm.profile(true); hero = HeroPick(posters[0], m) }
    private var hero: HeroPick? = null
    private val half = listOf(Watched(Item("a:series|x:1:3", "Yayla Evi • S01 E03", "https://v/3", meta = "series|x|x:1:3"), 1_500_000, 2_760_000, 5), Watched(Item("a:movie|k", "Kızıl Rota", "https://v/k", meta = "movie|k|k"), 3_000_000, 5_880_000, 4))
    private val shelf = "https://k/c.json" to Shelf("t", "Türler", false, listOf("Aksiyon" to "💥", "Komedi" to "😂", "Belgesel" to "🌍").map { ShelfTile(it.first, it.first, null, null, it.second, true, false, listOf(Part("x", "movie", "a", it.first, ""))) })
    private fun filmHome() = FilmHomeState()
    private inner class FilmHomeState { val c: @Composable () -> Unit = { FilmHomeContent(vm, hero, half, listOf(shelf), addon.catalogs.map { addon to it }, listOf("İnternet Arşivi" to listOf(com.lagradost.cloudstream3.MainPageRequest("Klasikler", "a", false)))) { _, _ -> posters } } }
    @Test fun filmHomePhone() { filmMode(); show(c = frame(false, films, Tab.FHOME, filmHome().c)); shot("08_film_ana"); rule.onNodeWithText("S1 B3 • 21 dk kaldı").assertExists(); rule.onNodeWithText("Listeme ekle").performClick(); rule.onNodeWithText("Listemde").assertExists(); assertEquals(1, app.mylist.state.value.size) }
    @Test fun filmHomeLight() { filmMode(); show(dark = false, c = frame(false, films, Tab.FHOME, filmHome().c)); shot("08_film_ana_acik") }
    @Test fun filmHomeFirst() { filmMode(); hero = null; show(c = frame(false, films, Tab.FHOME, filmHome().c)); shot("08_film_ana_yukleniyor") }
    @Test @Config(fontScale = 1.4f, qualifiers = "tr-w360dp-h740dp-xhdpi") fun filmHomeBig() { filmMode(); show(c = frame(false, films, Tab.FHOME, filmHome().c)); shot("08_film_ana_buyuk") }
    @Test @Config(qualifiers = TVQ) fun filmHomeTv() { filmMode(); show(true, c = frame(true, films, Tab.FHOME, filmHome().c)); rule.mainClock.advanceTimeBy(1500); shot("47_tv_film_ana"); rule.onNodeWithText("Ben").assertExists() }
    @Test fun switchFromHome() {
        app.prefs.update { it.copy(chosen = true) }; vm.cold = false; app.addons.put(addon); show { Root(vm) {} }; shot("01_ana_iki_bolum"); rule.onNodeWithContentDescription("Bölüm değiştir: Kitaplığım").performClick(); shot("01_bolum"); rule.onNodeWithText("Film ve Dizi").performClick(); rule.waitForIdle(); assertTrue(vm.film); assertFalse(vm.sections); rule.onNodeWithText("Listem").performClick(); rule.onNodeWithText("Listen boş").assertExists(); shot("08_listem_bos")
        rule.runOnUiThread { app.addons.remove(addon) }; rule.waitForIdle(); assertFalse(vm.film); rule.onAllNodesWithContentDescription("Bölüm değiştir: Kitaplığım").assertCountEquals(0)
    }
    private val genres = listOf("Action", "Drama")
    private val big = Addon("https://b/manifest.json", JSONObject("""{"id":"b","name":"Katalog","resources":["catalog"],"types":["movie","series"],"catalogs":[{"type":"movie","id":"p","name":"Popüler Filmler","extra":[{"name":"genre","options":["Action","Drama"]}]},{"type":"movie","id":"s","name":"Son eklenenler"},{"type":"movie","id":"y","name":"Yeşilçam Filmleri"},{"type":"series","id":"d","name":"Popüler Diziler"},{"type":"movie","id":"ara","name":"Ara","extra":[{"name":"search","isRequired":true}]}]}"""))
    @Test fun films() { filmMode(); show(c = frame(false, films, Tab.FILMS) { BrowseFilmsContent(vm, false, big.catalogs.filter { it.type == "movie" && !it.needs }.map { big to it }, listOf("Site" to listOf(com.lagradost.cloudstream3.MainPageRequest("K", "a", false)))) { _, _, g -> PosterGrid(vm, remember { Grid() }, "d$g") { n -> if (n > 0) emptyList() else (0..11).map { Poster("movie", "$it", posters[it % 4].name, null, "202$it • 7.6", false) } } } }); shot("08_filmler"); rule.onNodeWithText("Yeşilçam").assertExists(); rule.onNodeWithText("Tüm türler").performClick(); rule.onNodeWithText("Dram").assertExists(); shot("08_filmler_tur") }
    @Test fun myList() { filmMode(); posters.forEach { app.mylist.toggle(it) }; app.mylist.toggle(Poster("series", "s", "Kıyı Yolu", null, "2024", false)); show(c = frame(false, films, Tab.MYLIST) { MyListScreen(vm) }); shot("08_listem"); assertEquals(5, MyList(app).state.value.size) }
    @Test fun find() { filmMode(); show(c = frame(false, films, Tab.FIND) { FindContent(vm, "ay", {}, mapOf("0" to posters, "1" to posters.take(2), "3İnternet Arşivi" to posters), false, true) }); shot("08_ara") }
    private val dizi = MetaInfo("series", "x", "Yayla Evi", null, null, "Şehirden yaylaya dönen üç kardeş, dedelerinden kalan evi onarırken ailenin sakladığı sırla karşılaşır.", listOf("2025", "48 min", "IMDb 8.3"), listOf("Drama"), emptyList(), (1..2).flatMap { s -> listOf("Dönüş", "Kilitli oda", "Sis", "Episode 4").mapIndexed { i, t -> Episode("x:$s:${i + 1}", t, s, i + 1, null, "", "2025-0$s-0${i + 1}") } }, null)
    private fun diziWatch() { app.watch.save(Item("a:series|x:1:2", "x", "https://v"), 990_000, 1_000_000, 10); app.watch.save(half[0].item, half[0].position, half[0].duration, 20) }
    @Test fun series() { diziWatch(); show { DetailsContent(vm, dizi, Screen.Details("series", "x", "Yayla Evi")) }; shot("09_dizi"); rule.onNodeWithText("Devam et: S1 B3").assertExists(); rule.onNodeWithText("3. Sis").performClick(); assertEquals(Screen.Sources("series", "x", "Yayla Evi", "x:1:3"), vm.screen) }
    @Test fun seriesNext() { app.watch.save(Item("a:series|x:1:4", "x", "https://v"), 990_000, 1_000_000, 10); show { DetailsContent(vm, dizi, Screen.Details("series", "x", "Yayla Evi")) }; rule.onNodeWithText("İzle: S2 B1").assertExists() }
    @Test @Config(qualifiers = TVQ) fun seriesTv() { diziWatch(); show(true, c = { vm.open(Screen.Details("series", "x", "Yayla Evi")); TvFrame(vm, films) { DetailsContent(vm, dizi, Screen.Details("series", "x", "Yayla Evi")) } }); rule.mainClock.advanceTimeBy(1500); shot("48_tv_dizi") }
    private val meta = MetaInfo("movie", "tt1", "Ay'a Yolculuk", null, null, "Bir grup gökbilimci, dev bir topla Ay'a gönderilir ve orada beklenmedik sakinlerle karşılaşır.", listOf("1902", "14 dk", "IMDb 8.1"), listOf("Bilim kurgu", "Macera"), listOf("Georges Méliès"), emptyList(), null)
    @Test fun details() { show { DetailsContent(vm, meta, Screen.Details("movie", "tt1", "Ay'a Yolculuk")) }; shot("09_ayrinti"); rule.onNodeWithText("İzle").performClick(); assertEquals(Screen.Sources("movie", "tt1", "Ay'a Yolculuk", "tt1"), vm.screen) }
    private fun st(n: String, t: String, a: String, u: String, ext: Boolean = false) = Stream(a, n, t, u, null, null, emptyList(), ext)
    private val found = Streams(listOf(st("Sunucu 5", "720p İngilizce", "C eklentisi", "https://5"), st("Sunucu 2", "1080p Türkçe Dublaj 3.2 GB", "A eklentisi", "https://2"), st("Sunucu 1", "2160p HDR10 Türkçe Dublaj 14 GB", "A eklentisi", "https://1"), st("Site", "Sitede aç", "D", "https://s", true), st("Sunucu 3", "4K Türkçe altyazılı 11 GB", "B eklentisi", "https://3")), 2)
    @Test fun sources() { app.extras.put(Extra.parse("https://b/r.json", """{"name":"R","filters":[{"name":"Remux","pattern":"(?i:\\bgb\\b)","tagColor":"#FF8800"},{"name":"Bozuk","pattern":"("},{"name":"4K","pattern":"2160p"}]}""")!!); show { SourcesContent(vm, meta, Screen.Sources("movie", "tt1", "x", "tt1")) { add -> add(found) } }; rule.waitUntil(5000) { rule.onAllNodesWithText("Sunucu 1").fetchSemanticsNodes().isNotEmpty() }; shot("09_kaynaklar"); rule.onNodeWithText("5 kaynak bulundu, en iyisi üstte").assertExists(); rule.onNodeWithText("1080p", useUnmergedTree = false) ; rule.onAllNodesWithText("4K")[0].performClick(); rule.waitForIdle(); rule.onAllNodesWithText("Sunucu 2").assertCountEquals(0) }
    @Test @Config(qualifiers = TVQ) fun sourcesTv() { show(true, c = { vm.open(Screen.Sources("movie", "tt1", "x", "tt1")); TvFrame(vm, films) { SourcesContent(vm, meta, Screen.Sources("movie", "tt1", "x", "tt1")) { add -> add(found) } } }); rule.waitUntil(5000) { rule.mainClock.advanceTimeBy(100); rule.onAllNodesWithText("Sunucu 1").fetchSemanticsNodes().isNotEmpty() }; rule.mainClock.advanceTimeBy(1500); shot("49_tv_kaynaklar") }
    @Test fun send() { show { SendContent(vm, Screen.Send(vm.clips!![0].item()), listOf(TvDevice("X96 Max", "192.168.1.34", 48218, "q")), null, false, null, {}, {}) { _, _ -> } }; shot("11_tvde_oynat") }
    @Test fun remote() { show { RemoteContent(vm, vm.clips!![2].item(), "X96 Max", TvState(true, 900_000, 2_880_000)) }; shot("12_kumanda") }
    @Test fun settings() { show { SettingsScreen(vm) }; shot("13_ayarlar") }
    @Test fun subs() { show { SubStyleScreen(vm) }; shot("14_altyazi") }
    @Test fun eq() { app.prefs.update { it.copy(eqOn = true, eqPreset = 1, eq = listOf(7f, 6f, 5f, 3f, 1f, 0f, 0f, 0f, 0f, 0f)) }; show { EqualizerScreen(vm) }; shot("15_ekolayzer") }
    @Test fun computers() { show { ComputersScreen(vm) }; shot("16_bilgisayar") }
    @Test fun browse() { show { BrowseContent(vm, Screen.Browse(null, "/i", "Filmler"), listOf(Entry("Belgesel", "/i/b", true, 0, 0), Entry("Deniz 1080p.mkv", "/i/d.mkv", false, 2_400_000_000, 0), Entry("Tema.mp3", "/i/t.mp3", false, 4_100_000, 0)), null) {} }; shot("17_klasor") }

    private fun engine(i: Item, live: Boolean) {
        val e = app.engine; fun set(n: String, v: Any?, t: Class<*>) = e.javaClass.getDeclaredMethod(n, t).apply { isAccessible = true }.invoke(e, v)
        set("setItem", i, Item::class.java); set("setQueue", if (live) channels else vm.clips!!.map { it.item() }, List::class.java); set("setPlaying", true, java.lang.Boolean.TYPE); set("setStarted", true, java.lang.Boolean.TYPE)
        set("setPosition", 754_000L, java.lang.Long.TYPE); set("setDuration", if (live) 0L else 2_880_000L, java.lang.Long.TYPE); set("setTextId", 1, Integer.TYPE)
        set("setTexts", listOf(com.armageddon.play.play.Trk(1, "Türkçe"), com.armageddon.play.play.Trk(2, "English")), List::class.java); set("setAudio", listOf(com.armageddon.play.play.Trk(1, "Türkçe"), com.armageddon.play.play.Trk(2, "English")), List::class.java)
    }
    @Test @Config(qualifiers = "tr-w851dp-h393dp-land-xhdpi") fun player() { engine(vm.clips!![2].item(), false); show(bg = false) { PlayerControls(vm, app.engine, null, {}) }; shot("20_oynatici") }
    @Test @Config(qualifiers = "tr-w851dp-h393dp-land-xhdpi") fun playerSubs() { engine(vm.clips!![2].item(), false); show(bg = false) { PlayerControls(vm, app.engine, null, {}, startPanel = Panel.SUBS) }; shot("21_oynatici_altyazi") }
    @Test @Config(qualifiers = "tr-w851dp-h393dp-land-xhdpi") fun playerLive() { guide(); engine(channels[0], true); show(bg = false) { PlayerControls(vm, app.engine, null, {}) }; shot("22_oynatici_canli") }

    private fun guidePage(n: Int, name: String, tv: Boolean = false, before: () -> Unit = {}) { before(); show(tv) { GuideContent(vm, n, {}, true, n == 0, {}, {}, {}, {}) }; shot(name) }
    @Test fun guide0() = guidePage(0, "30_anlatici_1")
    @Test fun guide1() = guidePage(1, "31_kurulum_dil")
    @Test fun guide3() = guidePage(3, "31_kurulum_amac")
    @Test fun guide5() = guidePage(5, "32_kurulum_kaynak")
    @Test fun guide7() = guidePage(7, "33_kurulum_kilit")
    @Test @Config(qualifiers = TVQ) fun tvGuideSource() = guidePage(5, "44_tv_kurulum_kaynak", true)
    @Test fun guideFlow() {
        app.prefs.update { it.copy(guideDone = false) }; vm = Vm(app).also { it.canVideo = true; it.canAudio = true }
        show { Root(vm) {} }; rule.onNodeWithText("Hoş geldin").assertExists(); fun go(t: String) { rule.onNodeWithText(t).performScrollTo().performClick(); rule.waitForIdle() }
        rule.onNodeWithText("Başla").performClick(); rule.onNodeWithText("Hangi dil?").assertExists(); rule.onNodeWithText("Devam").performClick(); rule.onNodeWithText("Nerede kullanıyorsun?").assertExists(); rule.onNodeWithText("Devam").performClick()
        rule.onNodeWithText("Kendi videolarım ve müziğim").performClick(); rule.onNodeWithText("Devam").performClick(); rule.onNodeWithText("Devam").performClick()
        // Yalnız kendi videolarını izleyecek olana eklenti sorulmaz.
        rule.onNodeWithText("Kanal listen var mı?").assertExists(); rule.onNodeWithText("Yok, geç").performClick(); rule.onNodeWithText("Profilin").assertExists(); rule.onNodeWithText("Devam").performClick()
        rule.onNodeWithText("Devam").performClick(); rule.onNodeWithText("Devam").performClick(); rule.onNodeWithText("Kullanmaya başla").performClick()
        rule.waitForIdle(); assertTrue(app.prefs.value.guideDone); assertEquals(Purpose.OWN, app.prefs.value.purpose); assertEquals(Screen.Main, vm.screen); hidden()
        rule.runOnUiThread { app.live.add("Benim", "", "#EXTM3U\n#EXTINF:-1,A\nhttp://a/1".toByteArray()) }; rule.waitForIdle(); rule.onAllNodesWithText("Canlı TV").assertCountEquals(1)
        rule.runOnUiThread { app.live.turn(app.live.all.value[0], false) }; rule.waitForIdle(); hidden(); assertEquals(1, app.live.all.value.size)
    }

    // 1.3.0
    private fun png(c: Int): ByteArray = java.io.ByteArrayOutputStream().also { o -> Bitmap.createBitmap(640, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(c); android.graphics.Canvas(this).drawCircle(200f, 200f, 120f, android.graphics.Paint().apply { color = 0xFFFFC857.toInt() }) }.compress(Bitmap.CompressFormat.PNG, 100, o) }.toByteArray()
    private fun family() { app.people.put(Person("", "Samul", "tilki")); app.people.put(Person("e1", "Elif", "baykus", back = app.pics.back(png(0xFF2B6CB0.toInt())))); app.people.put(Person("b1", "Babam", app.pics.face(png(0xFF2F855A.toInt()), Crop(1.4f, .3f, .5f)).first)); app.setPin("b1", "4321"); app.gate.shutAll() }
    @Test fun who() { family(); show { WhoScreen(vm) }; shot("50_kim"); rule.onNodeWithText("Profil ekle").assertExists(); rule.onNodeWithText("Düzenle").performClick(); rule.waitForIdle(); shot("50_kim_duzenle"); rule.mainClock.autoAdvance = false; rule.onNodeWithContentDescription("Babam profilini düzenle").performClick(); rule.mainClock.advanceTimeBy(400); assertNull("şifre sorulmadan düzenlenmez", vm.draft) }
    @Test @Config(qualifiers = TVQ) fun whoTv() { family(); show(true) { WhoScreen(vm) }; rule.mainClock.advanceTimeBy(1500); shot("51_tv_kim") }
    @Test @Config(qualifiers = TVQ) fun whoTvFull() { family(); listOf("c1" to "Can", "d1" to "Deniz", "f1" to "Fatma Teyze").forEachIndexed { i, p -> app.people.put(Person(p.first, p.second, FACES[i + 4])) }; show(true) { WhoScreen(vm) }; rule.mainClock.advanceTimeBy(1500); shot("51_tv_kim_dolu"); rule.onAllNodesWithText("Profil ekle").assertCountEquals(0) }
    @Test fun personNew() {
        app.prefs.update { it.copy(chosen = true) }; vm.cold = false; app.mylist.toggle(posters[0]); show { Root(vm) {} }; rule.onNodeWithContentDescription("Profil değiştir: Ben").performClick(); rule.waitForIdle(); rule.onNodeWithText("Profil ekle").performClick(); rule.waitForIdle(); shot("50_profil_ekle")
        assertEquals("baykus", vm.draft!!.icon); rule.onNodeWithText("Kaydet").assertIsNotEnabled(); rule.onNodeWithText("Ad").performTextInput("Elif"); rule.onNodeWithContentDescription("Roket").performClick(); rule.onNodeWithText("Kaydet").performClick(); rule.waitForIdle()
        assertEquals(Screen.Who, vm.screen); val p = app.people.state.value[1]; assertEquals("Elif", p.name); assertEquals("roket", p.icon); rule.onNodeWithText("Elif").performClick(); rule.waitForIdle(); assertEquals(p.id, app.me.id); assertTrue(app.mylist.state.value.isEmpty()); assertEquals(Screen.Main, vm.screen); rule.onNodeWithContentDescription("Profil değiştir: Elif").assertExists()
        rule.runOnUiThread { vm.editPerson(p) }; rule.waitForIdle(); rule.onNodeWithText("Ortak eklentileri kullan").performScrollTo(); shot("50_profil_duzenle"); rule.runOnUiThread { vm.removePerson(p.id) }; rule.waitForIdle(); assertEquals("", app.me.id); assertEquals(1, app.mylist.state.value.size); assertEquals(Screen.Who, vm.screen)
    }
    @Test @Config(qualifiers = TVQ) fun heldOk() {
        var n = 0; var where by mutableStateOf(1); show(true) { Box(Modifier.freshOk { where }) { MainBtn("Dene", { n++ }, Modifier.firstFocus()) } }; rule.mainClock.advanceTimeBy(1500); val b = rule.onNodeWithText("Dene")
        b.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionCenter) }; rule.waitForIdle(); assertEquals(1, n)
        b.performKeyInput { keyDown(androidx.compose.ui.input.key.Key.DirectionCenter) }; rule.runOnUiThread { where = 2 }; b.performKeyInput { keyUp(androidx.compose.ui.input.key.Key.DirectionCenter) }; rule.waitForIdle(); assertEquals("başka yerde basılıp burada bırakılan", 1, n)
    }
    @Test @Config(qualifiers = TVQ) fun personTv() { family(); vm.editPerson(app.people.get("e1")); show(true) { PersonScreen(vm) }; rule.mainClock.advanceTimeBy(1500); shot("51_tv_profil") }
    @Test fun personLock() {
        family(); app.prefs.update { it.copy(chosen = true) }; vm.cold = false; app.addons.put(addon); show { Root(vm) {} }; rule.runOnUiThread { vm.be("b1") }; rule.waitForIdle(); rule.onNodeWithText("Babam").assertExists(); rule.onNodeWithText("Başka profil").assertExists(); shot("52_profil_kilidi")
        rule.runOnUiThread { vm.open(Screen.Settings) }; rule.waitForIdle(); rule.onNodeWithText("Başka profil").assertExists(); rule.runOnUiThread { vm.home() }; rule.waitForIdle()
        "4321".forEach { rule.onNodeWithText(it.toString()).performClick() }; rule.waitUntil(5000) { !app.gate.shut("b1") }; rule.waitForIdle(); rule.onAllNodesWithText("Başka profil").assertCountEquals(0)
        rule.runOnUiThread { vm.be("e1") }; rule.waitForIdle(); assertTrue(app.gate.shut("b1")); shot("52_arka_plan")
    }
    private val kanal = Addon("https://k/manifest.json", JSONObject("""{"id":"k","name":"A eklentisi","resources":["catalog","stream"],"types":["tv"],"catalogs":[{"type":"tv","id":"tr","name":"Türk Kanalları","extra":[{"name":"genre","options":["News","Sport","Documentary"]}]},{"type":"tv","id":"ara","name":"Ara","extra":[{"name":"search","isRequired":true}]}]}"""))
    private val kanallar = listOf("Ulusal 1", "Mavi TV", "Haber 24", "Belgesel", "Spor 2", "Çizgi", "Müzik", "Yayla TV", "Ekonomi HD").map { Poster("tv", it, it, null, "", false) }
    private val src get() = listOf(LiveSource("a", "Türk Kanalları", "A eklentisi", listOf("News", "Sport")) { _, n -> if (n > 0) emptyList() else kanallar }, LiveSource("b", "Radyo ve müzik", "B eklentisi", emptyList()) { _, n -> if (n > 0) emptyList() else kanallar.take(4).map { it.copy(id = "r" + it.id) } })
    @Test fun filmLive() {
        filmMode(); app.addons.put(kanal); assertTrue(vm.hasLive()); assertEquals(filmsLive, vm.tabs(emptyList(), true, true)); assertEquals(Tab.entries.filter { it.film }, vm.tabs(emptyList(), true, true, true)); kanallar.slice(listOf(1, 4, 2)).forEach { app.channels.toggle(it) }
        show(c = frame(false, filmsLive, Tab.FLIVE) { val f by app.channels.state.collectAsState(); FilmLiveContent(vm, src, f) }); rule.waitForIdle(); shot("70_canli"); rule.onNodeWithText("Haber").performClick(); rule.waitForIdle(); rule.onAllNodesWithText("Favoriler").assertCountEquals(0); rule.onNodeWithText("Ulusal 1").performTouchInput { longClick() }; rule.waitForIdle(); shot("70_canli_menu"); rule.onNodeWithText("Favorilere ekle").performClick(); assertEquals(4, app.channels.state.value.size); assertTrue(app.mylist.state.value.isEmpty())
    }
    @Test @Config(qualifiers = TVQ) fun filmLiveTv() { filmMode(); app.addons.put(kanal); kanallar.take(2).forEach { app.channels.toggle(it) }; show(true, c = frame(true, Tab.entries.filter { it.film }, Tab.FLIVE) { FilmLiveContent(vm, src, app.channels.state.value) }); rule.mainClock.advanceTimeBy(1500); shot("71_tv_canli_eklenti") }
    @Test @Config(qualifiers = "tr-w851dp-h393dp-land-xhdpi") fun zapping() { engine(Item("a:tv|Mavi TV", "Mavi TV", "https://m", live = true, meta = "tv|Mavi TV|Mavi TV", group = "A eklentisi"), true); app.engine.javaClass.getDeclaredMethod("setQueue", List::class.java).apply { isAccessible = true }.invoke(app.engine, listOf(app.engine.item!!)); vm.zap = Zap(kanallar, 1); vm.opening = kanallar[2]; show(bg = false) { PlayerControls(vm, app.engine, null, {}, startPanel = Panel.LIST) }; shot("72_kanal_listesi"); rule.onNodeWithText("Haber 24 açılıyor…").assertExists(); rule.onNodeWithText("Belgesel").assertExists() }
    @Test fun lockFlow() {
        app.prefs.update { it.copy(chosen = true) }; vm.cold = false; app.addons.put(addon); app.locks.set(true, "2468"); app.locks.shutAll()
        show { Root(vm) {} }; rule.runOnUiThread { vm.profile(true) }; rule.waitForIdle(); rule.onNodeWithText("Film ve Dizi kilitli").assertExists(); shot("52_kilit")
        rule.runOnUiThread { vm.home(); vm.open(Screen.Addons) }; rule.waitForIdle(); rule.onNodeWithText("Film ve Dizi kilitli").assertExists(); rule.runOnUiThread { vm.home() }; rule.waitForIdle()
        fun type(p: String) { p.forEach { rule.onNodeWithText(it.toString()).performClick() }; rule.waitForIdle(); Thread.sleep(600); rule.waitForIdle() }
        type("1111"); rule.onNodeWithText("Şifre yanlış").assertExists(); type("2468"); rule.waitUntil(5000) { !app.locks.shut(true) }; rule.waitForIdle(); rule.onAllNodesWithText("Film ve Dizi kilitli").assertCountEquals(0)
        rule.runOnUiThread { app.locks.shutAll() }; rule.waitForIdle(); rule.onNodeWithText("Kitaplığım bölümüne geç").performClick(); rule.waitForIdle(); assertFalse(vm.film)
    }
    @Test @Config(qualifiers = TVQ) fun lockTv() { app.locks.set(false, "1234"); app.locks.shutAll(); show(true) { LockScreen(vm, false) }; rule.mainClock.advanceTimeBy(1500); shot("53_tv_kilit") }
    @Test fun pinSet() { vm.open(Screen.PinSet(false)); show { PinSetScreen(vm, false) }; fun type(p: String) { p.forEach { rule.onNodeWithText(it.toString()).performClick() }; rule.waitForIdle() }; type("1234"); rule.onNodeWithText("Bir kez daha yaz").assertExists(); type("1235"); rule.onNodeWithText("İkisi aynı değil, baştan yaz.").assertExists(); type("1234"); type("1234"); rule.waitUntil(5000) { app.locks.has(false) } }
    @Test fun filmNew() { show { FilmNewSheet(vm) }; shot("54_film_acildi") }
    private val rel = Release("1.3.1", "https://x/a.apk", 58_000_000, "", "<!-- tr -->\n### Eklenenler\n- Kanal arama\n- **Yeni** tema\n### Değişenler\n- Daha hızlı açılış\n### Düzeltilenler\n- Ses kayması\n<!-- en -->\n### Added\n- Channel search")
    @Test fun update() { show { UpdatesContent(vm, rel, 42, false, {}, {}, {}) }; shot("55_guncelleme"); rule.onNodeWithText("Kanal arama").assertExists(); rule.onAllNodesWithText("Channel search").assertCountEquals(0) }
    @Test @Config(qualifiers = TVQ) fun updateTv() { show(true) { UpdatesContent(vm, rel, -1, false, {}, {}, {}) }; rule.mainClock.advanceTimeBy(1500); shot("56_tv_guncelleme") }
    @Test fun news() { show { NewsScreen(vm) }; shot("57_yenilikler"); rule.onNodeWithText("Bu sürüm").assertExists() }
    @Test fun web() { show { WebContent(vm, "http://192.168.1.34:48300", "482916", null) }; shot("58_tarayici") }
    @Test @Config(qualifiers = TVQ) fun webTv() { show(true) { WebContent(vm, "http://192.168.1.34:48300", "482916", "192.168.1.20") }; shot("59_tv_tarayici") }
    @Test fun sync() { show { SyncScreen(vm) }; shot("60_senkron") }
    @Test fun account() { show { SubAccountScreen(vm) }; shot("61_altyazi_hesabi") }
    @Test fun addonPulse() {
        app.addons.put(addon); app.repos.put(cs); app.addons.put(Addon("https://z/manifest.json", JSONObject("""{"id":"z","name":"Kapalı eklenti","resources":["stream"],"types":["movie"]}"""))); app.addons.turn(app.addons.all.value[1], false); assertEquals(1, app.addons.state.value.size); assertEquals(2, app.addons.all.value.size)
        app.health.state.value = mapOf(addon.url to Check(Pulse.OK, System.currentTimeMillis()), cs.url to Check(Pulse.DOWN, System.currentTimeMillis() - 300_000))
        show { AddonsScreen(vm) }; shot("62_kaynak_durumu"); rule.onAllNodesWithContentDescription("Daha fazla")[1].performClick(); rule.waitForIdle(); shot("63_kaynak_menusu")
    }
    private fun playing(pos: Long) { engine(Item("a:series|x:1:3", "Yayla Evi • S01 E03", "https://v/3", "Sis", meta = "series|x|x:1:3"), false); val e = app.engine; e.javaClass.getDeclaredMethod("setPosition", java.lang.Long.TYPE).apply { isAccessible = true }.invoke(e, pos); vm.now = Now("series", "x", "x:1:3", dizi, Found().also { it.streams = found.list }) }
    @Test @Config(qualifiers = "tr-w851dp-h393dp-land-xhdpi") fun nextCard() { playing(2_880_000L - 21_000); assertEquals(21_000L, nextIn(vm, app.engine)); show(bg = false) { PlayerControls(vm, app.engine, null, {}, start = false) }; shot("64_sonraki_bolum"); rule.onNodeWithText("Vazgeç").performClick(); assertEquals(-1L, nextIn(vm, app.engine)) }
    @Test @Config(qualifiers = TVQ) fun nextCardTv() { playing(2_880_000L - 21_000); show(true, bg = false) { PlayerControls(vm, app.engine, null, {}, start = false) }; rule.mainClock.advanceTimeBy(6500); shot("65_tv_sonraki") }
    @Test @Config(qualifiers = "tr-w851dp-h393dp-land-xhdpi") fun skipIntro() { app.series.set("series|x") { it.copy(from = 10_000, to = 90_000) }; playing(20_000); assertEquals(90_000L, introEnd(vm, app.engine)); show(bg = false) { PlayerControls(vm, app.engine, null, {}) }; shot("66_giris_atla") }
    @Test @Config(qualifiers = "tr-w851dp-h393dp-land-xhdpi") fun sourcePanel() { playing(20_000); show(bg = false) { PlayerControls(vm, app.engine, null, {}, startPanel = Panel.SOURCES) }; shot("67_kaynak_degistir") }
    @Test @Config(qualifiers = "tr-w851dp-h393dp-land-xhdpi") fun morePanel() { playing(20_000); show(bg = false) { PlayerControls(vm, app.engine, null, {}, startPanel = Panel.MORE) }; shot("68_diger") }

    @Test @Config(qualifiers = TVQ) fun tvHome() { show(true, c = frame(true, all, Tab.HOME) { HomeContent(vm, watched, vm.clips, vm.tracks, channels, true) {} }); rule.mainClock.advanceTimeBy(1500); shot("40_tv_ana") }
    @Test @Config(qualifiers = TVQ) fun tvLive() { guide(); show(true, c = frame(true, all, Tab.LIVE) { LiveContent(vm, listOf(lst), lst, channels) {} }); rule.mainClock.advanceTimeBy(1500); shot("41_tv_canli") }
    @Test @Config(qualifiers = TVQ) fun tvPlayer() { engine(vm.clips!![2].item(), false); show(true, bg = false) { PlayerControls(vm, app.engine, null, {}) }; rule.mainClock.advanceTimeBy(600); shot("42_tv_oynatici") }
    @Test @Config(qualifiers = TVQ) fun tvReceive() { vm.open(Screen.Receive); show(true, c = frame(true, some, Tab.HOME) { ReceiveContent(vm, "482916", "192.168.1.34", null, 1, {}) {} }); rule.mainClock.advanceTimeBy(1500); shot("43_tv_telefondan") }
    @Test @Config(qualifiers = TVQ) fun tvGuide() = guidePage(3, "44_tv_anlatici", true)
    @Test @Config(qualifiers = TVQ) fun tvMusic() { show(true) { NowContent(vm, vm.tracks!![0].item(), true, 72_000, 214_000) }; shot("45_tv_muzik") }
    @Test @Config(qualifiers = TVQ) fun tvVideos() { show(true, c = frame(true, some, Tab.VIDEO) { VideosScreen(vm) {} }); rule.mainClock.advanceTimeBy(1500); shot("46_tv_videolar") }

    // Depolar
    private val cs = Repo(Kind.CLOUDSTREAM, "https://h/repo.json", "Açık içerik deposu", "Telifsiz arşivler", listOf(Plug("a", "İnternet Arşivi", "Telifi bitmiş filmler", "https://h/a.cs3", "3", null, "en", listOf("Movie"), on = true, have = "3"), Plug("b", "Belgesel Kanalı", "Açık lisanslı belgeseller", "https://h/b.cs3", "1", null, "tr", listOf("Documentary")), Plug("c", "Eski site", "", "https://h/c.cs3", "1", null, "de", listOf("TvSeries"), down = true)), 2, System.currentTimeMillis())
    @Test fun repo() { app.repos.put(cs); show { RepoScreen(vm, Screen.RepoPage(cs.url)) }; shot("40_depo"); rule.onNodeWithText("Kur").assertExists(); rule.onAllNodesWithText("Hepsini kur (1)").assertCountEquals(0) }
    @Test @Config(qualifiers = TVQ) fun repoTv() { app.repos.put(cs); show(true) { RepoScreen(vm, Screen.RepoPage(cs.url)) }; shot("41_depo_tv") }
    @Test fun addonsList() { app.repos.put(cs); app.repos.put(cs.copy(kind = Kind.NUVIO, url = "https://h/m.json", name = "Betikler")); app.addons.put(addon); app.extras.put(Extra.parse("https://k.ornek.com/c.json", """[{"id":"1","title":"Türler","folders":[{"id":"a","title":"A","sources":[{"provider":"addon","addonId":"x","type":"movie","catalogId":"a"}]}]}]""")!!); show { AddonsScreen(vm) }; shot("42_eklentiler") }
    @Test fun cloudPage() { show { androidx.compose.foundation.layout.Column { TopBar("İnternet Arşivi", {}); CloudBody(vm, "İnternet Arşivi", listOf(com.lagradost.cloudstream3.MainPageRequest("Klasikler", "a", false), com.lagradost.cloudstream3.MainPageRequest("Belgeseller", "b", false)), null) { listOf(com.armageddon.play.plug.Row(it.name, posters)) } } }; shot("43_site") }

    private val rich = Addon("https://r/manifest.json", JSONObject("""{"id":"r","name":"Katalog","resources":["catalog"],"types":["movie","series"],"catalogs":[{"type":"movie","id":"top","name":"Popüler Filmler","extra":[{"name":"genre","options":["Action","Comedy","Horror"]}]},{"type":"movie","id":"y","name":"Yeni Filmler"},{"type":"movie","id":"n","name":"Netflix Filmleri"},{"type":"series","id":"t","name":"tabii Dizileri"}]}"""))
    @Test @Config(qualifiers = "tr-w851dp-h393dp-land-xhdpi") fun filmEnded() {
        app.addons.put(rich); engine(vm.clips!![2].item(), false); val e = app.engine; e.javaClass.getDeclaredMethod("setEnded", java.lang.Boolean.TYPE).apply { isAccessible = true }.invoke(e, true); show(bg = false) { PlayerControls(vm, app.engine, null, {}) }; shot("75_film_bitti"); rule.onNodeWithText("Yeniden izle").assertExists(); rule.onAllNodesWithContentDescription("Geri")[1].assertExists()
    }
    @Composable private fun Tiled() { FilmHomeContent(vm, hero, half, autoShelves(listOf(rich), emptyList()), rich.catalogs.map { rich to it }, emptyList()) { _, _ -> posters } }
    @Test fun homeTiles() { app.addons.put(rich); vm.profile(true); hero = HeroPick(posters[0], meta); app.prefs.update { it.copy(homeOrder = "genres,platforms,new,left", homeOff = setOf("lists")) }; show { Tiled() }; rule.onNode(hasScrollAction() and hasAnyDescendant(hasText("İzle"))).performScrollToIndex(4); shot("70_katalog"); rule.onNodeWithText("Türler").assertExists(); rule.onNodeWithText("Aksiyon").performClick(); assertTrue(vm.screen is Screen.Shelf); assertEquals("t|aksiyon", (vm.screen as Screen.Shelf).tile); rule.onAllNodesWithText("Popüler Filmler").assertCountEquals(0) }
    @Test fun homeLayout() { show { HomeLayoutScreen(vm) }; shot("71_ana_sayfa_duzeni"); rule.onAllNodesWithContentDescription("Aşağı taşı")[0].performClick(); rule.waitForIdle(); assertEquals(listOf(HomeRow.CHANNELS, HomeRow.LEFT), HomeRow.order(app.prefs.value.homeOrder).take(2)); rule.onNodeWithText("İlk hâline döndür").performClick(); rule.waitForIdle(); assertEquals(HomeRow.entries, HomeRow.order(app.prefs.value.homeOrder)) }
    @Test @Config(qualifiers = TVQ) fun homeLayoutTv() { app.addons.put(rich); vm.profile(true); show(true, c = { vm.open(Screen.HomeLayout); TvFrame(vm, films) { HomeLayoutScreen(vm) } }); rule.mainClock.advanceTimeBy(1500); shot("72_tv_ana_sayfa_duzeni") }
    @Test fun languages() { show { LanguagesScreen(vm) }; shot("73_diller"); rule.onAllNodesWithText("Birinci dil")[1].performClick(); rule.waitForIdle(); rule.onNodeWithText("Kendiliğinden seçme").assertExists(); shot("73_diller_sec"); rule.onNodeWithText("İngilizce").performClick(); rule.waitForIdle(); assertEquals("en", app.prefs.value.text1) }
    @Test @Config(qualifiers = "tr-w851dp-h393dp-land-xhdpi") fun playerUnknownSubs() {
        engine(vm.clips!![2].item(), false); val e = app.engine; val T = { i: Int, n: String, l: String?, no: Int, g: Boolean -> com.armageddon.play.play.Trk(i, n, l, no, g) }
        e.javaClass.getDeclaredMethod("setTexts", List::class.java).apply { isAccessible = true }.invoke(e, listOf(T(1, "", null, 1, false), T(2, "", "en", 0, false), T(3, "", "tr", 0, true), T(4, "", null, 2, false)))
        show(bg = false) { PlayerControls(vm, app.engine, null, {}, startPanel = Panel.SUBS) }; shot("74_altyazi_dilleri"); rule.onNodeWithText("Türkçe (tahmin)").assertExists(); rule.onNodeWithText("Altyazı 2 • dili belirtilmemiş").assertExists(); rule.onAllNodesWithText("Parça", substring = true).assertCountEquals(0)
        val y = { t: String -> rule.onNodeWithText(t).fetchSemanticsNode().positionInRoot.y }; assertTrue(y("Türkçe (tahmin)") < y("İnternette ara")); assertTrue(y("İngilizce") < y("Altyazı 1 • dili belirtilmemiş"))
    }
}
