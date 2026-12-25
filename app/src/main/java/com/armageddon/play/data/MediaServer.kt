package com.armageddon.play.data

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Sunulan tek dosya: boyu ve istenen yerden okuma. */
interface Source { val name: String; val size: Long; fun open(from: Long): InputStream; fun close() {} }

/**
 * Küçük HTTP sunucusu. Bilgisayardaki filmi oynatıcıya, telefondaki videoyu TV'ye verir.
 * Her dosyanın 128 bitlik rastgele bir adresi vardır; adresi bilmeyen hiçbir şey göremez, klasör listesi yoktur.
 */
class MediaServer(private val address: InetAddress) {
    private val items = ConcurrentHashMap<String, Source>()
    private val pool = Executors.newCachedThreadPool { Thread(it, "media-server").apply { isDaemon = true } }
    @Volatile private var ss: ServerSocket? = null
    val port get() = ss?.localPort ?: 0

    @Synchronized fun add(s: Source): String {
        val sock = ss?.takeIf { !it.isClosed } ?: ServerSocket(0, 16, address).also { ss = it; Thread({ loop(it) }, "media-server").apply { isDaemon = true }.start() }
        val t = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        items[t] = s
        val ext = extOf(s.name).filter { it.isLetterOrDigit() }
        return "http://${address.hostAddress}:${sock.localPort}/$t" + if (ext.isEmpty()) "" else ".$ext"
    }
    /** Özel başlık isteyen yayın: istekler buradan geçer, başlıklar eklenir. Oynatma listesindeki adresler de buraya çevrilir. */
    private val relays = ConcurrentHashMap<String, Map<String, String>>()
    private val web by lazy { Net.http.newBuilder().callTimeout(0, java.util.concurrent.TimeUnit.SECONDS).build() }
    fun relay(url: String, headers: Map<String, String>): String {
        val t = add(object : Source { override val name = ""; override val size = 0L; override fun open(from: Long) = ByteArray(0).inputStream() }).substringAfterLast('/')
        relays[t] = headers
        return relayed(t, url)
    }
    private fun relayed(t: String, u: String) = "http://${address.hostAddress}:$port/$t/" + u.replaceFirst("://", "/")

    private fun relay(t: String, headers: Map<String, String>, real: String, method: String, range: String?, o: OutputStream) {
        val q = runCatching { okhttp3.Request.Builder().url(real).apply { headers.forEach { (k, v) -> header(k, v) }; if (range != null) header("Range", range); header("Accept-Encoding", "identity"); method(method, null) }.build() }.getOrNull()
        if (q == null) { head(o, "404 Not Found", listOf("Content-Length: 0", "Connection: close")); return }
        web.newCall(q).execute().use { a ->
            val type = a.header("Content-Type") ?: "application/octet-stream"; val s = a.body!!.source()
            if (method == "GET" && a.isSuccessful && s.request(7) && s.buffer.snapshot(7).utf8() == "#EXTM3U") {
                val at = a.request.url
                fun to(x: String) = at.resolve(x)?.let { relayed(t, it.toString()) } ?: x
                val b = s.readUtf8().lines().joinToString("\n") { l -> if (l.startsWith("#")) Regex("URI=\"([^\"]+)\"").replace(l) { "URI=\"" + to(it.groupValues[1]) + "\"" } else if (l.isBlank()) l else to(l.trim()) }.toByteArray()
                head(o, "200 OK", listOf("Content-Type: application/vnd.apple.mpegurl", "Content-Length: ${b.size}", "Connection: close")); o.write(b); o.flush(); return
            }
            val n = a.body!!.contentLength()
            head(o, "${a.code} ${a.message.ifEmpty { "OK" }}", listOfNotNull("Content-Type: $type", if (n >= 0) "Content-Length: $n" else null, a.header("Content-Range")?.let { "Content-Range: $it" }, a.header("Accept-Ranges")?.let { "Accept-Ranges: $it" }, "Connection: close"))
            if (method == "GET") { val b = ByteArray(1 shl 16); val i = s.inputStream(); while (true) { val k = i.read(b); if (k < 0) break; o.write(b, 0, k) } }
            o.flush()
        }
    }

