package com.armageddon.play.data

import org.bouncycastle.crypto.CryptoException
import org.bouncycastle.crypto.agreement.jpake.JPAKEParticipant
import org.bouncycastle.crypto.agreement.jpake.JPAKEPrimeOrderGroups
import org.bouncycastle.crypto.agreement.jpake.JPAKERound1Payload
import org.bouncycastle.crypto.agreement.jpake.JPAKERound2Payload
import org.bouncycastle.crypto.agreement.jpake.JPAKERound3Payload
import org.bouncycastle.crypto.digests.SHA256Digest
import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.util.UUID
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class WrongCode : IOException("wrong code")

/** Telefon ile TV arasındaki şifreli komut yolu. Kod ağdan geçmez (J-PAKE); her şey AES-GCM ile şifrelenir. */
class Channel private constructor(private val i: DataInputStream, private val o: DataOutputStream, sendKey: ByteArray, readKey: ByteArray) {
    private val sk = SecretKeySpec(sendKey, "AES")
    private val rk = SecretKeySpec(readKey, "AES")
    private var sn = 0L
    private var rn = 0L

    private fun nonce(n: Long) = GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(0).putLong(n).array())
    fun send(type: Char, data: ByteArray, len: Int = data.size) {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, sk, nonce(sn++)); updateAAD(byteArrayOf(type.code.toByte())) }
        val e = c.doFinal(data, 0, len)
        o.writeByte(type.code); o.writeInt(e.size); o.write(e)
        if (type != 'D') o.flush()
    }
    fun read(): Pair<Char, ByteArray> {
        val t = i.readByte()
        val n = i.readInt()
        if (n !in 16..MAX) throw IOException("frame")
        val b = ByteArray(n).also { i.readFully(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, rk, nonce(rn++)); updateAAD(byteArrayOf(t)) }
        return t.toInt().toChar() to c.doFinal(b)
    }

    companion object {
        private const val MAX = 16 * 1024 * 1024
        private val MAGIC = "APL1".toByteArray()

        private fun DataOutputStream.nums(vararg v: BigInteger) { writeInt(v.size); v.forEach { val b = it.toByteArray(); writeInt(b.size); write(b) } }
        private fun DataInputStream.nums(count: Int): List<BigInteger> {
            if (readInt() != count) throw IOException("handshake")
            return List(count) { val n = readInt(); if (n !in 1..1024) throw IOException("handshake"); BigInteger(ByteArray(n).also { readFully(it) }) }
        }

        /** [secret]: TV tarafında gelen eşleşme adına göre kod ya da saklı anahtar; boş dönerse bağlantı kesilir. */
        fun open(input: InputStream, output: OutputStream, tv: Boolean, pairing: String, secret: (String) -> String?): Channel {
            val i = DataInputStream(input.buffered(1 shl 16)); val o = DataOutputStream(output.buffered(1 shl 16))
            o.write(MAGIC); o.flush()
            if (!ByteArray(4).also { i.readFully(it) }.contentEquals(MAGIC)) throw IOException("not armageddon")
            // Önce kimle konuşulduğu söylenir: "" ekrandaki kod, dolu ise daha önce eşleşmiş telefon.
            val who = if (tv) i.readUTF().take(64) else pairing.also { o.writeUTF(it); o.flush() }
            val code = secret(who)?.ifEmpty { null } ?: throw WrongCode()
            val me = if (tv) "tv" else "phone"; val other = if (tv) "phone" else "tv"
            val p = JPAKEParticipant(me, code.toCharArray(), JPAKEPrimeOrderGroups.NIST_2048, SHA256Digest(), SecureRandom())
            try {
                val a = p.createRound1PayloadToSend()
                o.nums(a.gx1, a.gx2, a.knowledgeProofForX1[0], a.knowledgeProofForX1[1], a.knowledgeProofForX2[0], a.knowledgeProofForX2[1]); o.flush()
                i.nums(6).let { p.validateRound1PayloadReceived(JPAKERound1Payload(other, it[0], it[1], arrayOf(it[2], it[3]), arrayOf(it[4], it[5]))) }
                val b = p.createRound2PayloadToSend()
                o.nums(b.a, b.knowledgeProofForX2s[0], b.knowledgeProofForX2s[1]); o.flush()
                i.nums(3).let { p.validateRound2PayloadReceived(JPAKERound2Payload(other, it[0], arrayOf(it[1], it[2]))) }
                val k = p.calculateKeyingMaterial()
                // Önce telefon kanıtlar. TV yanlış kodda kendi kanıtını hiç göndermez.
                if (tv) { val mine = p.createRound3PayloadToSend(k).macTag; p.validateRound3PayloadReceived(JPAKERound3Payload(other, i.nums(1)[0]), k); o.nums(mine); o.flush() }
                else {
                    o.nums(p.createRound3PayloadToSend(k).macTag); o.flush()
                    val tag = try { i.nums(1)[0] } catch (e: java.io.EOFException) { throw WrongCode() } catch (e: java.net.SocketException) { throw WrongCode() }
                    p.validateRound3PayloadReceived(JPAKERound3Payload(other, tag), k)
                }
                fun key(dir: String) = MessageDigest.getInstance("SHA-256").digest(k.toByteArray() + "armageddon $dir".toByteArray())
                return Channel(i, o, key(if (tv) "tv" else "phone"), key(if (tv) "phone" else "tv"))
            } catch (e: CryptoException) { throw WrongCode() }
        }
    }
}

