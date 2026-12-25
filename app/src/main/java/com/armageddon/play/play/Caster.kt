package com.armageddon.play.play

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.armageddon.play.App
import com.armageddon.play.MainActivity
import com.armageddon.play.R
import com.armageddon.play.data.*
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.concurrent.Executors

/** Telefondaki videoyu TV'de oynatır: TV dosyayı telefondan akıtır, telefon kumanda olur. */
class Caster(private val app: App) {
    val link by lazy { PhoneLink(app) }
    var tv by mutableStateOf<String?>(null); private set
    var item by mutableStateOf<Item?>(null); private set
    var state by mutableStateOf(TvState()); private set
    private var server: MediaServer? = null
    private val ex = Executors.newSingleThreadExecutor { Thread(it, "caster") }
    @Volatile private var alive = false
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** Ağ işidir; arka planda çağrılır. */
    fun connect(d: TvDevice, code: String?) { val n = link.connect(d.host, d.port, d.id, code); main.post { tv = n.ifEmpty { d.name } } }

    fun play(i: Item, from: Long) {
        val lan = lanAddress() ?: throw java.io.IOException("no wifi")
        server?.stop()
        val s = MediaServer(lan).also { server = it }
        val web = when {
            i.online -> i.url
            i.url.startsWith("smb:") -> { val (id, path) = Smb.split(i.url)!!; val b = Smb(app.computers.get(id)!!); val n = b.size(path); s.add(object : Source { override val name = path.substringAfterLast('/'); override val size = n; override fun open(from: Long) = b.read(path, from); override fun close() = b.close() }) }
            else -> s.add(local(i))
        }
        val subs = if (i.url.startsWith("/")) Subs.beside(i.url).take(4).map { val f = File(it.url); it.copy(url = s.add(FileSource(f))) } else i.subs
        val o = i.copy(url = web, subs = subs, art = i.art?.takeIf { it.startsWith("http") }).toJson().put("pos", from)
        link.send("play", o)
        main.post { item = i; state = TvState(true, from, i.duration, i.title) }
        ContextCompat.startForegroundService(app, Intent(app, CastService::class.java))
        if (!alive) { alive = true; ex.execute(::watch) }
    }
    private class FileSource(val f: File) : Source { override val name = f.name; override val size = f.length(); override fun open(from: Long): InputStream = java.io.FileInputStream(f).also { it.channel.position(from) } }
    private fun local(i: Item): Source {
        val f = File(i.url)
        if (i.url.startsWith("/") && f.canRead()) return FileSource(f)
        val u = Uri.parse(if (i.url.startsWith("content:")) i.url else i.art ?: i.url)
        val n = app.contentResolver.openFileDescriptor(u, "r")!!.use { it.statSize }
        return object : Source {
            override val name = i.title + ".mp4"; override val size = n
            override fun open(from: Long): InputStream = android.os.ParcelFileDescriptor.AutoCloseInputStream(app.contentResolver.openFileDescriptor(u, "r")!!).also { it.channel.position(from) }
        }
    }
    private fun watch() {
        var seen = false; var quiet = 0
        while (alive) {
            Thread.sleep(1000)
            val r = runCatching { link.send("ping") }.getOrNull()
            if (r == null) { stopped(); return }
            main.post { if (alive) state = r }
            if (r.position > 0) seen = true
            if (r.ended && seen && ++quiet > 3) { stopped(); return } else if (!r.ended) quiet = 0
        }
    }
    /** Telefondaki altyazı dosyasını TV'de oynayan filme gönderir. */
    fun subtitle(u: Uri) {
        val n = app.contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "altyazi.srt"
        val b = app.contentResolver.openInputStream(u)!!.use { it.readBytes() }; if (b.size > 8 shl 20) throw TooBig()
        val s = server ?: throw java.io.IOException("closed")
        link.send("sub", JSONObject().put("name", n).put("url", s.add(object : Source { override val name = n; override val size = b.size.toLong(); override fun open(from: Long): InputStream = b.inputStream().also { it.skip(from) } })))
    }
    fun command(c: String, v: Long = 0) { Thread { runCatching { val r = link.send(c, JSONObject().put("v", v)); main.post { state = r } } }.start() }
    fun stop() { Thread { runCatching { link.send("stop") }; stopped() }.start() }
    private fun stopped() { alive = false; link.close(); server?.stop(); server = null; main.post { item = null; tv = null; state = TvState() }; app.stopService(Intent(app, CastService::class.java)) }
}

/** TV'de oynarken telefon uykuya geçip akışı kesmesin diye. */
class CastService : Service() {
    private var lock: android.os.PowerManager.WakeLock? = null
    private var wifi: android.net.wifi.WifiManager.WifiLock? = null
    override fun onBind(i: Intent?) = null
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        val app = application as App
        if (i?.action == "stop") { app.caster.stop(); stopSelf(); return START_NOT_STICKY }
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("cast", app.loc.getString(R.string.on_tv), NotificationManager.IMPORTANCE_LOW))
        val fl = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val n: Notification = NotificationCompat.Builder(this, "cast").setSmallIcon(R.drawable.ic_stat).setContentTitle(app.caster.item?.takeIf { !(app.gate.has(app.me.id) || app.locks.has(true) && Watch.film(it.key)) }?.title ?: app.loc.getString(R.string.on_tv)).setContentText(app.loc.getString(R.string.playing_on, app.caster.tv ?: "TV"))
            .setOngoing(true).setContentIntent(PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java).setAction(MainActivity.REMOTE).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), fl))
            .addAction(0, app.loc.getString(R.string.stop), PendingIntent.getService(this, 2, Intent(this, CastService::class.java).setAction("stop"), fl)).build()
        runCatching { ServiceCompat.startForeground(this, 7, n, if (Build.VERSION.SDK_INT >= 29) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0) }
        if (lock == null) {
            lock = getSystemService(android.os.PowerManager::class.java).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "armageddonplay:cast").apply { acquire(6 * 3_600_000L) }
            @Suppress("DEPRECATION")
            wifi = (applicationContext.getSystemService(WIFI_SERVICE) as android.net.wifi.WifiManager).createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "armageddonplay:cast").apply { acquire() }
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() { runCatching { lock?.release() }; runCatching { wifi?.release() }; super.onDestroy() }
}
