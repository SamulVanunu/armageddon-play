package com.armageddon.play.ui

import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.os.Build
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.armageddon.play.R
import com.armageddon.play.data.*
import kotlinx.coroutines.*

private val DRAWN = mapOf("tilki" to R.drawable.yuz_tilki, "baykus" to R.drawable.yuz_baykus, "kedi" to R.drawable.yuz_kedi, "ayi" to R.drawable.yuz_ayi, "ay" to R.drawable.yuz_ay, "dag" to R.drawable.yuz_dag, "balon" to R.drawable.yuz_balon, "vapur" to R.drawable.yuz_vapur, "kulaklik" to R.drawable.yuz_kulaklik, "misir" to R.drawable.yuz_misir, "roket" to R.drawable.yuz_roket, "agac" to R.drawable.yuz_agac)
private val DRAWN_NAME = mapOf("tilki" to R.string.f_tilki, "baykus" to R.string.f_baykus, "kedi" to R.string.f_kedi, "ayi" to R.string.f_ayi, "ay" to R.string.f_ay, "dag" to R.string.f_dag, "balon" to R.string.f_balon, "vapur" to R.string.f_vapur, "kulaklik" to R.string.f_kulaklik, "misir" to R.string.f_misir, "roket" to R.string.f_roket, "agac" to R.string.f_agac)

@Composable fun personName(p: Person?) = p?.name?.ifEmpty { null } ?: stringResource(R.string.me)
@Composable fun rememberMe(vm: Vm): Person { val l by vm.app.people.state.collectAsState(); val id = vm.app.me.id; return l.firstOrNull { it.id == id } ?: l[0] }

/** Kişinin simgesi. [live] ise hareketli resim oynar; küçük yerlerde ilk karesi durur. */
@Composable
fun Face(vm: Vm, icon: String, anim: String, size: Dp, shape: Shape, modifier: Modifier = Modifier, live: Boolean = false) = Box(modifier.size(size).clip(shape).background(Color(0xFF1B2740)), contentAlignment = Alignment.Center) {
    val v by vm.app.pics.version.collectAsState()
    if (!icon.startsWith("#")) Image(painterResource(DRAWN[icon] ?: R.drawable.yuz_tilki), null, Modifier.fillMaxSize())
    else {
        val f = remember(icon, v) { vm.app.pics.file(icon.drop(1)) }
        // Resim öteki cihazdan henüz gelmediyse boş kalmasın.
        if (f == null) Icon(I.Person, null, Modifier.size(size * .5f), tint = Color(0xFF8CC4FF))
        else {
            AsyncImage(ImageRequest.Builder(LocalContext.current).data(f).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (live && anim.isNotEmpty() && Pics.canMove) Moving(vm.app.pics.file(anim.substringBefore(';')), Crop.of(anim), size)
        }
    }
}
@androidx.annotation.RequiresApi(28)
@Composable
private fun Moving(f: java.io.File?, k: Crop, size: Dp) {
    val px = with(LocalDensity.current) { size.toPx() }
    val d by produceState<Drawable?>(null, f) { value = if (f == null) null else withContext(Dispatchers.IO) { runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(f)) { x, info, _ -> val m = minOf(info.size.width, info.size.height); if (m > 480) x.setTargetSampleSize(m / 360) } }.getOrNull() } }
    val x = d ?: return
    DisposableEffect(x) { (x as? Animatable)?.start(); onDispose { (x as? Animatable)?.stop() } }
    AndroidView({ ImageView(it).apply { scaleType = ImageView.ScaleType.MATRIX } }, Modifier.fillMaxSize()) { it.setImageDrawable(x); val r = k.rect(x.intrinsicWidth, x.intrinsicHeight); val s = px / r.width().coerceAtLeast(1); it.imageMatrix = android.graphics.Matrix().apply { setTranslate(-r.left.toFloat(), -r.top.toFloat()); postScale(s, s) } }
}

