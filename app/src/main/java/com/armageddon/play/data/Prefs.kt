package com.armageddon.play.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class TvMode { AUTO, ON, OFF }
enum class PlayWith { OWN, VLC, ASK }
enum class Purpose { OWN, FILM, BOTH }
enum class SubSize(val rel: Int) { SMALL(20), NORMAL(16), LARGE(12), HUGE(9) }

data class Settings(
    val theme: ThemeMode = ThemeMode.DARK, val tv: TvMode = TvMode.AUTO, val guideDone: Boolean = false,
    val subSize: SubSize = SubSize.NORMAL, val subColor: Int = 0xFFFFFF, val subBox: Boolean = false, val subCharset: String = "",
    val hardware: Boolean = true, val autoNext: Boolean = true, val eqOn: Boolean = false, val eqPreset: Int = 0, val eq: List<Float> = List(10) { 0f },
    val epg: Boolean = true, /** Son kullanılan profil: Film ve Dizi mi. */ val film: Boolean = false,
    /** Seçme ekranı en az bir kez görüldü mü, her açılışta sorulsun mu. */
    val chosen: Boolean = false, /** Birden çok profil varsa açılışta "Kim izliyor?" sorulsun mu. */ val askWho: Boolean = true, val purpose: Purpose = Purpose.BOTH,
    val playWith: PlayWith = PlayWith.OWN, val autoSource: Boolean = true, val background: Boolean = false, val subUp: Int = 0, val updates: Boolean = true,
    val sync: Boolean = true, val syncFilm: Boolean = true, /** Öteki cihazdan gelen kaynaklar: 0 sorulmadı, 1 evet, 2 hayır. */ val syncSources: Int = 0, val finger: Boolean = true,
    /** Oynatıcı: kayıtlı seçim yoksa Türkçe sesi/dublajı (yoksa Türkçe altyazıyı) kendiliğinden seç. */ val autoTrAudio: Boolean = true,
)

class Prefs(c: Context) {
    private val sp = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<Settings> = _state
    val value get() = _state.value
    private inline fun <reified T : Enum<T>> en(k: String, d: T): T = enumValues<T>().firstOrNull { it.name == sp.getString(k, null) } ?: d

    private fun load() = Settings(
        en("theme", ThemeMode.DARK), en("tv", TvMode.AUTO), sp.getBoolean("guide", false), en("subSize", SubSize.NORMAL), sp.getInt("subColor", 0xFFFFFF), sp.getBoolean("subBox", false),
        sp.getString("subCharset", "")!!, sp.getBoolean("hw", true), sp.getBoolean("next", true), sp.getBoolean("eqOn", false), sp.getInt("eqPreset", 0),
        runCatching { JSONArray(sp.getString("eq", "[]")).let { a -> List(10) { a.getDouble(it).toFloat() } } }.getOrDefault(List(10) { 0f }), sp.getBoolean("epg", true), sp.getBoolean("film", false),
        sp.getBoolean("chosen", false), sp.getBoolean("askWho", true), en("purpose", Purpose.BOTH), en("playWith", PlayWith.OWN), sp.getBoolean("autoSource", true), sp.getBoolean("background", false), sp.getInt("subUp", 0), sp.getBoolean("updates", true),
        sp.getBoolean("sync", true), sp.getBoolean("syncFilm", true), sp.getInt("syncSources", 0), sp.getBoolean("finger", true),
        sp.getBoolean("autoTrAudio", true),
    )
    fun update(f: (Settings) -> Settings) {
        val s = f(_state.value); _state.value = s
        sp.edit().putString("theme", s.theme.name).putString("tv", s.tv.name).putBoolean("guide", s.guideDone).putString("subSize", s.subSize.name).putInt("subColor", s.subColor).putBoolean("subBox", s.subBox)
            .putString("subCharset", s.subCharset).putBoolean("hw", s.hardware).putBoolean("next", s.autoNext).putBoolean("eqOn", s.eqOn).putInt("eqPreset", s.eqPreset)
            .putString("eq", JSONArray(s.eq.map { it.toDouble() }).toString()).putBoolean("epg", s.epg).putBoolean("film", s.film)
            .putBoolean("chosen", s.chosen).putBoolean("askWho", s.askWho).putString("purpose", s.purpose.name).putString("playWith", s.playWith.name).putBoolean("autoSource", s.autoSource).putBoolean("background", s.background).putInt("subUp", s.subUp).putBoolean("updates", s.updates)
            .putBoolean("sync", s.sync).putBoolean("syncFilm", s.syncFilm).putInt("syncSources", s.syncSources).putBoolean("finger", s.finger).putBoolean("autoTrAudio", s.autoTrAudio).apply()
    }
    private val moved = setOf("theme", "subSize", "subColor", "subBox", "subCharset", "next", "eqOn", "eqPreset", "eq", "epg", "autoSource", "background", "subUp", "autoTrAudio")
    fun export() = org.json.JSONObject().apply { sp.all.forEach { (k, v) -> if (k in moved) put(k, v) } }
    /** Yedekten gelen değer yalnız türü tutuyorsa alınır. */
    fun import(o: org.json.JSONObject) { val now = sp.all; sp.edit().apply { o.keys().forEach { k -> if (k in moved) when (val v = o.get(k)) { is Boolean -> if (now[k] !is String && now[k] !is Int) putBoolean(k, v); is Int -> if (now[k] !is String && now[k] !is Boolean) putInt(k, v); is String -> if (now[k] !is Int && now[k] !is Boolean) putString(k, v) } } }.apply(); _state.value = load() }
}
