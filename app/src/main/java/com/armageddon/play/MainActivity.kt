package com.armageddon.play

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.armageddon.play.data.*
import com.armageddon.play.play.KeepService
import androidx.core.content.FileProvider
import android.net.Uri
import com.armageddon.play.ui.*

class MainActivity : AppCompatActivity() {
    private val vm by viewModels<Vm>()
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        vm.reload()
        // "Bir daha sorma" denmişse pencere hiç açılmaz; o zaman ayar sayfası açılır.
        if (r.isNotEmpty() && r.values.none { it } && android.os.SystemClock.elapsedRealtime() - asked < 600) runCatching { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName"))) }
    }
    private var asked = 0L
    private val notify = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    /** VLC kapanınca nerede kaldığını söyler. */
    private val vlc = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        KeepService.stop(this); served?.let { vm.app.local.remove(it) }; served = null
        val i = sent ?: return@registerForActivityResult; sent = null
        val pos = r.data?.extras?.let { (it.get("extra_position") as? Number)?.toLong() } ?: -1; val dur = r.data?.extras?.let { (it.get("extra_duration") as? Number)?.toLong() } ?: 0
        if (pos >= 0 && dur > 0) vm.app.watch.save(i, pos, dur)
    }
    private var sent: Item? = null; private var served: String? = null
    private val unlock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> if (r.resultCode == RESULT_OK) onUnlock?.invoke(); onUnlock = null }
    private var onUnlock: (() -> Unit)? = null

    fun openVlc(i: Item, from: Long) = vm.work({
        val u = i.url; val h = i.headers + listOfNotNull(i.ua?.let { "User-Agent" to it }, i.referer?.let { "Referer" to it })
        when {
            u.startsWith("http") && h.isNotEmpty() -> vm.app.local.relay(u, h).also { served = it }
            u.startsWith("smb:") -> { val (id, path) = Smb.split(u)!!; val b = Smb(vm.app.computers.get(id)!!); val n = b.size(path); vm.app.local.add(object : Source { override val name = path.substringAfterLast('/'); override val size = n; override fun open(from: Long) = b.read(path, from); override fun close() = b.close() }).also { served = it } }
            u.startsWith("/") -> if (i.art?.startsWith("content:") == true) i.art else FileProvider.getUriForFile(this, "$packageName.dosya", java.io.File(u)).toString()
            else -> u
        }
    }) { u ->
        if (served != null) KeepService.start(this, i.title)
        sent = i
        val x = Intent(Intent.ACTION_VIEW).setPackage(Vm.VLC).setDataAndType(Uri.parse(u), "video/*").putExtra("title", i.title).putExtra("from_start", from <= 0).putExtra("position", from).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { vlc.launch(x) }.onFailure { KeepService.stop(this); vm.app.say(R.string.vlc_failed) }
    }
    /** Şifreyi unutan telefon sahibi cihazın ekran kilidiyle geçer. */
    @Suppress("DEPRECATION")
    fun deviceLock(done: () -> Unit): Boolean { val k = getSystemService(android.app.KeyguardManager::class.java); if (!k.isDeviceSecure) return false; val i = k.createConfirmDeviceCredentialIntent(getString(R.string.app_name), vm.app.loc.getString(R.string.forgot_phone)) ?: return false; onUnlock = done; return runCatching { unlock.launch(i) }.isSuccess }
    val canFinger get() = Build.VERSION.SDK_INT >= 29 && !tv && getSystemService(android.hardware.biometrics.BiometricManager::class.java).canAuthenticate() == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
    fun finger(done: () -> Unit) {
        if (Build.VERSION.SDK_INT < 29) return
        runCatching { android.hardware.biometrics.BiometricPrompt.Builder(this).setTitle(vm.app.loc.getString(R.string.unlock_title)).setNegativeButton(vm.app.loc.getString(R.string.type_pin), mainExecutor) { _, _ -> }.build()
            .authenticate(android.os.CancellationSignal(), mainExecutor, object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() { override fun onAuthenticationSucceeded(r: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) = done() }) }
    }
    /** Android'in kurma ekranı. Bu uygulamadan kurmaya izin yoksa önce izin sayfası açılır. */
    fun install(i: Intent) {
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) { vm.app.say(R.string.allow_install); if (runCatching { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) }.isFailure) runCatching { startActivity(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)) }; return }
        runCatching { startActivity(i) }.onFailure { vm.app.say(R.string.install_failed) }
    }
    fun askNotify() { if (Build.VERSION.SDK_INT >= 33 && !tv && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) runCatching { notify.launch(android.Manifest.permission.POST_NOTIFICATIONS) } }
    override fun dispatchTouchEvent(e: android.view.MotionEvent?): Boolean { Locks.touch(); return super.dispatchTouchEvent(e) }
    override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean { Locks.touch(); return super.dispatchKeyEvent(e) }
    private val tv by lazy { vm.app.isTv }
    private var link: TvLink? = null

    /** TV kutuları ekran yoğunluğunu farklı bildirir. Yazılar her TV'de aynı büyüklükte olsun diye 960 birime sabitlenir. */
    override fun attachBaseContext(base: Context) {
        val app = base.applicationContext as? App
        val m = base.resources.displayMetrics
        val dpi = maxOf(m.widthPixels, m.heightPixels) * 160 / 960
        if (app?.isTv != true || kotlin.math.abs(dpi - m.densityDpi) * 20 < m.densityDpi) return super.attachBaseContext(base)
        super.attachBaseContext(base.createConfigurationContext(Configuration(base.resources.configuration).apply { densityDpi = dpi; screenWidthDp = m.widthPixels * 160 / dpi; screenHeightDp = m.heightPixels * 160 / dpi; smallestScreenWidthDp = minOf(screenWidthDp, screenHeightDp) }))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Telefon dikey bir uygulama: yalnız oynatıcı yatay olur. Böylece hiçbir ekran yatayda takılı kalmaz.
        if (!tv) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        if (tv) link = TvLink(vm.app, { o -> runOnUiThread { runCatching { vm.command(o) } } }, { o -> vm.onSync(o) }) { vm.app.engine.state() }
        if (savedInstanceState == null) handle(intent)
        setContent {
            val s by vm.prefs.state.collectAsState()
            val dark = isDark(s.theme)
            val black = vm.screen == Screen.Player
            LaunchedEffect(dark, black) { val t = android.graphics.Color.TRANSPARENT; val st = if (dark || black) SystemBarStyle.dark(t) else SystemBarStyle.light(t, t); enableEdgeToEdge(st, st) }
            CompositionLocalProvider(LocalTv provides tv, LocalLink provides link) { ArmageddonTheme(dark) { Root(vm) { asked = android.os.SystemClock.elapsedRealtime(); ask.launch(arrayOf(vm.app.library.videoPerm, vm.app.library.audioPerm).distinct().toTypedArray()) } } }
        }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); handle(i) }
    private fun handle(i: Intent?) {
        when (i?.action) {
            Intent.ACTION_VIEW -> i.data?.let { u -> runCatching { vm.openUri(u, i.type ?: contentResolver.getType(u)) } }
            NOW_PLAYING -> if (vm.app.music.current != null) vm.open(Screen.Now)
            UPDATE -> { vm.fromNotice.value = true; vm.open(Screen.Updates) }
            REMOTE -> if (vm.app.caster.item != null) vm.open(Screen.Remote)
        }
    }
    override fun onStart() { super.onStart(); vm.reload(); vm.awake(); vm.app.engine.unhide(); if (served == null) KeepService.stop(this)
        vm.app.updater.schedule(); Thread { runCatching { vm.app.updater.daily() } }.start()
        Thread { runCatching { link?.start() } }.start() }
    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        val on = vm.screen == Screen.Player && vm.app.engine.playing && !vm.pip
        if (on && vm.prefs.value.background && !tv) { vm.app.engine.hide(); vm.app.engine.save(); KeepService.start(this) } else { if (vm.screen == Screen.Player) vm.app.engine.pause(); if (sent == null) vm.app.shut() }
        vm.asleep()
        Thread { link?.stop() }.start()
    }
    override fun onDestroy() { super.onDestroy(); if (isFinishing && vm.app.engine.item != null) vm.app.engine.stop() }

    val canPip get() = Build.VERSION.SDK_INT >= 26 && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    fun enterPip() { if (Build.VERSION.SDK_INT >= 26) runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(if (vm.app.engine.portrait) Rational(9, 16) else Rational(16, 9)).build()) } }
    /** Video oynarken ana ekrana dönülünce küçük pencerede sürer. */
    override fun onUserLeaveHint() { super.onUserLeaveHint(); if (vm.screen == Screen.Player && vm.app.engine.playing && canPip && !tv && !vm.prefs.value.background) enterPip() }
    override fun onPictureInPictureModeChanged(on: Boolean, c: Configuration) { super.onPictureInPictureModeChanged(on, c); vm.pip = on; vm.app.engine.relayout() }

    companion object { const val NOW_PLAYING = "com.armageddon.play.NOW"; const val REMOTE = "com.armageddon.play.REMOTE"; const val UPDATE = "com.armageddon.play.UPDATE" }
}
