package com.armageddon.play

import com.armageddon.play.data.*
import com.armageddon.play.play.Engine
import com.armageddon.play.play.Peek
import com.armageddon.play.play.Trk
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Ses ve altyazı seçimi, dil tanıma, katalog kartları. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = App::class, qualifiers = "tr")
class TrackTest {
    private val app get() = RuntimeEnvironment.getApplication() as App
    private val film = Item("a:movie|tt1", "Film", "https://v/1", meta = Meta.of("movie", "tt1", "tt1"))
    private val bolum = Item("a:series|x:1:1", "Dizi", "https://v/2", meta = Meta.of("series", "x", "x:1:1"))
    private fun Engine.set(n: String, v: Any?) { javaClass.getDeclaredField("$n\$delegate").apply { isAccessible = true }.get(this).let { d -> d.javaClass.methods.first { it.name in listOf("setValue", "setIntValue") && it.parameterCount == 1 }.apply { isAccessible = true }.invoke(d, v) } }
    private fun Engine.raw(n: String, v: Any?) = javaClass.getDeclaredField(n).apply { isAccessible = true }.set(this, v)
    /** Oynatıcıyı, VLC parçaları bildirmiş gibi kurar ve seçimi çalıştırır. */
    private fun play(i: Item, a: List<Trk>, t: List<Trk>, on: Int = a.firstOrNull()?.id ?: -1, extra: List<Sub> = emptyList(), before: Engine.() -> Unit = {}): Engine {
        val e = app.engine; e.set("item", i); e.set("started", true); e.set("audio", a); e.set("texts", t); e.set("audioId", on); e.set("textId", -1); e.set("extraSubs", extra)
        e.raw("audioSet", false); e.raw("textSet", false); e.raw("memo", SeriesPrefs.key(i) ?: ("v|" + i.key)); e.before(); choose(e); return e
    }
    private fun choose(e: Engine) { e.javaClass.getDeclaredMethod("choose").apply { isAccessible = true }.invoke(e) }
    private val en = Trk(1, "", "en"); private val tr = Trk(2, "", "tr"); private val sen = Trk(11, "", "en"); private val str = Trk(12, "", "tr"); private val sde = Trk(13, "", "de")

    /** 1.3.2'de seçim filmlerde hiç çalışmıyordu. */
    @Test fun turkishAudioInFilmsToo() { for (i in listOf(film, bolum)) assertEquals(2, play(i, listOf(en, tr), listOf(sen, str)).run { audioId }) }
    @Test fun noSubtitlesWhenSpoken() { assertEquals(-1, play(film, listOf(en, tr), listOf(sen, str)).textId); assertEquals(-1, play(film.copy(speech = "tr"), listOf(Trk(1, "", null, 1)), listOf(str)).textId) }
    @Test fun turkishSubtitlesWhenForeign() { for (i in listOf(film, bolum)) assertEquals(12, play(i, listOf(en), listOf(sen, str, sde)).textId); assertEquals(12, play(film, listOf(Trk(1, "", null, 1)), listOf(sen, str)).textId) }
    @Test fun skipsForcedAndCommentary() { assertEquals(22, play(film, listOf(en), listOf(Trk(21, "Forced", "tr"), Trk(22, "", "tr"))).textId); assertEquals(5, play(film, listOf(en, Trk(4, "Yönetmen yorumu", "tr"), Trk(5, "", "tr")), emptyList()).audioId) }
    @Test fun secondLanguage() {
        app.prefs.update { it.copy(audio1 = "ja", audio2 = "en", text1 = "tr", text2 = "de") }
        val ja = Trk(3, "", "ja"); assertEquals(3, play(film, listOf(en, tr, ja), listOf(str)).audioId); assertEquals(1, play(film, listOf(tr, en), emptyList()).audioId); assertEquals(13, play(film, listOf(en), listOf(sen, sde)).textId)
        // Eklentinin yanıtı gelmeden ikinci dile geçilmez.
        assertEquals(-1, play(film, listOf(en), listOf(sen, sde)) { awaitSubs() }.textId); app.engine.offerSubs(emptyList()); assertEquals(13, app.engine.textId)
    }
    @Test fun never() { app.prefs.update { it.copy(audio1 = "-", text1 = "-") }; play(film, listOf(en, tr), listOf(str)).run { assertEquals(1, audioId); assertEquals(-1, textId) } }
    @Test fun choiceIsRemembered() {
        play(film, listOf(en, tr), listOf(sen, str)).run { pickAudio(1); pickText(11) }
        play(film, listOf(en, tr), listOf(sen, str)).run { assertEquals(1, audioId); assertEquals(11, textId) }
        // Başka film etkilenmez.
        play(film.copy(key = "a:movie|tt2"), listOf(en, tr), listOf(sen, str)).run { assertEquals(2, audioId); assertEquals(-1, textId) }
        app.engine.pickText(-1); play(film.copy(key = "a:movie|tt2"), listOf(en), listOf(str)).run { assertEquals(-1, textId) }
    }
    @Test fun oldChoices() { app.series.set("series|x") { it.copy(audio = "İngilizce", text = "Parça 2") }; play(bolum, listOf(tr, en), listOf(Trk(31, "", null, 1), Trk(32, "", null, 2))).run { assertEquals(1, audioId); assertEquals(32, textId) } }
    /** Film yazılımla çözülmek için ya da "tekrar dene" ile yeniden yüklenince eklenti altyazıları kaybolmasın. */
    @Test fun reloadKeepsAddonSubs() {
        val e = play(film, listOf(en), emptyList()) { offerSubs(listOf(Sub("X", "https://a/tr.srt", "tur"))) }; assertEquals(1, e.extraSubs.size)
        // Gerçek VLC burada yüklenemez; işleri yutan boş bir kuyruk konur.
        val f = Engine::class.java.getDeclaredField("vlcThread").apply { isAccessible = true }; val old = f.get(e)
        f.set(e, java.util.concurrent.ThreadPoolExecutor(0, 1, 1, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.SynchronousQueue()).apply { setRejectedExecutionHandler { _, _ -> }; shutdown() })
        try { e.retry(); assertEquals(1, e.extraSubs.size); e.open(listOf(film.copy(key = "a:movie|tt9")), 0); assertTrue(e.extraSubs.isEmpty()) } finally { f.set(e, old) }
    }
    @Test fun userIsNotOverruled() { val e = play(film, listOf(en, tr), listOf(sen, str)); e.pickAudio(1); e.pickText(-1); choose(e); assertEquals(1, e.audioId); assertEquals(-1, e.textId) }
    @Test fun oldSwitchStaysOff() { app.getSharedPreferences("settings", 0).edit().clear().putBoolean("autoTrAudio", false).commit(); Prefs(app).value.run { assertTrue(speech("tr").isEmpty()); assertTrue(reading("tr").isEmpty()) }; app.getSharedPreferences("settings", 0).edit().clear().commit(); assertEquals(listOf("tr"), Prefs(app).value.speech("tr")) }

