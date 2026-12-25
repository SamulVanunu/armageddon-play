@file:OptIn(ExperimentalMaterial3Api::class)
package com.armageddon.play.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.armageddon.play.R
import com.armageddon.play.data.clock

val R16 = RoundedCornerShape(16.dp)
val R12 = RoundedCornerShape(12.dp)

@Composable
fun Card(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val a = ak
    if (onClick != null) Surface(onClick, modifier.tvRing(R16), shape = R16, color = a.card, contentColor = a.text, border = BorderStroke(1.dp, a.line)) { Column(content = content) }
    else Surface(modifier, shape = R16, color = a.card, contentColor = a.text, border = BorderStroke(1.dp, a.line)) { Column(content = content) }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}) {
    val tv = LocalTv.current
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(top = if (tv) 22.dp else 0.dp).heightIn(min = 60.dp).padding(start = 6.dp, end = if (tv) 30.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null && !tv) Ic(I.ArrowBack, stringResource(R.string.back), onBack) else Spacer(Modifier.width(14.dp))
        Text(title, Modifier.weight(1f).padding(start = 6.dp).semantics { heading() }, color = ak.text, fontSize = if (tv) 25.sp else 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun Ic(icon: ImageVector, label: String?, onClick: () -> Unit, tint: Color = ak.text, enabled: Boolean = true, modifier: Modifier = Modifier) =
    IconButton(onClick, modifier.size(48.dp).tvRing(CircleShape), enabled = enabled) { Icon(icon, label, tint = if (enabled) tint else tint.copy(alpha = .35f)) }

@Composable
fun SectionTitle(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).semantics { heading() }, color = ak.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action != null) Text("$action  →", Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onAction).padding(horizontal = 12.dp, vertical = 13.dp), color = ak.blueText, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        else Spacer(Modifier.height(46.dp))
    }
}

@Composable
fun Bar(fraction: Float, modifier: Modifier = Modifier, h: Dp = 4.dp, track: Color = ak.track) = Canvas(modifier.height(h)) {
    val r = CornerRadius(size.height / 2)
    drawRoundRect(track, cornerRadius = r)
    if (fraction > 0) drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFF3B9BFF), Color(0xFF0A6BFF))), size = Size((size.width * fraction.coerceIn(0f, 1f)).coerceAtLeast(size.height), size.height), cornerRadius = r)
}

/** Resim yoksa ya da yüklenemezse zeminde simge kalır. */
@Composable
fun Art(data: Any?, icon: ImageVector, modifier: Modifier, fit: ContentScale = ContentScale.Crop, iconSize: Dp = 30.dp, tint: Color = Color(0xFF6C86C4), px: Int = 480) = Box(modifier.background(ak.cardHi), contentAlignment = Alignment.Center) {
    var ok by remember(data) { mutableStateOf(false) }
    if (!ok) Icon(icon, null, Modifier.size(iconSize), tint = tint)
    if (data != null) AsyncImage(ImageRequest.Builder(LocalContext.current).data(data).size(px).build(), null, Modifier.fillMaxSize(), onSuccess = { ok = true }, contentScale = fit)
}

@Composable
fun Tag(text: String, modifier: Modifier = Modifier) = Text(text, modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xCC05080F)).padding(horizontal = 6.dp, vertical = 2.dp), color = Color.White, fontSize = 12.sp, lineHeight = 15.sp)

