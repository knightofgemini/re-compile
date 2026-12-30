package io.github.knightofgemini.recompile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.knightofgemini.recompile.data.Store
import io.github.knightofgemini.recompile.engine.Cards
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private fun ownerColor(story: Story, p: Int) = if (p == story.me) K.me else K.op

private fun protoOf(card: String) = Cards.byId[card]?.protocol ?: ""
private fun valueOf(card: String) = Cards.byId[card]?.value?.toString() ?: "?"

// Everything drawn over the board: arrows of the latest step, the chain bar, and the popup.
// sideChain: the chain is shown in the side column (tablet), not as a bar over the board.
@Composable
fun StoryLayer(motion: Motion, sideChain: Boolean, onZoom: (Int) -> Unit) {
    val story = motion.story
    StoryLoop(story)
    val dens = LocalDensity.current
    val br = motion.boardRect
    if (br.width <= 0f) return
    val root = motion.root
    val left = with(dens) { (br.left - root.x).toDp() }
    val top = with(dens) { (br.top - root.y).toDp() }
    val width = with(dens) { br.width.toDp() }
    if (Store.chainTrail) Arrows(motion)
    val rail = Store.chainTrail && !sideChain && story.chain.size >= 2
    if (rail) Box(Modifier.offset(left + 6.dp, top + 4.dp).width(width - 12.dp)) { ChainBar(story) }
    val b = story.shown ?: return
    val bannerTop = top + if (rail) 44.dp else 4.dp
    val bubble = Store.popupStyle == "bubble" && motion.rectOf(b.uid) != null
    key(b.key) {
        val t = remember { Animatable(0f) }
        LaunchedEffect(Unit) { t.animateTo(1f, tween(220)) }
        val enter = Modifier.graphicsLayer { alpha = t.value; translationY = (1f - t.value) * -14f * density }
        if (bubble) {
            val r = motion.rectOf(b.uid)!!
            val bw = minOf(250.dp, width - 12.dp)
            val cx = with(dens) { (r.center.x - root.x).toDp() }
            val x = (cx - bw / 2).coerceIn(left + 6.dp, left + width - bw - 6.dp)
            val cardTop = with(dens) { (r.top - root.y).toDp() }
            val cardBottom = with(dens) { (r.bottom - root.y).toDp() }
            val above = cardTop - 84.dp > bannerTop
            var h by remember { mutableStateOf(70.dp) }
            val y = if (above) cardTop - h - 8.dp else cardBottom + 8.dp
            Box(Modifier.offset(x, y).width(bw).then(enter).onGloballyPositioned { h = with(dens) { it.size.height.toDp() } }) {
                Bubble(story, b, pointUp = !above, pointX = (cx - x).coerceIn(14.dp, bw - 14.dp)) { onZoom(b.uid) }
            }
        } else Box(Modifier.offset(left + 6.dp, bannerTop).width(width - 12.dp).then(enter)) { Banner(story, b) { onZoom(b.uid) } }
    }
}

@Composable
private fun StoryLoop(story: Story) {
    LaunchedEffect(story) {
        while (true) {
            val b = story.queue.firstOrNull()
            if (b == null) {
                story.shown = null
                snapshotFlow { story.queue.size }.first { it > 0 }
                continue
            }
            story.queue.removeAt(0)
            story.shown = b
            val base = when (Store.fxSpeed) { "slow" -> 2300L; "fast" -> 1200L; else -> 1700L }
            val opp = if (b.p != story.me) 2f else 1f
            delay(((if (story.queue.size >= 2) base * 0.6f else base.toFloat()) * opp).toLong())
        }
    }
}

