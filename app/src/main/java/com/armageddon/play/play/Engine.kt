package com.armageddon.play.play

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.armageddon.play.App
import com.armageddon.play.data.*
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.util.concurrent.Executors

data class Trk(val id: Int, val name: String, val tr: Boolean = false)
enum class Fit { FIT, FILL, STRETCH, R16_9, R4_3 }

/**
 * Video oynatıcısı. VLC çağrıları bekletebildiği için hepsi kendi sırasında çalışır; ekran yalnız buradaki durumu okur.
 */
class Engine(private val app: App) {
    var item by mutableStateOf<Item?>(null); private set
    var queue by mutableStateOf<List<Item>>(emptyList()); private set
    var index by mutableIntStateOf(0); private set
    var playing by mutableStateOf(false); private set
    var buffering by mutableStateOf(false); private set
    var position by mutableLongStateOf(0L); private set
    var duration by mutableLongStateOf(0L); private set
    var seekable by mutableStateOf(false); private set
    var error by mutableStateOf(false); private set
    var ended by mutableStateOf(false); private set
    var started by mutableStateOf(false); private set
    var audio by mutableStateOf<List<Trk>>(emptyList()); private set
    var texts by mutableStateOf<List<Trk>>(emptyList()); private set
    var audioId by mutableIntStateOf(-1); private set
    var textId by mutableIntStateOf(-1); private set
    var rate by mutableFloatStateOf(1f); private set
    var fit by mutableStateOf(Fit.FIT); private set
    var subDelay by mutableLongStateOf(0L); private set
    var audioDelay by mutableLongStateOf(0L); private set
    var portrait by mutableStateOf(false); private set
    /** Kaldığın yerden başladıysa o an; ekranda "baştan başla" düğmesi için. */
    var resumedAt by mutableLongStateOf(0L); private set
    var extraSubs by mutableStateOf<List<Sub>>(emptyList())
    /** A-B tekrarı; -1 seçilmedi demektir. */
    var loopA by mutableLongStateOf(-1L); private set
    var loopB by mutableLongStateOf(-1L); private set
    /** Basılı tutunca geçici 2x. */
    var fast by mutableStateOf(false); private set
    /** Yayın açılamadığında ya da bittiğinde çağrılır; true dönerse başka kaynak denenir, hata gösterilmez. */
    var onFail: ((Item) -> Boolean)? = null
    var onEnd: ((Item) -> Unit)? = null
    var hidden = false; private set

    private val main = Handler(Looper.getMainLooper())
    private val vlcThread = Executors.newSingleThreadExecutor { Thread(it, "vlc") }
    private var vlc: LibVLC? = null
    private var mp: MediaPlayer? = null
    private var made = ""
    private var fd: ParcelFileDescriptor? = null
    private var layout: VLCVideoLayout? = null
    @Volatile private var gen = 0
    private var served: String? = null
    private var smb: Smb? = null
    private var lastSave = 0L
    private val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var resumeOnFocus = false
    /** Donanım çözücüsü görüntü veremeyen yayınlar; bunlar yazılımla çözülür. */
    private val soft = HashSet<String>()
    private var pictures = 0
    private var tracksSeen = false

    private fun options(): List<String> {
        val s = app.prefs.value
        // Sorun ararken: adb shell setprop log.tag.ArmageddonPlay DEBUG
        val talk = if (android.util.Log.isLoggable("ArmageddonPlay", android.util.Log.DEBUG)) listOf("-vv") else emptyList()
        return talk + listOf("--no-video-title-show", "--audio-time-stretch", "--no-sub-autodetect-file", "--network-caching=1500", "--file-caching=1000", "--no-avcodec-hurry-up", "--http-reconnect",
            "--freetype-rel-fontsize=${s.subSize.rel}", "--freetype-color=${s.subColor}", "--freetype-bold", "--freetype-outline-thickness=4",
            "--freetype-background-opacity=${if (s.subBox) 160 else 0}", "--freetype-background-color=0", "--sub-margin=${s.subUp * 40}",
            // Eski altyazılar UTF-8 değildir. Türkçede kullanılan kodlama öntanımlıdır.
            "--subsdec-encoding=${s.subCharset.ifEmpty { "Windows-1254" }}")
    }

