package com.armageddon.play.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.armageddon.play.App
import com.armageddon.play.plug.Repos
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Uygulamayı kullanan kişi. İlk kişinin kimliği boştur, 1.3.0'dan kalan kayıtlar onundur.
 * [icon] hazır simgenin adı ya da "#özet" biçiminde kendi resmidir. [anim] hareketli resmin özeti ve kırpması, [back] arka plan resminin özetidir.
 */
data class Person(val id: String, val name: String, val icon: String = FACES[0], val anim: String = "", val back: String = "", /** Ortak eklentiler yerine kendi listesi. */ val own: Boolean = false) {
    val pictures get() = listOf(icon.removePrefix("#").takeIf { icon.startsWith("#") }, anim.substringBefore(';').ifEmpty { null }, back.ifEmpty { null }).filterNotNull()
    fun toJson(): JSONObject = JSONObject().put("n", name).put("i", icon).put("a", anim).put("b", back).put("o", own)
    companion object { fun of(id: String, o: JSONObject) = Person(id, o.optString("n").take(24), o.optString("i").ifEmpty { FACES[0] }, o.optString("a"), o.optString("b"), o.optBoolean("o") && id.isNotEmpty()) }
}
val FACES = listOf("tilki", "baykus", "kedi", "ayi", "ay", "dag", "balon", "vapur", "kulaklik", "misir", "roket", "agac")

/** Kişiye özel kayıt dosyası. İlk kişininkinin adı eskisi gibi kalır, ötekilerin sonuna kimliği eklenir. */
fun Context.mine(name: String, id: String) = getSharedPreferences(if (id.isEmpty()) name else "$name.$id", Context.MODE_PRIVATE)!!

class People(private val c: Context) {
    private val sp = c.getSharedPreferences("people", Context.MODE_PRIVATE)
    /** İlk kişi her zaman vardır ve silinemez. */
    val state = MutableStateFlow(JSONArray(sp.getString("l", "[]")).objects().map { Person.of(it.optString("id"), it) }.let { l -> if (l.any { it.id.isEmpty() }) l else listOf(Person("", "")) + l })
    /** İlk kişinin adı, simgesi ya da şifresi hiç değişmediyse öteki cihazdakinin üstüne yazılmasın. */
    var touched: Boolean get() = sp.getBoolean("touched", false); set(v) { sp.edit().putBoolean("touched", v).apply() }
    var now: String get() = sp.getString("now", "")!!.takeIf { id -> state.value.any { it.id == id } } ?: ""; set(v) { sp.edit().putString("now", v).apply() }
    fun get(id: String) = state.value.firstOrNull { it.id == id }
    @Synchronized private fun set(l: List<Person>) { state.value = l; sp.edit().putString("l", JSONArray().apply { l.forEach { put(it.toJson().put("id", it.id)) } }.toString()).apply() }
    fun put(p: Person) { if (p.id.isEmpty()) touched = true; set(if (get(p.id) != null) state.value.map { if (it.id == p.id) p else it } else state.value + p) }
    fun remove(id: String) {
        if (id.isEmpty()) return
        set(state.value.filter { it.id != id })
        FILES.forEach { c.mine(it, id).edit().clear().commit(); c.deleteSharedPreferences("$it.$id") }
        File(c.filesDir, "eklenti.$id").deleteRecursively()
    }
    fun fresh() = java.util.UUID.randomUUID().toString().take(8)
    companion object { const val MAX = 6; private val FILES = listOf("watch", "seen", "mylist", "channels", "favs", "series", "submem", "lock", "me", "addons", "repos", "extras", "sync") }
}

