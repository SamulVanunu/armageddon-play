package com.armageddon.play.data

import com.armageddon.play.App
import com.armageddon.play.plug.Kind
import com.armageddon.play.plug.Repo
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors

/**
 * Aynı Wi-Fi'daki tarayıcıdan kaynak ekleme sayfası. Yalnız kendi ekranı açıkken çalışır; ekrandaki 6 haneli şifreyi bilmeyen hiçbir şey göremez.
 * Yalnız ev ağındaki adreslerden gelen isteği yanıtlar ve başka sitelerin buraya istek yollamasını engeller.
 */
class WebPanel(private val app: App, private val address: InetAddress, private val desk: Desk) {
    /** Ekran tarafında yapılacak işler. */
    interface Desk { fun find(url: String): Any; fun add(x: Any); fun play(url: String, title: String); fun subtitle(name: String, data: ByteArray): Boolean; fun install(r: Repo, ids: List<String>, on: Boolean)
        /** Kimlik, ad ve arka planı olup olmadığı; "+" henüz kaydedilmemiş yeni profildir. */
        fun people(): List<Triple<String, String, Boolean>> = emptyList()
        /** Profil resmi ya da [back] ise arka plan; [data] boşsa kaldırılır. */
        fun face(id: String, back: Boolean, data: ByteArray?) {} }
    val code = MutableStateFlow(fresh()); val port = MutableStateFlow(0); val guest = MutableStateFlow<String?>(null)
    private var ss: ServerSocket? = null
    private val pool = Executors.newFixedThreadPool(6) { Thread(it, "panel").apply { isDaemon = true } }
    private val tokens = java.util.Collections.synchronizedSet(HashSet<String>()); private val film = java.util.Collections.synchronizedSet(HashSet<String>())
    private val found = java.util.concurrent.ConcurrentHashMap<String, Any>()
    @Volatile private var wrong = 0
    private fun fresh() = "%06d".format(java.util.Locale.ROOT, SecureRandom().nextInt(1_000_000))
    private fun random() = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    fun start() {
        val s = ServerSocket(); s.reuseAddress = true
        try { s.bind(java.net.InetSocketAddress(address, PORT)) } catch (e: IOException) { s.bind(java.net.InetSocketAddress(address, 0)) }
        ss = s; port.value = s.localPort
        Thread({ while (!s.isClosed) { val c = try { s.accept() } catch (e: IOException) { break }; if (!c.inetAddress.isSiteLocalAddress && !c.inetAddress.isLoopbackAddress) { runCatching { c.close() }; continue }; pool.execute { runCatching { c.use { serve(it) } } } } }, "panel").apply { isDaemon = true }.start()
    }
    fun stop() { runCatching { ss?.close() }; tokens.clear(); film.clear(); found.clear(); pool.shutdownNow() }
    val home get() = "http://${address.hostAddress}:${port.value}"