fun Channel.json(o: JSONObject) = send('J', o.toString().toByteArray())
fun Channel.readJson(): JSONObject { val (t, d) = read(); if (t != 'J') throw IOException("frame"); return JSONObject(String(d)) }

fun lanAddress(): Inet4Address? = runCatching {
    NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.sortedBy { n -> listOf("wlan", "eth").indexOfFirst { n.name.startsWith(it) }.let { if (it < 0) 9 else it } }
        .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress } as Inet4Address?
}.getOrNull()

data class TvState(val playing: Boolean = false, val position: Long = 0, val duration: Long = 0, val title: String = "", val ended: Boolean = false, val error: Boolean = false)

/** TV'de uygulama açıkken telefonu dinler. */
class TvLink(private val c: Context, private val onCommand: (JSONObject) -> Unit, private val onSync: (JSONObject) -> JSONObject = { JSONObject() }, private val status: () -> TvState) {
    private val sp = c.getSharedPreferences("tvlink", Context.MODE_PRIVATE)
    val myId: String = sp.getString("id", null) ?: UUID.randomUUID().toString().take(12).also { sp.edit().putString("id", it).apply() }
    val code = MutableStateFlow("")
    val phone = MutableStateFlow<String?>(null)
    val port = MutableStateFlow(0)
    @Volatile private var ss: ServerSocket? = null
    @Volatile private var cur: Socket? = null
    private var reg: NsdManager.RegistrationListener? = null
    private var wrong = 0

    fun newCode() { wrong = 0; code.value = "%06d".format(java.util.Locale.ROOT, SecureRandom().nextInt(1_000_000)) }
    /** Kod yalnız "Telefondan" ekranı açıkken geçerlidir. */
    fun hideCode() { code.value = "" }
    val paired get() = sp.all.keys.count { it.startsWith("k:") }
    fun forgetAll() { sp.edit().apply { sp.all.keys.filter { it.startsWith("k:") }.forEach { remove(it) } }.apply(); runCatching { cur?.close() } }

    @Synchronized fun start() {
        if (ss != null) return
        val s = ServerSocket().apply { reuseAddress = true }
        try { s.bind(InetSocketAddress(PORT)) } catch (e: IOException) { s.bind(InetSocketAddress(0)) }
        ss = s; port.value = s.localPort
        Thread({ loop(s) }, "tv-link").apply { isDaemon = true }.start()
        val info = NsdServiceInfo().apply { serviceName = Build.MODEL.take(50); serviceType = SERVICE; port = s.localPort; setAttribute("id", myId) }
        val l = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(i: NsdServiceInfo?, e: Int) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo?, e: Int) {}
            override fun onServiceRegistered(i: NsdServiceInfo?) {}
            override fun onServiceUnregistered(i: NsdServiceInfo?) {}
        }
        runCatching { c.getSystemService(NsdManager::class.java).registerService(info, NsdManager.PROTOCOL_DNS_SD, l); reg = l }
    }
    @Synchronized fun stop() {
        runCatching { ss?.close() }; ss = null; runCatching { cur?.close() }
        reg?.let { l -> runCatching { c.getSystemService(NsdManager::class.java).unregisterService(l) } }; reg = null; hideCode()
    }
    private fun loop(s: ServerSocket) {
        while (!s.isClosed) {
            val k = try { s.accept() } catch (e: IOException) { return }
            cur = k
            try { k.use { handle(it) } } catch (e: WrongCode) { if (++wrong >= 5 && code.value.isNotEmpty()) newCode(); Thread.sleep(1000) } catch (e: Exception) {}
            cur = null; phone.value = null
        }
    }
    private fun handle(k: Socket) {
        k.soTimeout = 15_000; k.tcpNoDelay = true
        val ch = Channel.open(k.getInputStream(), k.getOutputStream(), true, "") { who -> if (who.isEmpty()) code.value else sp.getString("k:$who", null) }
        wrong = 0
        val hello = ch.readJson()
        val who = hello.optString("id").take(64)
        val back = JSONObject().put("name", Build.MODEL).put("id", myId)
        if (hello.optBoolean("pair") && who.isNotEmpty()) {
            // Bir kere kod giren telefon sonraki sefer kod sormadan bağlanır.
            val key = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            sp.edit().putString("k:$who", key).apply(); back.put("key", key)
        }
        ch.json(back)
        phone.value = hello.optString("name").take(60)
        k.soTimeout = 20_000
        while (true) {
            val m = ch.readJson()
            if (m.optString("c") == "sync") { ch.json(onSync(m)); continue }
            if (m.optString("c") != "ping") onCommand(m)
            val s = status()
            ch.json(JSONObject().put("p", s.playing).put("pos", s.position).put("dur", s.duration).put("t", s.title).put("end", s.ended).put("err", s.error))
        }
    }
    companion object { const val PORT = 48218; const val SERVICE = "_armageddonplay._tcp." }
}