/** Bir kişinin bütün kayıtları. */
class Box(private val app: App, val id: String) {
    private val sp = app.mine("me", id)
    /** Son kullandığı bölüm. */
    var film: Boolean get() = sp.getBoolean("film", false); set(v) { sp.edit().putBoolean("film", v).apply() }
    var own by mutableStateOf(id.isNotEmpty() && app.people.get(id)?.own == true)
    val watch by lazy { Watch(app, id) }
    val mylist by lazy { MyList(app, id) }
    /** Eklentilerden gelen favori kanallar. */
    val channels by lazy { MyList(app, id, "channels") }
    /** Kendi kanal listelerindeki favoriler. */
    val favs by lazy { Favs(app, id) }
    val series by lazy { SeriesPrefs(app, id) }
    val submem by lazy { SubMemory(app, id) }
    val locks by lazy { Locks(app.mine("lock", id), { if (it) "film" else "main" }) { when (it) { "film" -> true; "main" -> false; else -> null } } }
    private val a1 by lazy { AddonStore(app, id) }; private val a2 by lazy { AddonStore(app, id, app.box("").addons) }
    private val r1 by lazy { Repos(app, id) }; private val r2 by lazy { Repos(app, id, app.box("").repos) }
    private val e1 by lazy { ExtraStore(app, id) }
    private val mine get() = id.isEmpty() || own
    val addons: AddonStore get() = if (mine) a1 else a2
    val repos: Repos get() = if (mine) r1 else r2
    val extras: ExtraStore get() = if (mine) e1 else app.box("").extras
}

class Favs(c: Context, id: String) {
    // İlk kişinin favorileri 1.3.0'da "live" dosyasındaydı, orada kalır.
    private val sp = if (id.isEmpty()) c.getSharedPreferences("live", Context.MODE_PRIVATE) else c.mine("favs", id)
    val state = MutableStateFlow(sp.getStringSet("fav", emptySet())!!.toSet())
    fun toggle(key: String) { val s = state.value; state.value = if (key in s) s - key else s + key; sp.edit().putStringSet("fav", state.value).apply() }
    fun clear() { state.value = emptySet(); sp.edit().remove("fav").apply() }
}

class NotAPicture : IOException("not a picture")

/** Profil resimleri. Dosyanın adı içeriğinin özetidir; aynı resim öteki cihaza bir kez gider. */
class Pics(private val c: Context) {
    private val dir get() = File(c.filesDir, "profil").apply { mkdirs() }
    private fun ok(h: String) = h.length == 24 && h.all { it in '0'..'9' || it in 'a'..'f' }
    fun file(h: String): File? = if (ok(h)) File(dir, h).takeIf { it.isFile } else null
    /** Yeni resim gelince ekran yeniden çizilsin. */
    val version = MutableStateFlow(0)
    fun put(b: ByteArray): String { val h = hash(b); val f = File(dir, h); if (!f.isFile) { val t = File(dir, "$h.yeni"); t.writeBytes(b); t.renameTo(f); version.value++ }; return h }
    /** Öteki cihazdan gelen dosya, söylenen özetle aynıysa alınır. */
    fun take(h: String, b: ByteArray) = ok(h) && b.size <= MAX && hash(b) == h && put(b) == h
    private fun hash(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).take(12).joinToString("") { "%02x".format(it) }
    fun sweep(used: Set<String>) { dir.listFiles().orEmpty().filter { it.name !in used && System.currentTimeMillis() - it.lastModified() > 3_600_000 }.forEach { it.delete() } }