    private fun player(): MediaPlayer {
        val o = options().joinToString("|")
        mp?.let { if (made == o) return it }
        val old = mp; val oldVlc = vlc
        if (old != null) { main.post { runCatching { old.detachViews() } }; runCatching { old.setEventListener(null); old.stop(); old.release(); oldVlc?.release() } }
        val v = LibVLC(app, ArrayList(options())).apply { setUserAgent("Armageddon Play", "ArmageddonPlay/" + com.armageddon.play.BuildConfig.VERSION_NAME) }
        val p = MediaPlayer(v)
        vlc = v; mp = p; made = o
        p.setEventListener { e -> if (p === mp) event(e) }
        main.post { layout?.let { attachNow(it) } }
        return p
    }

    fun open(list: List<Item>, at: Int, from: Long? = null) {
        if (list.isEmpty()) return
        save()
        queue = list; index = at.coerceIn(list.indices)
        load(list[index], from)
    }
    private fun load(i: Item, from: Long?) {
        val g = ++gen
        item = i; playing = false; buffering = true; error = false; ended = false; started = false; position = 0; duration = i.duration; seekable = false
        audio = emptyList(); texts = emptyList(); audioId = -1; textId = -1; subDelay = 0; audioDelay = 0; extraSubs = emptyList(); portrait = false; loopA = -1; loopB = -1; fast = false; recalled = false
        series = SeriesPrefs.key(i); series?.let { rate = app.series.get(it).speed } ?: run { rate = 1f }
        main.removeCallbacks(slow); if (i.online && (!i.live || i.meta != null)) main.postDelayed(slow, if (i.live) 30_000 else 40_000)
        val start = from ?: app.watch.get(i.key)?.position ?: 0L
        resumedAt = if (from == null) start else 0
        position = start
        focus()
        val hw = app.prefs.value.hardware && i.key !in soft
        pictures = 0; tracksSeen = false
        main.removeCallbacks(blind); main.removeCallbacks(stuck); if (hw) main.postDelayed(stuck, 10_000)
        vlcThread.execute {
            if (g != gen) return@execute
            try {
                val p = player()
                close()
                val m = media(i)
                m.setHWDecoderEnabled(hw, false)
                if (start > 0) m.addOption(":start-time=${start / 1000.0}")
                i.ua?.let { m.addOption(":http-user-agent=$it") }
                i.referer?.let { m.addOption(":http-referrer=$it") }
                p.media = m; m.release()
                p.play()
                applyEq(p)
                if (rate != 1f && !i.live) p.rate = rate
                subsFor(i).forEachIndexed { n, s -> p.addSlave(IMedia.Slave.Type.Subtitle, uri(s.url), n == 0) }
            } catch (t: Throwable) { android.util.Log.w("ArmageddonPlay", "açılamadı", t); main.post { if (g == gen) fail() } }
        }
    }
    private var series: String? = null; private var recalled = false
    private fun fail() { main.removeCallbacks(slow); playing = false; val i = item ?: return; if (!started && onFail?.invoke(i) == true) { error = false; buffering = true } else { error = true; buffering = false } }
    /** Hiç başlamayan yayın da açılamamış sayılır. */
    private val slow = Runnable { if (!started && !error && item != null) { if (onFail?.invoke(item!!) == true) buffering = true else main.postDelayed({ if (!started && !error) { error = true; buffering = false } }, 20_000) } }
    fun giveUp() { if (!started) { error = true; buffering = false } }
    /** Aynı film başka kaynaktan, aynı yerden sürer. */
    fun swap(i: Item) { val p = position; if (started) save(); queue = queue.mapIndexed { n, x -> if (n == index) i else x }.ifEmpty { listOf(i) }; load(i, if (i.live) 0 else p) }
    private fun recall(l: List<Trk>, a: List<Trk>) {
        val k = series ?: return; if (recalled || (l.isEmpty() && a.isEmpty())) return
        recalled = true; val s = app.series.get(k)
        s.audio?.let { n -> a.firstOrNull { it.name == n }?.let { if (it.id != audioId) { audioId = it.id; vlcThread.execute { mp?.setAudioTrack(it.id) } } } }
        s.text?.let { n -> if (n == "-") { textId = -1; vlcThread.execute { mp?.setSpuTrack(-1) } } else l.firstOrNull { it.name == n }?.let { if (it.id != textId) { textId = it.id; vlcThread.execute { mp?.setSpuTrack(it.id) } } } }
        // Kayıtlı seçim yoksa: Türkçe ses/dublaj varsa onu, yoksa Türkçe altyazıyı kendiliğinden seç.
        if (app.prefs.value.autoTrAudio && app.lang == "tr") {
            if (s.audio == null && a.size > 1) a.firstOrNull { it.tr }?.let { if (it.id != audioId) { audioId = it.id; vlcThread.execute { mp?.setAudioTrack(it.id) } } }
            if (s.text == null && textId < 0 && a.none { it.tr && it.id == audioId }) l.firstOrNull { it.tr }?.let { if (it.id != textId) { textId = it.id; vlcThread.execute { mp?.setSpuTrack(it.id) } } }
        }
    }
    private fun uri(u: String): Uri = if (u.startsWith("/")) Uri.fromFile(File(u)) else Uri.parse(u)

