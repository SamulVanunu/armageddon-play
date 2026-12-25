package com.armageddon.play.plug

import android.content.Context
import com.armageddon.play.data.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

class BadFile : IOException("hash")
enum class Kind { NUVIO, CLOUDSTREAM }

/** Bir depodaki tek eklenti. [on]: Nuvio'da açık, CloudStream'de kurulu. [have] kurulu sürümdür. */
data class Plug(val id: String, val name: String, val about: String, val url: String, val version: String, val icon: String?, val lang: String, val types: List<String>, val down: Boolean = false, val on: Boolean = false, val have: String = "", val hash: String = "") {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("n", name).put("a", about).put("u", url).put("v", version).putOpt("i", icon).put("l", lang).put("t", JSONArray(types)).put("d", down).put("on", on).put("h", have).put("s", hash)
    companion object { fun of(o: JSONObject) = Plug(o.getString("id"), o.getString("n"), o.optString("a"), o.getString("u"), o.optString("v"), o.text("i"), o.optString("l"), o.optJSONArray("t").strings(), o.optBoolean("d"), o.optBoolean("on"), o.optString("h"), o.optString("s")) }
}
data class Repo(val kind: Kind, val url: String, val name: String, val about: String, val plugs: List<Plug>, val adult: Int = 0, val at: Long = 0) {
    fun toJson(): JSONObject = JSONObject().put("k", kind.name).put("u", url).put("n", name).put("a", about).put("x", adult).put("at", at).put("p", JSONArray().apply { plugs.forEach { put(it.toJson()) } })
    companion object { fun of(o: JSONObject) = Repo(Kind.valueOf(o.getString("k")), o.getString("u"), o.getString("n"), o.optString("a"), o.optJSONArray("p").objects().map { Plug.of(it) }, o.optInt("x"), o.optLong("at")) }
}

/** Nuvio ve CloudStream depoları. Uygulama depo vermez ve önermez; adresi kullanıcı yazar. */
class Repos(private val c: Context, private val id: String = "", private val base: Repos? = null) {
    private val sp = c.mine("repos", id)
    private val kids = java.util.concurrent.CopyOnWriteArrayList<Repos>()
    init { base?.kids?.add(this) }
    /** Eklenenlerin hepsi; [state] yalnız açık olanlardır. [base] doluysa liste ortaktır. */
    val all: MutableStateFlow<List<Repo>> = base?.all ?: MutableStateFlow(JSONArray(sp.getString("l", "[]")).objects().mapNotNull { runCatching { Repo.of(it) }.getOrNull() })
    val off = MutableStateFlow(sp.getStringSet("off", emptySet())!!.toSet())
    val state = MutableStateFlow(all.value.filter { it.url !in off.value })
    fun turn(r: Repo, on: Boolean) { off.value = if (on) off.value - r.url else off.value + r.url; sp.edit().putStringSet("off", off.value).apply(); calc() }
    private fun calc() { state.value = all.value.filter { it.url !in off.value }; kids.forEach { it.calc() } }
    @Synchronized private fun change(f: (List<Repo>) -> List<Repo>) { if (base != null) return base.change(f); val l = f(all.value); all.value = l; calc(); sp.edit().putString("l", JSONArray().apply { l.forEach { put(it.toJson()) } }.toString()).apply() }
    private val dir: File get() = base?.dir ?: File(c.filesDir, if (id.isEmpty()) "eklenti" else "eklenti.$id").apply { mkdirs() }
    fun file(r: Repo, p: Plug) = File(dir, MessageDigest.getInstance("SHA-256").digest((r.url + "|" + p.id).toByteArray()).take(12).joinToString("") { "%02x".format(it) } + if (r.kind == Kind.NUVIO) ".js" else ".cs3")
    fun active(k: Kind) = state.value.filter { it.kind == k }.flatMap { r -> r.plugs.filter { it.on && file(r, it).isFile }.map { r to it } }

    fun put(r: Repo) = change { l -> if (l.any { it.url == r.url }) l.map { if (it.url == r.url) r else it } else l + r }
    fun remove(r: Repo) { r.plugs.forEach { file(r, it).let { f -> f.setWritable(true); f.delete() } }; change { l -> l.filter { it.url != r.url } } }