    /** Adresteki resmi indirir. Adres bir sayfaysa sayfanın kendi gösterdiği kapak resmi alınır. */
    fun load(url: String): ByteArray {
        val u = url.trim().let { if ("://" in it) it else "https://$it" }
        if (!Net.ok(u)) throw IllegalArgumentException("url")
        val b = Net.bytes(u, MAX.toLong())
        if (size(b) != null) return b
        val page = String(b, 0, minOf(b.size, 400_000))
        val tag = Regex("<meta[^>]+(?:og:image|twitter:image)[^>]*>", RegexOption.IGNORE_CASE).find(page)?.value ?: throw NotAPicture()
        val src = Regex("content\\s*=\\s*[\"']([^\"']+)").find(tag)?.groupValues?.get(1)?.replace("&amp;", "&") ?: throw NotAPicture()
        return Net.bytes(java.net.URI(u).resolve(src).toString(), MAX.toLong()).also { if (size(it) == null) throw NotAPicture() }
    }
    fun size(b: ByteArray): Pair<Int, Int>? { val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o); return if (o.outWidth > 0 && o.outHeight > 0) o.outWidth to o.outHeight else null }
    /** Fotoğraf yan çekildiyse düzeltilir; kısa kenarı [min] pikselin altına inmeden küçültülür. */
    fun decode(b: ByteArray, min: Int): Bitmap {
        val (w, h) = size(b) ?: throw NotAPicture(); var s = 1; while (minOf(w, h) / (s * 2) >= min) s *= 2
        // Çok uzun resim kısa kenarı küçük olsa da belleği doldurmasın.
        while (w.toLong() * h / (s.toLong() * s) > 12_000_000) s *= 2
        val x = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s }) ?: throw NotAPicture()
        val turn = runCatching { when (ExifInterface(b.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f } }.getOrDefault(0f)
        return if (turn == 0f) x else Bitmap.createBitmap(x, 0, 0, x.width, x.height, Matrix().apply { postRotate(turn) }, true)
    }
    private fun save(x: Bitmap, r: Rect, w: Int, h: Int, q: Int): String {
        val o = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        // Saydam resmin zemini uygulamanın kart rengi olur.
        Canvas(o).apply { drawColor(0xFF1B2740.toInt()); drawBitmap(x, r, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)) }
        return put(java.io.ByteArrayOutputStream().also { o.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray())
    }
    /** Kare simge: durağan resmin özeti ve hareketliyse aslı ile kırpması. */
    fun face(b: ByteArray, k: Crop = Crop()): Pair<String, String> { val x = decode(b, 480); val h = save(x, k.rect(x.width, x.height), 384, 384, 90); return "#$h" to if (moves(b)) put(b) + ";${k.zoom};${k.x};${k.y}" else "" }
    fun back(b: ByteArray): String { val x = decode(b, 720); val f = minOf(1f, 1600f / maxOf(x.width, x.height)); return save(x, Rect(0, 0, x.width, x.height), (x.width * f).toInt().coerceAtLeast(1), (x.height * f).toInt().coerceAtLeast(1), 82) }
    companion object {
        const val MAX = 6 shl 20
        /** GIF ya da hareketli WebP; Android 9'dan eskisi yalnız ilk karesini gösterir. */
        fun moves(b: ByteArray): Boolean {
            fun at(i: Int, s: String): Boolean { return b.size > i + s.length && s.indices.all { b[i + it] == s[it].code.toByte() } }
            return at(0, "GIF8") || (at(0, "RIFF") && at(8, "WEBPVP8X") && (b[20].toInt() and 2) != 0)
        }
        val canMove get() = Build.VERSION.SDK_INT >= 28
    }
}
/** Resmin görünen kare parçası: yakınlaştırma ve ortanın yeri (0..1). */
data class Crop(val zoom: Float = 1f, val x: Float = .5f, val y: Float = .5f) {
    fun rect(w: Int, h: Int): Rect { val s = (minOf(w, h) / zoom.coerceIn(1f, 6f)).coerceAtLeast(1f); val l = (x * w - s / 2).coerceIn(0f, w - s); val t = (y * h - s / 2).coerceIn(0f, h - s); return Rect(l.toInt(), t.toInt(), (l + s).toInt().coerceAtMost(w), (t + s).toInt().coerceAtMost(h)) }
    companion object { fun of(anim: String) = anim.split(';').let { Crop(it.getOrNull(1)?.toFloatOrNull() ?: 1f, it.getOrNull(2)?.toFloatOrNull() ?: .5f, it.getOrNull(3)?.toFloatOrNull() ?: .5f) } }
}
