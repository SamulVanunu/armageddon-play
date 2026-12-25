package com.armageddon.play.play

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.media.audiofx.Equalizer
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import com.armageddon.play.App
import com.armageddon.play.MainActivity
import com.armageddon.play.R
import com.armageddon.play.data.Item

val EQ_FREQ = listOf(31, 63, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
class Preset(val name: Int, vararg val v: Float)
val EQ_PRESETS = listOf(
    Preset(R.string.eq_flat, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), Preset(R.string.eq_bass, 7f, 6f, 5f, 3f, 1f, 0f, 0f, 0f, 0f, 0f), Preset(R.string.eq_treble, 0f, 0f, 0f, 0f, 0f, 1f, 3f, 5f, 6f, 7f),
    Preset(R.string.eq_vocal, -3f, -2f, -1f, 1f, 3f, 5f, 5f, 3f, 1f, 0f), Preset(R.string.eq_rock, 5f, 4f, 3f, 1f, -1f, -1f, 1f, 3f, 4f, 5f), Preset(R.string.eq_pop, -1f, 0f, 2f, 4f, 5f, 4f, 2f, 0f, -1f, -1f), Preset(R.string.eq_night, -6f, -4f, -2f, 0f, 2f, 3f, 3f, 2f, 0f, -2f),
)

/** Ekran kapalıyken de çalan müzik servisi. Bildirim, kilit ekranı ve kulaklık düğmeleri buradan yürür. */
@OptIn(UnstableApi::class)
class MusicService : MediaSessionService() {
    private var session: MediaSession? = null
    private var eq: Equalizer? = null
    private var eqFor = 0

    override fun onCreate() {
        super.onCreate()
        val p = ExoPlayer.Builder(this).setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL).build()
        p.addListener(object : Player.Listener { override fun onAudioSessionIdChanged(id: Int) = sound(id); override fun onPlaybackStateChanged(s: Int) { if (s == Player.STATE_READY) sound(p.audioSessionId) } })
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).setAction(MainActivity.NOW_PLAYING).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, p).setSessionActivity(open).build()
        self = this
    }
    /** Telefonun ekolayzeri kaç bantlıysa ayar ona uydurulur. */
    fun sound(id: Int = eqFor) {
        if (id == 0) return
        val s = (application as App).prefs.value
        runCatching {
            if (eq == null || eqFor != id) { eq?.release(); eq = Equalizer(0, id); eqFor = id }
            val e = eq!!
            e.enabled = s.eqOn
            if (s.eqOn) { val (lo, hi) = e.bandLevelRange; for (b in 0 until e.numberOfBands) { val f = e.getCenterFreq(b.toShort()) / 1000; e.setBandLevel(b.toShort(), (gain(s.eq, f) * 100).toInt().coerceIn(lo.toInt(), hi.toInt()).toShort()) } }
        }
    }
    override fun onGetSession(c: MediaSession.ControllerInfo) = session
    override fun onTaskRemoved(i: Intent?) { val p = session?.player; if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf() }
    override fun onDestroy() { self = null; eq?.release(); session?.run { player.release(); release() }; session = null; super.onDestroy() }

    companion object {
        @Volatile var self: MusicService? = null
        fun gain(v: List<Float>, hz: Int): Float {
            if (hz <= EQ_FREQ.first()) return v.first(); if (hz >= EQ_FREQ.last()) return v.last()
            val i = EQ_FREQ.indexOfLast { it <= hz }; val a = EQ_FREQ[i]; val b = EQ_FREQ[i + 1]
            val t = (kotlin.math.ln(hz.toFloat() / a) / kotlin.math.ln(b.toFloat() / a)); return v[i] + (v[i + 1] - v[i]) * t
        }
    }
}

/** Ekranların müzik servisiyle konuştuğu yer. */
class Music(private val app: App) {
    var current by mutableStateOf<Item?>(null); private set
    var playing by mutableStateOf(false); private set
    var position by mutableLongStateOf(0L); private set
    var duration by mutableLongStateOf(0L); private set
    var queue by mutableStateOf<List<Item>>(emptyList()); private set
    var index by mutableIntStateOf(0); private set
    var shuffle by mutableStateOf(false); private set
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF); private set
    private var c: MediaController? = null
    private var waiting = ArrayList<(MediaController) -> Unit>()
    private var asked = false

    private fun with(f: (MediaController) -> Unit) {
        c?.let { if (it.isConnected) return f(it) }
        waiting += f
        if (asked) return
        asked = true
        val fut = MediaController.Builder(app, SessionToken(app, ComponentName(app, MusicService::class.java))).setListener(object : MediaController.Listener { override fun onDisconnected(x: MediaController) { c = null; current = null; playing = false } }).buildAsync()
        fut.addListener({
            asked = false
            runCatching { fut.get() }.onSuccess { x -> c = x; x.addListener(listener); sync(); waiting.toList().also { waiting.clear() }.forEach { it(x) } }.onFailure { waiting.clear() }
        }, app.mainExecutorCompat)
    }
    private val listener = object : Player.Listener {
        override fun onEvents(p: Player, e: Player.Events) = sync()
        override fun onPlayerError(e: PlaybackException) { app.say(R.string.track_failed); c?.let { if (it.hasNextMediaItem()) { it.seekToNextMediaItem(); it.prepare() } } }
    }
    private fun sync() {
        val x = c ?: return
        index = x.currentMediaItemIndex; current = queue.getOrNull(index).takeIf { x.mediaItemCount > 0 }; playing = x.isPlaying; shuffle = x.shuffleModeEnabled; repeat = x.repeatMode
        tick()
    }
    fun tick() { val x = c ?: return; position = x.currentPosition.coerceAtLeast(0); duration = x.duration.let { if (it == C.TIME_UNSET) current?.duration ?: 0 else it } }

    fun play(list: List<Item>, at: Int, mix: Boolean = false) {
        if (list.isEmpty()) return
        // Uzun kitaplıkta servise taşınan liste makul boyda kalsın.
        val from = if (list.size > 1000) (at - 200).coerceIn(0, list.size - 1000) else 0
        queue = if (list.size > 1000) list.subList(from, from + 1000) else list
        with { x ->
            x.shuffleModeEnabled = mix
            x.setMediaItems(queue.map { i -> MediaItem.Builder().setMediaId(i.key).setUri(uri(i)).setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri(i)).build())
                .setMediaMetadata(MediaMetadata.Builder().setTitle(i.title).setArtist(i.sub).setArtworkUri(i.art?.let(Uri::parse)).setIsPlayable(true).setIsBrowsable(false).build()).build() }, (at - from).coerceIn(queue.indices), 0)
            x.prepare(); x.play()
        }
    }
    private fun uri(i: Item) = if (i.url.startsWith("/")) Uri.fromFile(java.io.File(i.url)) else Uri.parse(i.url)
    fun toggle() = with { if (it.isPlaying) it.pause() else { if (it.playbackState == Player.STATE_ENDED) it.seekTo(0); it.prepare(); it.play() } }
    fun pause() { c?.pause() }
    fun next() = with { it.seekToNext() }
    fun prev() = with { it.seekToPrevious() }
    fun seek(ms: Long) = with { it.seekTo(ms); position = ms }
    fun jump(i: Int) = with { it.seekTo(i, 0); it.play() }
    fun mix() = with { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    fun loop() = with { it.repeatMode = when (it.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF } }
    fun stop() { c?.let { it.stop(); it.clearMediaItems() }; current = null; queue = emptyList(); playing = false }
}