    private fun media(i: Item): Media {
        val v = vlc!!
        val u = i.url
        if (i.headers.isNotEmpty() && u.startsWith("http")) {
            val all = i.headers + listOfNotNull(i.ua?.let { "User-Agent" to it }, i.referer?.let { "Referer" to it })
            return Media(v, Uri.parse(app.local.relay(u, all).also { served = it }))
        }
        Smb.split(u)?.let { (id, path) ->
            val c = app.computers.get(id) ?: throw java.io.IOException("computer")
            val s = Smb(c).also { smb = it }
            val n = s.size(path)
            val web = app.local.add(object : Source { override val name = path.substringAfterLast('/'); override val size = n; override fun open(from: Long) = s.read(path, from) })
            served = web
            return Media(v, Uri.parse(web))
        }
        if (u.startsWith("content:")) return app.contentResolver.openFileDescriptor(Uri.parse(u), "r")!!.let { fd = it; Media(v, it.fileDescriptor) }
        if (u.startsWith("/") && !File(u).canRead() && i.art?.startsWith("content:") == true) return app.contentResolver.openFileDescriptor(Uri.parse(i.art), "r")!!.let { fd = it; Media(v, it.fileDescriptor) }
        return Media(v, uri(u))
    }
    private fun close() { runCatching { fd?.close() }; fd = null; served?.let { app.local.remove(it) }; served = null; smb?.close(); smb = null }

    /** Yanındaki altyazılar. Yazı kodlamasını VLC çözer. */
    private fun subsFor(i: Item): List<Sub> {
        val lang = app.lang
        val l = when {
            i.live || i.audio -> emptyList()
            i.url.startsWith("/") -> Subs.beside(i.url)
            i.url.startsWith("smb:") -> runCatching {
                val (_, path) = Smb.split(i.url)!!; val dir = path.substringBeforeLast('/'); val n = path.substringAfterLast('/')
                val s = smb!!
                Subs.match(n, s.list(dir).filter { !it.dir }.map { it.name }).take(6).map { x ->
                    val f = File(app.subDir, "%08x_%s".format((i.url + x).hashCode(), x)); if (!f.isFile) s.read("$dir/$x", 0).use { a -> f.outputStream().use { a.copyTo(it) } }
                    Sub(x, f.path, Subs.lang(n, x))
                }
            }.getOrDefault(emptyList())
            else -> i.subs.take(8).mapNotNull { fetch(it) }
        }
        return listOfNotNull(app.submem.get(i.key)) + l.sortedByDescending { it.lang != null && sameLang(it.lang, lang) }
    }
    private fun fetch(s: Sub): Sub? = runCatching {
        val ext = extOf(s.url.substringBefore('?')).takeIf { it in SUB_EXT } ?: "srt"
        val tag = s.lang?.filter { it.isLetterOrDigit() }?.take(6) ?: "x"
        val f = File(app.subDir, "%08x.%s.%s".format(s.url.hashCode(), tag, ext))
        if (!f.isFile) Net.file(s.url, f, 8L shl 20)
        s.copy(url = f.path)
    }.getOrNull()

