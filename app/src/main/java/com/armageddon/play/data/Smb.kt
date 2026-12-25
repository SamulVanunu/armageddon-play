package com.armageddon.play.data

import android.content.Context
import jcifs.CIFSContext
import jcifs.config.PropertyConfiguration
import jcifs.context.BaseContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbFile
import jcifs.smb.SmbRandomAccessFile
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.util.Properties
import java.util.UUID

data class Computer(val id: String = UUID.randomUUID().toString(), val name: String, val host: String, val port: Int = 445, val user: String = "", val password: String = "", val path: String = "/")
data class Entry(val name: String, val path: String, val dir: Boolean, val size: Long, val time: Long)
class AuthError : IOException("auth")

class Computers(c: Context) {
    private val sp = c.getSharedPreferences("computers", Context.MODE_PRIVATE)
    val state = MutableStateFlow(JSONArray(sp.getString("l", "[]")).objects().map { Computer(it.getString("id"), it.getString("n"), it.getString("h"), it.optInt("p", 445), it.optString("u"), Secrets.open(it.optString("s")), it.optString("d", "/")) })
    private fun set(l: List<Computer>) {
        state.value = l.sortedBy { it.name.lowercase() }
        sp.edit().putString("l", JSONArray().apply { state.value.forEach { put(JSONObject().put("id", it.id).put("n", it.name).put("h", it.host).put("p", it.port).put("u", it.user).put("s", Secrets.seal(it.password)).put("d", it.path)) } }.toString()).apply()
    }
    fun save(x: Computer) = set(state.value.filter { it.id != x.id } + x)
    fun remove(x: Computer) = set(state.value.filter { it.id != x.id })
    fun get(id: String) = state.value.firstOrNull { it.id == id }
}

/** Bilgisayardaki paylaşılan klasörü yalnız okur. */
class Smb(private val s: Computer) : Closeable {
    private val ctx: CIFSContext
    init {
        val p = Properties().apply {
            put("jcifs.smb.client.minVersion", "SMB202"); put("jcifs.smb.client.maxVersion", "SMB311"); put("jcifs.smb.client.responseTimeout", "20000")
            put("jcifs.smb.client.connTimeout", "10000"); put("jcifs.smb.client.soTimeout", "60000"); put("jcifs.resolveOrder", "DNS")
        }
        val base = BaseContext(PropertyConfiguration(p))
        ctx = if (s.user.isEmpty()) base.withGuestCrendentials() else base.withCredentials(NtlmPasswordAuthenticator(s.user.substringBefore('\\', "").ifEmpty { null }, s.user.substringAfter('\\'), s.password))
    }
    private fun f(path: String, dir: Boolean): SmbFile { val c = path.split('/').filter { it.isNotEmpty() }.joinToString("/"); return SmbFile("smb://${s.host}:${s.port}/" + c + if (dir && c.isNotEmpty()) "/" else "", ctx) }
    private inline fun <T> auth(b: () -> T): T = try { b() } catch (e: jcifs.smb.SmbAuthException) { throw AuthError() }

    fun list(path: String): List<Entry> = auth {
        val top = path.trim('/').isEmpty()
        f(path, true).use { d ->
            d.listFiles().mapNotNull { x ->
                x.use {
                    val n = it.name.trimEnd('/')
                    if (n.isEmpty() || n == "." || n == ".." || n.startsWith(".") || '/' in n || '\\' in n || (top && n.endsWith("$"))) null
                    else { val dir = top || it.isDirectory; Entry(n, path.trimEnd('/') + "/" + n, dir, if (dir) 0 else it.length(), if (top) 0 else it.lastModified()) }
                }
            }
        }
    }
    fun size(path: String) = auth { f(path, false).use { it.length() } }
    fun read(path: String, from: Long): InputStream = auth {
        val r = SmbRandomAccessFile(f(path, false), "r"); if (from > 0) r.seek(from)
        object : InputStream() {
            override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 255 }
            override fun read(b: ByteArray, o: Int, n: Int): Int = r.read(b, o, n)
            override fun close() = r.close()
        }.buffered(1 shl 18)
    }
    override fun close() { runCatching { ctx.close() } }

    companion object {
        fun url(c: Computer, path: String) = "smb:${c.id}:$path"
        fun split(url: String): Pair<String, String>? = if (!url.startsWith("smb:")) null else url.substring(4).let { it.substringBefore(':') to it.substringAfter(':') }
    }
}