    fun remove(url: String) { val t = url.substringAfter("://").split('/').getOrElse(1) { "" }.substringBefore('.'); relays.remove(t); items.remove(t)?.let { runCatching { it.close() } } }
    @Synchronized fun stop() { runCatching { ss?.close() }; ss = null; relays.clear(); items.values.forEach { runCatching { it.close() } }; items.clear() }

    private fun loop(s: ServerSocket) { while (!s.isClosed) { val c = try { s.accept() } catch (e: IOException) { return }; pool.execute { runCatching { c.use { serve(it) } }.onFailure { android.util.Log.d("ArmageddonPlay", "sunucu: $it") } } } }

    private fun line(i: InputStream): String? {
        val b = StringBuilder()
        while (true) { val c = i.read(); if (c < 0) return if (b.isEmpty()) null else b.toString(); if (c == 10) return b.toString().trimEnd('\r'); b.append(c.toChar()); if (b.length > 8192) throw IOException("line") }
    }
    private fun serve(c: Socket) {
        c.tcpNoDelay = true; c.soTimeout = 60_000
        val i = BufferedInputStream(c.getInputStream()); val o = c.getOutputStream()
        while (true) {
            val req = (line(i) ?: return).split(' ')
            var range: String? = null; var keep = true
            var n = 0
            while (true) { val h = line(i) ?: return; if (h.isEmpty()) break; if (++n > 100) return; val k = h.substringBefore(':').lowercase(); val v = h.substringAfter(':').trim(); if (k == "range") range = v; if (k == "connection" && v.equals("close", true)) keep = false }
            val p = req.getOrElse(1) { "" }.trimStart('/'); val t = p.substringBefore('/')
            relays[t]?.let { h -> if (req[0] in listOf("GET", "HEAD") && '/' in p) { relay(t, h, p.substringAfter('/').replaceFirst("/", "://"), req[0], range, o); return } }
            val s = items[p.substringBefore('?').substringBefore('.')]
            if (s == null || req[0] !in listOf("GET", "HEAD")) { head(o, "404 Not Found", listOf("Content-Length: 0", "Connection: close")); return }
            val size = s.size
            val r = range?.let { parseRange(it, size) }
            if (range != null && r == null) { head(o, "416 Range Not Satisfiable", listOf("Content-Range: bytes */$size", "Content-Length: 0")); continue }
            val from = r?.first ?: 0; val to = r?.last ?: (size - 1); val len = (to - from + 1).coerceAtLeast(0)
            head(o, if (r != null) "206 Partial Content" else "200 OK", listOfNotNull("Accept-Ranges: bytes", "Content-Type: " + mime(s.name), "Content-Length: $len", if (r != null) "Content-Range: bytes $from-$to/$size" else null, if (keep) "Connection: keep-alive" else "Connection: close"))
            if (req[0] == "GET" && len > 0) s.open(from).use { x ->
                val b = ByteArray(1 shl 16); var left = len
                while (left > 0) { val k = x.read(b, 0, minOf(left, b.size.toLong()).toInt()); if (k < 0) throw IOException("short"); o.write(b, 0, k); left -= k }
            }
            o.flush()
            if (!keep) return
        }
    }
    private fun head(o: OutputStream, status: String, h: List<String>) { o.write(("HTTP/1.1 $status\r\n" + h.joinToString("") { "$it\r\n" } + "\r\n").toByteArray()); o.flush() }

    companion object {
        fun parseRange(h: String, size: Long): LongRange? {
            val m = Regex("""bytes=(\d*)-(\d*)""").find(h) ?: return null
            val (a, b) = m.destructured
            if (a.isEmpty()) { val n = b.toLongOrNull() ?: return null; return if (n <= 0 || size == 0L) null else maxOf(0, size - n)..(size - 1) }
            val f = a.toLongOrNull() ?: return null; val t = if (b.isEmpty()) size - 1 else minOf(b.toLongOrNull() ?: return null, size - 1)
            return if (f >= size || t < f) null else f..t
        }
        fun mime(n: String) = when (extOf(n)) { "mp4", "m4v" -> "video/mp4"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "avi" -> "video/x-msvideo"; "mp3" -> "audio/mpeg"; "m4a" -> "audio/mp4"; "flac" -> "audio/flac"; "srt", "vtt", "ass", "ssa" -> "text/plain; charset=utf-8"; else -> "application/octet-stream" }
    }
}