    /** Eklenti dosyasını indirir ve açar. */
    fun install(r: Repo, p: Plug) {
        val f = file(r, p); val tmp = File(f.path + ".yeni")
        Net.file(p.url, tmp, if (r.kind == Kind.NUVIO) 4L shl 20 else 30L shl 20)
        if (r.kind == Kind.CLOUDSTREAM && !zip(tmp)) { tmp.delete(); throw NotAnAddon() }
        // Depo dosyanın özetini veriyorsa inen dosya onunla aynı olmalı.
        if (p.hash.startsWith("sha256-")) { val h = MessageDigest.getInstance("SHA-256").let { d -> tmp.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val k = i.read(b); if (k < 0) break; d.update(b, 0, k) } }; d.digest().joinToString("") { "%02x".format(it) } }; if (!h.equals(p.hash.substring(7), true)) { tmp.delete(); throw BadFile() } }
        f.setWritable(true); f.delete()
        if (!tmp.renameTo(f)) throw IOException(f.name)
        // Android 14 ve üstü, üzerine yazılabilen kod dosyasını çalıştırmaz.
        if (r.kind == Kind.CLOUDSTREAM) f.setReadOnly()
        set(r, p.id) { it.copy(on = true, have = p.version) }
    }
    fun uninstall(r: Repo, p: Plug) { file(r, p).let { it.setWritable(true); it.delete() }; set(r, p.id) { it.copy(on = false, have = "") } }
    private fun set(r: Repo, id: String, f: (Plug) -> Plug) = change { l -> l.map { x -> if (x.url == r.url) x.copy(plugs = x.plugs.map { if (it.id == id) f(it) else it }) else x } }
    private fun zip(f: File) = f.inputStream().use { it.read() == 'P'.code && it.read() == 'K'.code }

    /** Depoyu yeniden okur, kurulu eklentilerin yeni sürümünü indirir. Güncellenen eklenti sayısını verir. */
    fun refresh(r: Repo): Int {
        val new = load(r.url)
        val old = r.plugs.associateBy { it.id }
        val merged = new.copy(plugs = new.plugs.map { p -> old[p.id]?.let { p.copy(on = it.on, have = it.have) } ?: p } + r.plugs.filter { o -> o.on && new.plugs.none { it.id == o.id } })
        change { l -> l.map { if (it.url == r.url) merged else it } }
        var n = 0
        merged.plugs.filter { it.on && it.version != it.have && !it.down }.forEach { runCatching { install(merged, it); n++ } }
        return n
    }
    /** Günde bir kez, sessizce. */
    fun refreshOld(): Int { var n = 0; state.value.filter { System.currentTimeMillis() - it.at > 86_400_000 }.forEach { r -> n += runCatching { refresh(r) }.getOrDefault(0) }; return n }

    companion object {
        private fun abs(base: String, u: String) = java.net.URI(base).resolve(u.trim().replace(" ", "%20")).toString()

        /** CloudStream bağlantı biçimleri: cloudstreamrepo://…, https://cs.repo/?… ve kısa kod. */
        fun address(input: String): String {
            var u = input.trim()
            u = u.replace(Regex("^cloudstreamrepo://", RegexOption.IGNORE_CASE), "").let { if (it != u && !it.startsWith("http", true)) "https://$it" else it }
            Regex("^https://cs\\.repo/\\??(.+)$").find(u)?.let { u = it.groupValues[1].let { x -> if (x.startsWith("http", true)) x else "https://$x" } }
            return u
        }
        fun isCode(s: String) = s.trim().matches(Regex("^[a-zA-Z0-9!_-]{2,40}$"))
        private fun expand(code: String): String {
            val r = Net.http.newBuilder().followRedirects(false).followSslRedirects(false).build().newCall(okhttp3.Request.Builder().url("https://cutt.ly/${code.trim()}").build()).execute().use { it.header("Location") }
            if (r == null || r.startsWith("https://cutt.ly") || !r.startsWith("http")) throw NotAnAddon()
            return r
        }

        /** Adresteki deponun türünü içeriğinden anlar. */
        fun load(input: String): Repo {
            val u = if (isCode(input)) expand(input) else address(input)
            if (!Net.ok(u)) throw NotAnAddon()
            val text = String(Net.bytes(u, 4L shl 20)).trim().removePrefix("\uFEFF")
            return parse(u, text) { Net.text(it, 8L shl 20) } ?: throw NotAnAddon()
        }
        fun parse(u: String, text: String, get: (String) -> String): Repo? {
            val now = System.currentTimeMillis()
            // raw.githubusercontent.com/kişi/depo/… biçiminde ikinci parça deponun adıdır.
            val host = runCatching { java.net.URI(u).let { x -> x.path.split('/').filter { it.isNotEmpty() }.dropLast(1).getOrNull(1) ?: x.host } }.getOrNull() ?: u
            val o = if (text.startsWith("{")) runCatching { JSONObject(text) }.getOrNull() else null
            val a = if (text.startsWith("[")) runCatching { JSONArray(text) }.getOrNull() else null
            if (o != null && o.has("pluginLists")) {
                val all = o.optJSONArray("pluginLists").strings().flatMap { l -> runCatching { JSONArray(get(abs(u, l)).trim()).objects() }.getOrDefault(emptyList()) }
                return cs(u, o.text("name") ?: host, o.text("description").orEmpty(), all, now)
            }
            if (a != null && a.optJSONObject(0)?.has("internalName") == true) return cs(u, host, "", a.objects(), now)
            val n = when { o != null && o.has("scrapers") -> o.optJSONArray("scrapers"); a != null && a.optJSONObject(0)?.has("filename") == true -> a; else -> null } ?: return null
            val l = n.objects().mapNotNull { s ->
                val f = s.text("filename") ?: return@mapNotNull null; val id = s.text("id") ?: f
                val off = "android" in s.optJSONArray("disabledPlatforms").strings().map { it.lowercase() } || s.optJSONArray("supportedPlatforms").strings().let { p -> p.isNotEmpty() && p.none { it.equals("android", true) } }
                Plug(id, s.text("name") ?: id, s.text("description").orEmpty(), abs(u, f), s.text("version").orEmpty(), s.text("logo")?.let { abs(u, it) }, s.optJSONArray("contentLanguage").strings().joinToString(", "), s.optJSONArray("supportedTypes").strings().ifEmpty { listOf("movie", "tv") }, off || (s.has("enabled") && !s.optBoolean("enabled", true)))
            }
            val (adult, ok) = l.partition { isAdult(it.types) || isAdult(listOf(it.name, it.about)) }
            return Repo(Kind.NUVIO, u, o?.text("name") ?: host, o?.text("description").orEmpty(), ok.distinctBy { it.id }, adult.size, now)
        }
        private fun cs(u: String, name: String, about: String, l: List<JSONObject>, now: Long): Repo {
            val all = l.mapNotNull { p ->
                val url = p.text("url") ?: return@mapNotNull null; val id = p.text("internalName") ?: p.text("name") ?: return@mapNotNull null
                Plug(id, (p.text("name") ?: id).removeSuffix("Provider").ifEmpty { id }, p.text("description").orEmpty(), abs(u, url), p.optInt("version").toString(), p.text("iconUrl")?.replace("%size%", "128")?.takeIf { it.startsWith("http") }, p.text("language").orEmpty(), p.optJSONArray("tvTypes").strings(), p.optInt("status", 1) == 0, hash = p.text("fileHash").orEmpty())
            }
            val (adult, ok) = all.partition { isAdult(it.types) }
            return Repo(Kind.CLOUDSTREAM, u, name, about, ok.distinctBy { it.id }.sortedBy { foldText(it.name) }, adult.size, now)
        }
        /** Yetişkin içerikli eklentiler listelenmez. */
        fun isAdult(t: List<String>) = t.any { x -> Regex("\\b(nsfw|xxx|porn\\w*|hentai|adult|18\\+)", RegexOption.IGNORE_CASE).containsMatchIn(x) }
    }
}
