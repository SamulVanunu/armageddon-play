package com.armageddon.play.play

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.text.SubtitleParser
import java.io.InputStream

/**
 * Dili yazmayan altyazıların içinden birkaç satır okur. VLC yazıyı vermediği için dosya ayrıca açılır;
 * en çok [MAX] bayt okunur, sonra bırakılır. Görüntü ve ses verisi atılır.
 */
@OptIn(UnstableApi::class)
object Peek {
    const val MAX = 12L shl 20
    /** Bir altyazı parçası; [picture] ise yazı değil resimdir, içinden dil okunamaz. */
    class Text(val picture: Boolean, val lang: String?) { val lines = StringBuilder() }

    fun read(from: (Long) -> InputStream, stop: () -> Boolean): List<Text> {
        // Okuyucu bayt bayt ister; toplu okumak zayıf cihazlarda işi çok hafifletir.
        val open = { at: Long -> java.io.BufferedInputStream(from(at), 1 shl 16) }
        var stream: InputStream = open(0); var spent = 0L; val end = System.currentTimeMillis() + 90_000
        val head = ByteArray(12); var got = 0
        try {
            while (got < head.size) { val k = stream.read(head, got, head.size - got); if (k < 0) return emptyList(); got += k }
            val raw = SubtitleParser.Factory.UNSUPPORTED
            val ex: Extractor = when {
                head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() && head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte() -> MatroskaExtractor(raw, MatroskaExtractor.FLAG_EMIT_RAW_SUBTITLE_DATA)
                String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> Mp4Extractor(raw, Mp4Extractor.FLAG_EMIT_RAW_SUBTITLE_DATA)
                else -> return emptyList()
            }
            stream.close(); stream = open(0)
            val out = Out(); ex.init(out)
            fun input(at: Long) = DefaultExtractorInput(DataReader { b, o, n -> val k = stream.read(b, o, n); if (k < 0) C.RESULT_END_OF_INPUT else { spent += k; k } }, at, C.LENGTH_UNSET.toLong())
            var i = input(0); val to = PositionHolder(); var jumped = false
            while (!stop() && spent < MAX && System.currentTimeMillis() < end) {
                when (ex.read(i, to)) {
                    Extractor.RESULT_END_OF_INPUT -> break
                    Extractor.RESULT_SEEK -> { stream.close(); stream = open(to.position); i = input(to.position) }
                    else -> {}
                }
                val texts = out.texts()
                if (out.ready && (texts.none { !it.picture && it.lang == null } || texts.all { it.picture || it.lang != null || it.lines.length > 500 })) break
                val map = out.map
                // Filmin başında konuşma az olur; biraz ileriden okunur.
                if (out.ready && !jumped && map != null) {
                    jumped = true
                    if (map.isSeekable && map.durationUs > 60_000_000) {
                        val t = minOf(map.durationUs / 4, 900_000_000L); val p = map.getSeekPoints(t).first.position
                        if (p > i.position + (1 shl 20)) { stream.close(); stream = open(p); i = input(p); ex.seek(p, t) }
                    }
                }
            }
            return out.texts()
        } finally { runCatching { stream.close() } }
    }

    private class Out : ExtractorOutput {
        private val all = LinkedHashMap<Int, Track>(); var ready = false; var map: SeekMap? = null
        override fun track(id: Int, type: Int): TrackOutput = all.getOrPut(id) { Track() }
        override fun endTracks() { ready = true }
        override fun seekMap(m: SeekMap) { map = m }
        fun texts() = all.values.mapNotNull { it.text }
    }
    private class Track : TrackOutput {
        var text: Text? = null; private var mime = ""; private val buf = java.io.ByteArrayOutputStream(); private val trash = ByteArray(1 shl 14)
        override fun format(f: Format) {
            mime = f.sampleMimeType.orEmpty().let { if (it == MimeTypes.APPLICATION_MEDIA3_CUES) f.codecs.orEmpty() else it }
            val picture = mime in listOf(MimeTypes.APPLICATION_PGS, MimeTypes.APPLICATION_VOBSUB, MimeTypes.APPLICATION_DVBSUBS)
            if (text == null && (picture || MimeTypes.isText(mime))) text = Text(picture, f.language?.takeIf { it != "und" })
        }
        private val keep get() = text?.picture == false
        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, part: Int): Int {
            val n = input.read(trash, 0, minOf(length, trash.size))
            if (n == C.RESULT_END_OF_INPUT) { if (allowEndOfInput) return n; throw java.io.EOFException() }
            if (keep && buf.size() < 60_000) buf.write(trash, 0, n); return n
        }
        override fun sampleData(data: ParsableByteArray, length: Int, part: Int) {
            if (keep && buf.size() < 60_000) buf.write(data.data, data.position, length); data.skipBytes(length)
        }
        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, crypto: TrackOutput.CryptoData?) {
            val t = text ?: return; if (!keep) return
            val b = buf.toByteArray(); buf.reset(); val at = (b.size - offset - size).coerceAtLeast(0)
            if (t.lines.length < 4000) t.lines.append(plain(b, at, (b.size - offset - at).coerceAtLeast(0), mime)).append('\n')
        }
    }
    /** Örneğin içindeki zaman ve biçim bilgisini atar, yalnız konuşmayı bırakır. */
    internal fun plain(b: ByteArray, at: Int, n: Int, mime: String): String {
        if (mime == MimeTypes.APPLICATION_TX3G) { if (n < 2) return ""; val k = ((b[at].toInt() and 255) shl 8) or (b[at + 1].toInt() and 255); return String(b, at + 2, minOf(k, n - 2), Charsets.UTF_8) }
        val s = String(b, at, n, Charsets.UTF_8).trimEnd('\u0000')
        // ASS satırında konuşma son alandadır.
        if (mime == MimeTypes.TEXT_SSA) return s.split(',', limit = 11).last().replace("\\N", " ").replace("\\n", " ")
        return s.lineSequence().filter { "-->" !in it && !it.trim().matches(Regex("\\d*")) }.joinToString(" ")
    }
}
