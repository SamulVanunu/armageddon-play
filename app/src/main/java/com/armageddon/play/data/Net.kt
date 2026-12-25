package com.armageddon.play.data

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class HttpError(val code: Int) : IOException("HTTP $code")
class TooBig : IOException("too big")

object Net {
    val http: OkHttpClient by lazy { OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).callTimeout(120, TimeUnit.SECONDS).build() }

    private fun request(url: String, ua: String?) = Request.Builder().url(url).apply { if (!ua.isNullOrEmpty()) header("User-Agent", ua) }.build()

    fun bytes(url: String, max: Long = 8L shl 20, ua: String? = null): ByteArray = http.newCall(request(url, ua)).execute().use { r ->
        if (!r.isSuccessful) throw HttpError(r.code)
        val s = r.body!!.source()
        if (s.request(max + 1)) throw TooBig()
        s.readByteArray()
    }
    fun text(url: String, max: Long = 8L shl 20) = String(bytes(url, max))

    fun file(url: String, to: File, max: Long, ua: String? = null) {
        val tmp = File(to.path + ".part")
        try {
            http.newCall(request(url, ua)).execute().use { r ->
                if (!r.isSuccessful) throw HttpError(r.code)
                r.body!!.byteStream().use { i -> tmp.outputStream().use { o ->
                    val b = ByteArray(1 shl 16); var n = 0L
                    while (true) { val k = i.read(b); if (k < 0) break; n += k; if (n > max) throw TooBig(); o.write(b, 0, k) }
                } }
            }
            to.delete()
            if (!tmp.renameTo(to)) throw IOException(to.name)
        } finally { tmp.delete() }
    }
    fun ok(url: String) = runCatching { Request.Builder().url(url.trim()) }.isSuccess
}
