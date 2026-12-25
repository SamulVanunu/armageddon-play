package com.armageddon.play.play

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.armageddon.play.App
import com.armageddon.play.MainActivity
import com.armageddon.play.R

/** Ekran kapalıyken videonun sesi sürsün, VLC'de açılan film uygulamanın içinden akmaya devam etsin diye. */
class KeepService : Service() {
    private var lock: PowerManager.WakeLock? = null
    override fun onBind(i: Intent?) = null
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        val app = application as App; val e = app.engine
        when (i?.action) { "toggle" -> e.toggle(); "stop" -> { if (!bridge) e.stop(); stopSelf(); return START_NOT_STICKY }; "bridge" -> bridge = true; "sound" -> bridge = false }
        // Kilitli profilde açılan filmin adı bildirimde yazmaz.
        val hush = app.gate.has(app.me.id) || app.locks.has(true) && (bridge || e.item?.let { com.armageddon.play.data.Watch.film(it.key) } == true)
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("keep", app.loc.getString(R.string.background_sound), NotificationManager.IMPORTANCE_LOW))
        val fl = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        fun act(a: String, n: Int) = PendingIntent.getService(this, n, Intent(this, KeepService::class.java).setAction(a), fl)
        val b = NotificationCompat.Builder(this, "keep").setSmallIcon(R.drawable.ic_stat).setOngoing(true).setSilent(true).setContentIntent(PendingIntent.getActivity(this, 10, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), fl))
        if (bridge) b.setContentTitle(app.loc.getString(R.string.playing_in_vlc)).setContentText(if (hush) null else name) else { b.setContentTitle(e.item?.title?.takeIf { !hush } ?: app.loc.getString(R.string.app_name)).setContentText(app.loc.getString(R.string.background_sound)); b.addAction(0, app.loc.getString(R.string.play_pause), act("toggle", 11)) }
        b.addAction(0, app.loc.getString(R.string.stop), act("stop", 12))
        runCatching { ServiceCompat.startForeground(this, 8, b.build(), if (Build.VERSION.SDK_INT >= 29) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0) }.onFailure { stopSelf() }
        if (lock == null) lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "armageddonplay:keep").apply { acquire(6 * 3_600_000L) }
        return START_NOT_STICKY
    }
    override fun onTaskRemoved(i: Intent?) { if (!bridge) (application as App).engine.stop(); stopSelf() }
    override fun onDestroy() { runCatching { lock?.release() }; super.onDestroy() }
    companion object {
        @Volatile private var bridge = false; @Volatile private var name = ""
        fun start(c: Context, vlc: String? = null) { name = vlc.orEmpty(); runCatching { ContextCompat.startForegroundService(c, Intent(c, KeepService::class.java).setAction(if (vlc != null) "bridge" else "sound")) } }
        fun stop(c: Context) { c.stopService(Intent(c, KeepService::class.java)) }
    }
}