    @Test fun codes() {
        for (s in listOf("tr", "tur", "TR", "tr-TR", "tr_TR", "Turkish", "Türkçe")) assertEquals(s, "tr", Langs.code(s)); assertEquals("de", Langs.code("ger")); assertEquals("pt", Langs.code("pt-br")); assertEquals("en", Langs.code("English (US)"))
        for (s in listOf("und", "", "?", "x", null)) assertNull(Langs.code(s))
        assertEquals("" to "tr", Langs.track("Track 1 - [Turkish]")); assertEquals("" to null, Langs.track("Track 3")); assertEquals("Yorum" to "en", Langs.track("Yorum - [English]")); assertEquals("Türkçe Dublaj" to "tr", Langs.track("Türkçe Dublaj")); assertEquals("English SDH" to "en", Langs.track("English SDH")); assertEquals("Forced" to null, Langs.track("Forced")); assertEquals("Türkçe", Langs.name("tr", "tr"))
    }
    @Test fun guesses() {
        val l = mapOf("tr" to "Bana neden söylemedin ki, ben sana yardım ederdim. Hayır, şimdi olmaz, biraz daha bekle. Tamam, sen git, ben burada kalıyorum.", "en" to "Why didn't you tell me? I would have helped you. No, not now, we have to wait for the others and that is it.",
            "de" to "Warum hast du mir das nicht gesagt? Ich bin für dich da. Nein, nicht jetzt, wir müssen auf die anderen warten.", "fr" to "Pourquoi tu ne me l'as pas dit ? Je suis là pour toi. Non, pas maintenant, il faut attendre les autres.", "es" to "¿Por qué no me lo dijiste? Yo te habría ayudado. No, ahora no, hay que esperar a los otros, pero no te preocupes por mi.",
            "ru" to "Почему ты мне не сказал? Я бы тебе помог. Нет, не сейчас, надо подождать остальных, это будет лучше.", "ar" to "لماذا لم تخبرني؟ كنت سأساعدك. لا، ليس الآن، علينا أن ننتظر الآخرين.", "ja" to "どうして教えてくれなかったの？手伝ってあげたのに。いや、今はだめだ。みんなを待たないと。")
        l.forEach { (k, v) -> assertEquals(k, Langs.guess(v)) }
        // Az yazıdan karar verilmez.
        assertNull(Langs.guess("Evet. Hayır.")); assertNull(Langs.guess("")); assertNull(Langs.guess("♪ ♪ 123"))
    }
    private fun peek(n: String): List<String?> { val b = javaClass.classLoader!!.getResourceAsStream(n)!!.readBytes(); return Peek.read({ at -> b.inputStream().apply { skip(at) } }) { false }.map { Langs.code(it.lang) ?: Langs.guess(it.lines.toString()) } }
    @Test fun readsInsideFiles() { assertEquals(listOf("en", "de", "tr", "fr"), peek("belirsiz.mkv")); assertEquals(listOf("en", "tr"), peek("belirsiz.mp4")); assertEquals(listOf("tr"), peek("belirsiz-ass.mkv")); assertTrue(Peek.read({ "bu bir film değil, düz yazı".byteInputStream() }) { false }.isEmpty()) }