/** Sağ üstteki kişi simgesi. */
@Composable
fun FaceButton(vm: Vm) { val p = rememberMe(vm); val label = stringResource(R.string.change_person) + ": " + personName(p)
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { vm.open(Screen.Who) }.semantics { contentDescription = label }, contentAlignment = Alignment.Center) { Face(vm, p.icon, p.anim, 36.dp, CircleShape) }
}
/** Logonun altındaki bölüm adı; basınca öteki bölüme geçilir. */
@Composable
fun SectionName(vm: Vm) { val name = stringResource(profileName(vm.film)); val label = stringResource(R.string.change_section) + ": " + name
    Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { vm.sections = true }.semantics(mergeDescendants = true) { contentDescription = label }.heightIn(min = 30.dp).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) { Text(name, Modifier.weight(1f, false), color = ak.blueText, fontSize = capped(16), lineHeight = capped(20), maxLines = 1, overflow = TextOverflow.Ellipsis); Icon(I.KeyboardArrowDown, null, Modifier.size(20.dp), tint = ak.blueText) }
}
@Composable
private fun SectionRow(vm: Vm, f: Boolean, locked: Boolean) { val on = vm.film == f
    Row((if (on) Modifier.firstFocus() else Modifier).fillMaxWidth().clip(R16).background(if (on) (if (ak.dark) Color(0xFF12203C) else ak.cardHi) else Color.Transparent).tvRing(R16).clickable(role = Role.Button) { vm.sections = false; if (!on) vm.profile(f) }.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(profileIcon(f), null, Modifier.size(27.dp), tint = ak.blueText)
        Column(Modifier.weight(1f).padding(horizontal = 15.dp)) { Text(stringResource(profileName(f)), color = ak.text, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold); Text(stringResource(if (f) R.string.profile_film_sub else if (LocalTv.current) R.string.profile_main_tv else R.string.profile_main_sub), color = ak.dim, fontSize = 14.sp, lineHeight = 19.sp) }
        if (on) Icon(I.Check, null, tint = ak.blueText) else if (locked) Icon(I.Lock, null, Modifier.size(20.dp), tint = ak.dim)
    }
}
@Composable
fun BoxScope.SectionPicker(vm: Vm) {
    val locks by vm.app.locks.state.collectAsState()
    if (LocalTv.current) { SheetBox({ vm.sections = false }) { SectionRow(vm, false, false in locks); Spacer(Modifier.height(4.dp)); SectionRow(vm, true, true in locks) }; return }
    BackHandler { vm.sections = false }
    Box(Modifier.fillMaxSize().background(Color(0x9E020307)).clickable(remember { MutableInteractionSource() }, null) { vm.sections = false })
    Column(Modifier.statusBarsPadding().padding(start = 14.dp, end = 14.dp, top = 74.dp).widthIn(max = 460.dp).clip(RoundedCornerShape(22.dp)).background(ak.card).border(1.dp, ak.line, RoundedCornerShape(22.dp)).padding(8.dp)) { SectionRow(vm, false, false in locks); Spacer(Modifier.height(4.dp)); SectionRow(vm, true, true in locks) }
}

/** Kişinin arka plan resmi görünüyor mu; ekranlar kendi zeminini ona göre saydam yapar. */
val LocalBack = staticCompositionLocalOf { false }
@Composable
fun Backdrop(vm: Vm, h: String, strong: Boolean = false) {
    val v by vm.app.pics.version.collectAsState(); val f = remember(h, v) { vm.app.pics.file(h) } ?: return
    val bg = ak.bg
    AsyncImage(ImageRequest.Builder(LocalContext.current).data(f).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    Box(Modifier.fillMaxSize().background(if (strong) Brush.verticalGradient(0f to bg.copy(alpha = .55f), 1f to bg.copy(alpha = .82f)) else Brush.verticalGradient(0f to bg.copy(alpha = .56f), .45f to bg.copy(alpha = .76f), 1f to bg.copy(alpha = .84f))))
}
/** Arka plan resmi varken üstteki büyük resmin kenarları düz renge değil, saydama erir. [side]: soldan da. */
@Composable
fun Modifier.melt(vararg stops: Pair<Float, Float>, side: Boolean = false): Modifier = if (!LocalBack.current) this else graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
    drawContent(); drawRect(Brush.verticalGradient(*stops.map { it.first to Color.Black.copy(alpha = it.second) }.toTypedArray()), blendMode = BlendMode.DstIn)
    if (side) drawRect(Brush.horizontalGradient(0f to Color.Transparent, .55f to Color.Black.copy(alpha = .75f), 1f to Color.Black), blendMode = BlendMode.DstIn)
}

