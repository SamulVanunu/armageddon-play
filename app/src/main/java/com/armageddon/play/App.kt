package com.armageddon.play

import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import com.armageddon.play.data.*
import com.armageddon.play.play.*
import kotlinx.coroutines.flow.MutableSharedFlow
import java.io.File
import java.net.InetAddress

class App : Application(), SingletonImageLoader.Factory {
    val prefs by lazy { Prefs(this) }
    val library by lazy { Library(this) }
    val people by lazy { People(this) }
    val pics by lazy { Pics(this) }
    /** Kişilerin şifreleri. */
    val gate by lazy { Locks<String>(getSharedPreferences("gate", Context.MODE_PRIVATE), { "p:$it" }) { if (it.startsWith("p:")) it.drop(2) else null } }
    private val boxes = HashMap<String, Box>()
    fun box(id: String): Box = synchronized(boxes) { boxes.getOrPut(id) { Box(this, id) } }
    private val cur by lazy { androidx.compose.runtime.mutableStateOf(box(people.now)) }
    /** Şu an kullanan kişinin kayıtları; aşağıdakiler onunkileri verir. */
    val me: Box get() = cur.value
    fun be(id: String) { val old = me; people.now = id; cur.value = box(id); old.locks.shutAll(); gate.shutAll() }
    fun drop(id: String) { if (id.isEmpty()) return; if (me.id == id) be(""); people.remove(id); gate.clear(id); synchronized(boxes) { boxes.remove(id) } }
    fun setPin(id: String, pin: String) { gate.set(id, pin); if (id.isEmpty()) people.touched = true }
    fun clearPin(id: String) { gate.clear(id); if (id.isEmpty()) people.touched = true }
    /** Kilitlerin hepsi kapanır; yeniden şifre sorulur. */
    fun shut() { me.locks.shutAll(); gate.shutAll() }
    val watch get() = me.watch
    val playlists by lazy { Playlists(this) }
    val live by lazy { LiveStore(this) { me.favs } }
    val addons get() = me.addons
    val extras get() = me.extras
    val mylist get() = me.mylist
    val channels get() = me.channels
    val sync by lazy { Sync(this) }
    val locks get() = me.locks
    val series get() = me.series
    val submem get() = me.submem
    val opensubs by lazy { OpenSubs(this) }
    val updater by lazy { Updater(this) }
    val health by lazy { Health(this) }
    val repos get() = me.repos
    val cloud by lazy { com.armageddon.play.plug.Cloud(this) { me.repos } }
    val nuvio by lazy { com.armageddon.play.plug.Nuvio(this) }
    val computers by lazy { Computers(this) }
    val engine by lazy { Engine(this) }
    val music by lazy { Music(this) }
    val sleep by lazy { Sleep(this) }
    val caster by lazy { Caster(this) }
    /** Yalnız bu cihazın kendisine açık: bilgisayardaki filmi oynatıcıya verir. */
    val local by lazy { MediaServer(InetAddress.getByName("127.0.0.1")) }
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val subDir get() = File(cacheDir, "subs").apply { mkdirs() }
    val mainExecutorCompat get() = ContextCompat.getMainExecutor(this)!!

    val looksLikeTv by lazy {
        (getSystemService(UiModeManager::class.java)?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) || packageManager.hasSystemFeature("android.software.leanback") || !packageManager.hasSystemFeature("android.hardware.touchscreen")
    }
    val isTv get() = when (prefs.value.tv) { TvMode.ON -> true; TvMode.OFF -> false; TvMode.AUTO -> looksLikeTv }

    /** Android 12 ve altında uygulama nesnesi seçilen dili değil telefonun dilini kullanır; metinler buradan alınır. */
    val loc: Context get() { val l = AppCompatDelegate.getApplicationLocales()[0] ?: return this; return createConfigurationContext(Configuration(resources.configuration).apply { setLocale(l) }) }
    val lang: String get() = loc.resources.configuration.locales[0].language

    fun say(id: Int, vararg a: Any) { messages.tryEmit(loc.getString(id, *a)) }
    fun why(t: Throwable): String = loc.getString(when (t) {
        is NotAList -> R.string.err_not_list; is NotAnAddon -> R.string.err_not_addon; is NotAPicture -> R.string.err_picture; is NeedsKey -> R.string.err_no_key; is BadKey -> R.string.err_bad_key; is Quota -> R.string.err_quota; is NotOurs -> R.string.err_not_ours; is NotABackup -> R.string.err_backup; is com.armageddon.play.plug.BadFile -> R.string.err_hash; is AuthError -> R.string.err_auth; is WrongCode -> R.string.err_code; is TooBig -> R.string.err_big
        is HttpError -> if (t.code == 401 || t.code == 403) R.string.err_denied else R.string.err_server
        is IllegalArgumentException -> R.string.err_address; is java.net.UnknownHostException -> R.string.err_host
        else -> { android.util.Log.w("ArmageddonPlay", t); R.string.err_connect }
    })

    override fun onCreate() { super.onCreate(); Thread { subDir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 30L * 86_400_000 }?.forEach { it.delete() } }.start() }
    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context).components { add(OkHttpNetworkFetcherFactory({ Net.http })); add(VideoFrameDecoder.Factory()) }.crossfade(true).build()
}