@Composable
private fun Thumb(b: Beat, w: Dp) {
    val col = if (b.up && b.card.isNotEmpty()) K.pc(protoOf(b.card)) else Color(0xFF2A2C40)
    Column(
        Modifier.width(w).fillMaxHeight().background(Brush.verticalGradient(listOf(col, col.copy(alpha = .35f)))),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text(if (b.up && b.card.isNotEmpty()) valueOf(b.card) else "?", color = K.dark, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        if (b.up && b.card.isNotEmpty()) Text(protoOf(b.card).uppercase(), color = K.dark, fontFamily = K.disp, fontSize = 7.sp, maxLines = 1)
    }
}

@Composable
private fun ZoneTag(zone: String) {
    Text(K.zoneLabel(zone), Modifier.clip(RoundedCornerShape(4.dp)).background(K.zone(zone)).padding(horizontal = 5.dp, vertical = 1.dp),
        color = K.dark, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 10.sp)
}

@Composable
private fun Banner(story: Story, b: Beat, onTap: () -> Unit) {
    val col = ownerColor(story, b.p)
    val text = story.text(b)
    val bar = remember(b.key) { Animatable(1f) }
    LaunchedEffect(b.key) { bar.animateTo(0f, tween(((if (Store.fxSpeed == "slow") 2300 else if (Store.fxSpeed == "fast") 1200 else 1700) * (if (b.p != story.me) 2f else 1f)).toInt(), easing = LinearEasing)) }
    Box(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).height(IntrinsicSize.Min).clip(K.panelShape).background(K.bg2.copy(alpha = .96f))
            .border(1.dp, col, K.panelShape).clickable(onClick = onTap),
    ) {
        Row(Modifier.fillMaxSize()) {
            Thumb(b, 44.dp)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(story.headline(b), color = col, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (b.kind == "activate") ZoneTag(b.zone)
                    Text(text.ifEmpty { if (b.kind == "play") "Line ${b.l + 1}" else "" }, color = K.ink, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (b.step > 0 && story.chain.size > 1) Text("${b.step}/${story.chain.size}", Modifier.align(Alignment.CenterVertically).padding(end = 10.dp), color = K.dim, fontFamily = K.disp, fontSize = 11.sp)
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(bar.value).height(2.dp).background(col))
    }
}

@Composable
private fun Bubble(story: Story, b: Beat, pointUp: Boolean, pointX: Dp, onTap: () -> Unit) {
    val col = if (b.kind == "activate") K.zone(b.zone) else ownerColor(story, b.p)
    val text = story.text(b)
    val shape = RoundedCornerShape(10.dp)
    Box {
        Column(
            Modifier.padding(top = if (pointUp) 6.dp else 0.dp, bottom = if (pointUp) 0.dp else 6.dp).fillMaxWidth().clip(shape)
                .background(K.bg2.copy(alpha = .97f)).border(1.dp, col, shape).clickable(onClick = onTap).padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(story.headline(b), Modifier.weight(1f), color = ownerColor(story, b.p), fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (b.kind == "activate") ZoneTag(b.zone)
            }
            if (text.isNotEmpty()) Text(text, color = K.ink, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        // the little point towards the card
        Canvas(Modifier.matchParentSize()) {
            val x = pointX.toPx(); val s = 6.dp.toPx()
            val y = if (pointUp) s else size.height - s
            val tip = if (pointUp) 0f else size.height
            val p = Path().apply { moveTo(x - s, y); lineTo(x, tip); lineTo(x + s, y); close() }
            drawPath(p, col)
        }
    }
}

@Composable
private fun ChainBar(story: Story) {
    val scroll = rememberScrollState()
    LaunchedEffect(story.chain.size) { scroll.animateScrollTo(scroll.maxValue) }
    Row(
        Modifier.fillMaxWidth().height(36.dp).clip(K.panelShape).background(K.bg2.copy(alpha = .95f)).border(1.dp, K.line, K.panelShape)
            .horizontalScroll(scroll).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("CHAIN", color = K.violet, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        story.chain.forEachIndexed { i, st ->
            val now = i == story.chain.size - 1
            if (i > 0) Text("›", color = K.dim, fontSize = 12.sp)
            Row(
                Modifier.then(if (now) Modifier.clip(RoundedCornerShape(6.dp)).background(K.bg3).border(1.dp, K.hot, RoundedCornerShape(6.dp)) else Modifier)
                    .padding(horizontal = 5.dp, vertical = 2.dp).alpha(if (now) 1f else .7f),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StepDot(st.n, ownerColor(story, st.p), 16.dp)
                Text(Cards.name(st.card).uppercase(), color = if (now) K.ink else K.dim, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                ZoneTag(st.zone)
                if (!now) Text("✓", color = K.dim, fontSize = 11.sp)
            }
        }
    }
}

@Composable
fun StepDot(n: Int, col: Color, size: Dp) {
    Box(Modifier.size(size).clip(CircleShape).background(col), contentAlignment = Alignment.Center) {
        Text("$n", color = K.dark, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.6f).sp, lineHeight = (size.value * 0.6f).sp)
    }
}

// The number of a card's step in the current chain, in a corner of the card.
@Composable
fun BoxScope.StepMark(motion: Motion, uid: Int) {
    if (!Store.chainTrail) return
    val m = motion.story.marks[uid] ?: return
    Box(Modifier.align(Alignment.TopEnd).padding(2.dp)) { StepDot(m.first, if (m.second == motion.story.me) K.me else K.op, 18.dp) }
}

// Dashed arrows from the card whose text acts to the cards it touched; they fade after a while.
@Composable
private fun Arrows(motion: Motion) {
    val story = motion.story
    val list = story.arrows
    if (list.isEmpty()) return
    val a = remember(story.arrowToken) { Animatable(1f) }
    LaunchedEffect(story.arrowToken) { delay(2600); a.animateTo(0f, tween(600)) }
    val root = motion.root
    val dash = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))
    Canvas(Modifier.fillMaxSize()) {
        if (a.value <= 0f) return@Canvas
        for ((from, to) in list) {
            val r0 = motion.rectOf(from) ?: continue
            val r1 = motion.rectOf(to) ?: continue
            val s = r0.center - root
            val e0 = r1.center - root
            val down = e0.y > s.y
            val start = Offset(s.x, if (down) r0.bottom - root.y - 4f else r0.top - root.y + 4f)
            val end = Offset(e0.x, if (down) r1.top - root.y + 6f else r1.bottom - root.y - 6f)
            val mid = Offset((start.x + end.x) / 2 + (end.y - start.y) * 0.18f, (start.y + end.y) / 2)
            val p = Path().apply { moveTo(start.x, start.y); quadraticBezierTo(mid.x, mid.y, end.x, end.y) }
            val col = K.hot.copy(alpha = a.value)
            drawPath(p, col, style = Stroke(width = 2.5.dp.toPx(), pathEffect = dash))
            // arrow head along the last part of the curve
            val dir = (end - mid).let { val l = it.getDistance().coerceAtLeast(1f); Offset(it.x / l, it.y / l) }
            val n = Offset(-dir.y, dir.x)
            val h = 9.dp.toPx()
            val head = Path().apply {
                moveTo(end.x, end.y)
                lineTo(end.x - dir.x * h + n.x * h * .55f, end.y - dir.y * h + n.y * h * .55f)
                lineTo(end.x - dir.x * h - n.x * h * .55f, end.y - dir.y * h - n.y * h * .55f)
                close()
            }
            drawPath(head, col)
            drawCircle(col, 4.dp.toPx(), start)
        }
    }
}

// Tablet side column: the chain as a list, the step resolving now with its text.
@Composable
fun ChainList(motion: Motion) {
    val story = motion.story
    if (!Store.chainTrail || story.chain.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("CHAIN", color = K.violet, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text("${story.chain.size} step${if (story.chain.size == 1) "" else "s"}", color = K.dim, fontSize = 12.sp)
        }
        val shown = story.chain.takeLast(5)
        shown.forEach { st ->
            val now = st === story.chain.last()
            Row(
                Modifier.fillMaxWidth().padding(start = if (now && story.chain.size > 1) 12.dp else 0.dp)
                    .then(if (now) Modifier.clip(K.shape).background(K.bg3).border(1.dp, K.hot, K.shape).padding(8.dp) else Modifier.alpha(.65f)),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StepDot(st.n, ownerColor(story, st.p), 20.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("${story.who(st.p)} · ${Cards.name(st.card).uppercase()}", color = K.ink, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                        ZoneTag(st.zone)
                        if (!now) Text("✓", color = K.dim, fontSize = 12.sp)
                    }
                    val t = Store.textOf(st.card).let { when (st.zone) { "top" -> it.top; "bottom" -> it.bottom; else -> it.middle } }.replace("**", "")
                    if (t.isNotEmpty()) Text(t, color = if (now) K.ink else K.dim, fontSize = 13.sp, lineHeight = 16.sp, maxLines = if (now) 5 else 1, overflow = TextOverflow.Ellipsis)
                    if (st.byCard.isNotEmpty()) Text("by ${Cards.name(st.byCard).uppercase()}", color = K.dim, fontSize = 11.sp)
                }
            }
        }
    }
}

// What the opponent did on their turn, shown when yours starts. Replay plays that turn again on the table.
// It leaves the room to the table while you drag a card, and comes back only if the card returns to your hand.
@Composable
fun RecapStrip(motion: Motion, onReplay: (() -> Unit)? = null) {
    val story = motion.story
    if (!Store.turnRecap || !story.showRecap || story.recap.isEmpty() || motion.drag != null) return
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp).clip(K.panelShape).background(K.bg2).border(1.dp, K.violet, K.panelShape).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("LAST TURN", color = K.violet, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
            Text("${story.oppName}'s turn · ${story.recap.size} step${if (story.recap.size == 1) "" else "s"}", Modifier.weight(1f), color = K.dim, fontSize = 12.sp, maxLines = 1)
            Btn("▶ Replay", compact = true) { onReplay?.invoke() ?: story.replay() }
            Btn("✕", Modifier.width(44.dp), compact = true) { story.showRecap = false }
        }
        val scroll = rememberScrollState()
        Row(Modifier.fillMaxWidth().horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            story.recap.forEachIndexed { i, r ->
                val col = if (r.up && r.card.isNotEmpty()) K.pc(protoOf(r.card)) else K.line
                Column(Modifier.width(176.dp).height(132.dp).clip(K.shape).background(K.bg3).border(1.dp, K.line, K.shape)) {
                    Box(Modifier.fillMaxWidth().height(5.dp).background(col))
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 7.dp, vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("${i + 1}", color = if (r.p == story.me) K.me else K.op, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            Text(r.title.replaceFirstChar { it.uppercase() }, Modifier.weight(1f, fill = false), color = K.ink, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (r.zone.isNotEmpty()) ZoneTag(r.zone)
                        }
                        val lines = if (r.zone.isNotEmpty() && r.details.isEmpty()) listOf("no visible result") else r.details
                        lines.forEach { d ->
                            Text("• " + d.replaceFirstChar { it.uppercase() }, color = if (r.zone.isNotEmpty() && r.details.isEmpty()) K.dim else K.ink, fontSize = 12.sp, lineHeight = 15.sp)
                        }
                    }
                }
            }
        }
    }
}