/** Yatay görüntülü kart: video, kanal ya da bölüm. */
@Composable
fun WideCard(title: String, sub: String, art: Any?, onClick: () -> Unit, width: Dp? = null, fraction: Float = -1f, duration: Long = 0, icon: ImageVector = I.Movie, onLong: (() -> Unit)? = null, contain: Boolean = false, modifier: Modifier = Modifier) {
    val src = remember { MutableInteractionSource() }
    val on by src.collectIsFocusedAsState()
    val tv = LocalTv.current
    Column((if (width != null) modifier.width(width) else modifier.fillMaxWidth()).clip(R16).then(if (tv && on) Modifier.background(TvBlue).border(3.dp, Color.White, R16) else Modifier)
        .combinedClickable(src, if (tv) null else LocalIndication.current, onLongClick = onLong, onClick = onClick).padding(if (tv) 6.dp else 0.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(R12)) {
            Art(art, icon, Modifier.fillMaxSize().then(if (contain) Modifier.padding(0.dp) else Modifier), if (contain) ContentScale.Fit else ContentScale.Crop)
            if (duration > 0) Tag(clock(duration), Modifier.align(Alignment.BottomEnd).padding(end = 7.dp, bottom = if (fraction >= 0) 12.dp else 7.dp))
            if (fraction >= 0) Bar(fraction, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp), track = Color(0x99FFFFFF))
        }
        Text(title, Modifier.padding(start = 4.dp, end = 4.dp, top = 7.dp), color = if (tv && on) Color.White else ak.text, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = if (width != null) 1 else 2, overflow = TextOverflow.Ellipsis)
        Text(sub, Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp), color = if (tv && on) Color(0xFFD5E4FF) else ak.dim, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun PosterCard(title: String, sub: String, art: String?, wide: Boolean, onClick: () -> Unit, width: Dp?, modifier: Modifier = Modifier) {
    val src = remember { MutableInteractionSource() }
    val on by src.collectIsFocusedAsState()
    val tv = LocalTv.current
    Column((if (width != null) modifier.width(width) else modifier.fillMaxWidth()).clip(R16).then(if (tv && on) Modifier.background(TvBlue).border(3.dp, Color.White, R16) else Modifier).clickable(src, if (tv) null else LocalIndication.current, onClick = onClick).padding(if (tv) 6.dp else 0.dp)) {
        Art(art, I.Movie, Modifier.fillMaxWidth().aspectRatio(if (wide) 16 / 9f else 2 / 3f).clip(R12))
        Text(title, Modifier.padding(start = 4.dp, end = 4.dp, top = 7.dp), color = if (tv && on) Color.White else ak.text, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp), color = if (tv && on) Color(0xFFD5E4FF) else ak.dim, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Listelerdeki satır. */
@Composable
fun Line(title: String, sub: String, onClick: () -> Unit, modifier: Modifier = Modifier, onLong: (() -> Unit)? = null, on: Boolean = false, end: @Composable RowScope.() -> Unit = {}, lead: @Composable () -> Unit) = Row(
    modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp).clip(R12).background(if (on) ak.cardHi else Color.Transparent).combinedClickable(onLongClick = onLong, onClick = onClick).heightIn(min = 64.dp).padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically,
) {
    lead()
    Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
        Text(title, color = if (on) ak.blueText else ak.text, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (sub.isNotEmpty()) Text(sub, Modifier.padding(top = 2.dp), color = ak.dim, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    end()
}

@Composable
fun Tile(icon: ImageVector, tint: Color, size: Dp = 46.dp) = Box(Modifier.size(size).clip(R12).background(ak.cardHi).border(1.dp, ak.line, R12), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(size * .54f), tint = tint) }

/** İnce ilerleme çubuğu. [mid]: dolgu ortadan başlar (ekolayzer). Kumandada sağ sol tuşlarıyla da kayar. */
@Composable
fun Seek(v: Float, onV: (Float) -> Unit, modifier: Modifier = Modifier, onDone: () -> Unit = {}, enabled: Boolean = true, range: ClosedFloatingPointRange<Float> = 0f..1f, track: Color = ak.track, mid: Boolean = false) {
    val a = ak; val src = remember { MutableInteractionSource() }; val on by src.collectIsFocusedAsState(); val hold by src.collectIsDraggedAsState()
    val c = if (enabled) a.blue else a.dim
    Slider(v, onV, modifier, enabled, onValueChangeFinished = onDone, valueRange = range, interactionSource = src,
        thumb = { Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(if (on || hold) 22.dp else 16.dp).clip(CircleShape).background(if (on) Color.White else c).then(if (on) Modifier.border(4.dp, a.blue, CircleShape) else Modifier)) } },
        track = { s ->
            Canvas(Modifier.fillMaxWidth().height(5.dp)) {
                val r = CornerRadius(size.height / 2); val f = ((s.value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f); val x = size.width * f
                drawRoundRect(track, cornerRadius = r)
                val from = if (mid) minOf(size.width / 2, x) else 0f; val to = if (mid) maxOf(size.width / 2, x) else x
                if (to > from) drawRoundRect(c, androidx.compose.ui.geometry.Offset(from, 0f), Size(to - from, size.height), r)
            }
        })
}

@Composable
fun Chip(text: String, on: Boolean, onClick: () -> Unit, icon: ImageVector? = null) {
    val src = remember { MutableInteractionSource() }; val f by src.collectIsFocusedAsState(); val tv = LocalTv.current; val hot = tv && f
    Row(
        Modifier.clip(CircleShape).background(if (hot) TvBlue else if (on) ak.blue.copy(alpha = .22f) else ak.card).border(if (hot) 3.dp else 1.dp, if (hot) Color.White else if (on) ak.blue else ak.line, CircleShape)
            .selectable(on, src, if (tv) null else LocalIndication.current, role = Role.Tab, onClick = onClick).heightIn(min = 42.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.padding(end = 8.dp).size(19.dp), tint = if (hot) Color.White else if (on) ak.blueText else ak.dim)
        Text(text, color = if (hot) Color.White else if (on) ak.blueText else ak.text, fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
    }
}

@Composable
fun Empty(icon: ImageVector, title: String, text: String? = null, action: @Composable () -> Unit = {}) = Column(Modifier.fillMaxSize().padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
    Icon(icon, null, Modifier.size(54.dp), tint = ak.dim)
    Text(title, Modifier.padding(top = 16.dp), color = ak.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    if (text != null) Text(text, Modifier.padding(top = 6.dp).widthIn(max = 420.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
    Spacer(Modifier.height(18.dp)); action()
}

@Composable
fun SettingRow(icon: ImageVector, title: String, value: String? = null, sub: String? = null, onClick: () -> Unit, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) = Row(modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 58.dp).padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(24.dp), tint = ak.blueText)
    Column(Modifier.weight(1f).padding(horizontal = 18.dp)) { Text(title, color = ak.text, fontSize = 16.sp); if (sub != null) Text(sub, color = ak.dim, fontSize = 13.sp, lineHeight = 17.sp) }
    if (value != null) Text(value, color = ak.dim, fontSize = 15.sp)
    if (trailing != null) trailing() else Text("›", Modifier.padding(start = 12.dp), color = ak.dim, fontSize = 22.sp)
}

@Composable
fun Toggle(on: Boolean) = Switch(on, null, colors = SwitchDefaults.colors(uncheckedThumbColor = ak.dim, uncheckedBorderColor = ak.dim, uncheckedTrackColor = ak.card))

@Composable
fun TextBtn(text: String, onClick: () -> Unit, color: Color = ak.blueText, modifier: Modifier = Modifier) = TextButton(onClick, modifier.heightIn(min = 48.dp).tvRing(CircleShape)) { Text(text, color = color, fontSize = 16.sp) }

@Composable
fun MainBtn(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false, icon: ImageVector? = null) {
    // TV'de odağı beyaz çerçeve gösterir; üstüne renk binerse yazı okunmaz.
    CompositionLocalProvider(LocalRippleConfiguration provides if (LocalTv.current) null else LocalRippleConfiguration.current) {
        Button(onClick, modifier.heightIn(min = 48.dp).tvRing(RoundedCornerShape(14.dp)), enabled, shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = if (danger) Color(0xFFC9362B) else ak.blue, contentColor = Color.White, disabledContainerColor = ak.track, disabledContentColor = ak.dim)) {
            if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
            Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun Box2(title: String, onClose: () -> Unit, ok: @Composable () -> Unit = {}, cancel: String? = stringResource(R.string.cancel), keep: Boolean = false, body: @Composable ColumnScope.() -> Unit) = AlertDialog(
    onClose, ok, dismissButton = if (cancel != null) ({ TextBtn(cancel, onClose) }) else null,
    title = { Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold) }, text = { Column(Modifier.verticalScroll(rememberScrollState()), content = body) },
    shape = RoundedCornerShape(22.dp), containerColor = ak.card, titleContentColor = ak.text, textContentColor = ak.dim, properties = androidx.compose.ui.window.DialogProperties(dismissOnClickOutside = !keep),
)

@Composable
fun Field(v: String, label: String, onV: (String) -> Unit, type: KeyboardType = KeyboardType.Text, secret: Boolean = false, onDone: (() -> Unit)? = null, modifier: Modifier = Modifier, hint: String? = null, focus: Boolean = false) {
    val f = remember { FocusRequester() }; val fm = androidx.compose.ui.platform.LocalFocusManager.current
    // HDMI üzerinden gelen kumanda tuşlarını Compose yazı alanında imleç tuşu sayar; alandan çıkılabilsin.
    val keys = if (!LocalTv.current) Modifier else Modifier.onPreviewKeyEvent { k -> val d = when (k.key) { Key.DirectionDown -> FocusDirection.Down; Key.DirectionUp -> FocusDirection.Up; else -> return@onPreviewKeyEvent false }; if (k.type == KeyEventType.KeyDown) fm.moveFocus(d); true }
    if (focus) LaunchedEffect(Unit) { kotlinx.coroutines.delay(120); runCatching { f.requestFocus() } }
    OutlinedTextField(v, onV, modifier.fillMaxWidth().padding(vertical = 4.dp).then(keys).focusRequester(f), label = { Text(label) }, placeholder = hint?.let { h -> { Text(h, color = ak.dim) } }, singleLine = true, shape = RoundedCornerShape(14.dp), textStyle = TextStyle(ak.text, 16.sp),
        keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next), keyboardActions = KeyboardActions(onDone = { defaultKeyboardAction(ImeAction.Done); onDone?.invoke() }), visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None)
}

@Composable
fun Pick(text: String, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, sub: String? = null, tag: String? = null) = Row(modifier.fillMaxWidth().clip(R12).selectable(on, role = Role.RadioButton, onClick = onClick).heightIn(min = 50.dp).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(22.dp)) { if (on) Icon(I.Check, null, tint = ak.blueText) }
    Column(Modifier.weight(1f).padding(start = 12.dp)) { Text(text, color = if (on) ak.blueText else ak.text, fontSize = 16.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis); if (sub != null) Text(sub, color = ak.dim, fontSize = 13.sp) }
    if (tag != null) {
        val green = if (ak.dark) Color(0xFF63D69B) else Color(0xFF0A7245)
        Text(tag, Modifier.padding(start = 10.dp).clip(RoundedCornerShape(7.dp)).background(green.copy(alpha = .16f)).padding(horizontal = 9.dp, vertical = 3.dp), color = green, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun <T> Choice(title: String, list: List<Pair<T, String>>, now: T, onClose: () -> Unit, onPick: (T) -> Unit) = Box2(title, onClose) { list.forEach { (v, n) -> Pick(n, v == now, { onClose(); onPick(v) }) } }

/** Telefonda alttan açılan sayfa, TV'de ortada pencere. */
@Composable
fun SheetBox(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (LocalTv.current) androidx.compose.ui.window.Dialog(onClose, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.freshOk { Unit }.width(430.dp).padding(vertical = 16.dp), shape = RoundedCornerShape(22.dp), color = ak.card, contentColor = ak.text) { Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 18.dp), content = content) }
    } else ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = ak.card, contentColor = ak.text, sheetMaxWidth = 560.dp) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 14.dp), content = content)
    }
}

