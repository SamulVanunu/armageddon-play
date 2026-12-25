package com.armageddon.play.data

import com.armageddon.play.App
import com.armageddon.play.plug.Repo
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

fun JSONObject.each(): List<Pair<String, JSONObject>> = keys().asSequence().toList().mapNotNull { k -> optJSONObject(k)?.let { k to it } }

/**
 * Telefon ile TV'nin eşitlenen bilgileri. Her kaydın değişme zamanı tutulur; iki tarafta farklıysa sonradan değişen geçerlidir.
 * Silinen kayıt "silindi" diye saklanır ki öteki cihazdan geri gelmesin.
 */
class Sync(private val app: App) {
    private fun sp(id: String) = app.mine("sync", id)
    private class Mark(val t: Long, val h: String, val gone: Boolean)
    /** Deponun hangi eklentilerinin kurulu olduğu cihaza özeldir; değişiklik sayılmaz. */
    private fun hash(o: JSONObject) = MessageDigest.getInstance("SHA-256").digest((o.optJSONArray("p")?.let { p -> o.optString("u") + o.optString("n") + p.objects().joinToString { it.optString("id") } } ?: canon(o)).toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    private fun canon(o: Any?): String = when (o) { is JSONObject -> o.keys().asSequence().sorted().joinToString(",", "{", "}") { it + ":" + canon(o.opt(it)) }; is JSONArray -> (0 until o.length()).joinToString(",", "[", "]") { canon(o.opt(it)) }; else -> o.toString() }

    /** [who] kişisinin şu anki kayıtları: bölüm → kimlik → (içerik, kendi zamanı ya da 0). Kişilerin listesi ve kanal listeleri ilk kişinin kaydında gider. */
    fun current(film: Boolean = true, who: String = ""): Map<String, Map<String, Pair<JSONObject, Long>>> {
        val m = LinkedHashMap<String, Map<String, Pair<JSONObject, Long>>>(); val b = app.box(who)
        if (who.isEmpty()) m[PEOPLE] = app.people.state.value.filter { it.id.isNotEmpty() || app.people.touched }.associate { it.id to (it.toJson().put("k", app.gate.raw(it.id)) to 0L) }
        if (film) {
            m[WATCH] = b.watch.all().reversed().filter { Watch.film(it.item.key) }.associate { w -> w.item.key.removePrefix("tv:") to (JSONObject().put("i", w.item.copy(key = w.item.key.removePrefix("tv:")).toJson()).put("p", w.position).put("d", w.duration) to w.at) }
            m[SEEN] = b.watch.allSeen().entries.associate { it.key to (JSONObject().put("s", 1) to it.value) }
            m[LIST] = b.mylist.state.value.associate { it.type + "|" + it.id to (MyList.json(it) to 0L) }
            m[CHANNELS] = b.channels.state.value.associate { it.type + "|" + it.id to (MyList.json(it) to 0L) }
            if (who.isEmpty() || b.own) {
            m[ADDONS] = b.addons.all.value.associate { it.url to (JSONObject().put("m", it.raw) to 0L) }
            m[REPOS] = b.repos.all.value.associate { it.url to (it.toJson().apply { remove("at") } to 0L) }
            m[EXTRAS] = b.extras.state.value.associate { it.url to (JSONObject().put("r", it.raw) to 0L) }
            }
        }
        if (who.isEmpty()) m[LIVE] = app.live.all.value.filter { it.url.isNotEmpty() }.associate { it.url to (JSONObject().put("n", it.name).put("e", it.epg) to 0L) }
        return m
    }
    private fun marks(who: String, part: String): HashMap<String, Mark> = HashMap<String, Mark>().apply { runCatching { JSONObject(sp(who).getString(part, "{}")!!).each().forEach { (k, o) -> put(k, Mark(o.getLong("t"), o.optString("h"), o.optBoolean("x"))) } } }
    private fun keep(who: String, part: String, m: Map<String, Mark>) { val old = System.currentTimeMillis() - 90L * 86_400_000; sp(who).edit().putString(part, JSONObject().apply { m.forEach { (k, v) -> if (!v.gone || v.t > old) put(k, JSONObject().put("t", v.t).put("h", v.h).put("x", v.gone)) } }.toString()).apply() }

    /** Silinenler öteki cihaza "silindi" diye gitmesin. */
    @Synchronized fun forget(who: String = "") = sp(who).edit().apply { PARTS.forEach { remove(it) } }.apply()
    /** Değişenlere zaman basar. Uygulama kapanırken ve eşitlemeden önce çağrılır. */
    @Synchronized fun mark(film: Boolean = true, now: Long = System.currentTimeMillis(), who: String = ""): JSONObject {
        val out = JSONObject()
        current(film, who).forEach { (part, items) ->
            val m = marks(who, part); val o = JSONObject()
            items.forEach { (id, v) -> val h = hash(v.first); val old = m[id]; if (old == null || old.gone || old.h != h) m[id] = Mark(v.second.takeIf { it > 0 } ?: now, h, false); o.put(id, JSONObject().put("t", m[id]!!.t).put("v", v.first)) }
            m.filter { it.key !in items && !it.value.gone }.keys.toList().forEach { m[it] = Mark(now, "", true) }
            m.filter { it.value.gone }.forEach { (k, v) -> o.put(k, JSONObject().put("t", v.t).put("x", true)) }
            keep(who, part, m); out.put(part, o)
        }
        return out
    }

    /** Öteki cihazdan gelenler. [ask] izinsiz eklenemeyecek kaynakları alır. Değişen kayıt sayısını verir. */
    @Synchronized fun merge(data: JSONObject, skew: Long, film: Boolean, addonsOk: Boolean, who: String = "", ask: (JSONObject) -> Unit): Int {
        val here = mark(film, who = who); val b = app.box(who); var n = 0; val hold = JSONObject()
        data.each().filter { (p, _) -> p in PARTS && (film || p == LIVE || p == PEOPLE) && if (who.isEmpty()) true else p != LIVE && p != PEOPLE && (p !in SOURCES || b.own) }.sortedBy { it.first != PEOPLE }.forEach { (part, items) ->
            val m = marks(who, part); val mine = here.optJSONObject(part) ?: JSONObject(); val put = ArrayList<Pair<String, JSONObject>>(); val drop = ArrayList<String>()
            items.each().forEach { (id, o) ->
                val t = o.optLong("t") + skew; val own = mine.optJSONObject(id); val v = o.optJSONObject("v")
                if (own != null && own.optLong("t") >= t) return@forEach
                if (o.optBoolean("x")) { if (own != null && !own.optBoolean("x")) drop += id; m[id] = Mark(t, "", true); return@forEach }
                if (v == null) return@forEach
                if (own?.optJSONObject("v")?.let { hash(it) } == hash(v)) { m[id] = Mark(t, hash(v), false); return@forEach }
                if (part in SOURCES && !addonsOk && own?.has("v") != true) { (hold.optJSONObject(part) ?: JSONObject().also { hold.put(part, it) }).put(id, o); return@forEach }
                put += id to v; if (part != LIVE) m[id] = Mark(t, hash(v), false)
            }
            if (put.isNotEmpty() || drop.isNotEmpty()) { n += put.size + drop.size; apply(b, part, put, drop, m.mapValues { it.value.t }) }
            keep(who, part, m)
        }
        if (hold.length() > 0) ask(hold)
        return n
    }
    private fun apply(b: Box, part: String, put: List<Pair<String, JSONObject>>, drop: List<String>, at: Map<String, Long>) { when (part) {
        WATCH -> { put.forEach { (k, v) -> runCatching { b.watch.put(Watched(Item.of(v.getJSONObject("i")), v.getLong("p"), v.getLong("d"), at[k] ?: 0)) } }; drop.forEach { b.watch.forget(it); b.watch.forget("tv:$it") } }
        SEEN -> b.watch.setSeen(put.associate { it.first to (at[it.first] ?: 0) }, drop)
        LIST -> b.mylist.apply(put.mapNotNull { runCatching { MyList.of(it.second) }.getOrNull() }, drop.toSet())
        CHANNELS -> b.channels.apply(put.mapNotNull { runCatching { MyList.of(it.second) }.getOrNull() }, drop.toSet())
        PEOPLE -> {
            put.forEach { (id, v) -> if (id.length <= 40 && id.all { it.isLetterOrDigit() }) { val p = Person.of(id, v); app.people.put(p); app.box(id).own = p.own; if (v.has("k")) { if (id == app.me.id && !app.gate.has(id)) app.gate.unlock(id); app.gate.setRaw(id, v.optString("k")) } } }
            // Silinen kişiyi o an kullanan biri varsa cihazı elinden alınmaz.
            drop.filter { it.isNotEmpty() && it != app.me.id }.forEach { app.drop(it) }
        }
        ADDONS -> { put.forEach { (u, v) -> v.optJSONObject("m")?.let { b.addons.put(Addon(u, it)) } }; b.addons.all.value.filter { it.url in drop }.forEach { b.addons.remove(it) } }
        EXTRAS -> { put.forEach { (u, v) -> Extra.parse(u, v.optString("r"))?.let { b.extras.put(it) } }; b.extras.state.value.filter { it.url in drop }.forEach { b.extras.remove(it) } }
        REPOS -> { put.forEach { (_, v) -> runCatching { take(b, Repo.of(v)) } }; b.repos.all.value.filter { it.url in drop }.forEach { b.repos.remove(it) } }
        LIVE -> { if (put.isNotEmpty()) later { put.forEach { (u, v) -> runCatching { val old = app.live.all.value.firstOrNull { it.url == u }; if (old != null) app.live.edit(old.copy(name = v.optString("n"), epg = v.optString("e"))) else app.live.add(v.optString("n"), u, epg = v.optString("e")) } } }; app.live.all.value.filter { it.url.isNotEmpty() && it.url in drop }.forEach { app.live.remove(it) } }
    } }
    /** Depo gelince öteki cihazda kurulu olan eklentiler burada da indirilir. */
    private fun take(b: Box, r: Repo) {
        val old = b.repos.all.value.firstOrNull { it.url == r.url }
        val want = r.plugs.filter { it.on }.map { it.id }.toSet()
        b.repos.put(r.copy(plugs = r.plugs.map { p -> val o = old?.plugs?.firstOrNull { it.id == p.id }; p.copy(on = o?.on == true, have = o?.have.orEmpty()) }))
        later {
            val now = b.repos.all.value.firstOrNull { it.url == r.url } ?: return@later
            now.plugs.filter { it.id in want && !it.on && !it.down }.forEach { runCatching { b.repos.install(now, it) } }
            kotlinx.coroutines.runBlocking { app.cloud.sync() }
        }
    }

    /** Bu cihazdaki bütün kişiler. İlk kişi şifreliyse kaydı ayrı konur; şifreyi bilmeyen 1.3.0 sürümü onu almaz. */
    fun pack(film: Boolean): JSONObject {
        val more = JSONObject(); val o = JSONObject().put("v", 2)
        app.people.state.value.forEach { p -> val m = mark(film, who = p.id); if (p.id.isEmpty() && !app.gate.has("")) o.put("data", m) else more.put(p.id, m) }
        return o.put("more", more).put("want", JSONArray(missing()))
    }
    fun unpack(o: JSONObject, skew: Long, film: Boolean, addonsOk: Boolean, ask: (JSONObject) -> Unit): Int {
        val more = o.optJSONObject("more"); var asked = false; val first = more?.optJSONObject("") ?: o.optJSONObject("data")
        var n = if (first != null) merge(first, skew, film, addonsOk) { asked = true; ask(it) } else 0
        more?.each()?.filter { it.first.isNotEmpty() && app.people.get(it.first) != null }?.forEach { (id, d) -> n += merge(d, skew, film, addonsOk, id) { if (!asked) { asked = true; ask(it.put("who", id)) } } }
        return n
    }
    /** Kişilerin henüz bu cihazda olmayan resimleri. */
    fun missing(): List<String> = app.people.state.value.flatMap { it.pictures }.distinct().filter { app.pics.file(it) == null }
    fun files(want: List<String>): JSONObject { var left = 7_000_000L; val own = app.people.state.value.flatMap { it.pictures }.toSet(); return JSONObject().apply { want.filter { it in own }.forEach { h -> app.pics.file(h)?.takeIf { it.length() < left }?.let { left -= it.length(); put(h, android.util.Base64.encodeToString(it.readBytes(), android.util.Base64.NO_WRAP)) } } } }
    fun takeFiles(o: JSONObject?) { val want = missing().toSet(); o?.keys()?.forEach { h -> if (h in want) runCatching { app.pics.take(h, android.util.Base64.decode(o.getString(h), 0)) } } }

    /** İndirme gerektirenler eşitlemeyi bekletmesin. */
    private val ex = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "sync").apply { isDaemon = true } }
    private fun later(f: () -> Unit) = ex.execute { runCatching(f) }

    companion object {
        const val WATCH = "watch"; const val SEEN = "seen"; const val LIST = "list"; const val ADDONS = "addons"; const val REPOS = "repos"; const val EXTRAS = "extras"; const val LIVE = "live"; const val PEOPLE = "people"; const val CHANNELS = "channels"
        val PARTS = listOf(PEOPLE, WATCH, SEEN, LIST, CHANNELS, ADDONS, REPOS, EXTRAS, LIVE); val SOURCES = setOf(ADDONS, REPOS, EXTRAS)
    }
}

