package com.armageddon.play.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.gestures.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.armageddon.play.MainActivity
import com.armageddon.play.R
import com.armageddon.play.data.*
import com.armageddon.play.play.Engine
import com.armageddon.play.play.Fit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.videolan.libvlc.util.VLCVideoLayout
import kotlin.math.abs
import kotlin.math.roundToInt

tailrec fun Context.activity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.activity(); else -> null }

enum class Panel { SUBS, AUDIO, SPEED, FIT, LIST, SLEEP, MORE, SOURCES, FIND, SUBFILE, INTRO, INFO }
private class Hud(val icon: ImageVector, val text: String, val level: Float = -1f)

@Composable
fun PlayerScreen(vm: Vm) {
    val e = vm.app.engine
    val c = LocalContext.current; val a = remember { c.activity() }
    val tv = LocalTv.current
    DisposableEffect(Unit) {
        val w = a?.window ?: return@DisposableEffect onDispose {}
        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val ctl = WindowCompat.getInsetsController(w, w.decorView).apply { systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(WindowInsetsCompat.Type.systemBars()) }
        onDispose {
            w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); ctl.show(WindowInsetsCompat.Type.systemBars())
            w.attributes = w.attributes.apply { screenBrightness = -1f }
            // Oynatıcıdan çıkınca telefonda dikeye zorla (otomatik döndürme açık olsa da yatayda takılı kalmasın); TV'de serbest bırak.
            a.requestedOrientation = if (tv) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }
    var turned by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(e.portrait, turned) { if (!tv) a?.requestedOrientation = turned ?: if (e.portrait) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
    val conf = LocalConfiguration.current
    LaunchedEffect(conf.orientation, conf.screenWidthDp) { delay(60); e.relayout() }
    LaunchedEffect(e.item == null) { if (e.item == null) { delay(300); if (e.item == null && vm.screen == Screen.Player) vm.back() } }
    // Uyku zamanlayıcısı ve ekran kilidi: durmuş video ekranı açık tutmaz.
    LaunchedEffect(e.playing) { a?.window?.let { if (e.playing) it.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else { delay(180_000); it.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } } }
    val zoom = remember { mutableFloatStateOf(1f) }; val pan = remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(e.item?.key) { zoom.floatValue = 1f; pan.value = Offset.Zero }
    LaunchedEffect(zoom.floatValue) { delay(40); e.relayout() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).clipToBounds()) {
        val w = maxWidth; val h = maxHeight
        AndroidView({ x -> VLCVideoLayout(x).also { it.keepScreenOn = false; e.attach(it) } }, Modifier.align(Alignment.Center).offset { androidx.compose.ui.unit.IntOffset(pan.value.x.roundToInt(), pan.value.y.roundToInt()) }.requiredSize(w * zoom.floatValue, h * zoom.floatValue), onRelease = { e.detach(it) })
        if (!vm.pip) ArmageddonTheme(true) { PlayerControls(vm, e, a, onRotate = { turned = if (conf.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }, zoom = zoom, pan = pan) }
    }
}

@Composable
fun PlayerControls(vm: Vm, e: Engine, a: Activity?, onRotate: () -> Unit, start: Boolean = true, startPanel: Panel? = null, zoom: MutableFloatState = remember { mutableFloatStateOf(1f) }, pan: MutableState<Offset> = remember { mutableStateOf(Offset.Zero) }) {
    val tv = LocalTv.current
    val i = e.item ?: return
    var show by remember { mutableStateOf(start) }
    var panel by remember { mutableStateOf(startPanel) }
    var locked by remember { mutableStateOf(false) }
    var hud by remember { mutableStateOf<Hud?>(null) }
    var poke by remember { mutableIntStateOf(0) }
    var drag by remember { mutableStateOf<Long?>(null) }
    val root = remember { FocusRequester() }; val playBtn = remember { FocusRequester() }; val bar = remember { FocusRequester() }
    val am = remember { vm.app.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    fun hud(h: Hud) { hud = h }

    LaunchedEffect(hud) { if (hud != null) { delay(900); hud = null } }
    LaunchedEffect(i.key) { show = true; poke++ }
    LaunchedEffect(show, poke, e.playing, panel, drag) { if (show && panel == null && drag == null && e.playing) { delay(if (tv) 5000 else 3500); show = false } }
    LaunchedEffect(show, panel, e.error, e.ended) { if (tv) { delay(80); if (panel == null) runCatching { if (show && !i.live) playBtn.requestFocus() else if (!e.error) root.requestFocus() } } }
    // Konum saniyede birkaç kez değişir; ekran yalnız sonuç değişince çizilsin.
    val nextLeft by remember(e) { derivedStateOf { nextIn(vm, e).let { if (it < 0) -1L else it / 1000 * 1000 } } }; val intro by remember(e, panel) { derivedStateOf { if (nextIn(vm, e) >= 0) -1L else introEnd(vm, e) } }
    val near by remember(e) { derivedStateOf { e.duration > 300_000 && e.duration - e.position < 150_000 } }
    LaunchedEffect(vm.now?.next, near) { if (near && vm.prefs.value.autoNext) vm.prepareNext() }
    val goBack = { when { panel == Panel.FIND || panel == Panel.SUBFILE -> panel = Panel.SUBS; panel == Panel.INTRO || panel == Panel.INFO -> panel = Panel.MORE; panel != null -> panel = null; tv && nextLeft >= 0 -> vm.now?.stay = true; locked -> { show = true; poke++ }; tv && show && e.playing -> show = false; else -> vm.back() } }
    BackHandler(panel != null || locked || (tv && show && e.playing)) { goBack() }

    var target by remember { mutableStateOf<Long?>(null) }
    // Tuş basılı kalınca her adımda değil, durunca atlar.
    LaunchedEffect(target) { target?.let { t -> delay(350); e.seek(t); target = null } }
    fun step(ms: Long) { if (i.live && !e.seekable) return; val t = ((target ?: e.position) + ms).coerceIn(0, e.duration.coerceAtLeast(0)); target = t; hud(Hud(if (ms < 0) I.Replay10 else I.Forward10, clock(t) + if (e.duration > 0) " / " + clock(e.duration) else "")) }
    val zaps = vm.zapping(i); val many = e.queue.size > 1 || zaps != null
    fun zap(d: Int) { if (zaps != null) vm.zapBy(d) else e.zap(d); show = true; poke++ }

    val keys = Modifier.onPreviewKeyEvent { k ->
        // Compose geri tuşunu önce odağı bir üste taşımak için harcar; o zaman iki kez basmak gerekirdi.
        if (tv && k.key == Key.Back) { if (k.type == KeyEventType.KeyUp) goBack(); return@onPreviewKeyEvent true }
        if (k.type != KeyEventType.KeyDown) return@onPreviewKeyEvent k.key in listOf(Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause) || (!show && panel == null && (isOk(k.key) || k.key in listOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown)))
        poke++
        when (k.key) {
            Key.MediaPlayPause, Key.Spacebar -> { e.toggle(); show = true; true }
            Key.MediaPlay -> { e.resume(); true }
            Key.MediaPause -> { e.pause(); show = true; true }
            Key.MediaStop -> { vm.back(); true }
            Key.MediaFastForward -> { step(30_000); true }
            Key.MediaRewind -> { step(-30_000); true }
            Key.MediaNext -> { if (i.live) zap(1) else e.go(1); true }
            Key.MediaPrevious -> { if (i.live) zap(-1) else e.go(-1); true }
            Key.ChannelUp -> { if (i.live) zap(1); true }
            Key.ChannelDown -> { if (i.live) zap(-1); true }
            Key.Captions -> { panel = Panel.SUBS; true }
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.ButtonA -> if (tv && !show && panel == null && !e.error && nextLeft >= 0) { vm.goNext(); true } else if (tv && !show && panel == null && !e.error && intro >= 0) { e.seek(intro); true } else if (!tv || show && !i.live || panel != null || e.error) false else { if (i.live) { if (show) panel = Panel.LIST else show = true } else { e.toggle(); show = true }; true }
            else -> if (!tv || show && !i.live || panel != null || e.error) false else when {
                isOk(k.key) -> { if (i.live) { if (show) { panel = Panel.LIST } else { show = true } } else { e.toggle(); show = true }; true }
                k.key == Key.DirectionLeft -> { if (i.live) { if (show) return@onPreviewKeyEvent false; show = true } else step(-10_000); true }
                k.key == Key.DirectionRight -> { if (i.live) { if (show) return@onPreviewKeyEvent false; show = true } else step(10_000); true }
                k.key == Key.DirectionUp -> { if (i.live) zap(1) else show = true; true }
                k.key == Key.DirectionDown -> { if (i.live) zap(-1) else show = true; true }
                k.key == Key.Menu -> { panel = Panel.MORE; true }
                else -> false
            }
        }
    }

    val touch = if (tv) Modifier else Modifier.pointerInput(locked) {
        detectTapGestures(onPress = { tryAwaitRelease(); if (e.fast) { e.fast(false); hud = null } }, onLongPress = { if (!locked && !i.live && e.playing) e.fast(true) }, onTap = { show = !show; poke++ }, onDoubleTap = { o -> if (!locked) when { o.x < size.width * .35f -> step(-10_000); o.x > size.width * .65f -> step(10_000); else -> e.toggle() } })
    }.pointerInput(locked) {
        // İki parmak: yakınlaştırma ve kaydırma. Tek parmak hareketleri aşağıda.
        if (!locked) awaitEachGesture {
            awaitFirstDown(false, androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            var two = false
            do {
                val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                if (ev.changes.count { it.pressed } >= 2) {
                    two = true; val z = (zoom.floatValue * ev.calculateZoom()).coerceIn(1f, 4f); zoom.floatValue = z; val p = pan.value + ev.calculatePan(); val mx = size.width * (z - 1) / 2; val my = size.height * (z - 1) / 2
                    pan.value = Offset(p.x.coerceIn(-mx, mx), p.y.coerceIn(-my, my)); hud = Hud(I.Fullscreen, "%" + (z * 100).roundToInt())
                }
                if (two) ev.changes.forEach { it.consume() }
            } while (ev.changes.any { it.pressed })
        }
    }.pointerInput(locked, i.key) {
        if (locked) return@pointerInput
        var mode = 0; var base = 0f; var sum = Offset.Zero; var from = 0L; var left = false
        detectDragGestures({ o -> mode = if (o.y < size.height * .1f || o.y > size.height * .92f) 9 else 0; sum = Offset.Zero; left = o.x < size.width / 2; from = e.position },
            { if (mode == 1) drag?.let { e.seek(it) }; drag = null; poke++ }, { drag = null }) { ch, d ->
            sum += d
            if (mode == 0 && (abs(sum.x) > 24 || abs(sum.y) > 24)) {
                mode = if (abs(sum.x) > abs(sum.y)) (if (i.live && !e.seekable) 9 else 1) else if (left) 2 else 3
                base = when (mode) { 2 -> a?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: runCatching { android.provider.Settings.System.getInt(vm.app.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(.5f); 3 -> am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / am.getStreamMaxVolume(AudioManager.STREAM_MUSIC); else -> 0f }
                sum = Offset.Zero
            }
            when (mode) {
                1 -> { val t = (from + (sum.x / size.width * 120_000)).toLong().coerceIn(0, e.duration.coerceAtLeast(0)); drag = t; hud(Hud(if (sum.x < 0) I.Replay10 else I.Forward10, clock(t) + "  " + (if (t >= from) "+" else "−") + clock(abs(t - from)))) }
                2 -> { val v = (base - sum.y / size.height * 1.3f).coerceIn(.01f, 1f); a?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = v } }; hud(Hud(I.BrightnessMedium, "%" + (v * 100).roundToInt(), v)) }
                3 -> { val v = (base - sum.y / size.height * 1.3f).coerceIn(0f, 1f); val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC); runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, (v * max).roundToInt(), 0) }; hud(Hud(I.VolumeUp, "%" + (v * 100).roundToInt(), v)) }
            }
            ch.consume()
        }
    }

    Box(Modifier.fillMaxSize().then(keys).then(touch).then(if (tv) Modifier.focusRequester(root).focusable() else Modifier)) {
        if (e.buffering && !e.error) CircularProgressIndicator(Modifier.align(Alignment.Center).size(54.dp), color = Color.White, strokeWidth = 3.dp)
        AnimatedVisibility(show && !locked, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().height(130.dp).background(Brush.verticalGradient(listOf(Color(0xC4000000), Color.Transparent))))
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(190.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE0000000)))))
                TopRow(vm, e, i, tv, a) { panel = it }
                if (!tv && !e.error && !e.ended && !(e.buffering && !e.started)) Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(30.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (i.live) { if (many) Round(I.SkipPrevious, R.string.previous) { zap(-1) } } else Round(I.Replay10, R.string.back_10) { step(-10_000) }
                    BigPlay(e.playing, 74.dp) { e.toggle(); poke++ }
                    if (i.live) { if (many) Round(I.SkipNext, R.string.next) { zap(1) } } else Round(I.Forward10, R.string.forward_10) { step(10_000) }
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(if (tv) Modifier.padding(start = 40.dp, end = 40.dp, bottom = 26.dp) else Modifier.windowInsetsPadding(WindowInsets.displayCutout).padding(start = 16.dp, end = 16.dp, bottom = 10.dp))) {
                    if (i.live) LiveInfo(vm, e, i) else if (e.duration > 0) {
                        val pos = drag ?: target ?: e.position
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(clock(pos), color = Color.White, fontSize = 14.sp)
                            Seek((pos.toFloat() / e.duration).coerceIn(0f, 1f), { drag = (it * e.duration).toLong(); poke++ }, Modifier.weight(1f).padding(horizontal = 12.dp).focusRequester(bar), { drag?.let { e.seek(it) }; drag = null }, track = Color(0x66FFFFFF))
                            Text(clock(e.duration), color = Color.White, fontSize = 14.sp)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (tv && !i.live) { Ic(if (e.playing) I.Pause else I.PlayArrow, stringResource(if (e.playing) R.string.pause else R.string.play), { e.toggle() }, Color.White, modifier = Modifier.focusRequester(playBtn)); if (e.queue.size > 1) Ic(I.SkipPrevious, stringResource(R.string.previous), { e.go(-1) }, Color.White, e.index > 0) }
                        if (!i.live && e.queue.size > 1) { if (!tv) Ic(I.SkipPrevious, stringResource(R.string.previous), { e.go(-1) }, Color.White, e.index > 0); Ic(I.SkipNext, stringResource(R.string.next), { e.go(1) }, Color.White, e.index < e.queue.lastIndex) }
                        if (many) Ic(I.ViewList, stringResource(if (i.live) R.string.channels else R.string.queue), { panel = Panel.LIST }, Color.White)
                        if (!tv) Ic(I.Lock, stringResource(R.string.lock), { locked = true; show = false }, Color.White)
                        Spacer(Modifier.weight(1f))
                        if (i.meta != null) Ic(I.SwapHoriz, stringResource(R.string.change_source), { panel = Panel.SOURCES }, Color.White)
                        if (!i.live) Ic(I.Subtitles, stringResource(R.string.subtitles), { panel = Panel.SUBS }, if (e.textId >= 0) ak.blueText else Color.White)
                        if (e.audio.size > 1) Ic(I.Audiotrack, stringResource(R.string.audio_track), { panel = Panel.AUDIO }, Color.White)
                        if (!i.live) Ic(I.Speed, stringResource(R.string.speed), { panel = Panel.SPEED }, if (e.rate != 1f) ak.blueText else Color.White)
                        Ic(I.AspectRatio, stringResource(R.string.picture_size), { panel = Panel.FIT }, Color.White)
                        if (!tv) Ic(I.ScreenRotation, stringResource(R.string.rotate), onRotate, Color.White)
                        Ic(I.MoreVert, stringResource(R.string.more), { panel = Panel.MORE }, Color.White)
                    }
                }
            }
        }
        if (locked) AnimatedVisibility(show, Modifier.align(Alignment.CenterStart).padding(start = 26.dp), enter = fadeIn(), exit = fadeOut()) { Row(Modifier.clip(CircleShape).background(Color(0xAA05080F)).clickable { locked = false; show = true; poke++ }.padding(horizontal = 18.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) { Icon(I.LockOpen, null, tint = Color.White); Text(stringResource(R.string.unlock), Modifier.padding(start = 10.dp), color = Color.White, fontSize = 15.sp) } }
        if (panel == null && !locked && !e.error) { if (nextLeft >= 0) NextCard(vm, e, nextLeft) else if (intro >= 0) SkipIntro(e, intro) }
        if (tv && !show) PlayerNews(vm)
        if (e.fast) Row(Modifier.align(Alignment.TopCenter).padding(top = 26.dp).clip(CircleShape).background(Color(0xCC0B101B)).padding(horizontal = 18.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) { Icon(I.Bolt, null, Modifier.size(19.dp), tint = ak.blueText); Text("2x", Modifier.padding(start = 6.dp), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
        if (e.loopA >= 0) Row(Modifier.align(Alignment.TopStart).padding(start = if (tv) 40.dp else 20.dp, top = if (tv) 86.dp else 66.dp).clip(CircleShape).background(Color(0xCC0B101B)).clickable { e.loop() }.padding(horizontal = 14.dp, vertical = 8.dp)) { Text(if (e.loopB > 0) "A-B  ${clock(e.loopA)} – ${clock(e.loopB)}" else stringResource(R.string.pick_b, clock(e.loopA)), color = Color.White, fontSize = 14.sp) }
        val from = e.resumedAt
        if (from > 0 && show && !locked && panel == null && e.started && e.position < from + 12_000) Box(Modifier.align(Alignment.BottomStart).padding(start = if (tv) 40.dp else 20.dp, bottom = if (tv) 130.dp else 112.dp)) { Row(Modifier.clip(CircleShape).background(Color(0xCC0E1626)).tvRing(CircleShape).clickable { e.restart() }.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) { Icon(I.Replay, null, Modifier.size(19.dp), tint = ak.blueText); Text(stringResource(R.string.resumed, clock(from)), Modifier.padding(start = 9.dp), color = Color.White, fontSize = 15.sp) } }
        vm.opening?.let { p -> Row(Modifier.align(Alignment.TopCenter).padding(top = if (tv) 30.dp else 62.dp).clip(CircleShape).background(Color(0xE60B101B)).padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp); Text(stringResource(R.string.channel_opening, p.name), Modifier.padding(start = 12.dp), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium) } }
        hud?.let { h -> Column(Modifier.align(Alignment.TopCenter).padding(top = 60.dp).clip(R16).background(Color(0xCC0B101B)).padding(horizontal = 20.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) { Row(verticalAlignment = Alignment.CenterVertically) { Icon(h.icon, null, Modifier.size(24.dp), tint = Color.White); Text(h.text, Modifier.padding(start = 12.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }; if (h.level >= 0) Bar(h.level, Modifier.padding(top = 10.dp).width(150.dp), track = Color(0x55FFFFFF)) } }
        if (e.error) Column(Modifier.align(Alignment.Center).padding(24.dp).widthIn(max = 540.dp).clip(R16).background(Color(0xE60E121C)).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(I.Error, null, Modifier.size(38.dp), tint = Danger); Text(stringResource(if (i.live) R.string.channel_failed else R.string.video_failed), Modifier.padding(top = 12.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(stringResource(if (i.online) R.string.stream_failed_sub else R.string.video_failed_sub), Modifier.padding(top = 6.dp, bottom = 16.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 21.sp)
            @OptIn(ExperimentalLayoutApi::class) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                MainBtn(stringResource(R.string.try_again), { e.retry() }, Modifier.firstFocus())
                Meta.parse(i.meta)?.let { p -> TextBtn(stringResource(R.string.other_source), { vm.back(); if (vm.screen !is Screen.Sources) vm.open(Screen.Sources(p[0], p[1], i.title, p[2])) }) }
                if (i.live && many) TextBtn(stringResource(R.string.next_channel), { zap(1) })
                TextBtn(stringResource(R.string.close), { vm.back() })
            }
        }
        // Film bitince denetimler yerine koyu zeminde yalnız bunlar durur.
        if (e.ended && !e.error && panel == null) Box(Modifier.fillMaxSize().background(Color(0xE605080F)).pointerInput(Unit) { detectTapGestures { } }) { if (!tv) Box(Modifier.windowInsetsPadding(WindowInsets.displayCutout).padding(6.dp)) { Ic(I.ArrowBack, stringResource(R.string.back), { vm.back() }, Color.White) } }
        if (e.ended && !e.error && panel == null) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) { MainBtn(stringResource(R.string.watch_again), { e.seek(0) }, Modifier.firstFocus(), icon = I.Replay); NextIdeas(vm) }
        panel?.let { p -> Side(vm, e, i, p, { panel = it }) { panel = null; poke++ } }
    }
}

@Composable
private fun Round(icon: ImageVector, label: Int, onClick: () -> Unit) = Box(Modifier.size(56.dp).clip(CircleShape).background(Color(0x66060A14)).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Icon(icon, stringResource(label), Modifier.size(32.dp), tint = Color.White) }

@Composable
private fun TopRow(vm: Vm, e: Engine, i: Item, tv: Boolean, a: Activity?, onPanel: (Panel) -> Unit) = Row(Modifier.fillMaxWidth().then(if (tv) Modifier.padding(start = 40.dp, end = 34.dp, top = 24.dp) else Modifier.windowInsetsPadding(WindowInsets.displayCutout).padding(start = 6.dp, end = 6.dp, top = 6.dp)), verticalAlignment = Alignment.CenterVertically) {
    if (!tv) Ic(I.ArrowBack, stringResource(R.string.back), { vm.back() }, Color.White)
    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) { Text(i.title, color = Color.White, fontSize = if (tv) 22.sp else 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); val s = if (i.live) i.group else i.sub; if (s.isNotEmpty()) Text(s, color = Color(0xFFC5CDDC), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    if (vm.app.sleep.on) Ic(I.Bedtime, stringResource(R.string.sleep_timer), { onPanel(Panel.SLEEP) }, ak.blueText)
    if (!tv) {
        Ic(I.Cast, stringResource(R.string.play_on_tv), { e.pause(); e.save(); vm.back(); vm.open(Screen.Send(i)) }, Color.White)
        if ((a as? MainActivity)?.canPip == true) Ic(I.PictureInPictureAlt, stringResource(R.string.small_window), { a.enterPip() }, Color.White)
    }
}

@Composable
private fun LiveInfo(vm: Vm, e: Engine, i: Item) {
    val g by vm.app.live.guide.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(20_000); now = System.currentTimeMillis() } }
    val l = remember(g, now, i.key) { vm.app.live.programmes(i).filter { it.stop > now }.take(2) }
    val t = java.time.format.DateTimeFormatter.ofPattern("HH:mm"); fun at(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).format(t)
    Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (i.art != null) Art(i.art, I.LiveTv, Modifier.size(74.dp, 52.dp).clip(R12), ContentScale.Fit, 24.dp)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            val p = l.firstOrNull { it.start <= now }
            if (p != null) { Text(p.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) { Text(at(p.start), color = Color(0xFFC5CDDC), fontSize = 13.sp); Bar((now - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1), Modifier.padding(horizontal = 10.dp).width(170.dp), track = Color(0x55FFFFFF)); Text(at(p.stop), color = Color(0xFFC5CDDC), fontSize = 13.sp) } }
            l.firstOrNull { it.start > now }?.let { n -> Text(stringResource(R.string.up_next, at(n.start), n.title), Modifier.padding(top = 4.dp), color = Color(0xFFC5CDDC), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Text("${(vm.zapping(i)?.at ?: e.index) + 1}", color = Color(0xFFC5CDDC), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Yatayda sağdan, dikeyde alttan açılan bölüm. */
@Composable
private fun BoxScope.Side(vm: Vm, e: Engine, i: Item, p: Panel, onPanel: (Panel) -> Unit, onClose: () -> Unit) {
    val conf = LocalConfiguration.current; val wide = conf.screenWidthDp > conf.screenHeightDp
    Box(Modifier.fillMaxSize().background(Color(0x55000000)).pointerInput(Unit) { detectTapGestures { onClose() } })
    val title = stringResource(when (p) { Panel.SUBS -> R.string.subtitles; Panel.AUDIO -> R.string.audio_track; Panel.SPEED -> R.string.speed; Panel.FIT -> R.string.picture_size; Panel.LIST -> if (i.live) R.string.channels else R.string.queue; Panel.SLEEP -> R.string.sleep_timer; Panel.MORE -> R.string.more; Panel.SOURCES -> R.string.change_source; Panel.FIND -> R.string.find_subs; Panel.SUBFILE -> R.string.sub_from_file; Panel.INTRO -> R.string.skip_intro; Panel.INFO -> R.string.video_info })
    Column(Modifier.then(if (wide) Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(376.dp) else Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = (conf.screenHeightDp * .66f).dp)).background(Color(0xF20B0F18)).pointerInput(Unit) { detectTapGestures { } }.focusGroup().padding(start = 10.dp, end = 10.dp, top = 18.dp, bottom = 10.dp)) {
        Text(title, Modifier.padding(start = 14.dp, bottom = 10.dp), color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        val zaps = if (p == Panel.LIST) vm.zapping(i) else null
        if (zaps != null) LazyColumn(state = rememberLazyListState((zaps.at - 2).coerceAtLeast(0))) { itemsIndexed(zaps.list) { n, x -> Line(x.name, "", { onClose(); if (n != zaps.at) vm.channel(zaps.list, n) }, if (n == zaps.at) Modifier.firstFocus() else Modifier, on = n == zaps.at) { ChannelArt(x, Modifier.size(58.dp, 40.dp).clip(R12), 15) } } }
        else if (p == Panel.LIST) {
            val st = rememberLazyListState((e.index - 2).coerceAtLeast(0))
            LazyColumn(state = st) { itemsIndexed(e.queue) { n, x -> Line(x.title, if (x.live) vm.app.live.now(x)?.title ?: x.group else x.sub, { onClose(); if (x.live) e.zap(n - e.index) else e.jump(n) }, if (n == e.index) Modifier.firstFocus() else Modifier, on = n == e.index) { if (x.live) Art(x.art, I.LiveTv, Modifier.size(58.dp, 40.dp).clip(R12), ContentScale.Fit, 20.dp) else Text("${n + 1}", Modifier.width(30.dp), color = ak.dim, fontSize = 14.sp) } } }
        } else Column(Modifier.verticalScroll(rememberScrollState())) { when (p) {
            Panel.SUBS -> SubPanel(vm, e, i, onPanel, onClose)
            Panel.SOURCES -> SourcePanel(vm, onClose)
            Panel.FIND -> FindSubs(vm, e, i, onClose)
            Panel.SUBFILE -> PickSubFile(vm) { f -> vm.work({ vm.app.submem.put(i.key, Sub(f.name, ""), f.readBytes()) }) { e.addSub(it); vm.app.say(R.string.sub_added) }; onClose() }
            Panel.INTRO -> IntroPanel(vm, e, i)
            Panel.INFO -> InfoPanel(e)
            Panel.AUDIO -> { val w = vm.prefs.value.speech(vm.app.lang); val l = remember(e.audio) { e.audio.sortedBy { rank(it, w) } }; l.forEachIndexed { n, t -> Pick(trackName(t, true, vm.app.lang), t.id == e.audioId, { e.pickAudio(t.id) }, if (n == 0) Modifier.firstFocus() else Modifier) }; Delay(R.string.audio_delay, e.audioDelay) { e.delayAudio(it) } }
            Panel.SPEED -> listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { r -> Pick(if (r == 1f) stringResource(R.string.normal) else "${r}x", e.rate == r, { e.speed(r); onClose() }, if (e.rate == r) Modifier.firstFocus() else Modifier) }
            Panel.FIT -> listOf(Fit.FIT to R.string.fit, Fit.FILL to R.string.fill, Fit.STRETCH to R.string.stretch, Fit.R16_9 to 0, Fit.R4_3 to 0).forEach { (f, n) -> Pick(if (n != 0) stringResource(n) else if (f == Fit.R16_9) "16:9" else "4:3", e.fit == f, { e.scale(f); onClose() }, if (e.fit == f) Modifier.firstFocus() else Modifier) }
            Panel.SLEEP -> SleepRows(vm, onClose)
            else -> MoreRows(vm, e, i, onPanel, onClose)
        } }
    }
}

@Composable
private fun SleepRows(vm: Vm, onClose: () -> Unit) {
    val s = vm.app.sleep
    if (s.until > 0) Text(stringResource(R.string.sleep_left, left(s.left())), Modifier.padding(start = 14.dp, bottom = 8.dp), color = ak.blueText, fontSize = 15.sp)
    listOf(15, 30, 45, 60, 90).forEachIndexed { n, m -> Pick(stringResource(R.string.n_min, m), false, { s.set(m); vm.app.say(R.string.sleep_set, m); onClose() }, if (n == 0) Modifier.firstFocus() else Modifier) }
    Pick(stringResource(R.string.end_of_video), s.endOfVideo, { s.atEnd(); onClose() })
    if (s.on) Pick(stringResource(R.string.turn_off), false, { s.cancel(); onClose() })
}

@Composable
private fun MoreRows(vm: Vm, e: Engine, i: Item, onPanel: (Panel) -> Unit, onClose: () -> Unit) {
    val s by vm.prefs.state.collectAsState()
    val fav by vm.app.live.favorites.collectAsState()
    val ch = vm.poster(i); val mine by vm.app.channels.state.collectAsState()
    if (ch != null) Box(Modifier.firstFocus()) { val on = mine.any { it.type == ch.type && it.id == ch.id }; SheetRow(if (on) I.Star else I.StarBorder, stringResource(if (on) R.string.unfavorite else R.string.favorite), { vm.app.channels.toggle(ch) }, color = Color.White) }
    else if (i.live && i.meta == null) Box(Modifier.firstFocus()) { SheetRow(if (i.key in fav) I.Star else I.StarBorder, stringResource(if (i.key in fav) R.string.unfavorite else R.string.favorite), { vm.app.live.toggle(i.key) }, color = Color.White) }
    SheetRow(I.Bedtime, stringResource(R.string.sleep_timer), { onPanel(Panel.SLEEP) }, color = Color.White)
    SheetRow(I.AspectRatio, stringResource(R.string.picture_size), { onPanel(Panel.FIT) }, color = Color.White)
    if (e.audio.isNotEmpty()) SheetRow(I.Audiotrack, stringResource(R.string.audio_track), { onPanel(Panel.AUDIO) }, color = Color.White)
    val a = LocalContext.current.activity(); val tv = LocalTv.current
    if (!i.live) {
        if (vm.hasVlc) SheetRow(I.OpenInNew, stringResource(R.string.open_vlc), { val p = e.position; e.pause(); vm.back(); vm.vlc(i, p) }, color = Color.White)
        if (SeriesPrefs.key(i) != null) SheetRow(I.SkipNext, stringResource(R.string.skip_intro), { onPanel(Panel.INTRO) }, color = Color.White)
        SheetRow(I.Repeat, if (e.loopA < 0) stringResource(R.string.loop_a) else if (e.loopB < 0) stringResource(R.string.loop_b) else stringResource(R.string.loop_off), { e.loop(); onClose() }, color = Color.White)
    }
    SheetRow(I.PhotoCamera, stringResource(R.string.screenshot), { onClose(); capture(vm, a) }, color = Color.White)
    SheetRow(I.Info, stringResource(R.string.video_info), { onPanel(Panel.INFO) }, color = Color.White)
    if (!tv) SettingRow(I.Audiotrack, stringResource(R.string.background_sound), sub = stringResource(R.string.background_sub), onClick = { vm.prefs.update { it.copy(background = !it.background) } }) { Toggle(s.background) }
    SettingRow(I.Equalizer, stringResource(R.string.equalizer), onClick = { vm.prefs.update { it.copy(eqOn = !it.eqOn) }; e.equalize() }) { Toggle(s.eqOn) }
    SettingRow(I.Memory, stringResource(R.string.hardware), sub = stringResource(R.string.hardware_sub), onClick = { vm.prefs.update { it.copy(hardware = !it.hardware) }; onClose(); e.retry() }) { Toggle(s.hardware) }
}

@Composable
private fun Delay(label: Int, v: Long, set: (Long) -> Unit) = Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(stringResource(label), Modifier.weight(1f), color = Color.White, fontSize = 15.sp)
    TextBtn("−", { set(v - 250) }); Text("%.2f sn".format(v / 1000.0).let { if (LocalConfiguration.current.locales[0].language == "tr") it else it.replace("sn", "s") }, color = Color.White, fontSize = 15.sp); TextBtn("+", { set(v + 250) })
}

/** Parçanın ekrandaki adı. Dosyada dil yazmıyorsa bu açıkça söylenir, "Parça 1" denmez. */
@Composable
fun trackName(t: com.armageddon.play.play.Trk, audio: Boolean, app: String): String {
    val l = t.lang?.let { Langs.name(it, app) }?.let { if (t.guess) stringResource(R.string.lang_guess, it) else it }
    if (l == null && t.name.isEmpty()) return stringResource(if (audio) R.string.audio_n else R.string.text_n, t.no) + " • " + stringResource(if (t.picture) R.string.sub_picture else R.string.lang_unknown)
    return listOfNotNull(l, t.name.takeIf { n -> n.isNotEmpty() && foldText(n) != l?.let(::foldText) }).joinToString(" • ")
}
/** Seçilen diller başta, dili yazmayanlar sonda. */
private fun rank(t: com.armageddon.play.play.Trk, want: List<String>) = want.indexOf(t.lang).let { if (it >= 0) it else if (t.lang != null) want.size else want.size + 1 }

@Composable
private fun SubPanel(vm: Vm, e: Engine, i: Item, onPanel: (Panel) -> Unit, onClose: () -> Unit) {
    val s by vm.prefs.state.collectAsState()
    val c = LocalContext.current; val tv = LocalTv.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) vm.work({
            val n = c.contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "alt.srt"
            vm.app.submem.put(i.key, Sub(n, ""), c.contentResolver.openInputStream(u)!!.use { a -> a.readBytes().also { b -> if (b.size > 8 shl 20) throw TooBig() } })
        }) { e.addSub(it); onClose() }
    }
    Pick(stringResource(R.string.off), e.textId < 0, { e.pickText(-1) }, Modifier.firstFocus())
    // Dili yazmayan parça varsa içine bakılır; bölüm açıkken gelir.
    LaunchedEffect(e.texts.size) { e.peek() }
    val lang = vm.app.lang; val want = remember(s.text1, s.text2, lang) { s.reading(lang).ifEmpty { listOf(lang) } }
    val inside = remember(e.texts, want) { e.texts.sortedBy { rank(it, want) } }; val extra = remember(e.extraSubs, want) { e.extraSubs.sortedBy { x -> val c = Langs.code(x.lang); want.indexOf(c).let { if (it >= 0) it else if (c == "en") want.size else if (c != null) want.size + 1 else want.size + 2 } } }
    @Composable fun row(t: com.armageddon.play.play.Trk) = Pick(trackName(t, false, lang), t.id == e.textId, { e.pickText(t.id) })
    @Composable fun row(x: Sub) = Pick(Langs.code(x.lang)?.let { Langs.name(it, lang) } ?: stringResource(R.string.lang_unknown), false, { e.addSub(x, true); onClose() }, sub = x.name)
    val mine = inside.filter { it.lang in want }; val theirs = extra.filter { Langs.code(it.lang) in want }.take(6)
    mine.forEach { row(it) }; theirs.forEach { row(it) }
    SheetRow(I.Search, stringResource(R.string.find_subs), { onPanel(Panel.FIND) }, color = Color.White)
    SheetRow(I.FileOpen, stringResource(R.string.sub_from_file), { if (tv) onPanel(Panel.SUBFILE) else runCatching { pick.launch(arrayOf("*/*")) }.onFailure { vm.app.say(R.string.no_picker) } }, color = Color.White)
    val known = inside.filter { it.lang != null && it.lang !in want }; val blank = inside.filter { it.lang == null }; val others = extra.filter { it !in theirs }.take(30)
    known.forEach { row(it) }
    if (others.isNotEmpty()) { Text(stringResource(R.string.from_addons), Modifier.padding(start = 14.dp, top = 10.dp, bottom = 4.dp), color = ak.dim, fontSize = 14.sp); others.forEach { row(it) } }
    if (blank.isNotEmpty()) { Text(stringResource(if (e.peeking) R.string.lang_looking else R.string.lang_unknown_head), Modifier.padding(start = 14.dp, top = 10.dp, bottom = 4.dp), color = ak.dim, fontSize = 14.sp); blank.forEach { row(it) } }
    if (e.textId >= 0) Delay(R.string.sub_delay, e.subDelay) { e.delaySub(it) }
    Text(stringResource(R.string.sub_size), Modifier.padding(start = 14.dp, top = 12.dp, bottom = 8.dp), color = ak.dim, fontSize = 14.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { SubSize.entries.forEach { z -> Chip(stringResource(sizeName(z)), s.subSize == z, { vm.prefs.update { it.copy(subSize = z) }; e.restyle() }) } }
    Text(stringResource(R.string.sub_place), Modifier.padding(start = 14.dp, top = 12.dp, bottom = 8.dp), color = ak.dim, fontSize = 14.sp)
    Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Ic(I.KeyboardArrowDown, stringResource(R.string.lower), { vm.prefs.update { it.copy(subUp = (it.subUp - 1).coerceAtLeast(0)) }; e.restyle() }, Color.White, s.subUp > 0); Text(if (s.subUp == 0) stringResource(R.string.normal) else "+${s.subUp}", color = Color.White, fontSize = 15.sp); Ic(I.KeyboardArrowUp, stringResource(R.string.higher), { vm.prefs.update { it.copy(subUp = (it.subUp + 1).coerceAtMost(8)) }; e.restyle() }, Color.White, s.subUp < 8) }
    Text(stringResource(R.string.sub_color), Modifier.padding(start = 14.dp, top = 12.dp, bottom = 8.dp), color = ak.dim, fontSize = 14.sp)
    Colors(s.subColor) { v -> vm.prefs.update { it.copy(subColor = v) }; e.restyle() }
    SettingRow(I.FormatColorText, stringResource(R.string.sub_box), onClick = { vm.prefs.update { it.copy(subBox = !it.subBox) }; e.restyle() }) { Toggle(s.subBox) }
}
fun sizeName(z: SubSize) = when (z) { SubSize.SMALL -> R.string.small; SubSize.NORMAL -> R.string.normal; SubSize.LARGE -> R.string.large; SubSize.HUGE -> R.string.huge }
@Composable fun langName(l: String?): String { val loc = LocalConfiguration.current.locales[0]; if (l == null) return "?"; val n = java.util.Locale.forLanguageTag(l.replace('_', '-')).getDisplayLanguage(loc); return if (n.isEmpty() || n == l) l else n.replaceFirstChar { it.uppercase(loc) } }

@Composable
fun Colors(now: Int, onPick: (Int) -> Unit) = Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    listOf(0xFFFFFF to R.string.white, 0xFFE94D to R.string.yellow, 0x7CD6FF to R.string.cyan, 0x8CF29B to R.string.green).forEach { (v, n) ->
        val label = stringResource(n)
        Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0xFF000000 or v.toLong())).border(if (v == now) 4.dp else 1.dp, if (v == now) ak.blue else ak.line, CircleShape).clickable(onClickLabel = label) { onPick(v) }, contentAlignment = Alignment.Center) { if (v == now) Icon(I.Check, label, tint = Color.Black) }
    }
}