    /** "Arka Sokaklar"a dokunan kullanıcı "Back Streets" görmesin. */
    @Test fun titles() {
        assertEquals("Arka Sokaklar", shownName("Back Streets", "Arka Sokaklar", true)); assertEquals("Back Streets", shownName("Back Streets", "Arka Sokaklar", false)); assertEquals("Back Streets", shownName("Back Streets", "", true)); assertEquals("Kış Uykusu", shownName("Kış Uykusu", "Winter Sleep", true)); assertEquals("Dune", shownName("", "Dune", true))
    }

    private fun addon(cats: String) = Addon("https://a/manifest.json", JSONObject("""{"id":"x","name":"X","resources":["catalog"],"types":["movie","series"],"catalogs":$cats}"""))
    private val names = mapOf("new" to "Yeni", "platforms" to "Platformlar", "genres" to "Türler", "movie" to "Filmler", "series" to "Diziler")
    @Test fun tiles() {
        val g = """"extra":[{"name":"genre","options":["Drama","Action","Sci-Fi","2024","Bilim-Kurgu"]}]"""
        val a = addon("""[{"type":"movie","id":"top","name":"Popüler Filmler",$g},{"type":"series","id":"top","name":"Popüler Diziler","extra":[{"name":"genre","options":["Comedy","Drama"]}]},{"type":"movie","id":"n","name":"Netflix Filmleri"},{"type":"series","id":"n","name":"Netflix"},{"type":"movie","id":"d","name":"Disney Plus"},{"type":"movie","id":"y","name":"Yeni Filmler"},{"type":"movie","id":"k","name":"Klasikler"},{"type":"movie","id":"s","name":"Popüler arama","extra":[{"name":"search","isRequired":true}]},{"type":"tv","id":"c","name":"Yeni kanallar"}]""")
        val l = Tiles.shelves(listOf(a), true, names).associateBy { it.id }
        assertEquals(listOf("Popüler", "Yeni"), l["new"]!!.folders.map { it.title }); assertEquals(listOf("Filmler", "Diziler"), l["new"]!!.folders[0].parts.map { it.title })
        assertEquals(listOf("Netflix", "Disney+"), l["platforms"]!!.folders.map { it.title }); assertEquals(2, l["platforms"]!!.folders[0].parts.size)
        assertEquals(listOf("Aksiyon", "Komedi", "Dram", "Bilim kurgu"), l["genres"]!!.folders.map { it.title }); assertEquals(listOf("movie" to "Drama", "series" to "Drama"), l["genres"]!!.folders[2].parts.map { it.type to it.genre })
        // Türü, platformu olmayan eklentide boş sıra kurulmaz.
        assertTrue(Tiles.shelves(listOf(addon("""[{"type":"movie","id":"k","name":"Klasikler"}]""")), true, names).isEmpty())
        assertEquals("Max", Tiles.platform("HBO Max Dizileri")); assertNull(Tiles.platform("Maximum Aksiyon")); assertNull(Tiles.platform("Popüler"))
        val s = Tiles.alike(listOf(a), "movie", listOf("Bilim-Kurgu", "Aksiyon")); assertEquals(listOf("Sci-Fi", "Action"), s.map { it.third })
    }
    @Test fun similarOrder() { val p = { i: String -> Poster("movie", i, "Film $i", "https://p/$i", "", false) }; assertEquals(listOf("b", "a", "c"), Tiles.blend(listOf(listOf(p("a"), p("b"), p("me")), listOf(p("c"), p("b"))), "me", "Ben").map { it.id }) }
    @Test fun voices() {
        fun s(t: String, ext: Boolean = false) = Stream("E", t, "", "https://$t", null, null, emptyList(), ext)
        assertEquals(listOf(Voice.TURKISH, Voice.SUBTITLED, Voice.OTHER, Voice.OTHER, Voice.SITE), listOf(s("1080p Türkçe Dublaj"), s("Türkçe Altyazılı 720p"), s("4K"), s("English 1080p"), s("Dublaj", true)).map { Pickable(it, Marks.of(it)).voice })
    }
}
