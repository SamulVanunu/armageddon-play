package com.armageddon.play.data

import android.content.Context
import com.armageddon.play.App
import com.armageddon.play.plug.Kind
import com.armageddon.play.plug.Repo
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

enum class Pulse { OK, SLOW, EMPTY, DOWN, BUSY }
data class Check(val pulse: Pulse, val at: Long, val updates: Int = 0)

/** Eklenen kaynakların çalışıp çalışmadığı. Kaynağın yanıt verdiğini söyler, her filmin açılacağını değil. */
class Health(private val app: App) {
    private val sp = app.getSharedPreferences("health", Context.MODE_PRIVATE)
    val state = MutableStateFlow(sp.all.mapNotNull { (k, v) -> runCatching { JSONObject(v as String).run { k to Check(Pulse.valueOf(getString("p")), getLong("t"), optInt("u")) } }.getOrNull() }.toMap())
    @Synchronized private fun set(k: String, c: Check) { state.value += k to c; if (c.pulse != Pulse.BUSY) sp.edit().putString(k, JSONObject().put("p", c.pulse.name).put("t", c.at).put("u", c.updates).toString()).apply() }

    private fun run(k: String, f: () -> Pair<Boolean, Int>) {
        val old = state.value[k]; set(k, Check(Pulse.BUSY, old?.at ?: 0, old?.updates ?: 0))
        val t = System.nanoTime(); val r = runCatching(f); val ms = (System.nanoTime() - t) / 1_000_000
        set(k, Check(if (r.isFailure) Pulse.DOWN else if (!r.getOrThrow().first) Pulse.EMPTY else if (ms > 4000) Pulse.SLOW else Pulse.OK, System.currentTimeMillis(), r.getOrNull()?.second ?: 0))
    }
    fun addon(a: Addon) = run(a.url) {
        val n = AddonApi.load(a.url); app.addons.put(n)
        (n.catalogs.firstOrNull { !it.needs }?.let { AddonApi.catalog(n, it).isNotEmpty() } ?: true) to 0
    }
    /** Depoyu yeniler; kurulu eklentilerin yeni sürümü varsa indirir. */
    fun repo(r: Repo) = run(r.url) { app.repos.refresh(r); (app.repos.all.value.firstOrNull { it.url == r.url }?.plugs?.isNotEmpty() == true) to (app.repos.all.value.firstOrNull { it.url == r.url }?.plugs?.count { it.on && it.version != it.have && !it.down } ?: 0) }
    fun extra(e: Extra) = run(e.url) { app.extras.put(Extra.load(e.url)); true to 0 }
    fun live(l: LiveList) = run(l.id) { (app.live.refresh(l).count > 0) to 0 }
    fun all() {
        val jobs = app.addons.all.value.map { a -> { addon(a) } } + app.repos.all.value.map { r -> { repo(r) } } + app.extras.state.value.map { e -> { extra(e) } } + app.live.all.value.map { l -> { live(l) } }
        val ex = java.util.concurrent.Executors.newFixedThreadPool(4); jobs.forEach { j -> ex.execute { runCatching(j) } }; ex.shutdown(); ex.awaitTermination(3, java.util.concurrent.TimeUnit.MINUTES)
    }
    fun needsSync() = app.repos.all.value.any { it.kind == Kind.CLOUDSTREAM }
}