    private fun line(i: InputStream): String? { val b = StringBuilder(); while (true) { val c = i.read(); if (c < 0) return if (b.isEmpty()) null else b.toString(); if (c == 10) return b.toString().trimEnd('\r'); b.append(c.toChar()); if (b.length > 8192) throw IOException("line") } }
    private fun serve(c: Socket) {
        c.soTimeout = 30_000
        val i = BufferedInputStream(c.getInputStream()); val o = c.getOutputStream()
        val req = (line(i) ?: return).split(' '); val h = HashMap<String, String>()
        while (true) { val l = line(i) ?: return; if (l.isEmpty()) break; if (h.size > 60) return; h[l.substringBefore(':').lowercase()] = l.substringAfter(':').trim() }
        // Adres çubuğunda bu cihazın adresi yazmalı; başka bir sitenin adıyla gelen istek reddedilir.
        if (h["host"] != "${address.hostAddress}:${port.value}") return out(o, 403, "text/plain", ByteArray(0))
        h["origin"]?.let { if (it != home) return out(o, 403, "text/plain", ByteArray(0)) }
        val path = req.getOrElse(1) { "/" }
        if (req[0] == "GET" && path.substringBefore('?') == "/") return out(o, 200, "text/html; charset=utf-8", app.assets.open("panel.html").use { String(it.readBytes()) }.replace("{{lang}}", if (app.lang == "tr") "tr" else "en").toByteArray())
        if (req[0] != "POST" || !path.startsWith("/api")) return out(o, 404, "text/plain", ByteArray(0))
        val n = h["content-length"]?.toLongOrNull() ?: 0; if (n !in 0..MAX) return out(o, 413, "text/plain", ByteArray(0))
        val file = path.startsWith("/api/file")
        val t = h["x-kod"].orEmpty()
        if (file && t !in tokens) return out(o, 401, "text/plain", ByteArray(0))
        if (!file && n > 1L shl 20) return out(o, 413, "text/plain", ByteArray(0))
        val body = ByteArray(n.toInt()); var at = 0; while (at < body.size) { val k = i.read(body, at, body.size - at); if (k < 0) return; at += k }
        val r = try {
            if (file) { val q = path.substringAfter('?', "").split('&').associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }; upload(t, q["kind"].orEmpty(), q["name"].orEmpty().take(200), body, q["id"].orEmpty()) }
            else { val m = JSONObject(String(body)); val cmd = m.optString("c"); if (cmd == "login") login(m, c) else if (t !in tokens) { out(o, 401, "text/plain", ByteArray(0)); return } else command(t, cmd, m) }
        } catch (e: Locked) { JSONObject().put("locked", true) } catch (e: Exception) { JSONObject().put("error", if (e is NeedsSetup) app.loc.getString(com.armageddon.play.R.string.needs_setup) else app.why(e)).apply { if (e is NeedsSetup) put("page", e.page) } }
        out(o, 200, "application/json; charset=utf-8", r.toString().toByteArray())
    }
    private fun out(o: OutputStream, code: Int, type: String, b: ByteArray) { o.write("HTTP/1.1 $code OK\r\nContent-Type: $type\r\nContent-Length: ${b.size}\r\nConnection: close\r\nCache-Control: no-store\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\nContent-Security-Policy: default-src 'self' 'unsafe-inline'; img-src * data:\r\n\r\n".toByteArray()); o.write(b); o.flush() }

    private class Locked : Exception()
    private fun login(m: JSONObject, c: Socket): JSONObject {
        synchronized(this) {
            if (!MessageDigest.isEqual(m.optString("code").filter { it.isDigit() }.toByteArray(), code.value.toByteArray())) { Thread.sleep(700); if (++wrong >= 5) { wrong = 0; code.value = fresh(); tokens.clear() }; return JSONObject().put("error", app.loc.getString(com.armageddon.play.R.string.err_code)) }
            wrong = 0
        }
        guest.value = c.inetAddress.hostAddress
        return JSONObject().put("token", random().also { tokens += it })
    }
    private fun mayFilm(t: String) { if (app.locks.has(true) && t !in film) throw Locked() }
    private fun ok() = JSONObject().put("ok", true)
    private fun command(t: String, c: String, m: JSONObject): JSONObject { val u = m.optString("u"); return when (c) {
        "state" -> state(t)
        "unlock" -> if (app.locks.check(true, m.optString("pin"))) { film += t; ok() } else JSONObject().put("error", app.loc.getString(if (app.locks.wait() > 0) com.armageddon.play.R.string.pin_wait_short else com.armageddon.play.R.string.pin_wrong))
        "find" -> { mayFilm(t); val x = desk.find(u); val id = random(); found[id] = x; if (found.size > 20) found.keys.first().let { if (it != id) found.remove(it) }
            when (x) {
                is Repo -> JSONObject().put("id", id).put("n", x.name).put("a", x.about.take(300)).put("k", if (x.kind == Kind.NUVIO) "Nuvio" else "CloudStream").put("w", app.loc.getString(if (x.kind == Kind.NUVIO) com.armageddon.play.R.string.nuvio_warning else com.armageddon.play.R.string.cloud_warning))
                is Addon -> JSONObject().put("id", id).put("n", x.name).put("a", x.about.take(300)).put("k", "Stremio").put("w", app.loc.getString(com.armageddon.play.R.string.addon_warning))
                is Extra -> JSONObject().put("id", id).put("n", x.name).put("a", x.host).put("k", app.loc.getString(if (x.shelves.isNotEmpty()) com.armageddon.play.R.string.kind_shelves else com.armageddon.play.R.string.kind_badges)).put("w", "")
                else -> throw NotAnAddon()
            } }
        "add" -> { mayFilm(t); desk.add(found.remove(m.optString("id")) ?: throw NotAnAddon()); ok() }
        "live" -> { app.live.add(m.optString("n"), u, epg = m.optString("e")); ok() }
        "remove" -> { when (m.optString("k")) {
            "addon" -> { mayFilm(t); app.addons.all.value.firstOrNull { it.url == u }?.let { app.addons.remove(it) } }
            "repo" -> { mayFilm(t); app.repos.all.value.firstOrNull { it.url == u }?.let { app.repos.remove(it) } }
            "extra" -> { mayFilm(t); app.extras.state.value.firstOrNull { it.url == u }?.let { app.extras.remove(it) } }
            "live" -> app.live.all.value.firstOrNull { it.id == u }?.let { app.live.remove(it) }
        }; ok() }
        "turn" -> { val on = m.optBoolean("on"); when (m.optString("k")) { "addon" -> { mayFilm(t); app.addons.all.value.firstOrNull { it.url == u }?.let { app.addons.turn(it, on) } }; "repo" -> { mayFilm(t); app.repos.all.value.firstOrNull { it.url == u }?.let { app.repos.turn(it, on) } }; "live" -> app.live.all.value.firstOrNull { it.id == u }?.let { app.live.turn(it, on) } }; ok() }
        "move" -> { mayFilm(t); app.addons.move(u, m.optInt("d")); ok() }
        "plug" -> { mayFilm(t); app.repos.all.value.firstOrNull { it.url == u }?.let { desk.install(it, m.optJSONArray("ids").strings(), m.optBoolean("on")) }; ok() }
        "check" -> { mayFilm(t); app.health.all(); ok() }
        "play" -> { if (!u.startsWith("http://") && !u.startsWith("https://") && !u.startsWith("rtsp://") && !u.startsWith("rtmp")) throw IllegalArgumentException("url"); desk.play(u, m.optString("n")); ok() }
        "key" -> { app.opensubs.save(m.optString("key"), m.optString("user"), m.text("pass")); app.opensubs.test(); ok() }
        "face" -> { desk.face(m.optString("id"), m.optBoolean("back"), if (u.isEmpty()) null else app.pics.load(u)); ok() }
        "backup" -> { mayFilm(t); JSONObject().put("file", Backup.save(app)) }
        else -> throw IllegalArgumentException(c)
    } }
    private fun upload(t: String, kind: String, name: String, b: ByteArray, id: String): JSONObject = when (kind) {
        "face", "back" -> { if (app.pics.size(b) == null) throw NotAPicture(); if (b.size > 24 shl 20) throw TooBig(); desk.face(id, kind == "back", b); ok() }
        "live" -> { app.live.add(name.substringBeforeLast('.'), "", b); ok() }
        "sub" -> if (extOf(name) !in SUB_EXT) JSONObject().put("error", app.loc.getString(com.armageddon.play.R.string.not_a_sub)) else if (desk.subtitle(name, b)) ok() else JSONObject().put("error", app.loc.getString(com.armageddon.play.R.string.play_first))
        "backup" -> { mayFilm(t); JSONObject().put("n", Backup.load(app, String(b))) }
        else -> throw IllegalArgumentException(kind)
    }
    private fun state(t: String): JSONObject {
        val hide = app.locks.has(true) && t !in film; val h = app.health.state.value
        fun p(k: String) = h[k]?.pulse?.name?.lowercase().orEmpty()
        return JSONObject().put("name", android.os.Build.MODEL).put("tv", app.isTv).put("locked", hide).put("key", app.opensubs.ready).put("user", app.opensubs.user)
            .put("people", JSONArray().apply { desk.people().forEach { put(JSONObject().put("id", it.first).put("n", it.second).put("b", it.third)) } })
            .put("live", JSONArray().apply { app.live.all.value.forEach { put(JSONObject().put("u", it.id).put("n", it.name).put("c", it.count).put("on", it.id !in app.live.off.value).put("p", p(it.id))) } })
            .apply { if (!hide) {
                put("addons", JSONArray().apply { app.addons.all.value.forEach { put(JSONObject().put("u", it.url).put("n", it.name).put("a", it.about.take(160)).put("on", it.url !in app.addons.off.value).put("p", p(it.url))) } })
                put("repos", JSONArray().apply { app.repos.all.value.forEach { r -> put(JSONObject().put("u", r.url).put("n", r.name).put("k", if (r.kind == Kind.NUVIO) "Nuvio" else "CloudStream").put("on", r.url !in app.repos.off.value).put("p", p(r.url)).put("l", JSONArray().apply { r.plugs.forEach { x -> put(JSONObject().put("id", x.id).put("n", x.name).put("a", x.about.take(120)).put("g", x.lang).put("on", x.on).put("down", x.down)) } })) } })
                put("extras", JSONArray().apply { app.extras.state.value.forEach { put(JSONObject().put("u", it.url).put("n", it.name).put("a", it.host).put("on", true).put("p", p(it.url))) } })
            } }
    }
    companion object { const val PORT = 48300; private const val MAX = 48L shl 20 }
}