/** Yedek dosyası. Parolalar, profil şifreleri ve altyazı hesabı yedeğe girmez. Şifresi girilmemiş kilitli profiller de alınmaz. */
object Backup {
    private fun part(l: Map<String, Pair<JSONObject, Long>>) = JSONObject().apply { l.forEach { (k, v) -> put(k, JSONObject().put("t", v.second).put("v", v.first)) } }
    private fun prefs(b: Box) = JSONObject().put("fav", JSONArray(b.favs.state.value.toList())).put("series", b.series.export())
    fun skipped(app: App) = app.people.state.value.filter { app.gate.shut(it.id) && it.id != app.me.id }
    fun save(app: App): String {
        val o = JSONObject().put("armageddonPlay", 1).put("at", System.currentTimeMillis()); val out = skipped(app).map { it.id }
        app.sync.current().forEach { (part, l) ->
            if (part == Sync.PEOPLE) o.put(part, part(l.filterKeys { it !in out }.onEach { it.value.first.remove("k") })) else if ("" !in out || part in Sync.SOURCES || part == Sync.LIVE) o.put(part, part(l))
        }
        o.put("more", JSONObject().apply { app.people.state.value.filter { it.id.isNotEmpty() && it.id !in out }.forEach { p -> put(p.id, prefs(app.box(p.id)).apply { app.sync.current(who = p.id).forEach { (k, l) -> put(k, part(l)) } }) } })
        o.put("pics", app.sync.files(app.people.state.value.filter { it.id !in out }.flatMap { it.pictures }.distinct()))
        // Dosyadan eklenen listelerin adresi yoktur, içeriği saklanır.
        o.put("files", JSONArray().apply { app.live.all.value.filter { it.url.isEmpty() }.forEach { l -> app.live.raw(l.id)?.takeIf { it.size < 8_000_000 }?.let { put(JSONObject().put("n", l.name).put("e", l.epg).put("d", android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP))) } } })
        if ("" !in out) prefs(app.box("")).let { x -> o.put("fav", x.get("fav")).put("series", x.get("series")) }
        o.put("settings", app.prefs.export())
        return o.toString()
    }
    /** Yedektekiler şimdikilere eklenir, hiçbir şey silinmez. */
    fun load(app: App, text: String): Int {
        val o = runCatching { JSONObject(text) }.getOrNull()?.takeIf { it.optInt("armageddonPlay") >= 1 } ?: throw NotABackup()
        val now = System.currentTimeMillis(); var n = 0
        fun one(x: JSONObject, who: String) {
            val d = JSONObject()
            Sync.PARTS.forEach { p -> x.optJSONObject(p)?.let { y -> d.put(p, JSONObject().apply { y.each().forEach { (k, v) -> put(k, JSONObject().put("t", v.optLong("t").takeIf { it > 0 } ?: now).put("v", v.optJSONObject("v"))) } }) } }
            n += app.sync.merge(d, 0, film = true, addonsOk = true, who = who) {}
            val b = app.box(who); x.optJSONArray("fav").strings().filter { it !in b.favs.state.value }.forEach { b.favs.toggle(it) }; x.optJSONObject("series")?.let { b.series.import(it) }
        }
        one(o, ""); app.sync.takeFiles(o.optJSONObject("pics"))
        o.optJSONObject("more")?.each()?.filter { app.people.get(it.first) != null }?.forEach { (id, x) -> one(x, id) }
        o.optJSONArray("files").objects().forEach { f -> if (app.live.all.value.none { it.name == f.optString("n") }) runCatching { app.live.add(f.optString("n"), "", android.util.Base64.decode(f.getString("d"), 0), f.optString("e")); n++ } }
        o.optJSONObject("settings")?.let { app.prefs.import(it) }
        return n
    }
}
class NotABackup : java.io.IOException("not a backup")
