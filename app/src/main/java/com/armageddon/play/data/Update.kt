package com.armageddon.play.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.armageddon.play.App
import com.armageddon.play.BuildConfig
import com.armageddon.play.MainActivity
import com.armageddon.play.R
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

class NotOurs : IOException("signature")
/** Bir sürümün yenilikleri. */
data class Notes(val added: List<String>, val changed: List<String>, val fixed: List<String>) { val empty get() = added.isEmpty() && changed.isEmpty() && fixed.isEmpty() }
data class Release(val version: String, val url: String, val size: Long, val hash: String, val body: String) {
    fun json(): JSONObject = JSONObject().put("v", version).put("u", url).put("s", size).put("h", hash).put("b", body)
    fun notes(tr: Boolean) = parseNotes(body, tr)
    companion object {
        fun of(o: JSONObject) = Release(o.getString("v"), o.getString("u"), o.optLong("s"), o.optString("h"), o.optString("b"))
        /** GitHub'ın "son sürüm" yanıtı. APK'sı olmayan ya da taslak sürüm sayılmaz. */
        fun github(o: JSONObject): Release? {
            if (o.optBoolean("draft") || o.optBoolean("prerelease")) return null
            val a = o.optJSONArray("assets").objects().firstOrNull { it.optString("name").endsWith(".apk") } ?: return null
            return Release(o.optString("tag_name").trimStart('v', 'V'), a.getString("browser_download_url"), a.optLong("size"), a.text("digest")?.removePrefix("sha256:").orEmpty(), o.optString("body"))
        }
        /** Sürüm notu iki dildedir: "<!-- tr -->" ve "<!-- en -->" bölümleri; başlıklar "### Eklenenler" gibidir. */
        fun parseNotes(body: String, tr: Boolean): Notes {
            val cut = Regex("<!--\\s*(tr|en)\\s*-->").findAll(body).toList()
            val text = if (cut.isEmpty()) body else { val at = cut.indexOfFirst { it.groupValues[1] == if (tr) "tr" else "en" }.coerceAtLeast(0); body.substring(cut[at].range.last + 1, cut.getOrNull(at + 1)?.range?.first ?: body.length) }
            val l = List(3) { ArrayList<String>() }; var at = 0
            text.lineSequence().map { it.trim() }.forEach { s ->
                if (s.startsWith("#")) { val f = foldText(s); at = if ("degis" in f || "chang" in f) 1 else if ("duzel" in f || "fix" in f) 2 else 0 }
                else if (s.startsWith("- ") || s.startsWith("* ")) l[at] += s.drop(2).replace("**", "").trim()
            }
            return Notes(l[0], l[1], l[2])
        }
        fun newer(a: String, b: String): Boolean { val x = a.split('.').map { it.toIntOrNull() ?: 0 }; val y = b.split('.').map { it.toIntOrNull() ?: 0 }; for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }; return false }
    }
}

/** Yeni sürümü GitHub'dan öğrenir, indirir, imzasını denetler ve Android'in kurma ekranına verir. */
class Updater(private val app: App) {
    private val sp = app.getSharedPreferences("update", Context.MODE_PRIVATE)
    val latest = MutableStateFlow(sp.getString("r", null)?.let { runCatching { Release.of(JSONObject(it)) }.getOrNull() }?.takeIf { Release.newer(it.version, BuildConfig.VERSION_NAME) })
    /** Yüzde; indirme yoksa -1. */
    val progress = MutableStateFlow(-1)
    val checkedAt get() = sp.getLong("at", 0)
    var hidden: String? get() = sp.getString("hide", null); set(v) { sp.edit().putString("hide", v).apply() }
    var shownInPlayer: String? get() = sp.getString("player", null); set(v) { sp.edit().putString("player", v).apply() }
    /** Bu kurulumun son açıldığı sürüm; değiştiyse Yenilikler ekranı bir kez gösterilir. */
    var seenCode: Int get() = sp.getInt("seen", 0); set(v) { sp.edit().putInt("seen", v).apply() }
    var askedNotify: Boolean get() = sp.getBoolean("ask", false); set(v) { sp.edit().putBoolean("ask", v).apply() }