    /** Seçilen dosyayı ya da eklentinin altyazısını filme ekler. */
    fun addSub(s: Sub) { val g = gen; vlcThread.execute { val r = if (s.url.startsWith("http")) fetch(s) else s; if (r != null && g == gen) mp?.addSlave(IMedia.Slave.Type.Subtitle, uri(r.url), true) else if (r == null) app.say(com.armageddon.play.R.string.sub_failed) } }

    private fun event(e: MediaPlayer.Event) {
        val p = mp ?: return
        when (e.type) {
            MediaPlayer.Event.Buffering -> buffering = e.buffering < 100f
            MediaPlayer.Event.Playing -> { main.removeCallbacks(slow); playing = true; started = true; error = false; ended = false; buffering = false; tracks(); main.removeCallbacks(blind); main.postDelayed(blind, 6000) }
            MediaPlayer.Event.Paused -> playing = false
            MediaPlayer.Event.TimeChanged -> { position = e.timeChanged; if (loopB > loopA && loopA >= 0 && position >= loopB) seek(loopA); buffering = false; val n = System.currentTimeMillis(); if (n - lastSave > 5000) { lastSave = n; save() } }
            MediaPlayer.Event.LengthChanged -> if (e.lengthChanged > 0) duration = e.lengthChanged
            MediaPlayer.Event.SeekableChanged -> seekable = e.seekable
            MediaPlayer.Event.ESAdded, MediaPlayer.Event.ESDeleted, MediaPlayer.Event.ESSelected -> { tracksSeen = true; tracks() }
            MediaPlayer.Event.Vout -> { pictures = maxOf(pictures, e.voutCount); if (e.voutCount > 0) runCatching { p.currentVideoTrack?.let { t -> if (t.width > 0) { val turned = t.orientation == IMedia.VideoTrack.Orientation.LeftBottom || t.orientation == IMedia.VideoTrack.Orientation.RightTop; portrait = (t.height > t.width) != turned } } }; Unit }
            MediaPlayer.Event.EndReached -> end()
            MediaPlayer.Event.EncounteredError -> fail()
        }
    }
    /** Ses var, görüntü yok: çözücü bozuk demektir. Aynı yerden yazılımla sürdürülür. */
    private val blind = Runnable {
        val i = item ?: return@Runnable
        if (playing && pictures == 0 && i.key !in soft && app.prefs.value.hardware && runCatching { mp?.videoTracksCount ?: 0 }.getOrDefault(0) > 0) { soft += i.key; load(i, if (i.live) 0 else position) }
    }

    /** Dosya okundu ama çözücü hiç yanıt vermiyor. Kilitlenen oynatıcı kenara bırakılır, yenisi yazılımla açar. */
    private val stuck: Runnable = Runnable {
        val i = item ?: return@Runnable
        if (started || error || i.key in soft) return@Runnable
        // Ağdan gelen yayında önce yayının geldiğinden emin ol; yavaş internet çözücü sorunu değildir.
        if (!tracksSeen && i.online) { main.postDelayed(stuck, 5_000); return@Runnable }
        soft += i.key
        val old = mp; mp = null; made = ""
        runCatching { old?.setEventListener(null); old?.detachViews() }
        Thread({ runCatching { old?.stop(); old?.release() } }, "vlc-old").apply { isDaemon = true }.start()
        load(i, if (i.live) 0 else position)
    }

