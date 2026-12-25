package com.armageddon.play

import com.armageddon.play.ui.chipName
import com.armageddon.play.data.*
import com.armageddon.play.plug.*
import com.armageddon.play.play.Engine
import com.armageddon.play.play.MusicService
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = App::class)
class DataTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app get() = RuntimeEnvironment.getApplication() as App
    private val list = """
        #EXTM3U url-tvg="http://a/epg.xml.gz,http://b"
        #EXTINF:-1 tvg-id="trt1.tr" tvg-logo="http://l/1.png" group-title="Ulusal;TR",TRT 1, HD
        #EXTVLCOPT:http-user-agent=Kutu/1.0
        #EXTVLCOPT:http-referrer=http://ref/
        http://x/1.ts?token=a
        #EXTINF:-1 group-title="Film",Işık Filmi
        https://x/film.mkv
        #EXTINF:-1,Ad yok grup
        #EXTGRP:Spor
        rtmp://x/s|User-Agent=Bir%20Ajan&Referer=http://r
        #EXTINF:-1,Yerel dosya
        file:///data/gizli
        /etc/passwd
    """.trimIndent()

    @Test fun readsM3u() {
        val m = M3uParser.parse(list); val l = m.items
        assertEquals("http://a/epg.xml.gz", m.epg); assertEquals(3, l.size)
        l[0].run { assertEquals("TRT 1, HD", title); assertEquals("Ulusal", group); assertEquals("trt1.tr", epg); assertEquals("http://l/1.png", art); assertEquals("Kutu/1.0", ua); assertEquals("http://ref/", referer); assertTrue(live) }
        l[1].run { assertFalse(live); assertEquals("Işık Filmi", title); assertNull(ua) }
        l[2].run { assertEquals("Spor", group); assertEquals("rtmp://x/s", url); assertEquals("Bir Ajan", ua); assertEquals("http://r", referer) }
        assertEquals("Şığ", M3uParser.decode("Şığ".toByteArray(charset("windows-1254")))); assertEquals("Şığ", M3uParser.decode("Şığ".toByteArray()))
    }

    @Test fun liveOpensOnlyWithList() {
        val s = app.live; assertTrue(s.lists.value.isEmpty())
        assertThrows(NotAList::class.java) { s.add("x", "", "<html>".toByteArray()) }
        val l = s.add("Benim", "", list.toByteArray())
        assertEquals(3, l.count); assertEquals(3, LiveStore(app) { app.me.favs }.items(l.id).size)
        s.toggle("l:http://x/1.ts?token=a"); assertEquals(1, LiveStore(app) { app.me.favs }.favorites.value.size)
        s.remove(l); assertTrue(LiveStore(app) { app.me.favs }.lists.value.isEmpty())
    }

    @Test fun readsGuide() {
        val t = Epg.time("20261224200000 +0300"); assertEquals(java.time.Instant.parse("2026-12-24T17:00:00Z").toEpochMilli(), t); assertEquals(t, Epg.time("20261224170000"))
        val x = """<?xml version="1.0"?><tv><channel id="k1"><display-name>Işık TV</display-name></channel><channel id="yok"><display-name>Başka</display-name></channel>
            <programme start="20261224200000 +0300" stop="20261224210000 +0300" channel="k1"><title lang="tr">Ana Haber &amp; Hava</title><desc>Gün</desc></programme>
            <programme start="20261224190000 +0300" stop="20261224200000 +0300" channel="trt1.tr"><title>Önceki</title></programme>
            <programme start="20261224200000 +0300" stop="20261224210000 +0300" channel="yok"><title>X</title></programme>
            <programme start="20261230200000 +0300" stop="20261230210000 +0300" channel="k1"><title>Çok sonra</title></programme></tv>"""
        val gz = java.io.ByteArrayOutputStream().also { o -> java.util.zip.GZIPOutputStream(o).use { it.write(x.toByteArray()) } }.toByteArray()
        for (b in listOf(x.toByteArray(), gz)) {
            val g = Epg.parse(b.inputStream(), setOf("trt1.tr"), mapOf(foldText("Işık TV") to "isik tv"), t)
            assertEquals(setOf("trt1.tr", "isik tv"), g.keys); assertEquals(listOf("Ana Haber & Hava"), g["isik tv"]!!.map { it.title })
        }
    }

    @Test fun addonAddressAndRules() {
        assertEquals("https://a.b/manifest.json", AddonApi.address("stremio://a.b/manifest.json")); assertEquals("https://a.b/x=1/manifest.json", AddonApi.address(" a.b/x=1/configure "))
        val a = Addon("https://a.b/manifest.json", JSONObject("""{"id":"x","name":"X","resources":["catalog",{"name":"stream","types":["movie"],"idPrefixes":["tt"]}],"types":["movie","series"],"catalogs":[{"type":"movie","id":"top","extra":[{"name":"search","isRequired":true}]},{"type":"series","id":"s","extraSupported":["search","skip"]}]}"""))
        assertEquals("https://a.b", a.base); assertTrue(a.serves("stream", "movie", "tt1")); assertFalse(a.serves("stream", "series", "tt1")); assertFalse(a.serves("stream", "movie", "kitsu:1")); assertFalse(a.serves("meta", "movie", "tt1"))
        assertTrue(a.catalogs[0].needs && a.catalogs[0].search); assertTrue(a.catalogs[1].skip && !a.catalogs[1].needs)
    }

    @Test fun torrentsAreNotPlayed() {
        val s = AddonApi.parseStreams(JSONObject("""{"streams":[{"infoHash":"abc","title":"t"},{"url":"magnet:?xt=1"},{"url":"file:///etc/passwd"},{"name":"A","title":"1080p","url":"https://v/1.mp4","behaviorHints":{"proxyHeaders":{"request":{"user-agent":"U","Referer":"R"}}},"subtitles":[{"lang":"tur","url":"https://s/1.srt"}]},{"externalUrl":"https://site"},{"ytId":"q"}]}"""), "Ek")
        assertEquals(2, s.torrents); assertEquals(3, s.list.size); s.list[0].run { assertEquals("U", ua); assertEquals("R", referer); assertEquals("tur", subs[0].lang); assertFalse(external) }; assertTrue(s.list[1].external && s.list[2].external)
    }

    @Test fun metaSortsEpisodes() {
        val m = AddonApi.parseMeta(JSONObject("""{"id":"tt1","name":"Dizi","description":null,"videos":[{"id":"a:0:1","season":0,"episode":1,"title":"Özel"},{"id":"a:1:10","season":1,"episode":10,"name":"On"},{"id":"a:1:2","season":1,"episode":2,"title":"İki"}],"links":[{"category":"Genres","name":"Dram"}]}"""), "series")
        assertEquals(listOf("a:1:2", "a:1:10", "a:0:1"), m.episodes.map { it.id }); assertEquals(listOf("Dram"), m.genres); assertEquals("", m.text)
    }

    private fun src(b: ByteArray, n: String = "film.mkv") = object : Source { override val name = n; override val size = b.size.toLong(); override fun open(from: Long) = b.inputStream().also { it.skip(from) } }
    @Test fun serverGivesOnlyTheFile() {
        val b = ByteArray(300_000) { (it * 7).toByte() }; val s = MediaServer(InetAddress.getByName("127.0.0.1")); val u = s.add(src(b))
        fun get(x: String, r: String? = null) = (URL(x).openConnection() as HttpURLConnection).apply { r?.let { setRequestProperty("Range", it) } }
        get(u).run { assertEquals(200, responseCode); assertArrayEquals(b, inputStream.readBytes()); assertEquals("video/x-matroska", contentType) }
        get(u, "bytes=1000-1999").run { assertEquals(206, responseCode); assertEquals("bytes 1000-1999/300000", getHeaderField("Content-Range")); assertArrayEquals(b.copyOfRange(1000, 2000), inputStream.readBytes()) }
        get(u, "bytes=299990-").run { assertArrayEquals(b.copyOfRange(299_990, 300_000), inputStream.readBytes()) }
        get(u, "bytes=-5").run { assertArrayEquals(b.copyOfRange(299_995, 300_000), inputStream.readBytes()) }
        assertEquals(416, get(u, "bytes=300000-").responseCode)
        val root = u.substringBeforeLast('/'); assertEquals(404, get("$root/").responseCode); assertEquals(404, get("$root/" + "0".repeat(32)).responseCode)
        s.remove(u); assertEquals(404, get(u).responseCode); s.stop()
    }

    @Test fun phoneAndTvPair() {
        val got = java.util.concurrent.CopyOnWriteArrayList<JSONObject>()
        val tv = TvLink(app, { got += it }) { TvState(true, 5000, 60_000, "Film") }
        tv.start(); val port = tv.port.value; val ph = PhoneLink(app)
        // Kod ekranda değilken hiçbir kod geçmez.
        assertThrows(WrongCode::class.java) { ph.connect("127.0.0.1", port, tv.myId, "000000") }
        tv.newCode(); val good = tv.code.value; val bad = if (good == "111111") "222222" else "111111"
        assertThrows(WrongCode::class.java) { ph.connect("127.0.0.1", port, tv.myId, bad) }
        assertFalse(ph.knows(tv.myId)); ph.connect("127.0.0.1", port, tv.myId, good)
        val st = ph.send("play", Item("f:/x", "Işık", "http://h/1.mkv", subs = listOf(Sub("tr", "http://h/1.srt", "tr"))).toJson().put("pos", 1234))
        assertTrue(st.playing); assertEquals(5000, st.position); assertEquals("Işık", Item.of(got[0]).title); assertEquals("tr", Item.of(got[0]).subs[0].lang); assertEquals(1234, got[0].getLong("pos"))
        ph.close(); tv.hideCode(); assertTrue(ph.knows(tv.myId)); assertEquals(1, tv.paired)
        Thread.sleep(200); ph.connect("127.0.0.1", port, tv.myId, null); ph.send("toggle"); assertEquals("toggle", got.last().getString("c")); ph.close()
        // TV unutunca eski anahtar geçmez.
        tv.forgetAll(); Thread.sleep(200); assertThrows(WrongCode::class.java) { ph.connect("127.0.0.1", port, tv.myId, null) }
        tv.stop()
    }

    @Test fun watchKeepsPlace() {
        val w = app.watch; val i = Item("f:/a", "A", "/a")
        w.save(i, 5_000, 600_000); assertNull(w.get("f:/a")); w.save(i, 300_000, 600_000); assertEquals(300_000, w.get("f:/a")!!.position); assertEquals(.5f, w.get("f:/a")!!.fraction)
        w.save(i, 590_000, 600_000); assertNull(w.get("f:/a")); w.save(i.copy(live = true), 300_000, 600_000); assertNull(w.get("f:/a"))
    }

    @Test fun smallThings() {
        assertEquals(listOf("Film.srt", "Film.tr.srt", "Film-en.srt").toSet(), Subs.match("Film.mkv", listOf("Film.srt", "Film.tr.srt", "Film-en.srt", "Film2.srt", "Film.jpg")).toSet())
        assertEquals("tr", Subs.lang("Film.mkv", "Film.tr.srt")); assertNull(Subs.lang("Film.mkv", "Film.srt"))
        assertEquals(listOf("Bölüm 2", "Bölüm 10", "Çile", "Işık"), listOf("Işık", "Bölüm 10", "Çile", "Bölüm 2").sortedWith(::natural))
        assertEquals("1:01:05", clock(3_665_000)); assertEquals("0:09", clock(9_900)); assertEquals("smb:id:/Film/a:b.mkv", Smb.url(Computer("id", "n", "h"), "/Film/a:b.mkv")); assertEquals("id" to "/Film/a:b.mkv", Smb.split("smb:id:/Film/a:b.mkv"))
        assertTrue(Engine.sameLang("tur", "tr") && Engine.sameLang("eng", "en") && !Engine.sameLang("ger", "tr"))
        val v = List(10) { it.toFloat() }; assertEquals(0f, MusicService.gain(v, 20)); assertEquals(5f, MusicService.gain(v, 1000)); assertTrue(MusicService.gain(v, 1400) in 5.3f..5.7f); assertEquals(9f, MusicService.gain(v, 18000))
    }

    @Test fun phoneCannotOpenTvFiles() {
        val vm = com.armageddon.play.ui.Vm(app)
        vm.command(Item("x", "x", "/data/data/com.armageddon.play/shared_prefs/live.xml").toJson().put("c", "play")); assertNull(app.engine.item)
    }

    /** Yalnız CANLI_SMB=1 iken bu makinedeki deneme paylaşımına bağlanır. */
    @Test fun smb() {
        org.junit.Assume.assumeTrue(System.getenv("CANLI_SMB") == "1")
        Smb(Computer(name = "t", host = "127.0.0.1", user = "deneme", password = "sifre")).use { s ->
            println(s.list("/")); val l = s.list("/paylas/Diziler"); println(l); val f = l.first { it.name.endsWith(".mp4") }
            val b = File("/tmp/srv/paylas/Diziler/" + f.name).readBytes(); assertEquals(b.size.toLong(), s.size(f.path)); assertArrayEquals(b.copyOfRange(1_000_000, b.size), s.read(f.path, 1_000_000).use { it.readBytes() })
        }
    }

    /** Yalnız CANLI_TV=kod iken çalışan sanal TV'ye bağlanır (kapı 48218 yönlendirilmiş). */
    @Test fun castToTv() {
        val code = System.getenv("CANLI_TV"); org.junit.Assume.assumeTrue(code != null)
        val ph = PhoneLink(app); println("TV: " + ph.connect("127.0.0.1", 48218, null, code))
        ph.send("list", JSONObject().put("name", "Telefondan liste").put("url", "http://10.0.2.2:8099/liste.m3u"))
        ph.send("play", Item("f:/x", "Telefondaki video", "http://10.0.2.2:8099/film.mp4", subs = listOf(Sub("tr", "http://10.0.2.2:8099/alt.srt", "tr"))).toJson().put("pos", 60_000))
        var st = TvState(); for (i in 1..45) { Thread.sleep(1000); st = ph.send("ping"); if (st.position > 62_000) break }
        println("durum: $st"); assertTrue(st.position > 60_000); assertEquals("Telefondaki video", st.title)
        ph.send("skip", JSONObject().put("v", 30_000)); Thread.sleep(6000); st = ph.send("ping"); println("atladı: $st"); assertTrue(st.position > 90_000)
        ph.send("toggle"); Thread.sleep(2500); st = ph.send("ping"); println("durdu: $st"); assertFalse(st.playing); ph.close()
    }

    /** Yalnız CANLI_ALICI=1 iken: bu makine TV yerine geçer, telefon uygulaması ona bağlanır. Gelen komutlar dosyaya yazılır. */
    @Test fun actAsTv() {
        org.junit.Assume.assumeTrue(System.getenv("CANLI_ALICI") == "1")
        val out = File("/tmp/alici.txt").apply { writeText("") }; var pos = 0L; var on = false
        val tv = TvLink(app, { o -> out.appendText("$o\n"); when (o.getString("c")) { "play" -> { pos = o.getLong("pos"); on = true }; "toggle" -> on = !on; "seek" -> pos = o.getLong("v"); "skip" -> pos += o.getLong("v"); "stop" -> on = false } }) { if (on) pos += 1000; TvState(on, pos, 200_000, "x") }
        tv.start(); tv.newCode(); File("/tmp/alici.kod").writeText(tv.code.value)
        Thread.sleep(150_000); tv.stop()
    }

    // 1.1.0
    @Test fun repoFormats() {
        val list = """[{"internalName":"A","name":"Arşiv","url":"https://h/A.cs3","version":4,"status":1,"language":"tr","tvTypes":["Movie"],"iconUrl":"https://i/%size%","fileHash":"sha256-ab"},{"internalName":"B","name":"B","url":"B.cs3","version":1,"status":0,"tvTypes":["TvSeries"]},{"internalName":"X","name":"X","url":"https://h/X.cs3","version":1,"tvTypes":["NSFW"]}]"""
        val r = Repos.parse("https://h/k/d/repo.json", """{"name":"Depo","manifestVersion":1,"pluginLists":["builds/plugins.json"]}""") { u -> assertEquals("https://h/k/d/builds/plugins.json", u); list }!!
        assertEquals(Kind.CLOUDSTREAM, r.kind); assertEquals(listOf("A", "B"), r.plugs.map { it.id }); assertEquals(1, r.adult); assertEquals("https://i/128", r.plugs[0].icon); assertTrue(r.plugs[1].down); assertEquals("sha256-ab", r.plugs[0].hash)
        assertEquals(r, Repo.of(JSONObject(r.toJson().toString())))
        val n = Repos.parse("https://raw.githubusercontent.com/ben/betikler/main/manifest.json", """{"name":"Betikler","scrapers":[{"id":"a","name":"A","version":"1.0","filename":"providers/a.js","supportedTypes":["movie"]},{"id":"b","filename":"b.js","disabledPlatforms":["android"]}]}""") { "" }!!
        assertEquals(Kind.NUVIO, n.kind); assertEquals("https://raw.githubusercontent.com/ben/betikler/main/providers/a.js", n.plugs[0].url); assertTrue(n.plugs[1].down); assertEquals(listOf("movie", "tv"), n.plugs[1].types)
        assertEquals("betikler", Repos.parse("https://raw.githubusercontent.com/ben/betikler/main/manifest.json", """[{"id":"a","filename":"a.js"}]""") { "" }!!.name)
        assertNull(Repos.parse("https://h/manifest.json", """{"id":"x","resources":["stream"]}""") { "" }); assertNull(Repos.parse("https://h/", "<html>") { "" })
        assertEquals("https://a.b/r.json", Repos.address("cloudstreamrepo://a.b/r.json")); assertEquals("https://a.b/r.json", Repos.address(" https://cs.repo/?a.b/r.json ")); assertTrue(Repos.isCode("kisa-kod")); assertFalse(Repos.isCode("a.b"))
        assertFalse(Repos.isAdult(listOf("Movie", "Anime"))); assertTrue(Repos.isAdult(listOf("Hentai izle")))
    }
    @Test fun metaKeepsOddIds() { val m = Meta.of("cs:A|B", "https://x/?a=1|2%7C", "{\"u\":\"a|b\"}"); assertEquals(listOf("cs:A|B", "https://x/?a=1|2%7C", "{\"u\":\"a|b\"}"), Meta.parse(m)); assertEquals(listOf("movie", "tt1", "tt1"), Meta.parse("movie|tt1|tt1")); assertNull(Meta.parse(null)) }
    @Test fun nuvioResults() {
        val s = Nuvio.parse("""[{"name":"Sunucu 1","title":"Film (2020)","url":"https://v/1.m3u8","quality":"1080p","size":"2 GB","headers":{"referer":"https://s/","Origin":"https://s","User-Agent":"K"},"subtitles":[{"url":"https://v/tr.srt","language":"tr"}]},{"url":{"url":"http://v/2.mp4"}},{"url":"[object Object]"},{"infoHash":"aa"},{"url":"file:///etc"}]""", "Kaynak")
        assertEquals(2, s.list.size); assertEquals(1, s.torrents); val a = s.list[0]; assertEquals("Sunucu 1 • 1080p", a.name); assertEquals("https://s/", a.referer); assertEquals("K", a.ua); assertEquals(mapOf("Origin" to "https://s"), a.headers); assertEquals("tr", a.subs[0].lang)
        assertTrue(Nuvio.parse("bozuk", "K").list.isEmpty())
        val i = Item("k", "t", "https://v", headers = a.headers); assertEquals(i, Item.of(JSONObject(i.toJson().toString())))
    }
    @Test fun tmdbIds() { assertEquals("603", Ids.tmdb("tmdb:603", true, null)); assertEquals("603", Ids.tmdb("tt0133093", true, "603")); assertNull(Ids.tmdb("kitsu:1", true, null)) }
    /** Başlık isteyen yayın: liste içindeki göreli ve tam adresler de başlıkla istenir. */
    @Test fun relayAddsHeadersEverywhere() {
        val seen = java.util.Collections.synchronizedList(ArrayList<String>())
        val web = java.net.ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1")); val base = "http://127.0.0.1:${web.localPort}"
        Thread { while (true) { val c = try { web.accept() } catch (e: java.io.IOException) { return@Thread }; c.use {
            val l = c.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine().takeIf { x -> !x.isNullOrEmpty() } }.toList() }
            fun h(n: String) = l.firstOrNull { it.startsWith("$n:", true) }?.substringAfter(':')?.trim()
            val p = l[0].split(' ')[1]; seen += p + " " + h("Origin") + " " + h("Range")
            val b = if (p.startsWith("/a/ana.m3u8")) "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k.key\"\nalt/1.ts?x=1\n$base/b/2.ts\n" else "0123456789"
            c.getOutputStream().write("HTTP/1.1 ${if (h("Origin") != "https://s") "403 No" else if (h("Range") != null) "206 Part" else "200 OK"}\r\nContent-Length: ${b.length}\r\nConnection: close\r\n\r\n$b".toByteArray())
        } } }.apply { isDaemon = true }.start()
        val s = MediaServer(java.net.InetAddress.getByName("127.0.0.1"))
        try {
            val u = s.relay("$base/a/ana.m3u8?t=1", mapOf("Origin" to "https://s"))
            val lines = java.net.URL(u).readText().lines().filter { it.isNotBlank() }
            assertEquals("0123456789", java.net.URL(lines[2]).readText()); assertEquals("0123456789", java.net.URL(lines[3]).readText()); assertTrue(lines[1].contains("URI=\"http://127.0.0.1"))
            val c = java.net.URL(s.relay("$base/film.mp4", mapOf("Origin" to "https://s"))).openConnection() as java.net.HttpURLConnection; c.setRequestProperty("Range", "bytes=2-"); assertEquals(206, c.responseCode)
            assertEquals(listOf("/a/ana.m3u8?t=1 https://s null", "/a/alt/1.ts?x=1 https://s null", "/b/2.ts https://s null", "/film.mp4 https://s bytes=2-"), seen.toList())
            s.remove(u); assertThrows(java.io.IOException::class.java) { java.net.URL(u).readText() }
        } finally { s.stop(); web.close() }
    }

    private fun mk(n: String, t: String, a: String = "Eklenti", subs: List<Sub> = emptyList()) = Marks.of(Stream(a, n, t, "https://x", null, null, subs, false))
    @Test fun marks() {
        mk("4K HDR", "Film.2024.2160p.DV.HDR10+.TR.EN.x265 14.2 GB").run { assertEquals(2160, quality); assertTrue(hdr); assertTrue(vision); assertTrue(trAudio); assertFalse(trSub); assertEquals(14_200_000_000L, size) }
        mk("1080p", "Türkçe Altyazılı").run { assertEquals(1080, quality); assertFalse(trAudio); assertTrue(trSub); assertFalse(dub) }
        mk("Sunucu", "Türkçe Dublaj & Altyazı 720p").run { assertTrue(trAudio); assertEquals(720, quality); assertTrue(dub) }
        mk("Sunucu", "TR Dublaj").run { assertTrue(trAudio); assertFalse(trSub); assertTrue(dub) }
        mk("Sunucu", "English sub 1080p").run { assertFalse(trAudio); assertFalse(trSub) }
        mk("Sunucu", "🇹🇷 1,5 GB").run { assertTrue(trAudio); assertEquals(1_500_000_000L, size); assertFalse(dub) }
        mk("TR HD Filmler", "480p", a = "TR HD Filmler").run { assertFalse(trAudio); assertEquals(480, quality) }
        assertTrue(mk("a", "HDCAM 1080p").cam); assertFalse(mk("a", "Camdaki Kız 1080p").cam)
        assertTrue(mk("a", "", subs = listOf(Sub("Turkish", "https://s", "tur"))).trSub)
        fun s(t: String, e: Boolean = false) = Stream("E", t, "", "https://" + t.hashCode(), null, null, emptyList(), e)
        assertEquals(listOf("2160p", "1080p Türkçe dublaj 2 GB", "1080p 9 GB", "720p", "HDCAM 1080p", "4K site"), ranked(listOf(s("4K site", true), s("HDCAM 1080p"), s("720p"), s("1080p 9 GB"), s("2160p"), s("1080p Türkçe dublaj 2 GB"))).map { it.stream.name })
    }
    @Test fun extras() {
        val c = Extra.parse("https://a.b/collections.json", """[{"id":"g","title":"Türler","pinToTop":true,"folders":[{"id":"k","title":"Korku","tileShape":"LANDSCAPE","hideTitle":false,"coverImageUrl":null,"sources":[{"provider":"addon","addonId":"org.x","type":"movie","catalogId":"pop","genre":"Horror","title":"Filmler"},{"provider":"trakt","addonId":"q"}]},{"id":"bos","title":"Boş","sources":[]}]}]""")!!
        assertEquals(1, c.shelves[0].folders.size); assertTrue(c.shelves[0].pin); assertEquals(Part("org.x", "movie", "pop", "Horror", "Filmler"), c.shelves[0].folders[0].parts[0]); assertNull(c.shelves[0].folders[0].cover); assertEquals("a.b", c.host)
        val b = Extra.parse("https://a.b/r.json", """{"name":"Rozetler","filters":[{"name":"Atmos","pattern":"(?i:\\batmos\\b)","tagColor":"#112233"},{"name":"Bozuk","pattern":"["},{"name":"Kapalı","pattern":"a","isEnabled":false}]}""")!!
        assertEquals(listOf("Atmos"), b.badges.map { it.name }); assertEquals(0xFF112233L, b.badges[0].color); assertEquals(1, badges(Stream("E", "1080p", "Dolby ATMOS", "https://x", null, null, emptyList(), false), b.badges).size)
        assertNull(Extra.parse("https://a.b", "{}")); assertNull(Extra.parse("https://a.b", "<html>")); assertNull(Extra.parse("https://a.b", "[]"))
    }
    @Test fun turkishFirst() {
        fun m(t: String, bg: String?, e: List<Episode> = emptyList()) = MetaInfo("series", "tt1", "Ad", null, bg, t, emptyList(), emptyList(), emptyList(), e, null, tmdb = bg)
        val en = m("A lighthouse keeper and his son meet a stranger.", "https://bg", listOf(Episode("tt1:1:1", "One", 1, 1, "https://t", "", ""))); val tr = m("Fener bekçisi ve oğlu bir yabancıyla karşılaşır.", null, listOf(Episode("tt1:1:1", "Bir", 1, 1, null, "", "")))
        AddonApi.merge(listOf(en, tr), true)!!.run { assertEquals(tr.text, text); assertEquals("https://bg", background); assertEquals("Bir", episodes[0].title); assertEquals("https://t", episodes[0].thumb); assertEquals("https://bg", tmdb) }
        assertEquals(en.text, AddonApi.merge(listOf(en, tr), false)!!.text); assertNull(AddonApi.merge(emptyList(), true))
        assertEquals("Bilim kurgu", genreName("Sci-Fi", true)); assertEquals("Sci-Fi", genreName("Sci-Fi", false));
        assertEquals("Aksiyon & Macera", genreName("Action & Adventure", true)); assertEquals("Bilim kurgu & Fantastik", genreName("Sci-Fi & Fantasy", true)); assertEquals("Action & Adventure", genreName("Action & Adventure", false)); assertEquals("Popüler", chipName("Popüler Filmler")); assertEquals("Yeşilçam", chipName("Yeşilçam Filmleri")); assertEquals("Filmler", chipName("Filmler"))
    }
    @Test fun separateHistory() {
        assertTrue(Watch.film("a:movie|tt1")); assertTrue(Watch.film("tv:a:movie|tt1")); assertFalse(Watch.film("f:/a.mkv"))
        val a = Addon("https://a/manifest.json", JSONObject("""{"id":"x","resources":["catalog"],"catalogs":[{"type":"movie","id":"y","extra":[{"name":"genre","isRequired":true,"options":["2024"]}]},{"type":"movie","id":"s","extra":[{"name":"search","isRequired":true}]}]}"""))
        assertTrue(a.catalogs[0].byGenre); assertTrue(a.catalogs[0].needs); assertFalse(a.catalogs[1].byGenre)
    }

    // 1.3.0
    @Test fun releases() {
        val o = JSONObject("""{"tag_name":"v1.3.1","body":"b","draft":false,"assets":[{"name":"kaynak.zip","browser_download_url":"https://z"},{"name":"Armageddon-Play.apk","browser_download_url":"https://a","size":5,"digest":"sha256:${"ab".repeat(32)}"}]}""")
        Release.github(o)!!.run { assertEquals("1.3.1", version); assertEquals("https://a", url); assertEquals(64, hash.length); assertEquals(this, Release.of(json())) }
        assertNull(Release.github(JSONObject("""{"tag_name":"v2","assets":[]}"""))); assertNull(Release.github(o.put("prerelease", true)))
        assertTrue(Release.newer("1.10.0", "1.9.9")); assertFalse(Release.newer("1.3.0", "1.3.0")); assertTrue(Release.newer("1.3.0.1", "1.3.0")); assertFalse(Release.newer("1.2", "1.2.1"))
        val b = "<!-- tr -->\n### Eklenenler\n- A\n- **B**\n### Değişenler\n* C\n### Düzeltilenler\n- D\n<!-- en -->\n### Added\n- E"
        Release.parseNotes(b, true).run { assertEquals(listOf("A", "B"), added); assertEquals(listOf("C"), changed); assertEquals(listOf("D"), fixed) }; assertEquals(listOf("E"), Release.parseNotes(b, false).added)
        listOf(true, false).forEach { tr -> assertEquals(BuildConfig.VERSION_NAME, Updater.history(app, tr)[0].first) }
        assertFalse(app.updater.ours(tmp.newFile("x.apk")))
    }
    @Test fun subtitles() {
        OpenSubs.guess("Kiyi.Yolu.S02E05.1080p.WEB").run { assertEquals("Kiyi Yolu", name); assertEquals(2, season); assertEquals(5, episode) }; OpenSubs.guess("Metropolis (1927) 720p").run { assertNull(season); assertEquals("Metropolis (1927)", name) }
        val l = OpenSubs.parse(JSONObject("""{"data":[{"attributes":{"language":"en","download_count":900,"release":"R1","files":[{"file_id":1}]}},{"attributes":{"language":"tr","download_count":5,"machine_translated":true,"files":[{"file_id":2,"file_name":"F"}]}},{"attributes":{"language":"tr","download_count":3,"release":"R3","files":[{"file_id":3}]}},{"attributes":{"language":"tr","moviehash_match":true,"files":[{"file_id":4}]}},{"attributes":{"files":[]}}]}"""), listOf("tr", "en"))
        assertEquals(listOf(4L, 3L, 2L, 1L), l.map { it.file })
        val f = tmp.newFile("h.mkv").apply { writeBytes(ByteArray(131072) { if (it % 65536 == 0) 1 else 0 }) }; assertEquals("%016x".format(131072 + 2), OpenSubs.hash(f)); assertNull(OpenSubs.hash(tmp.newFile("k.mkv")))
        val s = app.submem.put("f:/a.mkv", Sub("Türkçe.srt", "", "tr"), "1".toByteArray()); assertTrue(File(s.url).isFile); assertEquals(s, app.submem.get("f:/a.mkv")); assertEquals(s, app.submem.get("tv:f:/a.mkv")); app.submem.forget("f:/a.mkv"); assertNull(app.submem.get("f:/a.mkv"))
    }
    @Test fun seriesKeys() {
        assertEquals("series|x", SeriesPrefs.key(Item("a", "t", "https://u", meta = Meta.of("series", "x", "x:1:2")))); assertNull(SeriesPrefs.key(Item("a", "t", "https://u", meta = Meta.of("movie", "x", "x")))); assertEquals("k:/v/Dizi", SeriesPrefs.key(Item("a", "t", "/v/Dizi/1.mkv"))); assertNull(SeriesPrefs.key(Item("a", "t", "http://u", live = true)))
        app.series.set("k") { it.copy(audio = "Türkçe", speed = 1.25f) }; app.series.set("k") { it.copy(from = 5, to = 90) }; assertEquals(SeriesPrefs.S("Türkçe", null, 1.25f, 5, 90), app.series.get("k"))
        fun s(a: String, n: String) = Stream(a, n, "", "https://$a$n", null, null, emptyList(), false)
        assertEquals("1080p Türkçe dublaj", com.armageddon.play.ui.alike(s("A", "1080p Türkçe dublaj"), listOf(s("B", "4K"), s("A", "4K"), s("A", "1080p Türkçe dublaj"), s("A", "720p")))!!.name); assertEquals("4K", com.armageddon.play.ui.alike(null, listOf(s("B", "720p"), s("B", "4K")))!!.name)
    }
    @Test fun locks() {
        val l = app.locks; l.set(true, "1234"); assertTrue(l.has(true)); assertFalse(l.shut(true)); l.shutAll(); assertTrue(l.shut(true)); assertFalse(l.shut(false))
        assertFalse(l.check(true, "0000")); assertTrue(l.check(true, "1234")); assertFalse(l.shut(true)); l.shutAll(); repeat(5) { l.check(true, "9999") }
        assertTrue(l.wait() > 20_000); assertFalse("beklerken doğru şifre de geçmez", l.check(true, "1234")); assertTrue(Box(app, "").locks.has(true)); assertFalse(app.getSharedPreferences("lock", 0).all.toString().contains("1234")); l.clear(true); assertFalse(l.has(true))
    }

    private val add1 = Addon("https://a/manifest.json", JSONObject("""{"id":"a","name":"A","resources":["stream"],"types":["movie"]}""")); private val add2 = Addon("https://b/manifest.json", JSONObject("""{"id":"b","name":"B","resources":["stream"],"types":["movie"]}"""))
    private fun film(k: String, p: Long, at: Long) = Watched(Item("a:movie|$k", k, "https://$k"), p, 1000_000, at)
    private fun wipe() { app.watch.clear(); app.mylist.clear(); app.addons.all.value.forEach { app.addons.remove(it) }; app.sync.forget() }
    @Test fun syncs() {
        val t0 = System.currentTimeMillis() - 1_000_000
        val p1 = Poster("movie", "p1", "P1", null, "", false); val p2 = Poster("movie", "p2", "P2", null, "", false)
        app.watch.put(film("x", 100_000, t0 + 1000)); app.watch.put(film("y", 100_000, t0 + 5000)); app.watch.put(Watched(Item("f:/v.mkv", "v", "/v.mkv"), 5, 10, 9)); app.mylist.toggle(p1); app.addons.put(add1)
        val phone = app.sync.mark(now = t0 + 10_000); assertEquals(setOf("a:movie|x", "a:movie|y"), phone.getJSONObject("watch").keys().asSequence().toSet())
        // TV: x daha yeni, başka bir film ve liste kaydı var
        wipe(); app.watch.put(film("x", 700_000, t0 + 3000)); app.watch.put(film("z", 50_000, t0 + 2000)); app.mylist.toggle(p2)
        var asked: JSONObject? = null; app.sync.mark(now = t0 + 11_000)
        assertTrue(app.sync.merge(phone, 0, true, false) { asked = it } >= 2)
        assertEquals(700_000L, app.watch.get("a:movie|x")!!.position); assertNotNull(app.watch.get("a:movie|y")); assertEquals(setOf("p1", "p2"), app.mylist.state.value.map { it.id }.toSet()); assertNull(app.watch.get("f:/v.mkv"))
        assertTrue("izinsiz eklenti eklenmez", app.addons.all.value.isEmpty()); assertTrue(asked!!.getJSONObject("addons").has(add1.url)); app.sync.merge(asked!!, 0, true, true) {}; assertEquals(1, app.addons.all.value.size)
        assertEquals("ikinci kez gelen aynı kayıt değişiklik sayılmaz", 0, app.sync.merge(phone, 0, true, true) {})
        // Silinen öteki tarafta da silinir, eski kayıt geri getirmez
        app.mylist.toggle(p1); app.addons.remove(add1); app.addons.put(add2); app.watch.forget("a:movie|y"); val tv = app.sync.mark(now = t0 + 20_000); assertTrue(tv.getJSONObject("list").getJSONObject("movie|p1").getBoolean("x"))
        app.sync.merge(phone, 0, true, true) {}; assertEquals(listOf("p2"), app.mylist.state.value.map { it.id }); assertEquals(listOf(add2.url), app.addons.all.value.map { it.url }); assertNull(app.watch.get("a:movie|y"))
        wipe(); app.sync.merge(phone, 0, true, true) {}; app.sync.merge(tv, 0, true, true) {}; assertEquals(listOf("p2"), app.mylist.state.value.map { it.id }); assertEquals(listOf(add2.url), app.addons.all.value.map { it.url }); assertEquals(700_000L, app.watch.get("a:movie|x")!!.position)
        // Saati geri olan cihaz: fark eklenince sıralama doğru kalır
        wipe(); app.watch.put(film("x", 1_000, t0 + 100_000)); app.sync.mark(now = t0 + 100_000); app.sync.merge(phone, 200_000, true, true) {}; assertEquals(100_000L, app.watch.get("a:movie|x")!!.position)
        // Film ve Dizi eşitlenmiyorsa yalnız kanal listeleri gelir
        wipe(); app.sync.merge(phone, 0, false, true) {}; assertTrue(app.watch.all().none { Watch.film(it.item.key) }); assertTrue(app.addons.all.value.isEmpty())
    }
    @Test fun backups() {
        app.watch.put(film("x", 100_000, 1000)); app.mylist.toggle(Poster("movie", "p", "P", null, "", false)); app.addons.put(add1); app.live.add("Dosyam", "", "#EXTM3U\n#EXTINF:-1,A\nhttp://a/1".toByteArray()); app.prefs.update { it.copy(subUp = 3) }; app.series.set("k") { it.copy(from = 1, to = 9) }
        val t = Backup.save(app); assertFalse(t.contains("opensubs")); wipe(); app.live.all.value.forEach { app.live.remove(it) }; app.prefs.update { it.copy(subUp = 0) }; app.mylist.toggle(Poster("movie", "yeni", "Y", null, "", false))
        assertTrue(Backup.load(app, t) >= 4); assertEquals(1, app.addons.all.value.size); assertEquals(2, app.mylist.state.value.size); assertEquals("Dosyam", app.live.all.value[0].name); assertEquals(3, app.prefs.value.subUp); assertNotNull(app.watch.get("a:movie|x")); assertThrows(NotABackup::class.java) { Backup.load(app, "{}") }
        app.prefs.import(JSONObject("""{"subUp":"metin","tv":"ON"}""")); assertEquals(3, app.prefs.value.subUp); assertEquals(TvMode.AUTO, app.prefs.value.tv)
    }
    private fun p(id: String) = Poster("movie", id, id.uppercase(), null, "", false)
    @Test fun people() {
        app.watch.put(film("x", 100_000, 5)); app.mylist.toggle(p("a")); app.addons.put(add1); app.live.toggle("l:1"); app.series.set("k") { it.copy(from = 1, to = 9) }
        app.people.put(Person("e1", "Elif", "ay")); app.people.put(Person("c1", "Can", "dag", own = true)); app.be("e1")
        assertNull(app.watch.get("a:movie|x")); assertTrue(app.mylist.state.value.isEmpty()); assertTrue(app.live.favorites.value.isEmpty()); assertEquals(-1L, app.series.get("k").from)
        // Ortak eklenti: kapatmak yalnız bu profilde, eklemek herkeste geçer.
        assertEquals(1, app.addons.state.value.size); app.addons.turn(app.addons.all.value[0], false); assertTrue(app.addons.state.value.isEmpty()); assertEquals(1, app.box("").addons.state.value.size); app.addons.put(add2); assertEquals(2, app.box("").addons.state.value.size); assertEquals(listOf(add2.url), app.addons.state.value.map { it.url })
        app.mylist.toggle(p("b")); app.be("c1"); assertTrue(app.addons.all.value.isEmpty()); app.addons.put(add1); app.addons.remove(app.addons.all.value[0]); assertEquals(2, app.box("").addons.all.value.size)
        app.be(""); assertNotNull(app.watch.get("a:movie|x")); assertEquals(listOf("a"), app.mylist.state.value.map { it.id }); assertEquals(setOf("l:1"), app.live.favorites.value); assertEquals("ilk kişinin dosyaları 1.3.0'daki gibi", 1, org.json.JSONArray(app.getSharedPreferences("mylist", 0).getString("l", "")).length())
        // Yeniden açılınca aynı kişi
        app.be("e1"); assertEquals("e1", People(app).now); assertEquals(listOf("b"), Box(app, "e1").mylist.state.value.map { it.id }); app.drop("e1"); assertEquals("", app.me.id); assertTrue(app.getSharedPreferences("mylist.e1", 0).all.isEmpty()); assertEquals(2, app.people.state.value.size); app.people.remove(""); assertNotNull(app.people.get(""))
    }
    @Test fun syncsPeople() {
        val t = System.currentTimeMillis() - 1_000_000; val png = ByteArray(300) { it.toByte() }
        app.people.put(Person("", "Samul", "kedi")); app.people.put(Person("e1", "Elif", "#" + app.pics.put(png))); app.people.put(Person("c1", "Can", own = true)); app.setPin("e1", "1234")
        app.mylist.toggle(p("a")); app.box("e1").mylist.toggle(p("b")); app.box("c1").addons.put(add2); app.box("e1").channels.toggle(Poster("tv", "k", "K", null, "", false))
        val phone = app.sync.pack(true); assertTrue(phone.has("data")); assertFalse("eski sürüm kişileri anlamaz, yalnız kendi bildiğini alır", phone.getJSONObject("data").has("more")); val h = app.people.get("e1")!!.pictures[0]; val files = app.sync.files(listOf(h, "yok"))
        assertEquals(setOf(h), files.keys().asSequence().toSet())
        fun fresh() { app.drop("e1"); app.drop("c1"); app.people.put(Person("", "")); app.people.touched = false; app.mylist.clear(); app.sync.forget(); app.pics.file(h)?.delete() }
        fresh(); assertFalse("dokunulmamış ilk kişi gönderilmez", app.sync.pack(true).getJSONObject("data").getJSONObject("people").has(""))
        app.sync.unpack(phone, 0, true, true) {}; assertEquals("Samul", app.people.get("")!!.name); assertEquals(3, app.people.state.value.size); assertEquals(listOf("b"), app.box("e1").mylist.state.value.map { it.id }); assertEquals(1, app.box("e1").channels.state.value.size); assertEquals(listOf(add2.url), app.box("c1").addons.all.value.map { it.url }); assertTrue(app.addons.all.value.isEmpty())
        assertTrue(app.gate.shut("e1")); assertTrue(app.gate.check("e1", "1234")); assertEquals(listOf(h), app.sync.missing())
        app.sync.takeFiles(JSONObject().put(h, android.util.Base64.encodeToString("sahte".toByteArray(), 0))); assertEquals("özeti tutmayan dosya alınmaz", 1, app.sync.missing().size); app.sync.takeFiles(files); assertTrue(app.sync.missing().isEmpty()); assertNull(app.pics.file("../../x"))
        // Silinen kişi öteki cihazda da silinir; şifreli ilk kişi eski sürüme gitmez.
        app.sync.pack(true); app.drop("c1"); val tv = app.sync.pack(true); fresh(); app.sync.unpack(phone, 0, true, true) {}; app.sync.unpack(tv, 0, true, true) {}; assertNull(app.people.get("c1")); assertNotNull(app.people.get("e1"))
        app.setPin("", "9999"); app.sync.pack(true).run { assertFalse(has("data")); assertTrue(getJSONObject("more").has("")) }
    }
    /** Gerçek bağlantı üstünden iki tur: önce kayıtlar, sonra eksik resimler. */
    @Test fun syncOverLink() {
        val vm = com.armageddon.play.ui.Vm(app); app.prefs.update { it.copy(syncSources = 1) }; val png = ByteArray(5000) { (it * 7).toByte() }; val h = app.pics.put(png)
        app.people.put(Person("e1", "Elif", "#$h", back = "ab".repeat(12))); app.box("e1").mylist.toggle(p("b"))
        val tv = TvLink(app, {}, { vm.onSync(it) }) { TvState() }; tv.start(); tv.newCode(); val phone = PhoneLink(app)
        try {
            phone.connect("127.0.0.1", tv.port.value, null, tv.code.value)
            val r = phone.sync(JSONObject().put("v", 2).put("name", "Telefon").put("now", System.currentTimeMillis()).put("film", true).put("want", org.json.JSONArray()).put("more", JSONObject().put("yok", JSONObject()))
                .put("data", JSONObject().put("people", JSONObject().put("t1", JSONObject().put("t", System.currentTimeMillis()).put("v", Person("", "Telefondan", "ay").toJson())))))
            assertEquals(2, r.getInt("v")); assertTrue(r.has("now")); assertTrue(r.getJSONObject("more").getJSONObject("e1").getJSONObject("list").has("movie|b")); assertEquals("Telefondan", app.people.get("t1")!!.name); assertEquals(1, r.getJSONArray("want").length())
            val f = phone.sync(JSONObject().put("files", JSONObject()).put("want", org.json.JSONArray(listOf(h)))); assertArrayEquals(png, android.util.Base64.decode(f.getJSONObject("files").getString(h), 0)); assertFalse(f.has("now"))
            // 1.3.0 kullanan telefon
            val old = phone.sync(JSONObject().put("name", "Eski").put("now", System.currentTimeMillis()).put("film", true).put("data", JSONObject().put("list", JSONObject().put("movie|z", JSONObject().put("t", System.currentTimeMillis()).put("v", MyList.json(p("z")))))))
            assertTrue(old.has("data")); assertTrue(app.mylist.has("movie", "z"))
        } finally { phone.close(); tv.stop() }
    }
    @Test fun backsUpPeople() {
        app.people.put(Person("", "Samul")); app.people.put(Person("e1", "Elif", "ay")); app.people.put(Person("k1", "Kilitli")); app.box("e1").mylist.toggle(p("b")); app.box("e1").favs.toggle("l:5"); app.box("k1").mylist.toggle(p("gizli")); app.setPin("k1", "1234"); app.setPin("e1", "5555"); app.gate.shutAll(); app.gate.check("e1", "5555")
        val t = Backup.save(app); assertFalse(t.contains("gizli")); assertFalse(t.contains("Kilitli")); assertFalse("şifre özeti yedekte yok", t.contains(app.gate.raw("e1"))); assertEquals(1, Backup.skipped(app).size)
        app.drop("e1"); app.drop("k1"); app.sync.forget(); Backup.load(app, t); assertEquals("Elif", app.people.get("e1")!!.name); assertEquals(listOf("b"), app.box("e1").mylist.state.value.map { it.id }); assertEquals(setOf("l:5"), app.box("e1").favs.state.value); assertNull(app.people.get("k1"))
    }
    @Test fun pictures() {
        Crop(2f, 0f, 1f).rect(400, 200).run { assertEquals(100, width()); assertEquals(0, left); assertEquals(200, bottom) }; Crop().rect(400, 200).run { assertEquals(100, left); assertEquals(200, width()) }; assertEquals(Crop(1.5f, .2f, .7f), Crop.of("abc;1.5;0.2;0.7"))
        assertTrue(Pics.moves("GIF89a.....".toByteArray())); assertFalse(Pics.moves("GIF".toByteArray())); assertFalse(Pics.moves(ByteArray(40)))
        val o = java.io.ByteArrayOutputStream(); android.graphics.Bitmap.createBitmap(300, 100, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o)
        val (h, a) = app.pics.face(o.toByteArray()); assertTrue(h.startsWith("#")); assertEquals("", a); assertEquals(384 to 384, app.pics.size(app.pics.file(h.drop(1))!!.readBytes()))
        assertEquals("H24", com.armageddon.play.ui.initials("Haber 24")); assertEquals("M", com.armageddon.play.ui.initials("Mavi TV")); assertEquals("T", com.armageddon.play.ui.initials("TV"))
    }
    @Test fun qr() {
        val m = Qr.make("http://192.168.100.100:48300/#482916"); assertEquals(29, m.size)
        File("build/shots").mkdirs(); File("build/shots/qr.txt").writeText(m.joinToString("\n") { r -> r.joinToString("") { if (it) "1" else "0" } }); assertThrows(IllegalArgumentException::class.java) { Qr.make("x".repeat(54)) }
    }

    @Test fun panel() {
        val added = ArrayList<Any>(); var sub: String? = null
        val p = WebPanel(app, InetAddress.getByName("127.0.0.1"), object : WebPanel.Desk { override fun find(url: String): Any = if (url == "a") add1 else throw NotAnAddon(); override fun add(x: Any) { added += x; app.addons.put(x as Addon) }; override fun play(url: String, title: String) {}; override fun subtitle(name: String, data: ByteArray): Boolean { sub = name + String(data); return true }; override fun install(r: Repo, ids: List<String>, on: Boolean) {} })
        p.start(); val home = p.home; var tok = ""
        fun raw(path: String, body: ByteArray?, host: String? = null, origin: String? = null): Pair<Int, String> = java.net.Socket("127.0.0.1", p.port.value).use { s ->
            val h = "${if (body == null) "GET" else "POST"} $path HTTP/1.1\r\nHost: ${host ?: home.removePrefix("http://")}\r\n" + (origin?.let { "Origin: $it\r\n" } ?: "") + "X-Kod: $tok\r\nContent-Length: ${body?.size ?: 0}\r\n\r\n"
            s.getOutputStream().write(h.toByteArray() + (body ?: ByteArray(0))); val r = String(s.getInputStream().readBytes()); r.substringAfter(' ').take(3).toInt() to r.substringAfter("\r\n\r\n")
        }
        fun api(o: String) = raw("/api", o.toByteArray()).let { (c, b) -> if (c == 200) JSONObject(b) else JSONObject().put("code", c) }
        try {
            raw("/", null).let { (c, b) -> assertEquals(200, c); assertTrue(b.contains("lang=\"")); assertFalse(b.contains("{{")) }
            assertEquals("başka adla gelen istek", 403, raw("/", null, host = "kotu.site").first); assertEquals(403, raw("/api", "{}".toByteArray(), origin = "http://kotu.site").first); assertEquals(404, raw("/etc/passwd", null).first)
            assertEquals(401, api("""{"c":"state"}""").getInt("code")); assertEquals(401, raw("/api/file?kind=live&name=x", ByteArray(3)).first); assertTrue(api("""{"c":"login","code":"000000"}""").has("error") || p.code.value == "000000")
            tok = api("""{"c":"login","code":"${p.code.value}"}""").getString("token")
            val id = api("""{"c":"find","u":"a"}""").run { assertEquals("A", getString("n")); getString("id") }; assertTrue(api("""{"c":"find","u":"yok"}""").has("error")); assertTrue(api("""{"c":"add","id":"$id"}""").getBoolean("ok")); assertEquals(1, added.size); assertTrue(api("""{"c":"add","id":"$id"}""").has("error"))
            assertEquals(200, raw("/api/file?kind=live&name=Benim.m3u", "#EXTM3U\n#EXTINF:-1,A\nhttp://a/1".toByteArray()).first); raw("/api/file?kind=sub&name=a%20b.srt", "x".toByteArray()); assertEquals("a b.srtx", sub); assertTrue(JSONObject(raw("/api/file?kind=sub&name=a.exe", "x".toByteArray()).second).has("error"))
            api("""{"c":"state"}""").run { assertEquals("Benim", getJSONArray("live").getJSONObject(0).getString("n")); assertEquals("A", getJSONArray("addons").getJSONObject(0).getString("n")); assertFalse(getBoolean("locked")) }
            // Kilitli profil: şifre girilene kadar ne görünür ne değişir
            app.locks.set(true, "1234"); api("""{"c":"state"}""").run { assertTrue(getBoolean("locked")); assertFalse(has("addons")) }; assertTrue(api("""{"c":"remove","k":"addon","u":"${add1.url}"}""").getBoolean("locked")); assertEquals(1, app.addons.all.value.size); assertTrue(api("""{"c":"backup"}""").getBoolean("locked")); assertTrue(api("""{"c":"unlock","pin":"0000"}""").has("error")); assertTrue(api("""{"c":"unlock","pin":"1234"}""").getBoolean("ok")); assertTrue(api("""{"c":"state"}""").has("addons"))
            // Beş yanlış denemede şifre değişir, bağlı olan da düşer
            val old = p.code.value; repeat(5) { api("""{"c":"login","code":"x"}""") }; assertNotEquals(old, p.code.value); assertEquals(401, api("""{"c":"state"}""").getInt("code"))
        } finally { p.stop() }
    }
    @Test fun linkSyncs() {
        val got = ArrayList<JSONObject>(); val tv = TvLink(app, {}, { o -> got += o; JSONObject().put("now", 5).put("data", JSONObject().put("x", "y".repeat(5_000_000))) }) { TvState() }
        tv.start(); tv.newCode(); val ph = PhoneLink(app)
        try { ph.connect("127.0.0.1", tv.port.value, null, tv.code.value); assertEquals(1, ph.paired); val r = ph.sync(JSONObject().put("name", "Tel")); assertEquals(5, r.getInt("now")); assertEquals("Tel", got[0].getString("name")); assertFalse(ph.send("ping").playing); ph.close(); ph.connect("127.0.0.1", tv.port.value, tv.myId, null); ph.sync(JSONObject()); assertEquals(2, got.size) } finally { ph.close(); tv.stop() }
    }
}