    fun check(): Release? {
        val r = Release.github(JSONObject(Net.text(URL, 1L shl 20)))?.takeIf { Release.newer(it.version, BuildConfig.VERSION_NAME) }
        sp.edit().putLong("at", System.currentTimeMillis()).putString("r", r?.json()?.toString()).apply()
        latest.value = r
        return r
    }
    /** Günde bir kez; yeni sürüm ilk görüldüğünde bildirim düşer. */
    fun daily(force: Boolean = false) {
        if (!app.prefs.value.updates || (!force && System.currentTimeMillis() - checkedAt < 20 * 3_600_000L)) return
        val r = runCatching { check() }.getOrNull() ?: return
        if (sp.getString("told", null) != r.version && !app.isTv) { sp.edit().putString("told", r.version).apply(); notify(r) }
    }
    private fun notify(r: Release) {
        val nm = app.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("update", app.loc.getString(R.string.updates), NotificationManager.IMPORTANCE_DEFAULT))
        val i = PendingIntent.getActivity(app, 5, Intent(app, MainActivity::class.java).setAction(MainActivity.UPDATE).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val first = r.notes(app.lang == "tr").added.firstOrNull() ?: app.loc.getString(R.string.tap_to_see)
        runCatching { nm.notify(9, NotificationCompat.Builder(app, "update").setSmallIcon(R.drawable.ic_stat).setContentTitle(app.loc.getString(R.string.update_ready, r.version)).setContentText(first).setAutoCancel(true).setContentIntent(i).build()) }
    }

    private fun file(r: Release) = File(File(app.cacheDir, "guncelleme").apply { mkdirs() }, "Armageddon-Play-${r.version}.apk")
    /** İndirir ve doğrular. Android'in kurma ekranını açacak isteği verir. */
    fun fetch(r: Release): Intent {
        val f = file(r)
        try {
            progress.value = 0
            if (!f.isFile || !same(f, r)) {
                f.parentFile!!.listFiles()?.forEach { it.delete() }
                Net.http.newBuilder().callTimeout(0, java.util.concurrent.TimeUnit.SECONDS).build().newCall(okhttp3.Request.Builder().url(r.url).build()).execute().use { a ->
                    if (!a.isSuccessful) throw HttpError(a.code)
                    val n = a.body!!.contentLength().takeIf { it > 0 } ?: r.size; var got = 0L; val tmp = File(f.path + ".part")
                    a.body!!.byteStream().use { i -> tmp.outputStream().use { o -> val b = ByteArray(1 shl 16); while (true) { val k = i.read(b); if (k < 0) break; got += k; if (got > 400L shl 20) throw TooBig(); o.write(b, 0, k); if (n > 0) progress.value = (got * 100 / n).toInt().coerceIn(0, 99) } } }
                    if (!tmp.renameTo(f)) throw IOException("rename")
                }
                progress.value = 100
                if (!same(f, r)) { f.delete(); throw com.armageddon.play.plug.BadFile() }
            }
            progress.value = 100
            if (!ours(f)) { f.delete(); throw NotOurs() }
            return Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(app, app.packageName + ".dosya", f), "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        } finally { progress.value = -1 }
    }
    private fun same(f: File, r: Release): Boolean { if (r.hash.length != 64) return r.size <= 0 || f.length() == r.size; val d = MessageDigest.getInstance("SHA-256"); f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val k = i.read(b); if (k < 0) break; d.update(b, 0, k) } }; return d.digest().joinToString("") { "%02x".format(it) }.equals(r.hash, true) }
    /** Dosya bu uygulamanın aynı anahtarla imzalanmış yeni sürümü mü. */
    fun ours(f: File): Boolean {
        val pm = app.packageManager; val fl = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val a = pm.getPackageArchiveInfo(f.path, fl) ?: return false; val b = pm.getPackageInfo(app.packageName, fl)
        val x = certs(a)
        return a.packageName == app.packageName && code(a) > code(b) && x.isNotEmpty() && x == certs(b)
    }
    @Suppress("DEPRECATION") private fun code(p: PackageInfo) = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()
    @Suppress("DEPRECATION") private fun certs(p: PackageInfo) = (if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners else p.signatures).orEmpty().map { it.toCharsString() }.toSet()

    fun schedule() { runCatching {
        val js = app.getSystemService(JobScheduler::class.java)
        if (!app.prefs.value.updates) js.cancel(JOB) else if (js.allPendingJobs.none { it.id == JOB }) js.schedule(JobInfo.Builder(JOB, ComponentName(app, UpdateJob::class.java)).setPeriodic(86_400_000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
    } }
    companion object {
        const val JOB = 31; const val PAGE = "https://github.com/SamulVanunu/armageddon-play"
        const val URL = BuildConfig.UPDATE_URL
        /** Uygulamayla gelen, bütün sürümlerin yenilikleri. */
        fun history(c: Context, tr: Boolean): List<Pair<String, Notes>> = JSONArray(c.resources.openRawResource(R.raw.yenilikler).use { String(it.readBytes()) }).objects().map { o -> val x = o.getJSONObject(if (tr) "tr" else "en"); o.getString("v") to Notes(x.optJSONArray("a").strings(), x.optJSONArray("c").strings(), x.optJSONArray("f").strings()) }
    }
}
class UpdateJob : JobService() {
    override fun onStartJob(p: JobParameters): Boolean { Thread { runCatching { (application as App).updater.daily() }; jobFinished(p, false) }.start(); return true }
    override fun onStopJob(p: JobParameters) = false
}