/** Kim izliyor? */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WhoScreen(vm: Vm) {
    val tv = LocalTv.current; val l by vm.app.people.state.collectAsState(); val locks by vm.app.gate.state.collectAsState(); val now = vm.app.me.id
    var edit by remember { mutableStateOf(false) }; var ask by remember { mutableStateOf<Person?>(null) }; var focused by remember { mutableStateOf(now) }
    val change = { p: Person -> if (vm.app.gate.shut(p.id)) ask = p else vm.editPerson(p) }
    ask?.let { p -> PinAsk({ ask = null }, vm.app.gate::wait, { vm.app.gate.check(p.id, it) }) { ask = null; vm.editPerson(p) } }
    BackHandler { if (edit) edit = false else vm.back() }
    val back = l.firstOrNull { it.id == (if (tv) focused else now) }?.back.orEmpty()
    val tile: @Composable (Person, Dp) -> Unit = { p, s ->
        val name = personName(p); val shape = RoundedCornerShape(s * .24f); var hot by remember { mutableStateOf(false) }
        val label = if (edit) stringResource(R.string.edit_person, name) else name
        Column((if (p.id == now) Modifier.firstFocus() else Modifier).width(s + 10.dp).onFocusChanged { hot = it.isFocused; if (it.isFocused) focused = p.id }.combinedClickable(remember { MutableInteractionSource() }, null, role = Role.Button, onLongClick = { change(p) }) { if (edit) change(p) else vm.be(p.id) }.semantics(mergeDescendants = true) { contentDescription = label }, horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.padding(5.dp)) {
                Face(vm, p.icon, p.anim, s, shape, Modifier.border(if (tv && hot) 4.dp else if (p.id == now) 3.dp else 0.dp, if (tv && hot) Color.White else if (p.id == now) ak.blue else Color.Transparent, shape), live = true)
                if (edit) Box(Modifier.size(s).clip(shape).background(Color(0x8C05080F)), contentAlignment = Alignment.Center) { Icon(I.Edit, null, Modifier.size(34.dp), tint = Color.White) }
                else if (p.id in locks) Box(Modifier.align(Alignment.BottomEnd).padding(7.dp).size(28.dp).clip(CircleShape).background(Color(0xD905080F)), contentAlignment = Alignment.Center) { Icon(I.Lock, stringResource(R.string.locked_short), Modifier.size(16.dp), tint = Color.White) }
            }
            Text(name, Modifier.padding(top = 7.dp), color = ak.text, fontSize = if (tv) 18.sp else 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    val add: @Composable (Dp) -> Unit = { s -> val shape = RoundedCornerShape(s * .24f)
        Column(Modifier.width(s + 10.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { vm.editPerson(null) }.padding(top = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(s).tvRing(shape).clip(shape).background(ak.card).border(2.dp, ak.track, shape), contentAlignment = Alignment.Center) { Icon(I.Add, null, Modifier.size(s * .26f), tint = ak.blueText) }
            Text(stringResource(R.string.add_person), Modifier.padding(top = 12.dp), color = ak.dim, fontSize = if (tv) 18.sp else 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
    Box(Modifier.fillMaxSize().background(ak.bg)) {
        if (back.isNotEmpty()) Backdrop(vm, back, true)
        val room = l.size < People.MAX
        if (tv) Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) { Logo(38.dp); Column(Modifier.padding(start = 12.dp)) { Text("Armageddon", color = ak.text, fontSize = 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold); Text("Play", color = ak.blueText, fontSize = 14.sp, lineHeight = 17.sp) } }
            Spacer(Modifier.weight(.8f)); Text(stringResource(R.string.who), Modifier.semantics { heading() }, color = ak.text, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.height(34.dp))
            val n = l.size + if (room) 1 else 0; val s = if (n <= 4) 138.dp else if (n == 5) 126.dp else 106.dp
            Row(horizontalArrangement = Arrangement.spacedBy(if (n <= 4) 26.dp else 12.dp)) { l.forEach { p -> key(p.id) { tile(p, s) } }; if (room) add(s) }
            Spacer(Modifier.weight(1f)); Text(stringResource(R.string.who_tv_hint), color = ak.dim, fontSize = 15.sp)
        } else Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Logo(44.dp); Column(Modifier.weight(1f).padding(start = 12.dp)) { Text("Armageddon", color = ak.text, fontSize = 18.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold); Text("Play", color = ak.blueText, fontSize = 15.sp, lineHeight = 18.sp) }; SoftBtn(stringResource(if (edit) R.string.done else R.string.edit), { edit = !edit }, icon = if (edit) I.Check else I.Edit) }
            Text(stringResource(if (edit) R.string.who_edit else R.string.who), Modifier.padding(top = 46.dp, bottom = 26.dp).semantics { heading() }, color = ak.text, fontSize = 30.sp, lineHeight = 37.sp, fontWeight = FontWeight.Bold)
            FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Arrangement.spacedBy(28.dp), maxItemsInEachRow = 2) { l.forEach { p -> key(p.id) { tile(p, 132.dp) } }; if (room && !edit) add(132.dp); if ((l.size + if (room && !edit) 1 else 0) % 2 == 1) Spacer(Modifier.width(142.dp)) }
        }
    }
}

/** Profil ekleme ve düzenleme. */
@Composable
fun PersonScreen(vm: Vm) {
    val d = vm.draft; if (d == null) { LaunchedEffect(Unit) { vm.back() }; return }
    val tv = LocalTv.current; val c = LocalContext.current; val scope = rememberCoroutineScope(); val locks by vm.app.gate.state.collectAsState()
    var link by remember { mutableStateOf(0) }; var raw by remember { mutableStateOf<ByteArray?>(null) }; var del by remember { mutableStateOf(false) }; var unpin by remember { mutableStateOf(false) }
    val leave = { vm.draft = null; vm.back() }
    BackHandler { leave() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u -> if (u != null) scope.launch { val b = withContext(Dispatchers.IO) { runCatching { c.contentResolver.openInputStream(u)!!.use { it.readBytes() } }.getOrNull() }; if (b == null || vm.app.pics.size(b) == null) vm.app.say(R.string.err_picture) else { raw = b; link = if (link < 0) -link else 1 } } else if (link < 0) link = 0 }
    fun gallery(k: Int) { link = -k; runCatching { pick.launch("image/*") }.onFailure { link = 0; vm.app.say(R.string.no_picker) } }
    if (link > 0) PictureSheet(vm, link == 2, raw, { link = 0; raw = null }) { b, k ->
        val back = link == 2; link = 0; raw = null
        vm.work({ if (back) vm.app.pics.back(b) to "" else vm.app.pics.face(b, k) }) { (h, a) -> if (back) d.back = h else { d.icon = h; d.anim = a } }
    }
    val locked = d.id != null && d.id in locks
    if (del) Box2(stringResource(R.string.remove_person), { del = false }, { MainBtn(stringResource(R.string.delete), { del = false; vm.removePerson(d.id!!) }, danger = true) }) { Text(stringResource(R.string.remove_person_sub, d.name), fontSize = 16.sp, lineHeight = 22.sp) }
    if (unpin) Box2(stringResource(R.string.remove_lock), { unpin = false }, { MainBtn(stringResource(R.string.remove_lock), { unpin = false; vm.app.clearPin(d.id!!); vm.app.say(R.string.lock_removed) }) }) { Text(stringResource(R.string.remove_pin_sub), fontSize = 16.sp, lineHeight = 22.sp) }
    val ok = d.name.isNotBlank() || d.id == ""
    val name: @Composable () -> Unit = { Field(d.name, stringResource(R.string.person_name), { d.name = it.take(24) }, focus = false, onDone = {}, hint = if (d.id == "") stringResource(R.string.me) else null) }
    val faces: @Composable (Dp, Int) -> Unit = { s, n -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { FACES.chunked(n).forEach { r -> Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { r.forEach { k -> val on = d.icon == k; val shape = RoundedCornerShape(s * .24f); val label = stringResource(DRAWN_NAME[k]!!)
        Box((if (k == (d.icon.takeIf { it in FACES } ?: FACES[0])) Modifier.firstFocus(d) else Modifier).tvRing(RoundedCornerShape(s * .28f)).border(if (on) 3.dp else 0.dp, if (on) ak.blue else Color.Transparent, RoundedCornerShape(s * .28f)).padding(5.dp).clip(shape).selectableFace(on, label) { d.icon = k; d.anim = "" }) { Face(vm, k, "", s, shape) } } } } } }
    val rows: @Composable () -> Unit = {
        Card(Modifier.fillMaxWidth()) {
            SettingRow(I.Link, stringResource(R.string.pic_link), sub = stringResource(R.string.pic_link_sub), onClick = { link = 1 })
            if (tv) SettingRow(I.QrCode2, stringResource(R.string.pic_phone), sub = stringResource(R.string.pic_phone_sub), onClick = { vm.open(Screen.Web) }) else SettingRow(I.Image, stringResource(R.string.pic_gallery), onClick = { gallery(1) })
        }
        Text(stringResource(R.string.back_pic), Modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp).semantics { heading() }, color = ak.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        if (d.back.isNotEmpty()) Box(Modifier.fillMaxWidth().aspectRatio(if (tv) 3f else 16 / 9f).padding(bottom = 10.dp).clip(R16).background(ak.cardHi)) { val v by vm.app.pics.version.collectAsState(); val f = remember(d.back, v) { vm.app.pics.file(d.back) }; if (f != null) AsyncImage(ImageRequest.Builder(c).data(f).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Card(Modifier.fillMaxWidth()) {
            SettingRow(I.Link, stringResource(R.string.back_link), sub = stringResource(R.string.back_sub), onClick = { link = 2 })
            if (!tv) SettingRow(I.Image, stringResource(R.string.pic_gallery), onClick = { gallery(2) })
            if (d.back.isNotEmpty()) SettingRow(I.Close, stringResource(R.string.back_remove), onClick = { d.back = "" })
        }
        Spacer(Modifier.height(20.dp))
        Card(Modifier.fillMaxWidth()) {
            if (d.id != "") SettingRow(I.Extension, stringResource(R.string.shared_addons), sub = stringResource(if (d.own) R.string.shared_off else R.string.shared_on), onClick = { d.own = !d.own }) { Toggle(!d.own) }
            if (d.id == null) SettingRow(I.Lock, stringResource(R.string.person_pin), sub = stringResource(R.string.person_pin_sub), onClick = { d.pin = !d.pin }) { Toggle(d.pin) }
            else SettingRow(if (locked) I.Lock else I.LockOpen, stringResource(R.string.person_pin), stringResource(if (locked) R.string.on else R.string.off), stringResource(R.string.person_pin_sub), { if (locked) unpin = true else vm.open(Screen.PinSet(null, d.id)) })
            if (!d.id.isNullOrEmpty()) SettingRow(I.Delete, stringResource(R.string.remove_person), onClick = { del = true })
        }
    }
    val title = stringResource(if (d.id == null) R.string.add_person else R.string.edit_profile)
    Box(Modifier.fillMaxSize().background(ak.bg)) {
        if (tv) Row(Modifier.fillMaxSize().imePadding().padding(horizontal = 50.dp), horizontalArrangement = Arrangement.spacedBy(44.dp)) {
            Column(Modifier.width(270.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 34.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, Modifier.semantics { heading() }, color = ak.text, fontSize = 25.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.height(22.dp)); Face(vm, d.icon, d.anim, 150.dp, RoundedCornerShape(36.dp), live = true); Spacer(Modifier.height(18.dp))
                name(); Spacer(Modifier.height(10.dp)); MainBtn(stringResource(R.string.save), { vm.savePerson() }, Modifier.fillMaxWidth(), enabled = ok)
            }
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 34.dp, horizontal = 4.dp)) { faces(70.dp, 6); Spacer(Modifier.height(20.dp)); rows() }
        } else Column(Modifier.fillMaxSize().imePadding()) {
            TopBar(title, leave)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) { Face(vm, d.icon, d.anim, 92.dp, RoundedCornerShape(22.dp), live = true); Box(Modifier.weight(1f).padding(start = 18.dp)) { name() } }
                Text(stringResource(R.string.pick_face), Modifier.padding(start = 4.dp, top = 20.dp, bottom = 10.dp).semantics { heading() }, color = ak.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                faces(66.dp, 4); Spacer(Modifier.height(20.dp)); rows(); Spacer(Modifier.height(20.dp))
            }
            MainBtn(stringResource(R.string.save), { vm.savePerson() }, Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp).heightIn(min = 52.dp), enabled = ok)
        }
    }
}
@Composable
private fun Modifier.selectableFace(on: Boolean, label: String, f: () -> Unit) = this.clickable(remember { MutableInteractionSource() }, if (LocalTv.current) null else LocalIndication.current, role = Role.RadioButton, onClick = f).semantics { selected = on; contentDescription = label }

