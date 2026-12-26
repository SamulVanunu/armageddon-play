package com.armageddon.play.ui

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.armageddon.play.R
import com.armageddon.play.data.*
import com.armageddon.play.play.Engine
import kotlinx.coroutines.delay
import java.io.File

/** Bölüm biterken kalan süre; kısa videoda sonun onda biri. Geçiş yoksa -1. */
fun nextIn(vm: Vm, e: Engine): Long { val n = vm.now ?: return -1; if (n.next == null || n.stay || !vm.prefs.value.autoNext || vm.app.sleep.endOfVideo || e.duration < 60_000 || !e.started) return -1; val left = e.duration - e.position; return if (left <= minOf(35_000L, e.duration / 10)) left.coerceAtLeast(0) else -1 }
/** Girişin sonu; şu an girişin içinde değilse -1. */
fun introEnd(vm: Vm, e: Engine): Long { val k = e.item?.let { SeriesPrefs.key(it) } ?: return -1; val s = vm.app.series.get(k); return if (s.from >= 0 && s.to > s.from && e.position in s.from until s.to - 1500) s.to else -1 }

/** "3. Sis"; adı yalnız "Episode 3" ise "3. bölüm". */
@Composable
fun epTitle(e: Episode): String { val n = e.title.takeIf { it.isNotEmpty() && !foldText(it).matches(Regex("(episode|bolum|ep\\.?) ?\\d+|\\d+\\. ?bolum")) }; return if (n != null) "${e.no}. $n" else stringResource(R.string.ep_n, e.no) }

@Composable
fun BoxScope.NextCard(vm: Vm, e: Engine, left: Long) {
    val tv = LocalTv.current; val n = vm.now?.next ?: return
    LaunchedEffect(Unit) { vm.prepareNext() }
    Column(Modifier.align(Alignment.BottomEnd).padding(end = if (tv) 44.dp else 22.dp, bottom = if (tv) 130.dp else 104.dp).width(if (tv) 310.dp else 264.dp).clip(R16).background(Color(0xF00E1626)).border(1.dp, Color(0xFF2A3A5E), R16).padding(16.dp)) {
        Text(stringResource(R.string.next_in, (left / 1000).toInt()), color = ak.blueText, fontSize = 14.sp)
        Text(epTitle(n), Modifier.padding(top = 3.dp), color = Color.White, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (tv) Text(stringResource(R.string.next_keys), Modifier.padding(top = 10.dp), color = Color(0xFFC5CDDC), fontSize = 14.sp)
        else Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { MainBtn(stringResource(R.string.next_now), { vm.goNext() }, Modifier.weight(1.3f)); TextBtn(stringResource(R.string.cancel), { vm.now?.stay = true }, Color.White, Modifier.weight(1f)) }
    }
}
@Composable
fun BoxScope.SkipIntro(e: Engine, to: Long) { val tv = LocalTv.current
    Row(Modifier.align(Alignment.BottomEnd).padding(end = if (tv) 44.dp else 22.dp, bottom = if (tv) 130.dp else 104.dp).clip(CircleShape).background(Color(0xF0FFFFFF)).clickable(role = Role.Button) { e.seek(to) }.padding(horizontal = 20.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) { Icon(I.SkipNext, null, Modifier.size(22.dp), tint = Color(0xFF0B101B)); Text(stringResource(if (tv) R.string.skip_intro_tv else R.string.skip_intro), Modifier.padding(start = 9.dp), color = Color(0xFF0B101B), fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}
/** TV'de film sürerken altta kısa bir haber; tuşları tutmaz, sekiz saniye sonra kapanır. */
@Composable
fun BoxScope.PlayerNews(vm: Vm) {
    val r by vm.app.updater.latest.collectAsState(); val x = r ?: return; var on by remember { mutableStateOf(false) }
    LaunchedEffect(x.version) { if (vm.app.updater.shownInPlayer == x.version || vm.app.updater.hidden == x.version) return@LaunchedEffect; delay(6000); vm.app.updater.shownInPlayer = x.version; on = true; delay(8000); on = false }
    if (on) Row(Modifier.align(Alignment.BottomStart).padding(start = 30.dp, bottom = 14.dp).clip(CircleShape).background(Color(0xD90E1626)).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Icon(I.SystemUpdateAlt, null, Modifier.size(17.dp), tint = ak.blueText); Text(stringResource(R.string.update_in_player, x.version), Modifier.padding(start = 9.dp), color = Color.White, fontSize = 13.sp) }
}

/** Oynatırken başka kaynağa geçme. */
@Composable
fun ColumnScope.SourcePanel(vm: Vm, onClose: () -> Unit) {
    val n = vm.now; if (n == null) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(14.dp)); return }
    LaunchedEffect(n) { vm.search(n) }
    if (n.found.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp))
    val l = remember(n.found.streams) { ranked(n.found.streams).filter { !it.stream.external }.let { x -> if (vm.app.lang == "tr") x.sortedBy { it.voice } else x } }; val at = vm.app.engine.item?.url
    if (l.isEmpty() && !n.found.busy) Text(stringResource(R.string.no_sources), Modifier.padding(14.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 21.sp)
    l.forEachIndexed { k, x -> val m = x.marks
        Pick(x.stream.name.replace('\n', ' '), x.stream.url == at, { if (x.stream.url != at) vm.pickSource(x.stream); onClose() }, if (x.stream.url == at || (k == 0 && l.none { it.stream.url == at })) Modifier.firstFocus() else Modifier,
            listOfNotNull(if (m.quality >= 2160) "4K" else if (m.quality > 0) "${m.quality}p" else null, if (m.hdr || m.vision) "HDR" else null, if (m.dub) stringResource(R.string.dub) else if (m.trAudio) stringResource(R.string.tr_audio) else null, if (m.trSub) stringResource(R.string.tr_subs) else null, if (m.size > 0) size(m.size) else null, x.stream.addon).joinToString(" • ")) }
}
@Composable
fun ColumnScope.IntroPanel(vm: Vm, e: Engine, i: Item) {
    val k = SeriesPrefs.key(i) ?: return; var s by remember { mutableStateOf(vm.app.series.get(k)) }
    fun put(f: (SeriesPrefs.S) -> SeriesPrefs.S) { vm.app.series.set(k, f); s = vm.app.series.get(k) }
    Text(stringResource(R.string.intro_help), Modifier.padding(horizontal = 14.dp).padding(bottom = 10.dp), color = Color(0xFFC5CDDC), fontSize = 15.sp, lineHeight = 21.sp)
    Box(Modifier.firstFocus()) { SettingRow(I.PlayArrow, stringResource(R.string.intro_from), if (s.from >= 0) clock(s.from) else "–", onClick = { put { it.copy(from = e.position, to = if (it.to > e.position) it.to else -1) } }) }
    SettingRow(I.SkipNext, stringResource(R.string.intro_to), if (s.to > 0) clock(s.to) else "–", onClick = { put { x -> val f = if (x.from in 0 until e.position) x.from else 0; x.copy(from = f, to = e.position) } })
    if (s.from >= 0 || s.to >= 0) TextBtn(stringResource(R.string.delete), { put { it.copy(from = -1, to = -1) } }, Danger)
}
@Composable
fun ColumnScope.InfoPanel(e: Engine) {
    var l by remember { mutableStateOf(e.info()) }; LaunchedEffect(Unit) { while (true) { delay(1500); l = e.info() } }
    Column(Modifier.firstFocus().focusable()) { l.forEach { (t, v) -> Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp)) { Text(stringResource(t), Modifier.width(110.dp), color = ak.dim, fontSize = 15.sp); Text(v, Modifier.weight(1f), color = Color.White, fontSize = 15.sp, lineHeight = 20.sp) } } }
}