@Composable
fun SheetRow(icon: ImageVector, text: String, onClick: () -> Unit, tint: Color = ak.blueText, color: Color = ak.text) = Row(Modifier.fillMaxWidth().clip(R12).clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(24.dp), tint = tint); Text(text, Modifier.padding(start = 18.dp), color = color, fontSize = 16.sp)
}

@Composable
fun LongText(vm: Vm, title: String, body: String) = Column(Modifier.fillMaxSize()) {
    TopBar(title, { vm.back() })
    val scroll = rememberScrollState()
    Column(Modifier.tvScroll(scroll).verticalScroll(scroll).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp)) { Text(body, color = ak.text, fontSize = 16.sp, lineHeight = 24.sp) }
}

/** Dar alanlardaki kısa etiketler çok büyük yazı ayarında kesilmesin diye büyümeyi sınırlar. */
@Composable
fun capped(size: Int, max: Float = 1.15f): androidx.compose.ui.unit.TextUnit { val fs = LocalDensity.current.fontScale; return (size * minOf(fs, max) / fs).sp }

/** TV'de sayfa açılınca kumanda bu öğeden başlar. */
@Composable
fun Modifier.firstFocus(key: Any? = Unit): Modifier {
    if (!LocalTv.current) return this
    val f = remember { FocusRequester() }
    LaunchedEffect(key) { repeat(12) { kotlinx.coroutines.delay(60); if (runCatching { f.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
    return focusRequester(f)
}
/** Sayfa kayınca saat ve simgelerin altında yazı görünmesin. */
@Composable
fun StatusShade(state: androidx.compose.foundation.lazy.LazyListState) {
    val moved by remember(state) { derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 24 } }
    if (moved && !LocalTv.current) Box(Modifier.fillMaxWidth().background(ak.bg.copy(alpha = .92f)).statusBarsPadding())
}
val sideStart: Dp @Composable get() = 16.dp
val sideEnd: Dp @Composable get() = if (LocalTv.current) 36.dp else 16.dp