data class TvDevice(val name: String, val host: String, val port: Int, val id: String?)

/** Aynı Wi-Fi'daki TV'leri bulur. */
class TvFinder(c: Context) {
    val found = MutableStateFlow<List<TvDevice>>(emptyList())
    private val nsd = c.getSystemService(NsdManager::class.java)
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var busy = false
    private val listener = object : NsdManager.DiscoveryListener {
        override fun onStartDiscoveryFailed(t: String?, e: Int) {}
        override fun onStopDiscoveryFailed(t: String?, e: Int) {}
        override fun onDiscoveryStarted(t: String?) {}
        override fun onDiscoveryStopped(t: String?) {}
        override fun onServiceFound(i: NsdServiceInfo) { synchronized(queue) { queue.add(i) }; next() }
        override fun onServiceLost(i: NsdServiceInfo) { found.update { l -> l.filter { it.name != i.serviceName } } }
    }
    /** Android aynı anda tek adres çözer, bu yüzden sıraya konur. */
    @Suppress("DEPRECATION")
    private fun next() {
        val i = synchronized(queue) { if (busy) return; queue.removeFirstOrNull()?.also { busy = true } } ?: return
        runCatching {
            nsd.resolveService(i, object : NsdManager.ResolveListener {
                override fun onResolveFailed(s: NsdServiceInfo?, e: Int) { busy = false; next() }
                override fun onServiceResolved(s: NsdServiceInfo) {
                    s.host?.hostAddress?.let { h -> found.update { l -> l.filter { it.name != s.serviceName } + TvDevice(s.serviceName, h, s.port, s.attributes["id"]?.let { String(it) }) } }
                    busy = false; next()
                }
            })
        }.onFailure { busy = false }
    }
    fun start() { runCatching { nsd.discoverServices(TvLink.SERVICE, NsdManager.PROTOCOL_DNS_SD, listener) } }
    fun stop() { runCatching { nsd.stopServiceDiscovery(listener) } }
}

/** Telefon tarafı: TV'ye bağlanır, video gönderir ve kumanda eder. */
class PhoneLink(c: Context) {
    private val sp = c.getSharedPreferences("phonelink", Context.MODE_PRIVATE)
    private val myId: String = sp.getString("id", null) ?: UUID.randomUUID().toString().take(12).also { sp.edit().putString("id", it).apply() }
    fun knows(id: String?) = id != null && sp.contains("k:$id")
    private var sock: Socket? = null
    private var ch: Channel? = null

    @Synchronized fun connect(host: String, port: Int, tvId: String?, code: String?): String {
        close()
        val s = Socket().apply { connect(InetSocketAddress(host, port), 6000); soTimeout = 15_000; tcpNoDelay = true }
        try {
            val saved = if (code == null) tvId?.let { sp.getString("k:$it", null) } ?: throw WrongCode() else null
            val c = try { Channel.open(s.getInputStream(), s.getOutputStream(), false, if (saved != null) myId else "") { saved ?: code } }
            catch (e: IOException) {
                // TV eşleşmeyi unuttuysa bağlantıyı kapatır; o zaman ekrandaki kod istenir.
                if (e is java.io.EOFException || e is java.net.SocketException) throw WrongCode() else throw e
            }
            c.json(JSONObject().put("id", myId).put("name", Build.MODEL).put("pair", saved == null))
            val r = c.readJson()
            if (r.has("key")) sp.edit().putString("k:" + r.getString("id"), r.getString("key")).apply()
            sock = s; ch = c
            return r.optString("name")
        } catch (t: Throwable) { runCatching { s.close() }; throw t }
    }
    val open get() = ch != null
    @Synchronized fun send(cmd: String, o: JSONObject = JSONObject()): TvState {
        val c = ch ?: throw IOException("closed")
        try { c.json(o.put("c", cmd)); val r = c.readJson(); return TvState(r.optBoolean("p"), r.optLong("pos"), r.optLong("dur"), r.optString("t"), r.optBoolean("end"), r.optBoolean("err")) }
        catch (t: Throwable) { close(); throw t }
    }
    fun close() { runCatching { sock?.close() }; sock = null; ch = null }
    val paired get() = sp.all.keys.count { it.startsWith("k:") }
    fun forget() { sp.edit().apply { sp.all.keys.filter { it.startsWith("k:") }.forEach { remove(it) } }.apply() }
    /** Kendi kaydını gönderir, TV'nin birleştirilmiş kaydını alır. */
    @Synchronized fun sync(o: JSONObject): JSONObject { val c = ch ?: throw IOException("closed"); try { c.json(o.put("c", "sync")); return c.readJson() } catch (t: Throwable) { close(); throw t } }
}