/** Görüntüyü Resimler/Armageddon klasörüne kaydeder. */
fun capture(vm: Vm, a: android.app.Activity?) {
    val v = vm.app.engine.surface() ?: return vm.app.say(R.string.shot_failed)
    if (Build.VERSION.SDK_INT < 29 && a != null && a.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) { a.requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 77); return }
    val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
    runCatching { PixelCopy.request(v, b, { r -> if (r != PixelCopy.SUCCESS) vm.app.say(R.string.shot_failed) else vm.work({
        val name = "Armageddon_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.ROOT).format(java.util.Date()) + ".jpg"
        if (Build.VERSION.SDK_INT >= 29) {
            val c = vm.app.contentResolver; val u = c.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg"); put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Armageddon") })!!
            c.openOutputStream(u)!!.use { b.compress(Bitmap.CompressFormat.JPEG, 94, it) }
        } else {
            @Suppress("DEPRECATION") val f = File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Armageddon").apply { mkdirs() }, name)
            f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 94, it) }; android.media.MediaScannerConnection.scanFile(vm.app, arrayOf(f.path), null, null)
        }
    }) { vm.app.say(R.string.shot_saved) } }, Handler(Looper.getMainLooper())) }.onFailure { vm.app.say(R.string.shot_failed) }
}

/** Film bitince: aynı türden birkaç yapım. */
@Composable
fun NextIdeas(vm: Vm) {
    val n = vm.now ?: return; val tv = LocalTv.current; val conf = androidx.compose.ui.platform.LocalConfiguration.current
    if (n.next != null) return
    val l by produceState(emptyList<Poster>(), n) { value = vm.similar(n.meta, n.type, n.id) }
    if (l.isEmpty()) return
    val room = conf.screenHeightDp - 150; val w = minOf(if (tv) 112 else 104, ((room - 64) * 2 / 3).coerceAtLeast(60)); val fit = ((conf.screenWidthDp - 60) / (w + 14)).coerceIn(2, 5)
    Text(stringResource(R.string.watch_this_too), Modifier.padding(top = 18.dp, bottom = 10.dp), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { l.take(fit).forEach { p -> PosterCard(p.name, p.info, p.poster, false, { vm.back(); vm.open(p) }, w.dp) } }
}