    private fun end() {
        playing = false; buffering = false
        val i = item ?: return
        if (i.live) { if (!started && i.meta != null) fail() else load(i, 0); return }
        position = duration; save()
        // Görüntüsü hiç gelmeden biten yayın aslında açılamamıştır.
        if (duration == 0L && !started) { fail(); return }
        if (index < queue.lastIndex && app.prefs.value.autoNext && !app.sleep.endOfVideo) go(1) else { ended = true; if (app.sleep.endOfVideo) app.sleep.cancel() else onEnd?.invoke(i) }
    }
    private fun tracks() {
        val p = mp ?: return
        runCatching {
            audio = p.audioTracks.orEmpty().filter { it.id >= 0 }.map { Trk(it.id, named(it.name), isTr(it.name)) }; audioId = p.audioTrack
            texts = p.spuTracks.orEmpty().filter { it.id >= 0 }.map { Trk(it.id, named(it.name), isTr(it.name)) }; textId = p.spuTrack
        }
        if (started) recall(texts, audio)
    }

    /** Parça adı Türkçe mi: VLC'nin "[Turkish]" dil etiketi ya da addaki "türkçe/dublaj/yerli". */
    private fun isTr(n: String): Boolean {
        val lang = Regex("\\[(.+)]$").find(n)?.groupValues?.get(1)?.let { foldText(it) }
        if (lang != null && (lang.startsWith("turk") || lang == "tr" || lang == "tur")) return true
        val f = foldText(n)
        return f.contains("turkce") || f.contains("turkish") || f.contains("dublaj") || f.contains("yerli")
    }

    /** VLC "Track 1 - [Turkish]" der; dili uygulamanın diliyle gösterilir. */
    private fun named(n: String): String {
        val l = Regex("\\[(.+)]$").find(n)?.groupValues?.get(1)
        if (l != null) { val loc = java.util.Locale.forLanguageTag(app.lang); val hit = java.util.Locale.getISOLanguages().firstOrNull { java.util.Locale.forLanguageTag(it).getDisplayLanguage(java.util.Locale.ENGLISH).equals(l, true) }; val own = n.substringBefore(" - [").takeIf { !it.matches(Regex("Track \\d+")) }; return listOfNotNull(hit?.let { java.util.Locale.forLanguageTag(it).getDisplayLanguage(loc).replaceFirstChar { c -> c.uppercase(loc) } } ?: l, own).joinToString(" • ") }
        return if (app.lang == "tr") n.replace(Regex("^Track (\\d+)"), "Parça $1") else n
    }