/** Linkteki ya da galeriden seçilen resim: önce görünür, kaydırıp yakınlaştırarak ortalanır. */
@Composable
private fun PictureSheet(vm: Vm, back: Boolean, start: ByteArray?, onClose: () -> Unit, onOk: (ByteArray, Crop) -> Unit) = SheetBox(onClose) {
    val tv = LocalTv.current
    var url by remember { mutableStateOf("") }; var data by remember { mutableStateOf(start) }; var pic by remember { mutableStateOf<ImageBitmap?>(null) }; var busy by remember { mutableStateOf(false) }; var bad by remember { mutableStateOf<String?>(null) }; var k by remember { mutableStateOf(Crop()) }
    LaunchedEffect(url) {
        val u = url.trim(); if (start != null) return@LaunchedEffect
        data = null; pic = null; bad = null; k = Crop(); if (u.length < 6 || '.' !in u) return@LaunchedEffect
        delay(600); busy = true
        try { val b = withContext(Dispatchers.IO) { vm.app.pics.load(u) }; pic = withContext(Dispatchers.Default) { vm.app.pics.decode(b, 480).asImageBitmap() }; data = b } catch (e: CancellationException) { throw e } catch (e: Throwable) { bad = vm.app.why(e) } finally { busy = false }
    }
    LaunchedEffect(start) { if (start != null) pic = withContext(Dispatchers.Default) { runCatching { vm.app.pics.decode(start, 480).asImageBitmap() }.getOrNull() } }
    Column(Modifier.padding(horizontal = 8.dp)) {
        Text(stringResource(if (start != null) (if (back) R.string.back_pic else R.string.pic_center) else if (back) R.string.back_link else R.string.pic_link), Modifier.semantics { heading() }, color = ak.text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        if (start == null) { Text(stringResource(R.string.pic_types), Modifier.padding(top = 6.dp, bottom = 10.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 21.sp); Field(url, stringResource(R.string.pic_url), { url = it }, KeyboardType.Uri, hint = "https://…", focus = true, onDone = {}) }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 10.dp)); bad?.let { Text(it, Modifier.padding(vertical = 8.dp), color = Danger, fontSize = 15.sp, lineHeight = 21.sp) }
        val p = pic
        // Yer baştan ayrılır; resim gelince pencere büyüyüp düğmeler ekranın altında kalmasın.
        Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
            if (p == null) Box((if (back) Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(R16) else Modifier.size(if (tv) 150.dp else 190.dp).clip(RoundedCornerShape(24))).background(ak.cardHi), contentAlignment = Alignment.Center) { Icon(I.Image, null, Modifier.size(44.dp), tint = ak.dim) }
            else if (back) Image(p, null, Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(R16), contentScale = ContentScale.Crop)
            else Canvas(Modifier.size(if (tv) 150.dp else 190.dp).clip(RoundedCornerShape(24)).then(if (tv) Modifier else Modifier.pointerInput(p) { detectTransformGestures { _, pan, zoom, _ -> val z = (k.zoom * zoom).coerceIn(1f, 6f); val side = minOf(p.width, p.height) / z; val hx = side / 2 / p.width; val hy = side / 2 / p.height; k = Crop(z, (k.x - pan.x / size.width * side / p.width).coerceIn(hx, 1 - hx), (k.y - pan.y / size.height * side / p.height).coerceIn(hy, 1 - hy)) } })) {
                val r = k.rect(p.width, p.height); drawImage(p, IntOffset(r.left, r.top), IntSize(r.width(), r.height()), dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Medium)
            }
        }
        if (!back && !tv) Text(stringResource(R.string.pic_move), Modifier.align(Alignment.CenterHorizontally).padding(bottom = 14.dp), color = ak.dim, fontSize = 14.sp)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { SoftBtn(stringResource(R.string.cancel), onClose, Modifier.weight(1f)); MainBtn(stringResource(R.string.use), { data?.let { onOk(it, k) } }, Modifier.weight(1.6f).then(if (tv && data != null) Modifier.firstFocus(data) else Modifier), enabled = data != null && pic != null) }
    }
}
