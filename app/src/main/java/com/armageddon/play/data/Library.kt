package com.armageddon.play.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import java.io.File

data class Clip(val id: Long, val uri: String, val path: String, val title: String, val folder: String, val folderPath: String, val duration: Long, val size: Long, val added: Long, val width: Int, val height: Int) {
    fun item() = Item("f:" + path.ifEmpty { uri }, title, path.ifEmpty { uri }, folder, art = uri, duration = duration)
}
data class Track(val id: Long, val uri: String, val path: String, val title: String, val artist: String, val album: String, val albumId: Long, val duration: Long, val no: Int, val added: Long) {
    val cover get() = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId).toString()
    fun item() = Item("f:" + path.ifEmpty { uri }, title, path.ifEmpty { uri }, artist, audio = true, art = cover, duration = duration)
}
data class Root(val name: String, val path: String, val usb: Boolean)

/** Telefonun kendi medya dizininden okur. Hiçbir şey dışarı gitmez. */
class Library(private val c: Context) {
    val videoPerm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
    val audioPerm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    private fun has(p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED
    val canVideo get() = has(videoPerm)
    val canAudio get() = has(audioPerm)

    @Suppress("DEPRECATION")
    fun videos(): List<Clip> = if (!canVideo) emptyList() else runCatching {
        val v = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val out = ArrayList<Clip>()
        c.contentResolver.query(v, arrayOf("_id", "_data", "_display_name", "bucket_display_name", "duration", "_size", "date_added", "width", "height"), null, null, "date_added DESC")?.use { q ->
            while (q.moveToNext()) {
                val path = q.getString(1).orEmpty(); val name = q.getString(2) ?: File(path).name; val id = q.getLong(0)
                out += Clip(id, ContentUris.withAppendedId(v, id).toString(), path, name.substringBeforeLast('.'), q.getString(3) ?: File(path).parentFile?.name.orEmpty(), File(path).parent.orEmpty(), q.getLong(4), q.getLong(5), q.getLong(6), q.getInt(7), q.getInt(8))
            }
        }
        out
    }.getOrDefault(emptyList())

    @Suppress("DEPRECATION")
    fun tracks(): List<Track> = if (!canAudio) emptyList() else runCatching {
        val a = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val out = ArrayList<Track>()
        // Zil sesleri ve birkaç saniyelik kayıtlar müzik sayılmaz.
        c.contentResolver.query(a, arrayOf("_id", "_data", "title", "artist", "album", "album_id", "duration", "track", "date_added"), "is_music != 0 AND duration >= 20000", null, null)?.use { q ->
            while (q.moveToNext()) {
                val id = q.getLong(0)
                fun known(i: Int) = q.getString(i).orEmpty().let { if (it == MediaStore.UNKNOWN_STRING) "" else it }
                out += Track(id, ContentUris.withAppendedId(a, id).toString(), q.getString(1).orEmpty(), q.getString(2).orEmpty(), known(3), known(4), q.getLong(5), q.getLong(6), q.getInt(7), q.getLong(8))
            }
        }
        out.sortedWith { x, y -> natural(x.title, y.title) }
    }.getOrDefault(emptyList())

    /** Dahili hafıza, SD kart ve USB. */
    fun roots(internal: String): List<Root> = c.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { v ->
        if (v.state != Environment.MEDIA_MOUNTED && v.state != Environment.MEDIA_MOUNTED_READ_ONLY) return@mapNotNull null
        val d: File = when {
            v.isPrimary -> Environment.getExternalStorageDirectory()
            Build.VERSION.SDK_INT >= 30 -> v.directory
            // TV kutularında USB yolu her zaman /storage/<kimlik> olmaz; sistemin bildiği yolu sor.
            else -> runCatching { File(v.javaClass.getMethod("getPath").invoke(v) as String) }.getOrNull()
        } ?: v.uuid?.let { File("/storage/$it") } ?: return@mapNotNull null
        if (!v.isPrimary && !d.canRead()) return@mapNotNull null
        Root(if (v.isPrimary) internal else v.getDescription(c) ?: d.name, d.path, !v.isPrimary)
    }
}

/** Videonun yanındaki altyazı dosyaları: "film.srt", "film.tr.srt". */
object Subs {
    fun match(video: String, others: List<String>): List<String> {
        val base = foldText(video.substringBeforeLast('.'))
        return others.filter { o -> val n = foldText(o); extOf(o) in SUB_EXT && n.startsWith(base) && (n.length == base.length || !n[base.length].isLetterOrDigit()) }.sortedBy { it.length }
    }
    fun lang(video: String, sub: String): String? = sub.substringBeforeLast('.').drop(video.substringBeforeLast('.').length).trim('.', '_', '-', ' ').lowercase().takeIf { it.length in 2..3 && it.all { c -> c in 'a'..'z' } }
    fun beside(path: String): List<Sub> {
        val f = File(path); val dir = f.parentFile ?: return emptyList()
        return match(f.name, dir.list()?.toList().orEmpty()).map { Sub(it, File(dir, it).path, lang(f.name, it)) }
    }
}