    fun save() { val i = item ?: return; if (duration > 0 && (started || ended)) app.watch.save(i, position, duration) }
    fun toggle() { if (ended) { load(item ?: return, 0); return }; if (playing) pause() else resume() }
    fun pause() { save(); vlcThread.execute { mp?.let { if (it.isPlaying) it.pause() } } }
    fun resume() { focus(); vlcThread.execute { mp?.play() } }
    fun seek(ms: Long) {
        if (item?.live == true && !seekable) return
        if (ended) { load(item ?: return, ms); return }
        val t = ms.coerceIn(0, if (duration > 0) (duration - 500).coerceAtLeast(0) else ms.coerceAtLeast(0)); position = t; resumedAt = 0
        vlcThread.execute { mp?.time = t }
    }
    fun go(d: Int) { val n = index + d; if (n in queue.indices) { save(); index = n; load(queue[n], null) } }
    /** Canlı TV'de baştan sona dolaşır. */
    fun zap(d: Int) { if (queue.size > 1) { index = (index + d + queue.size) % queue.size; load(queue[index], 0) } }
    fun jump(i: Int) { if (i in queue.indices) { save(); index = i; load(queue[i], null) } }
    fun retry() { item?.let { load(it, position.takeIf { p -> p > 0 && !it.live }) } }
    fun restart() { resumedAt = 0; seek(0) }
    fun pickAudio(id: Int) { audioId = id; series?.let { k -> app.series.set(k) { it.copy(audio = audio.firstOrNull { t -> t.id == id }?.name) } }; vlcThread.execute { mp?.setAudioTrack(id) } }
    fun pickText(id: Int) { textId = id; series?.let { k -> app.series.set(k) { it.copy(text = if (id < 0) "-" else texts.firstOrNull { t -> t.id == id }?.name) } }; vlcThread.execute { mp?.setSpuTrack(id) } }
    fun fast(on: Boolean) { if (on == fast || item?.live == true) return; fast = on; val r = if (on) 2f else rate; vlcThread.execute { mp?.rate = r } }
    fun loop() { when { loopA < 0 -> loopA = position; loopB < 0 && position > loopA + 500 -> loopB = position; else -> { loopA = -1; loopB = -1 } } }
    /** Ekran kapalıyken yalnız ses sürer. */
    fun hide() { hidden = true; layout?.let { runCatching { mp?.detachViews() } }; vlcThread.execute { runCatching { mp?.setVideoTrackEnabled(false) } } }
    fun unhide() { if (!hidden) return; hidden = false; layout?.let { attachNow(it) }; vlcThread.execute { runCatching { mp?.setVideoTrackEnabled(true) } } }
    /** Oynayan dosyanın teknik bilgisi: ad ve değer. */
    fun info(): List<Pair<Int, String>> = runCatching {
        val p = mp ?: return emptyList(); val v = p.currentVideoTrack; val m = p.media as? Media
        val a = m?.let { x -> (0 until x.trackCount).mapNotNull { x.getTrack(it) as? IMedia.AudioTrack } }.orEmpty().let { l -> l.firstOrNull { it.id == p.audioTrack } ?: l.firstOrNull() }
        val st = m?.stats; m?.release()

        listOfNotNull(
            v?.takeIf { it.width > 0 }?.let { com.armageddon.play.R.string.info_picture to "${it.width} × ${it.height}" + if (it.frameRateDen > 0 && it.frameRateNum > 0) " • %.0f fps".format(it.frameRateNum.toDouble() / it.frameRateDen) else "" },
            v?.codec?.let { com.armageddon.play.R.string.info_video to it }, a?.let { com.armageddon.play.R.string.info_audio to listOfNotNull(it.codec, it.channels.takeIf { c -> c > 0 }?.let { c -> if (c == 6) "5.1" else if (c == 8) "7.1" else if (c == 2) "2.0" else "$c" }, it.rate.takeIf { r -> r > 0 }?.let { r -> "${r / 1000} kHz" }).joinToString(" • ") },
            st?.let { com.armageddon.play.R.string.info_speed to "%.1f Mbit/sn".format(maxOf(it.inputBitrate, it.demuxBitrate) * 8) }, item?.url?.let { com.armageddon.play.R.string.info_place to if (item!!.online) (Uri.parse(it).host ?: "") else it.substringAfterLast('/') },
        )
    }.getOrDefault(emptyList())
    fun surface(): android.view.SurfaceView? {
        fun find(v: android.view.View?): android.view.SurfaceView? = when (v) { is android.view.SurfaceView -> v.takeIf { it.isShown && it.width > 1 }; is android.view.ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }; else -> null }
        return find(layout)
    }
    fun speed(r: Float) { rate = r; series?.let { k -> app.series.set(k) { it.copy(speed = r) } }; vlcThread.execute { mp?.rate = r } }
    fun delaySub(ms: Long) { subDelay = ms; vlcThread.execute { mp?.setSpuDelay(ms * 1000) } }
    fun delayAudio(ms: Long) { audioDelay = ms; vlcThread.execute { mp?.setAudioDelay(ms * 1000) } }
    fun scale(f: Fit) { fit = f; runCatching { mp?.videoScale = type(f) } }
    private fun type(f: Fit) = when (f) { Fit.FIT -> MediaPlayer.ScaleType.SURFACE_BEST_FIT; Fit.FILL -> MediaPlayer.ScaleType.SURFACE_FIT_SCREEN; Fit.STRETCH -> MediaPlayer.ScaleType.SURFACE_FILL; Fit.R16_9 -> MediaPlayer.ScaleType.SURFACE_16_9; Fit.R4_3 -> MediaPlayer.ScaleType.SURFACE_4_3 }

    /** Altyazı görünümü değişince motor yeniden kurulur ve aynı yerden sürer. */
    fun restyle() { val i = item ?: return; if (options().joinToString("|") != made) { val p = position; val a = audioId; load(i, p); main.postDelayed({ if (a >= 0 && item === i) pickAudio(a) }, 1500) } }
    fun equalize() { vlcThread.execute { mp?.let { applyEq(it) } } }
    private fun applyEq(p: MediaPlayer) {
        val s = app.prefs.value
        runCatching { p.setEqualizer(if (!s.eqOn) null else MediaPlayer.Equalizer.create().apply { preAmp = 6f; s.eq.forEachIndexed { i, v -> setAmp(i, v) } }) }
    }

    fun attach(l: VLCVideoLayout) { layout = l; if (mp != null) attachNow(l) }
    private fun attachNow(l: VLCVideoLayout) { val p = mp ?: return; runCatching { if (p.vlcVout.areViewsAttached()) p.detachViews(); p.attachViews(l, null, true, false); p.videoScale = type(fit) }; wake(l) }
    /** Eski Android görüntü yüzeyini ancak ekran yeniden çizilince oluşturur; durağan ekranda çizim istenir. */
    private fun wake(l: VLCVideoLayout) { for (t in longArrayOf(30, 120, 400, 1200)) main.postDelayed({ if (layout === l) { l.requestLayout(); l.invalidate(); l.rootView.invalidate() } }, t) }
    fun detach(l: VLCVideoLayout) { if (layout === l) { layout = null; runCatching { mp?.detachViews() } } }
    fun relayout() { runCatching { mp?.updateVideoSurfaces() } }

    fun stop() {
        main.removeCallbacks(blind); main.removeCallbacks(stuck); main.removeCallbacks(slow); hidden = false
        save(); gen++; item = null; playing = false; queue = emptyList(); app.local.let { }
        unfocus()
        vlcThread.execute { runCatching { mp?.stop() }; close() }
    }
    fun state() = TvState(playing, position, duration, item?.title.orEmpty(), ended || item == null, error)

    private val listener = AudioManager.OnAudioFocusChangeListener { c ->
        when (c) {
            AudioManager.AUDIOFOCUS_LOSS -> { resumeOnFocus = false; if (playing) pause() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> if (playing) { resumeOnFocus = true; pause() }
            AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocus) { resumeOnFocus = false; resume() }
        }
    }
    private val req by lazy { if (Build.VERSION.SDK_INT >= 26) AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()).setOnAudioFocusChangeListener(listener, main).build() else null }
    @Suppress("DEPRECATION") private fun focus() { if (Build.VERSION.SDK_INT >= 26) am.requestAudioFocus(req!!) else am.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) }
    @Suppress("DEPRECATION") private fun unfocus() { if (Build.VERSION.SDK_INT >= 26) am.abandonAudioFocusRequest(req!!) else am.abandonAudioFocus(listener) }

    companion object {
        private val same = listOf(setOf("tr", "tur"), setOf("en", "eng"), setOf("de", "ger", "deu"), setOf("fr", "fre", "fra"), setOf("es", "spa"), setOf("ar", "ara"), setOf("ru", "rus"))
        fun sameLang(a: String, b: String): Boolean { val x = a.lowercase().take(3).trimEnd('-', '_'); val y = b.lowercase(); return x == y || same.any { x in it && y in it } }
    }
}
