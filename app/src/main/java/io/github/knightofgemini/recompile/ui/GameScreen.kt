package io.github.knightofgemini.recompile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.knightofgemini.recompile.data.Store
import io.github.knightofgemini.recompile.engine.C
import io.github.knightofgemini.recompile.engine.Cards
import io.github.knightofgemini.recompile.engine.Play
import io.github.knightofgemini.recompile.engine.Refresh
import io.github.knightofgemini.recompile.engine.Req
import io.github.knightofgemini.recompile.game.GameController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private class UiState {
    var sel by mutableStateOf<Int?>(null)
    val handSel = mutableStateListOf<Int>()
    var zoom by mutableStateOf<Int?>(null)      // board uid
    var zoomHand by mutableStateOf<String?>(null) // card id
    var preview by mutableStateOf<String?>(null)  // card id shown in the popup above the hand
    var target by mutableStateOf<Int?>(null)      // board uid picked as target, waiting for Confirm
    var hint by mutableStateOf<String?>(null)     // why the move just tried isn't allowed
    var sheet by mutableStateOf<String?>(null)  // menu | log | over | choice | reveal
    var panelTop by mutableStateOf(Float.NaN)    // top of the action panel (Confirm, Skip...), window px
    var rootBottom by mutableStateOf(Float.NaN)  // bottom of the game screen, window px
}

@Composable
fun GameScreen(g: GameController, motion: Motion, onMenu: () -> Unit, onNewGame: () -> Unit, onSettings: () -> Unit = {},
               onReplay: (() -> Unit)? = null, onCloseReplay: (() -> Unit)? = null) {
    val replay = onCloseReplay != null
    val s = g.s
    val v = g.version
    val ui = remember(g) { UiState() }
    remember(g) { motion.expire() }
    val scope = rememberCoroutineScope()
    val req = g.pending
    val me = g.me
    motion.me = me
    motion.screenScope = scope
    motion.story.oppName = if (g.isOnline) "Opponent" else "AI"
    // new game step: reset choices and prepare animations
    LaunchedEffect(v) {
        ui.sel = null; ui.handSel.clear(); ui.preview = null; ui.target = null; ui.hint = null
        // choices are answered in the panel, with the table in view; only a reveal opens a sheet
        if (req is Req.Reveal) { delay(300); ui.sheet = "reveal" }
        else if (ui.sheet == "reveal") ui.sheet = null
    }
    LaunchedEffect(g.finished) {
        if (!g.finished) return@LaunchedEffect
        if (replay) { delay(1500); onCloseReplay?.invoke(); return@LaunchedEffect } // the replayed turn is over: back to the game
        when (g.outcome) { io.github.knightofgemini.recompile.game.Outcome.WIN -> Sfx.play("win"); io.github.knightofgemini.recompile.game.Outcome.LOSS -> Sfx.play("lose"); else -> {} }
        delay(900); ui.sheet = "over"
    }
    SideEffect { motion.step(s, v, scope, false) }
    val src = (req ?: g.aiReq)?.source

    fun answer(a: Any?) { ui.sheet = null; g.answer(a) }

    BoxWithConstraints(Modifier.fillMaxSize().prismBackdrop(quiet = true).onGloballyPositioned { val b = it.boundsInWindow(); motion.root = b.topLeft; ui.rootBottom = b.bottom }) {
        val landscape = maxWidth > maxHeight
        val tablet = minOf(maxWidth, maxHeight) >= 600.dp
        val wide = maxWidth > 900.dp
        val tick = motion.tick // read so the screen follows motion steps
        if (tablet && landscape) {
            // tablet in landscape: the board takes the whole height; the hand is on the right, the log is one line at the bottom
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                if (replay) ReplayBar(g, onCloseReplay!!) else Header(g, ui)
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        InfoBar(g, top = true, motion)
                        Board(g, ui, motion, src, Modifier.weight(1f), scans = Store.hasScans, narrow = false, big = true) { answer(it) }
                        InfoBar(g, top = false, motion)
                    }
                    Column(Modifier.width(310.dp).fillMaxHeight().spectralPanel(K.me, .06f)) {
                        if (!replay) RecapStrip(motion, onReplay)
                        ChainList(motion)
                        Panel(g, ui, src, motion) { answer(it) }
                        // the card you selected stays readable here (no popup over the table), with the latest moves
                        SideCard(g, ui, Modifier.weight(1f))
                        HandArea(g, ui, motion, horizontal = false, modifier = Modifier.weight(1f)) { answer(it) }
                    }
                }
                LogLine(g) { ui.sheet = "log" }
            }
        } else if (landscape) {
            Row(Modifier.fillMaxSize().systemBarsPadding()) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (replay) ReplayBar(g, onCloseReplay!!) else Header(g, ui)
                    InfoBar(g, top = true, motion)
                    Board(g, ui, motion, src, Modifier.weight(1f), scans = Store.hasScans, narrow = true) { answer(it) }
                    InfoBar(g, top = false, motion)
                }
                Column(Modifier.width(if (wide) 280.dp else 240.dp).fillMaxHeight().spectralPanel(K.me, .06f)) {
                    if (!replay) RecapStrip(motion, onReplay)
                    Panel(g, ui, src, motion) { answer(it) }
                    HandArea(g, ui, motion, horizontal = false, modifier = Modifier.weight(1f)) { answer(it) }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                if (replay) ReplayBar(g, onCloseReplay!!) else Header(g, ui)
                InfoBar(g, top = true, motion)
                Board(g, ui, motion, src, Modifier.weight(1f), scans = Store.hasScans, narrow = false, big = tablet) { answer(it) }
                InfoBar(g, top = false, motion)
                if (!replay) RecapStrip(motion, onReplay)
                Panel(g, ui, src, motion) { answer(it) }
                HandArea(g, ui, motion, horizontal = true, modifier = Modifier.height(if (tablet) 210.dp else if (Store.hasScans) 176.dp else 172.dp), big = tablet) { answer(it) }
            }
        }
        // in portrait the popup sits above the panel, so it never covers Confirm / Skip
        val panelGap = if (!landscape && !ui.panelTop.isNaN() && !ui.rootBottom.isNaN()) with(LocalDensity.current) { (ui.rootBottom - ui.panelTop).toDp() + 8.dp } else null
        if (!(tablet && landscape)) ui.preview?.let { id -> HandPreview(id, landscape, tablet, panelGap, discard = req is Req.Hand) { ui.preview = null; ui.sel = null } }
        FxLayer(motion, me)
        StoryLayer(motion, sideChain = tablet && landscape) { uid -> if (s.find(uid) != null) ui.zoom = uid }
        DragLayer(g, motion)
        ToastLayer(motion)
        ui.zoom?.let { uid -> ZoomOverlay(g, uid, null) { ui.zoom = null } }
        ui.zoomHand?.let { id -> ZoomOverlay(g, null, id) { ui.zoomHand = null } }
        Sheets(g, ui, onMenu, onNewGame, onSettings) { answer(it) }
        if (tick < 0) Text("") // keeps tick read
    }
}

// In place of the header while the opponent's last turn is replayed
@Composable
private fun ReplayBar(g: GameController, close: () -> Unit) {
    Row(Modifier.fillMaxWidth().spectralPanel(K.violet, .22f).border(1.dp, K.violet.copy(alpha = .6f)).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("▶ REPLAY", color = K.violet, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text(if (g.replayDone) "End of the turn" else "Opponent's last turn", Modifier.weight(1f), color = K.ink, fontSize = 13.sp, maxLines = 1)
        Btn("Close", Modifier.width(88.dp), compact = true, onClick = close)
    }
}

@Composable
private fun Header(g: GameController, ui: UiState) {
    g.version // follow every game step
    val s = g.s
    Row(Modifier.fillMaxWidth().spectralPanel(if (s.current == g.me) K.me else K.op, .13f).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Btn("☰", Modifier.width(48.dp)) { ui.sheet = "menu" }
        val title = if (g.outcome == io.github.knightofgemini.recompile.game.Outcome.INTERRUPTED) "Match interrupted"
            else if (s.winner != null) "Game over" else "Turn ${s.turn} · " + if (s.current == g.me) "Your turn" else "Opponent's turn"
        Text(title, Modifier.weight(1f), color = if (s.winner == null && s.current == g.me) K.me else if (s.winner == null) K.op else K.ink,
            textAlign = TextAlign.Center, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Btn("Log", Modifier.width(64.dp)) { ui.sheet = "log" }
    }
}

// Small drawn icons with a number: cards in hand (a fan), deck (a pile), trash (a bin)
@Composable
private fun Counter(kind: String, n: Int, color: Color, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        androidx.compose.foundation.Canvas(Modifier.size(16.dp)) {
            val w = size.width; val h = size.height
            val st = androidx.compose.ui.graphics.drawscope.Stroke(1.6.dp.toPx())
            val cr = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())
            when (kind) {
                "deck" -> for (k in 2 downTo 0) {
                    val o = k * w * 0.12f
                    drawRoundRect(Color(0xFF14121C), Offset(w * 0.18f + o, h * 0.08f + o * 0.6f), Size(w * 0.5f, h * 0.7f), cr)
                    drawRoundRect(color, Offset(w * 0.18f + o, h * 0.08f + o * 0.6f), Size(w * 0.5f, h * 0.7f), cr, st)
                }
                "hand" -> for (k in -1..1) {
                    rotate(k * 18f, Offset(w / 2, h * 0.95f)) {
                        drawRoundRect(Color(0xFF14121C), Offset(w * 0.3f, h * 0.1f), Size(w * 0.4f, h * 0.62f), cr)
                        drawRoundRect(color, Offset(w * 0.3f, h * 0.1f), Size(w * 0.4f, h * 0.62f), cr, st)
                    }
                }
                else -> {
                    drawLine(color, Offset(w * 0.12f, h * 0.22f), Offset(w * 0.88f, h * 0.22f), st.width)
                    drawLine(color, Offset(w * 0.38f, h * 0.1f), Offset(w * 0.62f, h * 0.1f), st.width)
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo(w * 0.2f, h * 0.3f); lineTo(w * 0.28f, h * 0.94f); lineTo(w * 0.72f, h * 0.94f); lineTo(w * 0.8f, h * 0.3f)
                    }
                    drawPath(path, color, style = st)
                    for (x in listOf(0.4f, 0.6f)) drawLine(color, Offset(w * x, h * 0.42f), Offset(w * x, h * 0.82f), st.width * 0.8f)
                }
            }
        }
        Text("$n", color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

// The latest move on one line (tap for the whole log)
@Composable
private fun LogLine(g: GameController, onOpen: () -> Unit) {
    g.version // follow every game step
    val last = g.s.log.lastOrNull() ?: ""
    Row(Modifier.fillMaxWidth().spectralPanel(K.violet, .05f).clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("LOG", color = K.me, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Text(last, Modifier.weight(1f), color = K.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun InfoBar(g: GameController, top: Boolean, motion: Motion) {
    g.version // follow every game step
    val s = g.s
    val p = if (top) g.opp else g.me
    val pl = s.players[p]
    val ctl = if (!s.controlRule) "off" else when (s.control) { null -> "neutral"; g.me -> "you"; else -> "opponent" }
    val who = if (top) (if (g.isOnline) "Opponent" else "AI") else "You"
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp).then(if (top) Modifier.onGloballyPositioned { motion.opRect = it.boundsInWindow() } else Modifier),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(who, color = if (top) K.op else K.me, fontSize = 12.sp)
                val side = if (top) 1 else 0
                Counter("hand", pl.hand.size, if (top) K.op else K.me, Modifier.onGloballyPositioned { motion.spots["hand$side"] = it.boundsInWindow() })
                Counter("deck", pl.deck.size, K.dim, Modifier.onGloballyPositioned { motion.spots["deck$side"] = it.boundsInWindow() })
                Counter("trash", pl.trash.size, K.dim)
            }
            if (top) Text("Control: $ctl", color = K.dim, fontSize = 12.sp)
        }
        // online: is the other phone still there?
        if (top && g.isOnline) {
            var now by remember { mutableStateOf(System.currentTimeMillis()) }
            LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
            val pr = g.presence(now) ?: ""
            val ok = pr == "online"
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(7.dp).clip(RoundedCornerShape(99.dp)).background(if (ok) K.me else K.hot))
                Text("Opponent $pr" + if (!ok && s.winner == null && g.error == null) " · the game waits for them" else "", color = if (ok) K.dim else K.hot, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // compile ban of this side (Metal 1): padlock, the card that set it and the turn it applies to
        compileBan(s, p, me = !top, who)?.let { ban ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                LockIcon(K.hot)
                Text(ban, color = K.hot, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// "Metal 1: you can't compile this turn" / "Metal 1: AI can't compile on turn 7"; null when there is no ban
fun compileBan(s: io.github.knightofgemini.recompile.engine.S, p: Int, me: Boolean, who: String): String? {
    if (!s.noCompile(p)) return null
    val cause = s.noCompileBy[p]?.let { Cards.byId[it]?.let { d -> d.protocol + " " + d.value } } ?: "Compile ban"
    val n = s.noCompileTurn[p]
    val whenTxt = if (s.current == p && n == s.turn) "this turn" else "on turn $n"
    return cause + ": " + (if (me) "you" else who) + " can't compile " + whenTxt
}

@Composable
private fun Board(g: GameController, ui: UiState, motion: Motion, src: io.github.knightofgemini.recompile.engine.Src?, modifier: Modifier, scans: Boolean, narrow: Boolean, big: Boolean = false, answer: (Any?) -> Unit) {
    g.version // follow every game step
    val s = g.s
    val req = g.pending
    val playLines: List<Int> = if (req is Req.PlayReq && ui.sel != null) req.plays.filter { it.uid == ui.sel }.map { it.line }.distinct() else emptyList()
    // while dragging, a line is lit if the card can go there either way (upper half face-up, lower half face-down)
    val dragLines: List<Int> = motion.drag?.let { d -> if (req is Req.PlayReq) req.plays.filter { it.uid == d.uid }.map { it.line }.distinct() else emptyList() } ?: emptyList()
    val pv = previewTotals(g, motion)
    val lineReq = req as? Req.Line
    val tilt = Store.view3d
    BoxWithConstraints(modifier.onGloballyPositioned { motion.boardRect = it.boundsInWindow() }) {
    // the cards take all the room the screen gives: as wide as a lane allows, and as tall as one side allows
    // with the longest stack on the table still fully visible (covered cards show their upper part)
    // the protocol cards in the middle keep their proportions: about a quarter of a lane's width tall
    val chipH = if (scans) (maxWidth - 24.dp) / 3 / 4.1f else if (big) 52.dp else 36.dp
    val sideH = (maxHeight - chipH * 2 - 30.dp) / 2 - 8.dp
    val longest = maxOf(1, (0..1).maxOf { q -> (0..2).maxOf { s.players[q].lines[it].size } })
    val fitW = if (Store.cardStyle == "full") {
        val peek = if (longest > 7) 0.215f else 0.455f
        val stackH = 1050f / 750f * (1f + (longest - 1) * peek) // stack height in card widths
        (sideH - 3.dp * longest) / stackH
    } else {
        // compact cards: the tallest stack, measured card by card
        val tallest = (0..1).maxOf { q -> (0..2).maxOf { li -> val st = s.players[q].lines[li]; st.indices.sumOf { i -> compactRatio(st[i], i < st.size - 1, Store.cardStyle).toDouble() }.toFloat() } }
        (sideH - 3.dp * longest) / maxOf(tallest, 0.3f)
    }
    val cardW: Dp? = if (!scans) null else minOf((maxWidth - 24.dp) / 3 - 8.dp, fitW, if (big) 260.dp else 190.dp).coerceAtLeast(if (narrow) 64.dp else 72.dp)
    Box(
        Modifier.fillMaxSize().padding(horizontal = 6.dp)
            .graphicsLayer {
                // 3D table: the board leans back, the opponent's side is further away
                if (tilt) {
                    rotationX = 24f
                    cameraDistance = 9f * density
                    transformOrigin = TransformOrigin(0.5f, 0.78f)
                    scaleX = 1.06f; scaleY = 1.02f
                }
            }
            .drawBehind {
                if (tilt) {
                    // table surface: a soft light and grid lines that show the perspective
                    drawRect(androidx.compose.ui.graphics.Brush.radialGradient(listOf(K.me.copy(alpha = 0.10f), Color.Transparent), center = Offset(size.width / 2, size.height * 0.6f), radius = size.maxDimension * 0.7f))
                    val step = size.height / 12f
                    var y = 0f
                    while (y <= size.height) { drawLine(K.me.copy(alpha = 0.05f), Offset(0f, y), Offset(size.width, y), 1.5f); y += step }
                    for (k in 0..3) { val x = size.width * k / 3f; drawLine(K.me.copy(alpha = 0.08f), Offset(x, 0f), Offset(x, size.height), 1.5f) }
                }
            }
            .onPlaced { motion.boardCoords = it },
    ) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (l in 0..2) StackColumn(g, ui, motion, g.opp, l, src, scans, narrow, lineReq?.options?.contains(l) == true, Modifier.weight(1f), answer, cardW = cardW)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (l in 0..2) ProtoCell(g, motion, l, Modifier.weight(1f), big, pv)
        }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (l in 0..2) {
                val hl = lineReq?.options?.contains(l) == true || l in playLines || l in dragLines
                StackColumn(g, ui, motion, g.me, l, src, scans, narrow, hl, Modifier.weight(1f), answer, over = motion.drag?.over == l, cardW = cardW)
            }
        }
    }
    CompileLayer(motion, g.me) { c -> CardFace(g, c.p, C(-1, c.id, c.p, c.up), c.up, c.covered, c.n, c.v, false, null, null, 0f) }
    TurnLayer(motion)
    }
    }
}

// The certain result of the move being considered, as new line totals (key p*3+l). Only what is sure:
// cards placed or moved and the values they give or take away now; no text resolves, no hidden card is used.
private fun previewTotals(g: GameController, motion: Motion): Map<Int, Int> {
    val s = g.s
    val req = g.pending
    val out = HashMap<Int, Int>()
    fun put(t: io.github.knightofgemini.recompile.engine.S, lines: List<Int>) {
        for (l in lines) for (p in 0..1) { val v = t.total(p, l); if (v != s.total(p, l)) out[p * 3 + l] = v }
    }
    if (req is Req.PlayReq) {
        // (a card only selected shows its results in the ▲ / ▼ halves of each line)
        val d = motion.drag ?: return out
        val l = d.over ?: return out
        put(s.afterPlay(g.me, d.uid, l, d.overUp), listOf(l))
    } else if (req is Req.Line && req.preview?.op == "shift") {
        val uid = req.preview!!.uid
        val f = s.find(uid) ?: return out
        // the line it leaves, and each line it could go to
        for (l in req.options) { val t = s.afterShift(uid, l); put(t, listOf(l, f.l)) }
    }
    return out
}

// What covering the top card of a line turns off: its Bottom text (Top texts keep working while face-up)
private fun coverNote(g: GameController, line: Int): String? {
    val top = g.s.topOf(g.me, line) ?: return null
    if (!top.up) return null
    if (Store.textOf(top.id).bottom.isEmpty()) return null
    return "Covers " + Cards.name(top.id) + ": its Bottom text turns off"
}

@Composable
private fun StackColumn(
    g: GameController, ui: UiState, motion: Motion, p: Int, l: Int, src: io.github.knightofgemini.recompile.engine.Src?, scans: Boolean, narrow: Boolean,
    highlight: Boolean, modifier: Modifier, answer: (Any?) -> Unit, over: Boolean = false, cardW: Dp? = null,
) {
    g.version // follow every game step
    val s = g.s
    val st = s.players[p].lines[l]
    val req = g.pending
    val scroll = rememberScrollState()
    val flash = remember { Animatable(0f) }
    val token = motion.colFlash[p * 3 + l]
    LaunchedEffect(token) { if (token != null) { flash.snapTo(1f); flash.animateTo(0f, tween(600)) } }
    LaunchedEffect(st.size, g.version) { scroll.scrollTo(if (p == g.me) scroll.maxValue else 0) }
    val view = androidx.compose.ui.platform.LocalView.current
    // (plays are chosen in the ▲ / ▼ halves drawn over the line)
    fun columnTap(): Boolean {
        if (!highlight || req !is Req.Line) return false
        Haptics.confirm(view); answer(l); return true
    }
    val flashColor = if (token?.second == false) K.zt else K.op
    val laneTint = K.pc(s.players[p].protocols[l].name)
    BoxWithConstraints(
        modifier.fillMaxHeight()
            .clip(K.laneShape)
            .spectralPanel(laneTint, .07f)
            .background(if (over) K.tgt.copy(alpha = 0.18f) else if (highlight) K.tgt.copy(alpha = 0.07f) else Color.Transparent)
            .drawBehind { if (flash.value > 0f) drawRect(flashColor.copy(alpha = 0.3f * flash.value)) }
            .border(if (highlight) 2.dp else 1.dp, if (highlight) K.tgt else laneTint.copy(alpha = .23f), K.laneShape)
            .onGloballyPositioned {
                motion.inBoard(it)?.let { r -> if (motion.lanes[p * 3 + l] != r) motion.lanes[p * 3 + l] = r }
                if (p == g.me) motion.colRects[l] = it.boundsInWindow()
            }
            .clickable(enabled = highlight && req is Req.Line) { columnTap() }
            .padding(3.dp),
    ) {
        val minH = maxHeightOf(this)
        Column(
            Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = minH),
            verticalArrangement = if (p == g.me) Arrangement.spacedBy(3.dp) else Arrangement.spacedBy(3.dp, Alignment.Bottom),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val order = if (p == g.me) st.indices.toList() else st.indices.reversed().toList()
            for (i in order) {
                val c = st[i]
                key(c.uid) {
                    BoardCard(g, ui, motion, p, l, c, i < st.size - 1, src, scans, narrow, answer, ::columnTap, cardW)
                }
            }
        }
        // while a card is dragged or selected: the line splits into ▲ face-up (upper half) and ▼ face-down (lower half);
        // the card is dropped on a half, or the half is tapped
        val d = motion.drag
        val chosen = d?.uid ?: ui.sel
        if (p == g.me && chosen != null && req is Req.PlayReq) {
            val canUp = req.plays.any { it.uid == chosen && it.line == l && it.up }
            val canDown = req.plays.any { it.uid == chosen && it.line == l && !it.up }
            val now = s.total(p, l)
            Column(Modifier.matchParentSize()) {
                for ((up, ok) in listOf(true to canUp, false to canDown)) {
                    val hover = d != null && d.over == l && d.overUp == up
                    val then = if (ok) remember(chosen, g.version) { s.afterPlay(p, chosen, l, up).total(p, l) } else now
                    Box(Modifier.weight(1f).fillMaxWidth().padding(2.dp).clip(RoundedCornerShape(8.dp))
                        .background(if (hover) K.tgt.copy(alpha = 0.28f) else K.bg.copy(alpha = if (ok) 0.35f else 0.55f))
                        .border(if (hover) 2.dp else 1.dp, if (ok) K.tgt.copy(alpha = if (hover) 1f else 0.5f) else K.line, RoundedCornerShape(8.dp))
                        .clickable(enabled = d == null) {
                            val play = req.plays.firstOrNull { it.uid == chosen && it.line == l && it.up == up }
                            if (play != null) { Haptics.confirm(view); answer(play) }
                            else { ui.hint = s.whyNot(g.me, chosen, l, up) ?: "This effect doesn't allow that play here"; Haptics.reject(view) }
                        },
                        contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text((if (up) "▲ UP" else "▼ DOWN") + if (ok) "" else " ✕", color = if (ok) K.tgt else K.dim,
                            fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                        if (ok) Text("$now → $then", color = K.ink, fontFamily = K.disp, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

private fun maxHeightOf(b: BoxWithConstraintsScope) = b.maxHeight

private val hatch = Modifier.drawBehind {
    val step = 12f
    var x = -size.height
    while (x < size.width) { drawLine(Color(0xFF151C27), Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = 6f); x += step }
}

@Composable
private fun BoardCard(
    g: GameController, ui: UiState, motion: Motion, p: Int, l: Int, c: C, covered: Boolean,
    src: io.github.knightofgemini.recompile.engine.Src?, scans: Boolean, narrow: Boolean, answer: (Any?) -> Unit, columnTap: () -> Boolean, cardW: Dp? = null,
) {
    g.version // follow every game step
    val s = g.s
    val req = g.pending
    val scope = rememberCoroutineScope()
    val isTarget = req is Req.Card && c.uid in req.options
    val isSrc = src?.uid == c.uid
    val move = motion.moves[c.uid]
    // flip: turn to the edge showing the old face, then back showing the new one
    var shownUp by remember(c.uid) { mutableStateOf(c.up) }
    val rot = remember(c.uid) { Animatable(0f) }
    val flipToken = motion.flipTokens[c.uid]
    var seenFlip by remember(c.uid) { mutableStateOf(flipToken) }
    LaunchedEffect(flipToken) {
        if (flipToken != null && flipToken != seenFlip) {
            seenFlip = flipToken
            rot.snapTo(0f); rot.animateTo(90f, tween((210 * motion.slow).toInt()))
            shownUp = c.up
            rot.snapTo(-90f); rot.animateTo(0f, tween((210 * motion.slow).toInt()))
        }
    }
    if (flipToken == seenFlip && !rot.isRunning && shownUp != c.up) shownUp = c.up
    val glow = remember(c.uid) { Animatable(0f) }
    val gt = motion.glowTokens[c.uid]
    LaunchedEffect(gt) { if (gt != null) { glow.snapTo(1f); glow.animateTo(0f, tween((900 * motion.slow).toInt())) } }
    val zoneGlow = gt?.second
    val width = when { cardW != null -> if (scans) cardW else cardW * 1.25f; scans -> if (narrow) 80.dp else 96.dp; else -> Dp.Unspecified }
    val picked = isTarget && ui.target == c.uid
    val view = androidx.compose.ui.platform.LocalView.current
    val ring = when { picked -> K.hot; isTarget -> K.tgt; isSrc -> K.zone(src!!.zone); glow.value > 0f -> K.zone(zoneGlow ?: "middle").copy(alpha = glow.value); else -> Color.Transparent }
    val dragging = false
    val n = s.players[p].lines[l].size
    val value = s.cardValue(p, l, c)
    val up = c.up
    SideEffect { motion.look(c.uid, up, covered, n, value) }
    Box(
        Modifier
            .then(if (width != Dp.Unspecified) Modifier.width(width) else Modifier.fillMaxWidth())
            .onGloballyPositioned { motion.placeBoard(c.uid, Motion.Snap(it.boundsInWindow(), c.id, c.up, p, l, covered, n, value, motion.inBoard(it)), scope) }
            .graphicsLayer {
                if (move != null) {
                    val t = move.t.value
                    transformOrigin = TransformOrigin(0f, 0f)
                    translationX = move.dx * t; translationY = move.dy * t
                    scaleX = 1f + (move.sx - 1f) * t; scaleY = 1f + (move.sy - 1f) * t
                    if (move.fade) alpha = 1f - t
                } else if (motion.waiting.containsKey(c.uid)) alpha = 0f
                rotationY = rot.value
                cameraDistance = 12f * density
            }
            .then(if (Store.view3d && !covered) Modifier.shadow(6.dp, RoundedCornerShape(8.dp)) else Modifier)
            .border(BorderStroke(if (ring == Color.Transparent) 0.dp else if (picked) 3.dp else 2.dp, ring), RoundedCornerShape(8.dp))
            .clip(RoundedCornerShape(8.dp))
            .pointerInput(c.uid, isTarget, req) {
                detectTapGestures(
                    // delete / flip / return: a tap only picks the card (tap another to change it), Confirm in the panel
                    // does it, so neither a slip nor a double tap can act on the wrong card. Shift and reveal act at once:
                    // the destination line is picked right after on the table.
                    onTap = {
                        if (isTarget) {
                            if (needsConfirm((req as Req.Card).action)) { if (ui.target != c.uid) Haptics.tick(view); ui.target = c.uid }
                            else { Haptics.confirm(view); answer(c.uid) }
                        } else if (!columnTap()) ui.zoom = c.uid
                    },
                    onLongPress = { ui.zoom = c.uid },
                )
            },
    ) {
        CardFace(g, p, c, shownUp, covered, n, value, isSrc, src, zoneGlow, glow.value)
        StepMark(motion, c.uid)
        if (picked) TargetTag((req as? Req.Card)?.action, Modifier.align(Alignment.TopCenter))
    }
    if (dragging) Spacer(Modifier)
}

// The card as drawn on the table, in the style chosen (n: cards in its stack, v: its value now)
@Composable
private fun CardFace(g: GameController, p: Int, c: C, up: Boolean, covered: Boolean, n: Int, v: Int, isSrc: Boolean,
                     src: io.github.knightofgemini.recompile.engine.Src?, zoneGlow: String?, glow: Float) {
    val scan = if (up) Store.scan(c.id) else null
    val back = if (!up) Store.scan("back") else null
    val tiny = n > 7
    val style = Store.cardStyle
    if (style != "full" && back != null) CompactBack(g, p, c, covered, style, back, v)
    else if (style != "full" && scan != null) CompactCard(c, covered, style, scan, isSrc, src, zoneGlow, glow)
    else if (back != null) BackCard(g, p, c, covered, tiny || (covered && n > 5), back, v)
    else if (scan != null) ScanCard(g, c, covered, tiny || (covered && n > 5), scan, isSrc, src, zoneGlow, glow)
    else DrawnCard(g, p, c, up, covered, tiny, isSrc, src, v)
}

private typealias Dp = androidx.compose.ui.unit.Dp

// Targets whose effect can't be taken back need an explicit Confirm
fun needsConfirm(action: String) = action != "shift" && action != "reveal"

fun confirmLabel(action: String) = when (action) { "delete" -> "Confirm delete"; "flip" -> "Confirm flip"; "return" -> "Confirm return"; else -> "Confirm" }

// Label on the card picked as a target, saying what Confirm will do
@Composable
private fun TargetTag(action: String?, modifier: Modifier) {
    val label = when (action) { "delete" -> "Delete?"; "flip" -> "Flip?"; "return" -> "Return?"; "shift" -> "Shift?"; "reveal" -> "Reveal?"; else -> "This one?" }
    Text(label, modifier.padding(top = 3.dp).clip(RoundedCornerShape(6.dp)).background(K.bg.copy(alpha = 0.9f)).border(1.dp, K.hot, RoundedCornerShape(6.dp))
        .padding(horizontal = 7.dp, vertical = 2.dp), color = K.hot, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
}

// Errata drawn over the printed text of a scan: a plate in the card's style with the corrected text
// (or an empty plate when the command no longer exists). `full` is the height of the whole card.
@Composable
fun ErrataPlates(id: String, width: Dp, full: Dp, onlyTop: Boolean = false) {
    val e = io.github.knightofgemini.recompile.data.Errata.forCard(id) ?: return
    val spec = mapOf("top" to (0.225f to 0.222f), "middle" to (0.47f to 0.232f), "bottom" to (0.725f to 0.262f))
    for ((z, txt) in e) {
        if (onlyTop && z != "top") continue
        val (top, h) = spec[z] ?: continue
        val fs = (width.value * 0.047f).coerceAtLeast(5f)
        Box(
            Modifier.offset(x = width * 0.055f, y = full * top).width(width * 0.89f).height(full * h)
                .clip(RoundedCornerShape(3.dp)).background(Color(0xF20D1117)).border(0.6.dp, K.zone(z).copy(alpha = 0.7f), RoundedCornerShape(3.dp))
                .padding(horizontal = width * 0.03f, vertical = width * 0.02f),
        ) {
            if (txt.isNotEmpty()) Text(rich(txt), color = Color.White, fontSize = fs.sp, lineHeight = (fs * 1.18f).sp)
            Text("ERRATA", Modifier.align(Alignment.BottomEnd), color = K.zone(z), fontSize = (fs * 0.7f).sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ScanCard(g: GameController, c: C, covered: Boolean, tiny: Boolean, scan: androidx.compose.ui.graphics.ImageBitmap, isSrc: Boolean, src: io.github.knightofgemini.recompile.engine.Src?, zoneGlow: String?, glow: Float) {
    g.version // follow every game step
    val zones = zonesOf(c.id, up = true, covered = covered, inHand = false)
    if (covered) {
        // a covered card stays visible like on the table: its name, value and top text show above the next card
        val part = if (tiny) 0.215f else 0.455f
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(750f / (1050f * part)).background(Color.Black)) {
            val full = maxWidth * (1050f / 750f)
            Image(scan, null, Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).height(full), contentScale = ContentScale.FillWidth, alignment = Alignment.TopCenter)
            if (!tiny) ErrataPlates(c.id, maxWidth, full, onlyTop = true)
            if (!tiny) {
                val lit = isSrc && src?.zone == "top"
                val glowTop = zoneGlow == "top" && glow > 0f
                if (lit || glowTop) Box(Modifier.padding(horizontal = 2.dp).offset(y = full * 0.22f).fillMaxWidth().height(full * 0.23f).clip(RoundedCornerShape(4.dp))
                    .background(K.zt.copy(alpha = if (lit) 0.25f else 0.5f * glow)).then(if (lit) Modifier.border(2.dp, K.zt, RoundedCornerShape(4.dp)) else Modifier))
                else if (zones["top"] != "on") Box(Modifier.padding(horizontal = 2.dp).offset(y = full * 0.22f).fillMaxWidth().height(full * 0.23f).background(Color.Black.copy(alpha = 0.55f)))
            }
            if (zones["top"] == "on") Badge("TOP", K.zt, Modifier.align(Alignment.BottomEnd).padding(3.dp))
        }
    } else {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(750f / 1050f).background(Color.Black)) {
            Image(scan, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            ErrataPlates(c.id, maxWidth, maxHeight)
            ZoneOverlays(zones, if (isSrc) src?.zone else null, zoneGlow, glow, maxHeight)
        }
    }
}

// Face-down card: the real card back (its printed 2 is the usual value); a badge shows the real value
// when it differs (Darkness 2), and your own face-down cards show which card they are.
@Composable
private fun BackCard(g: GameController, p: Int, c: C, covered: Boolean, tiny: Boolean, back: androidx.compose.ui.graphics.ImageBitmap, v: Int) {
    g.version
    val part = if (covered) (if (tiny) 0.2f else 0.3f) else 1f
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(744f / (1039f * part)).background(Color.Black)) {
        val full = maxWidth * (1039f / 744f)
        Image(back, null, Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).height(full), contentScale = ContentScale.FillWidth, alignment = Alignment.TopCenter)
        if (v != 2) Badge("= $v", K.hot, Modifier.align(Alignment.TopStart).padding(4.dp))
        if (p == g.me) Text("↓ " + Cards.name(c.id), Modifier.align(if (covered) Alignment.BottomEnd else Alignment.BottomCenter).padding(3.dp)
            .clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 4.dp, vertical = 1.dp), color = K.ink, fontSize = 9.sp, maxLines = 1)
    }
}

@Composable
private fun BoxWithConstraintsScope.ZoneOverlays(zones: Map<String, String>, lit: String?, glowZone: String?, glow: Float, h: Dp) {
    val spec = listOf(Triple("top", 0.22f, 0.23f), Triple("middle", 0.465f, 0.24f), Triple("bottom", 0.72f, 0.27f))
    for ((z, top, height) in spec) {
        val col = K.zone(z)
        val bg = when {
            lit == z -> col.copy(alpha = 0.25f)
            glowZone == z && glow > 0f -> col.copy(alpha = 0.5f * glow)
            zones[z] == "off" -> Color.Black.copy(alpha = 0.66f)
            else -> Color.Transparent
        }
        Box(
            Modifier.padding(horizontal = 2.dp).offset(y = h * top).fillMaxWidth().height(h * height)
                .clip(RoundedCornerShape(4.dp)).background(bg)
                .then(if (lit == z) Modifier.border(2.dp, col, RoundedCornerShape(4.dp)) else Modifier),
        )
    }
}

@Composable
private fun Badge(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(text, modifier.clip(RoundedCornerShape(4.dp)).background(color).padding(horizontal = 4.dp, vertical = 1.dp), color = K.dark, fontSize = 8.sp, fontWeight = FontWeight.Bold)
}

fun zonesOf(id: String, up: Boolean, covered: Boolean, inHand: Boolean): Map<String, String> {
    val t = Store.textOf(id)
    val out = HashMap<String, String>()
    for ((k, txt) in listOf("top" to t.top, "middle" to t.middle, "bottom" to t.bottom)) {
        out[k] = when {
            txt.isEmpty() -> "none"
            inHand -> "on"
            !up -> "off"
            (k == "bottom" || k == "middle") && covered -> "off"
            else -> "on"
        }
    }
    return out
}

@Composable
private fun DrawnCard(g: GameController, p: Int, c: C, up: Boolean, covered: Boolean, tiny: Boolean, isSrc: Boolean, src: io.github.knightofgemini.recompile.engine.Src?, value: Int) {
    g.version // follow every game step
    val s = g.s
    val d = c.def
    val color = if (up) K.pc(d.protocol) else Color(0xFF3B4A5A)
    val headH = if (!covered) 24.dp else if (tiny) 16.dp else 21.dp
    Column(
        Modifier.fillMaxWidth().background(K.bg3).then(if (!up) hatch else Modifier)
            .drawBehind { drawRect(color, size = Size(4.dp.toPx(), size.height)) }
            .padding(start = 4.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(headH).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val v = if (up) d.value else value
            Text("$v", color = if (up) K.ink else K.dim, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = if (!covered) 18.sp else if (tiny) 11.sp else 14.sp)
            val label = when { up -> d.protocol; p == g.me -> "↓ " + Cards.name(c.id); else -> "face-down" }
            Text(label, Modifier.weight(1f), color = K.dim, fontSize = if (tiny) 10.sp else 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (up && covered && zonesOf(c.id, true, true, false)["top"] == "on") Badge("TOP", K.zt)
        }
        if (up && !covered) {
            val zones = zonesOf(c.id, true, false, false)
            val t = Store.textOf(c.id)
            for ((z, txt) in listOf("top" to t.top, "middle" to t.middle, "bottom" to t.bottom)) {
                val st = zones[z]!!
                val col = K.zone(z)
                val lit = isSrc && src?.zone == z
                Row(
                    Modifier.fillMaxWidth().height(16.dp)
                        .background(if (lit) col.copy(alpha = 0.4f) else if (st == "on" && z != "middle") col.copy(alpha = 0.12f) else Color.Transparent)
                        .padding(horizontal = 5.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(Modifier.size(13.dp, 11.dp).clip(RoundedCornerShape(3.dp)).background(if (st == "none") Color.Transparent else if (st == "off") Color(0xFF3A4654) else col)
                        .then(if (st == "none") Modifier.border(1.dp, Color(0xFF3A4654), RoundedCornerShape(3.dp)) else Modifier), contentAlignment = Alignment.Center) {
                        if (st != "none") Text(z.take(1).uppercase().replace("M", "M"), color = K.dark, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(txt.replace("**", ""), color = K.ink.copy(alpha = if (st == "off") 0.4f else 0.85f), fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        textDecoration = if (st == "off") TextDecoration.LineThrough else null)
                }
            }
        }
    }
}

@Composable
private fun ProtoCell(g: GameController, motion: Motion, l: Int, modifier: Modifier, big: Boolean = false, pv: Map<Int, Int> = emptyMap()) {
    g.version // follow every game step
    val s = g.s
    val a = s.total(g.opp, l)
    val b = s.total(g.me, l)
    val po = s.players[g.opp].protocols[l]
    val pm = s.players[g.me].protocols[l]
    val flash = motion.compileFlash[l]?.proto ?: 0f // the protocols light up with the line
    Column(modifier.padding(vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        ProtoChip(po.name, po.compiled, flash, g, big)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            // ready to compile only if the player isn't barred from compiling (e.g. Metal 1): otherwise a lock
            // previewed move: the certain new totals ("6→11"), gold when that side would be ready to compile
            val na = pv[g.opp * 3 + l]; val nb = pv[g.me * 3 + l]
            val fa = na ?: a; val fb = nb ?: b
            Total(a, K.op, a > b, a >= 10 && a > b && !s.noCompile(g.opp), locked = a >= 10 && a > b && s.noCompile(g.opp),
                next = na, nextReady = fa >= 10 && fa > fb)
            Text("  L${l + 1}  ", color = K.dim, fontSize = 11.sp)
            Total(b, K.me, b > a, b >= 10 && b > a && !s.noCompile(g.me), locked = b >= 10 && b > a && s.noCompile(g.me),
                next = nb, nextReady = fb >= 10 && fb > fa)
        }
        ProtoChip(pm.name, pm.compiled, flash, g, big)
    }
}

@Composable
private fun Total(v: Int, color: Color, lead: Boolean, hot: Boolean, locked: Boolean = false, next: Int? = null, nextReady: Boolean = false) {
    val sc = remember { Animatable(1f) }
    var last by remember { mutableIntStateOf(v) }
    LaunchedEffect(v) { if (v != last) { last = v; sc.snapTo(1.5f); sc.animateTo(1f, tween(400)) } }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        if (locked) LockIcon(K.hot)
        Text("$v", Modifier.graphicsLayer { scaleX = sc.value; scaleY = sc.value }, color = if (hot) K.hot else color, fontFamily = K.disp, fontWeight = FontWeight.Bold,
            fontSize = 16.sp, textDecoration = if (lead) TextDecoration.Underline else null)
        if (next != null && next != v) Text("→$next", color = if (nextReady) K.hot else K.tgt, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

// A small padlock: this line would be compiled, but the player can't compile right now
@Composable
private fun LockIcon(color: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(11.dp, 13.dp)) {
        val w = size.width; val h = size.height
        val st = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx())
        drawArc(color, 180f, 180f, false, Offset(w * 0.2f, h * 0.05f), Size(w * 0.6f, h * 0.7f), style = st)
        drawRoundRect(color, Offset(0f, h * 0.42f), Size(w, h * 0.58f), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
    }
}

@Composable
private fun ProtoChip(name: String, compiled: Boolean, flash: Float, g: GameController, big: Boolean = false) {
    val c = K.pc(name)
    val face = Store.protocolScan(name)
    val side = Store.compiledScan(name)
    if (face != null) {
        // the protocol card itself: normal side, turned over to the COMPILED side when compiled
        var shown by remember(name) { mutableStateOf(compiled) }
        val rot = remember(name) { Animatable(0f) }
        LaunchedEffect(compiled) {
            if (compiled != shown) {
                rot.snapTo(0f); rot.animateTo(90f, tween(260)); shown = compiled; rot.snapTo(-90f); rot.animateTo(0f, tween(260))
            }
        }
        val img = if (shown && side != null) side else face
        if (shown && side != null) {
            Box(
                Modifier.fillMaxWidth().graphicsLayer { rotationX = rot.value; cameraDistance = 12f * density }
                    .clip(RoundedCornerShape(8.dp))
                    .border(if (flash > 0f) 2.dp else 1.dp, if (flash > 0f) CompileFx.CYAN.copy(alpha = flash) else c, RoundedCornerShape(8.dp)),
            ) {
                // the band with the protocol name and COMPILED, whole (the side is stored turned sideways)
                Crop(side, null, 0.65f, 1f, ratio = side.height.toFloat() / side.width) // same height as the LOADING side
                if (flash > 0f) Box(Modifier.matchParentSize().background(CompileFx.CYAN.copy(alpha = 0.35f * flash)))
            }
            return
        }
        Box(
            Modifier.fillMaxWidth().graphicsLayer { rotationX = rot.value; cameraDistance = 12f * density }
                .clip(RoundedCornerShape(8.dp))
                .border(if (flash > 0f) 2.dp else 1.dp, if (flash > 0f) CompileFx.CYAN.copy(alpha = flash) else K.line, RoundedCornerShape(8.dp)),
        ) {
            // the middle of the protocol card: its name and LOADING, whole
            Crop(face, null, 0.375f, 0.725f, ratio = face.height.toFloat() / face.width)
            if (flash > 0f) Box(Modifier.matchParentSize().background(CompileFx.CYAN.copy(alpha = 0.35f * flash)))
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().clip(K.shape)
            .spectralPanel(c, if (compiled) .30f else .10f)
            .border(1.dp, if (flash > 0f) CompileFx.CYAN.copy(alpha = flash) else c.copy(alpha = if (compiled) .9f else .42f), K.shape)
            .drawBehind { drawRect(c, size = Size(4.dp.toPx(), size.height)); if (flash > 0f) drawRect(CompileFx.CYAN.copy(alpha = 0.35f * flash)) }
            .padding(start = 9.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, Modifier.weight(1f), color = K.ink, fontFamily = K.disp, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (compiled) Text("✓", color = c, fontSize = 13.sp)
    }
}

// ---------- panel ----------
@Composable
private fun Panel(g: GameController, ui: UiState, src: io.github.knightofgemini.recompile.engine.Src?, motion: Motion? = null, answer: (Any?) -> Unit) {
    val pview = androidx.compose.ui.platform.LocalView.current
    g.version // follow every game step
    val s = g.s
    val req = g.pending
    Column(Modifier.fillMaxWidth().onGloballyPositioned { ui.panelTop = it.boundsInWindow().top }.spectralPanel(K.violet, .07f).padding(horizontal = 10.dp, vertical = 6.dp).defaultMinSize(minHeight = 60.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            src?.let { SourceChip(g, it) }
            val text = when {
                g.isReplay && g.replayDone -> "End of the replayed turn."
                g.outcome == io.github.knightofgemini.recompile.game.Outcome.INTERRUPTED -> "Match interrupted. This match doesn't count."
                s.winner != null -> if (s.winner == g.me) "You win!" else if (s.winner == -1) "Game stopped." else "The opponent wins."
                req is Req.Card && ui.target != null -> req.prompt + " — Confirm, or tap another card to change"
                req is Req.Card && needsConfirm(req.action) -> req.prompt + " — tap a highlighted card, then Confirm"
                req == null -> (s.log.lastOrNull() ?: "") + when { g.aiReq != null -> " · AI is thinking…"; g.waitingRemote -> " · waiting for the opponent…"; else -> "" }
                req is Req.PlayReq && ui.sel != null -> "Tap ▲ UP or ▼ DOWN on a line, or drag the card there"
                req is Req.PlayReq && req.main -> "Your turn: play a card or refresh"
                req is Req.Line -> req.prompt + " — tap a highlighted line"
                req is Req.Hand -> req.prompt + " (${ui.handSel.size} selected)"
                else -> req.prompt
            }
            Text(text, color = if (req == null) K.dim else K.ink, fontWeight = if (req == null) FontWeight.Normal else FontWeight.Bold, fontSize = 14.sp, maxLines = 3)
        }
        // who decides: the owner of the card whose text is resolving, unless the text says "your opponent ..."
        val srcSide = src?.let { s.find(it.uid)?.p }
        val who = when {
            s.winner != null || src == null || srcSide == null -> null
            req != null && req !is Req.PlayReq && srcSide != g.me -> "Opponent's card: its text makes you choose"
            req != null && req !is Req.PlayReq && srcSide == g.me -> "Your card: you choose"
            req == null && g.aiReq != null && srcSide == g.me -> "Your card's text makes the opponent choose"
            req == null && g.aiReq != null -> "The opponent's card: the opponent chooses"
            else -> null
        }
        if (who != null) Text(who, color = if (srcSide == g.me) K.me else K.op, fontSize = 12.sp)
        // why the last move tried isn't allowed, or what the card being dragged would cover
        val dragNote = motion?.drag?.over?.let { l -> coverNote(g, l) }
        (ui.hint ?: dragNote)?.let { Text(it, color = if (ui.hint != null) K.op else K.dim, fontSize = 12.sp, maxLines = 2) }
        when (req) {
            is Req.PlayReq -> if (req.canRefresh) Btn("Refresh", Modifier.fillMaxWidth()) { answer(Refresh) }
            is Req.Card -> if (ui.target != null || req.optional) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ui.target?.let { t -> Btn(confirmLabel(req.action), Modifier.weight(1f), primary = true) { Haptics.confirm(pview); answer(t) } }
                if (req.optional) Btn("Skip", Modifier.weight(1f)) { answer(null) }
            }
            is Req.Line -> if (req.optional) Btn("Skip", Modifier.fillMaxWidth()) { answer(null) }
            is Req.Hand -> {
                val n = ui.handSel.size
                Btn(if (n > 0 || req.min > 0) "Confirm" else "Don't discard", Modifier.fillMaxWidth(), primary = true, enabled = n >= req.min && n <= req.max) { answer(ui.handSel.toList()) }
            }
            is Req.Choice -> ChoiceButtons(req) { answer(it) }
            is Req.Reveal -> Btn("Show cards", Modifier.fillMaxWidth()) { ui.sheet = "reveal" }
            null -> {}
        }
    }
}

// The options of a choice, in the panel: the table stays in view while you decide.
// Short answers (Yes / No) sit side by side; long ones (protocol orders) are stacked and scroll.
@Composable
private fun ChoiceButtons(req: Req.Choice, pick: (Any?) -> Unit) {
    val short = req.options.size <= 3 && req.options.all { it.label.length <= 14 }
    if (short) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        req.options.forEach { o -> Btn(o.label, Modifier.weight(1f)) { pick(o.value) } }
    } else Column(Modifier.heightIn(max = 230.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        req.options.forEach { o -> Btn(o.label, Modifier.fillMaxWidth(), compact = true) { pick(o.value) } }
    }
}

@Composable
private fun SourceChip(g: GameController, src: io.github.knightofgemini.recompile.engine.Src) {
    val f = g.s.find(src.uid) ?: return
    val col = K.zone(src.zone)
    Row(Modifier.clip(RoundedCornerShape(99.dp)).background(K.bg3).border(1.dp, col, RoundedCornerShape(99.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(Cards.name(f.c.id), color = K.ink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Badge(K.zoneLabel(src.zone), col)
    }
}

// ---------- hand ----------
@Composable
private fun HandArea(g: GameController, ui: UiState, motion: Motion, horizontal: Boolean, modifier: Modifier, big: Boolean = false, answer: (Any?) -> Unit) {
    g.version // follow every game step
    val hand = g.s.players[g.me].hand
    val scroll = rememberScrollState()
    Box(modifier.fillMaxWidth().spectralPanel(K.me, .06f)) {
        if (hand.isEmpty()) Text("No cards in hand", Modifier.padding(12.dp), color = K.dim)
        if (horizontal) {
            // a fan: all cards visible; they overlap when they don't fit, the selected one comes on top
            BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 8.dp).padding(top = 14.dp, bottom = 6.dp)) {
                val cardW = minOf(maxHeight * (750f / 1050f), if (big) 200.dp else 120.dp)
                val n = hand.size
                val step = if (n <= 1) 0.dp else minOf(cardW + 6.dp, (maxWidth - cardW) / (n - 1))
                val startX = (maxWidth - (cardW + step * (n - 1).coerceAtLeast(0))) / 2
                val mid = (n - 1) / 2f
                hand.forEachIndexed { i, c ->
                    key(c.uid) {
                        val sel = ui.sel == c.uid || ui.preview == c.id
                        val tilt = if (n > 1) (i - mid) * minOf(4f, 18f / n) else 0f
                        HandCard(g, ui, motion, c, horizontalHand = false,
                            modifier = Modifier.offset(x = startX + step * i).width(cardW).zIndex(if (sel) 100f else i.toFloat())
                                .graphicsLayer {
                                    rotationZ = if (sel) 0f else tilt
                                    translationY = if (sel) 0f else (abs(i - mid) * abs(i - mid) * 1.6f).dp.toPx()
                                    transformOrigin = TransformOrigin(0.5f, 1f)
                                },
                            answer = answer, fanned = true)
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (row in hand.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (c in row) key(c.uid) { HandCard(g, ui, motion, c, horizontal, Modifier.weight(1f), answer) }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun HandCard(g: GameController, ui: UiState, motion: Motion, c: C, horizontalHand: Boolean, modifier: Modifier, answer: (Any?) -> Unit, fanned: Boolean = false) {
    g.version // follow every game step
    val req = g.pending
    val scope = rememberCoroutineScope()
    val playable = req is Req.PlayReq && req.plays.any { it.uid == c.uid }
    val selected = ui.sel == c.uid
    val marked = req is Req.Hand && c.uid in ui.handSel
    val dimmed = req is Req.PlayReq && !playable
    val lifted = motion.drag?.uid == c.uid
    val move = motion.moves[c.uid]
    val slop = LocalViewConfiguration.current.touchSlop
    val view = androidx.compose.ui.platform.LocalView.current
    var myRect by remember { mutableStateOf(Rect.Zero) }
    val scan = Store.scan(c.id)
    Box(
        modifier
            .then(if (scan != null) Modifier.aspectRatio(750f / 1050f) else Modifier.height(160.dp))
            .onGloballyPositioned { val r = it.boundsInWindow(); myRect = r; motion.placeHand(c.uid, r, scope) }
            .graphicsLayer {
                val lift = if (selected || marked) -8.dp.toPx() else 0f
                translationY = lift
                if (move != null) {
                    val t = move.t.value
                    transformOrigin = TransformOrigin(0f, 0f)
                    translationX = move.dx * t; translationY = lift + move.dy * t
                    scaleX = 1f + (move.sx - 1f) * t; scaleY = 1f + (move.sy - 1f) * t
                    if (move.fade) alpha = 1f - t
                } else if (motion.waiting.containsKey(c.uid)) alpha = 0f
                if (lifted) alpha = 0.25f else if (dimmed && alpha > 0.45f) alpha = 0.45f
            }
            .border(2.dp, if (selected) K.me else if (marked) K.op else Color.Transparent, RoundedCornerShape(10.dp))
            .clip(RoundedCornerShape(10.dp))
            .pointerInput(c.uid, playable, req) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val t0 = down.uptimeMillis
                    var total = Offset.Zero
                    var mode = 0 // 0 undecided, 1 dragging, 2 scrolling
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) {
                            if (mode == 1) {
                                val r = g.pending
                                val d = motion.drag
                                // the half of the line where the card is dropped decides the face
                                val line = motion.dropLine()
                                val up = motion.dropUp() ?: true // null only when it is over no line
                                val pl = if (r is Req.PlayReq && d != null) motion.dropPlay(r.plays, c.uid, up) else null
                                if (pl != null && d != null) {
                                    motion.dragFrom = Pair(c.uid, Rect(d.start.topLeft + d.offset, d.start.size))
                                    motion.story.showRecap = false // before the drag ends: it must not flash back
                                    motion.drag = null
                                    Haptics.confirm(view)
                                    answer(pl)
                                } else {
                                    motion.drag = null
                                    // dropped on one of your lines where it can't go: say why
                                    if (r is Req.PlayReq && line != null) {
                                        ui.hint = g.s.whyNot(g.me, c.uid, line, up) ?: "This effect doesn't allow that play here"
                                        Haptics.reject(view)
                                    }
                                }
                            } else if (mode == 0) {
                                if (ch.uptimeMillis - t0 > 450) ui.zoomHand = c.id
                                else when (val r = g.pending) {
                                    is Req.PlayReq -> if (playable) {
                                        ui.sel = if (ui.sel == c.uid) null else c.uid
                                        ui.preview = if (ui.sel == null) null else c.id
                                    } else ui.preview = if (ui.preview == c.id) null else c.id
                                    is Req.Hand -> { if (c.uid in ui.handSel) ui.handSel.remove(c.uid) else if (ui.handSel.size < r.max) ui.handSel.add(c.uid); ui.preview = c.id }
                                    else -> ui.preview = if (ui.preview == c.id) null else c.id
                                }
                            }
                            break
                        }
                        total += ch.positionChange()
                        if (mode == 0) {
                            val along = if (horizontalHand) abs(total.x) else abs(total.y)
                            val across = if (horizontalHand) abs(total.y) else abs(total.x)
                            if (playable && ((fanned && total.getDistance() > slop) || (across > slop && across > along))) {
                                mode = 1
                                ui.sel = c.uid
                                ui.preview = null
                                motion.drag = Motion.Drag(c.uid, myRect, down.position)
                            } else if (along > slop && !fanned) mode = 2
                        }
                        if (mode == 1) {
                            ch.consume()
                            motion.drag?.let {
                                it.offset = total
                                val up = motion.dropUp() ?: true
                                val was = it.over to it.overUp
                                it.overUp = up
                                it.over = motion.dropLine()?.takeIf { l -> (g.pending as? Req.PlayReq)?.plays?.any { p -> p.uid == c.uid && p.line == l && p.up == up } == true }
                                if (it.over != null && (it.over to it.overUp) != was) Haptics.tick(view)
                            }
                        }
                    }
                }
            },
    ) { HandFace(c) }
}

@Composable
fun HandFace(c: C) {
    val scan = Store.scan(c.id)
    if (scan != null) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            Image(scan, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            ErrataPlates(c.id, maxWidth, maxHeight)
        }
        return
    }
    val d = c.def
    val t = Store.textOf(c.id)
    val col = K.pc(d.protocol)
    Column(Modifier.fillMaxSize().background(K.bg3).drawBehind { drawRect(col, size = Size(size.width, 5.dp.toPx())) }.padding(top = 5.dp)) {
        Row(Modifier.padding(horizontal = 7.dp, vertical = 2.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${d.value}", color = K.ink, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 22.sp)
            Text(d.protocol, color = K.dim, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        for ((z, txt) in listOf("top" to t.top, "middle" to t.middle, "bottom" to t.bottom)) {
            val zc = K.zone(z)
            if (txt.isEmpty()) {
                Box(Modifier.padding(horizontal = 5.dp, vertical = 1.dp).size(13.dp, 7.dp).border(1.dp, Color(0xFF5A6674).copy(alpha = 0.4f), RoundedCornerShape(3.dp)))
            } else Row(Modifier.fillMaxWidth().background(zc.copy(alpha = 0.07f)).padding(horizontal = 5.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(13.dp, 11.dp).clip(RoundedCornerShape(3.dp)).background(zc), contentAlignment = Alignment.Center) {
                    Text(z.take(1).uppercase(), color = K.dark, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                }
                // readable in hand (11 sp): long texts are cut here, the whole card opens with a tap
                Text(rich(txt), color = K.ink, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ---------- overlays ----------
private class HalfShape(val right: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val p = Path()
        if (right) { p.moveTo(size.width * 0.52f, 0f); p.lineTo(size.width, 0f); p.lineTo(size.width, size.height); p.lineTo(size.width * 0.38f, size.height) }
        else { p.moveTo(0f, 0f); p.lineTo(size.width * 0.52f, 0f); p.lineTo(size.width * 0.38f, size.height); p.lineTo(0f, size.height) }
        p.close()
        return Outline.Generic(p)
    }
}

@Composable
private fun FxLayer(motion: Motion, me: Int) {
    val dens = LocalDensity.current
    Box(Modifier.fillMaxSize()) {
        for (gh in motion.ghosts) if (gh.kind == "draw") key(gh.key) { DrawnBack(gh, motion.root) } else key(gh.key) {
            val t = remember { Animatable(0f) }
            LaunchedEffect(Unit) { delay(gh.delay.toLong()); t.animateTo(1f, tween(((if (gh.kind == "fly") 500 else 680) * motion.slow).toInt())) }
            val r = gh.snap.rect
            val pos = r.topLeft - motion.root
            val w = with(dens) { r.width.toDp() }
            val h = with(dens) { r.height.toDp() }
            if (gh.kind == "fly") {
                val to = gh.to ?: r
                val dx = to.center.x - r.center.x; val dy = to.center.y - r.center.y
                Box(Modifier.offset { IntOffset(pos.x.roundToInt(), pos.y.roundToInt()) }.size(w, h)
                    .graphicsLayer { translationX = dx * t.value; translationY = dy * t.value; scaleX = 1f - 0.65f * t.value; scaleY = scaleX; alpha = 1f - t.value }) {
                    GhostFace(gh.snap)
                }
            } else for (right in listOf(false, true)) {
                Box(Modifier.offset { IntOffset(pos.x.roundToInt(), pos.y.roundToInt()) }.size(w, h)
                    .graphicsLayer {
                        val v = t.value
                        val fall = ((v - 0.25f) / 0.75f).coerceIn(0f, 1f)
                        translationX = (if (right) 34f else -34f) * fall * density
                        translationY = 48f * fall * fall * density
                        rotationZ = (if (right) 20f else -20f) * fall
                        alpha = 1f - fall
                        shape = HalfShape(right); clip = true
                    }) {
                    GhostFace(gh.snap)
                    val flashA = if (t.value < 0.25f) t.value / 0.25f else (1f - t.value).coerceAtLeast(0f)
                    Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.55f * flashA)))
                }
            }
        }
    }
}

// The opponent draws: a card back leaves its deck counter, grows over the table and goes into its hand counter
@Composable
private fun DrawnBack(gh: Motion.Ghost, root: Offset) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, tween(io.github.knightofgemini.recompile.game.Pace.CARD_MS)) }
    val from = gh.snap.rect.center - root
    val to = (gh.to ?: gh.snap.rect).center - root
    val back = Store.scan("back")
    Box(Modifier.offset { IntOffset((from.x - 24.dp.toPx()).roundToInt(), (from.y - 33.dp.toPx()).roundToInt()) }.size(48.dp, 66.dp)
        .graphicsLayer {
            val v = t.value
            val out = kotlin.math.sin(v * Math.PI).toFloat() // 0 at both ends, 1 half way
            translationX = (to.x - from.x) * v
            translationY = (to.y - from.y) * v + 46f * density * out
            scaleX = 0.3f + 0.7f * out; scaleY = scaleX
            alpha = (out * 4f).coerceAtMost(1f)
        }
        .shadow(8.dp, RoundedCornerShape(6.dp)).clip(RoundedCornerShape(6.dp)).background(K.bg3).border(1.5.dp, K.op, RoundedCornerShape(6.dp))) {
        if (back != null) Image(back, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Box(Modifier.fillMaxSize().then(hatch))
    }
}

@Composable
private fun GhostFace(snap: Motion.Snap) {
    val scan = if (snap.up) Store.scan(snap.id) else Store.scan("back")
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(K.bg3)) {
        if (scan != null) Image(scan, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
        else {
            val d = Cards.byId[snap.id]!!
            Row(Modifier.fillMaxWidth().background(if (snap.up) K.pc(d.protocol).copy(alpha = 0.25f) else Color(0xFF151C27)).padding(6.dp)) {
                Text(if (snap.up) "${d.value} ${d.protocol}" else "face-down", color = K.ink, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun DragLayer(g: GameController, motion: Motion) {
    g.version // follow every game step
    val d = motion.drag ?: return
    val c = g.s.players[g.me].hand.firstOrNull { it.uid == d.uid } ?: return
    val dens = LocalDensity.current
    val pos = d.start.topLeft - motion.root + d.offset
    Box(
        Modifier.offset { IntOffset(pos.x.roundToInt(), pos.y.roundToInt()) }
            .size(with(dens) { d.start.width.toDp() }, with(dens) { d.start.height.toDp() })
            .graphicsLayer { rotationZ = (d.offset.x / 25f).coerceIn(-8f, 8f); scaleX = 1.05f; scaleY = 1.05f; shadowElevation = 16f }
            .clip(RoundedCornerShape(10.dp)).border(2.dp, K.me, RoundedCornerShape(10.dp)),
    ) { HandFace(c) }
}

@Composable
private fun ToastLayer(motion: Motion) {
    val t = motion.toast ?: return
    val a = remember(t.first) { Animatable(0f) }
    LaunchedEffect(t.first) { a.snapTo(0f); a.animateTo(1f, tween(900)) }
    val v = a.value
    val alpha = when { v < 0.15f -> v / 0.15f; v < 0.7f -> 1f; else -> (1f - v) / 0.3f }
    val col = if (t.third) K.me else K.op
    Box(Modifier.fillMaxSize().padding(top = 150.dp), contentAlignment = Alignment.TopCenter) {
        Text(t.second, Modifier.graphicsLayer { this.alpha = alpha.coerceIn(0f, 1f); translationY = -20f * v; val sc = 0.9f + 0.1f * minOf(1f, v / 0.15f); scaleX = sc; scaleY = sc }
            .clip(RoundedCornerShape(12.dp)).background(K.bg.copy(alpha = 0.88f)).border(1.dp, col, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 6.dp),
            color = col, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 22.sp)
    }
}

@Composable
private fun ZoomOverlay(g: GameController, uid: Int?, handId: String?, close: () -> Unit) {
    g.version // follow every game step
    val s = g.s
    val f = uid?.let { s.find(it) }
    val id = handId ?: f?.c?.id ?: run { close(); return }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)).clickable(onClick = close).padding(20.dp), contentAlignment = Alignment.Center) {
        if (f != null && !f.c.up && f.p != g.me) {
            Column(Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(14.dp)).background(K.bg2).padding(16.dp)) {
                Text("Face-down card", color = K.ink, fontFamily = K.disp, fontSize = 20.sp)
                Text("Worth ${s.cardValue(f.p, f.l, f.c)} points. Its effects are off.", color = K.dim)
            }
        } else ZoomCard(id, inHand = f == null, up = f?.c?.up ?: true, covered = f?.covered ?: false,
            foot = if (f != null && !f.c.up) "Your face-down card, worth ${s.cardValue(f.p, f.l, f.c)} points. Its effects are off." else null)
    }
}

// Tablet side column: the card you selected (or are looking at) always readable, then the latest moves.
@Composable
private fun SideCard(g: GameController, ui: UiState, modifier: Modifier) {
    g.version // follow every game step
    val selId = ui.preview ?: ui.sel?.let { u -> g.s.players[g.me].hand.firstOrNull { it.uid == u }?.id }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (selId != null) ZoomCard(selId, inHand = true, up = true, covered = false, foot = null)
        else Text("Tap a card in your hand to see it here. Tap a card on the table to zoom in.", color = K.dim, fontSize = 13.sp)
        Text("Latest moves", color = K.me, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        g.s.log.takeLast(10).reversed().forEach {
            Text(it, color = if (it.startsWith("—")) K.me else K.dim, fontSize = 12.sp, lineHeight = 15.sp)
        }
    }
}

// Popup with the selected hand card, big enough to read; it doesn't block the board, so you can
// still tap a line (or drag the card) to play it.
@Composable
private fun HandPreview(id: String, landscape: Boolean, tablet: Boolean, bottomGap: androidx.compose.ui.unit.Dp?, discard: Boolean, close: () -> Unit) {
    val outer = if (bottomGap != null) Modifier.fillMaxSize().padding(top = 84.dp, start = 12.dp, end = 12.dp, bottom = bottomGap)
        else Modifier.fillMaxSize().navigationBarsPadding().padding(top = if (landscape) 56.dp else 84.dp, start = 12.dp, end = 12.dp, bottom = 12.dp)
    BoxWithConstraints(outer,
        contentAlignment = if (landscape) Alignment.TopStart else Alignment.TopCenter) {
        val maxH = maxHeight
        Column(
            // fraction first, then the cap: the other way round the cap is scaled too (0.6 × 230dp) and the
            // popup shrinks to a thin column. Scrolls if a tall card doesn't fit (phone landscape).
            Modifier.fillMaxWidth(if (landscape) 0.34f else 0.62f).widthIn(max = if (tablet) 330.dp else if (landscape) 220.dp else 250.dp)
                .heightIn(max = maxH)
                .shadow(18.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).background(K.bg2.copy(alpha = 0.96f))
                .border(1.dp, K.me.copy(alpha = 0.6f), RoundedCornerShape(14.dp)).clickable(onClick = close)
                .verticalScroll(rememberScrollState()).padding(8.dp),
        ) {
            ZoomCard(id, inHand = true, up = true, covered = false, foot = null)
            Text(if (discard) "Tap cards in your hand to select them, then Confirm · tap here to close" else "Tap ▲ UP or ▼ DOWN on a line, or drag the card there · tap here to close", Modifier.padding(top = 6.dp), color = K.dim, fontSize = 10.sp, lineHeight = 12.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ZoomCard(id: String, inHand: Boolean, up: Boolean, covered: Boolean, foot: String?) {
    val d = Cards.byId[id]!!
    val t = Store.textOf(id)
    val zones = zonesOf(id, up, covered, inHand)
    val status = mapOf(
        "top" to if (inHand) "while face-up" else if (zones["top"] == "on") "active" else "off · face-down",
        "middle" to if (inHand) "when played face-up" else if (!up) "off · face-down" else if (covered) "covered" else "on play, flip or uncover",
        "bottom" to if (inHand) "while uncovered" else if (!up) "off · face-down" else if (covered) "off · covered" else "active",
    )
    val scan = Store.scan(id)
    Column(Modifier.widthIn(max = 330.dp)) {
        if (scan != null) {
            BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(750f / 1050f).clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
                Image(scan, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                ErrataPlates(id, maxWidth, maxHeight)
                ZoneOverlays(if (inHand) zones.mapValues { "on" } else zones, null, null, 0f, maxHeight)
            }
            // FlowRow: in a narrow popup the chips wrap to a new line instead of squeezing the later ones
            // into a 1-letter-wide, very tall column (cards with two or three effect zones).
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (z in listOf("top", "middle", "bottom")) if (zones[z] != "none") {
                    val on = !inHand && zones[z] == "on"
                    Row(Modifier.clip(RoundedCornerShape(99.dp)).background(K.bg2).border(1.dp, if (on) K.zone(z) else K.line, RoundedCornerShape(99.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Badge(K.zoneLabel(z), K.zone(z))
                        Text(status[z]!!, color = if (on) K.ink else K.dim, fontSize = 11.sp)
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(K.bg2).border(1.dp, K.line, RoundedCornerShape(14.dp))) {
                Box(Modifier.fillMaxWidth().height(6.dp).background(K.pc(d.protocol)))
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${d.value}", color = K.ink, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 40.sp)
                    Text(d.protocol, color = K.pc(d.protocol), fontFamily = K.disp, fontSize = 20.sp)
                }
                for ((z, label) in listOf("top" to "TOP", "middle" to "MIDDLE", "bottom" to "BOTTOM")) {
                    val txt = when (z) { "top" -> t.top; "middle" -> t.middle; else -> t.bottom }
                    Column(Modifier.fillMaxWidth().border(BorderStroke(0.5.dp, K.line)).padding(horizontal = 14.dp, vertical = 9.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Badge(label, K.zone(z))
                            if (txt.isNotEmpty()) Text(status[z]!!, color = if (!inHand && zones[z] == "on") K.zone(z) else K.dim, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text(if (txt.isEmpty()) "No effect." else "", color = K.dim, fontSize = 12.sp)
                        if (txt.isNotEmpty()) Text(rich(txt), color = K.ink, fontSize = 14.sp)
                    }
                }
            }
        }
        foot?.let { Text(it, Modifier.padding(top = 8.dp), color = K.dim, fontSize = 12.sp) }
    }
}

// ---------- sheets ----------
@Composable
private fun Sheets(g: GameController, ui: UiState, onMenu: () -> Unit, onNewGame: () -> Unit, onSettings: () -> Unit, answer: (Any?) -> Unit) {
    g.version // follow every game step
    val which = ui.sheet ?: return
    val req = g.pending
    val dismissable = true
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(enabled = true) { if (dismissable) ui.sheet = null }, contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier.fillMaxWidth().widthIn(max = 560.dp).heightIn(max = 560.dp).clip(K.panelShape).spectralPanel(K.violet, .12f)
                .pointerInput(Unit) { detectTapGestures { } }.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (which) {
                "reveal" -> if (req is Req.Reveal) {
                    Text(req.prompt, color = K.ink, fontFamily = K.disp, fontWeight = FontWeight.Bold)
                    if (req.cards.isEmpty()) Text("No cards in hand.", color = K.dim)
                    req.cards.forEach { ZoomCard(it, inHand = true, up = true, covered = false, foot = null) }
                    Btn("OK", Modifier.fillMaxWidth(), primary = true) { answer(true) }
                }
                "log" -> {
                    Text("Game log", color = K.ink, fontFamily = K.disp, fontWeight = FontWeight.Bold)
                    g.s.log.takeLast(120).reversed().forEach {
                        Text(it, color = if (it.startsWith("—")) K.me else K.dim, fontSize = 13.sp, fontFamily = if (it.startsWith("—")) K.disp else null)
                    }
                    Btn("Close", Modifier.fillMaxWidth()) { ui.sheet = null }
                }
                "menu" -> {
                    // only what is changed during a game; everything else is in Settings
                    Text("Menu", color = K.ink, fontFamily = K.disp, fontWeight = FontWeight.Bold)
                    Text("Effect speed", color = K.dim, fontSize = 13.sp)
                    Seg(listOf("slow" to "Slow", "normal" to "Normal", "fast" to "Fast"), Store.fxSpeed) { Store.saveFxSpeed(it) }
                    if (Store.hasScans) {
                        Text("Cards on the table" + if (Store.tablet) " (tablet)" else " (phone)", color = K.dim, fontSize = 13.sp)
                        CardStyleSeg(Store.tablet)
                    }
                    Btn("Settings", Modifier.fillMaxWidth()) { ui.sheet = null; onSettings() }
                    Btn("Back to game", Modifier.fillMaxWidth(), primary = true) { ui.sheet = null }
                    Btn("Main menu (keep game)", Modifier.fillMaxWidth()) { ui.sheet = null; onMenu() }
                }
                "over" -> {
                    val o = g.outcome
                    val interrupted = o == io.github.knightofgemini.recompile.game.Outcome.INTERRUPTED
                    val title = when (o) {
                        io.github.knightofgemini.recompile.game.Outcome.WIN -> "YOU WIN"
                        io.github.knightofgemini.recompile.game.Outcome.LOSS -> "YOU LOSE"
                        io.github.knightofgemini.recompile.game.Outcome.DRAW -> "DRAW"
                        else -> "MATCH INTERRUPTED"
                    }
                    Text(title, Modifier.fillMaxWidth(), color = when (o) { io.github.knightofgemini.recompile.game.Outcome.WIN -> K.me; io.github.knightofgemini.recompile.game.Outcome.LOSS -> K.op; else -> K.ink },
                        fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = if (interrupted) 26.sp else 34.sp, textAlign = TextAlign.Center)
                    Text(if (interrupted) (g.reason ?: "Something went wrong. This match doesn't count.") else "Finished on turn ${g.s.turn}.", Modifier.fillMaxWidth(), color = K.dim, textAlign = TextAlign.Center)
                    var details by remember { mutableStateOf(false) }
                    if (interrupted && g.error != null) {
                        if (details) Text(g.error ?: "", color = K.dim, fontSize = 11.sp, lineHeight = 14.sp)
                        Btn(if (details) "Hide details" else "Details", Modifier.fillMaxWidth()) { details = !details }
                    }
                    if (g.isOnline) {
                        // rematch in the same room: both phones must ask for it
                        val note = g.note ?: if (g.peerWantsRematch) "Your opponent wants a rematch." else null
                        note?.let { Text(it, Modifier.fillMaxWidth(), color = K.me, textAlign = TextAlign.Center, fontSize = 13.sp) }
                        Btn(if (g.peerWantsRematch && g.note == null) "Accept rematch" else "Rematch", Modifier.fillMaxWidth(), primary = true, enabled = g.note == null && g.presence() != "left the room") { onNewGame() }
                    } else Btn("Play again", Modifier.fillMaxWidth(), primary = true) { ui.sheet = null; onNewGame() }
                    Btn("Main menu", Modifier.fillMaxWidth()) { ui.sheet = null; onMenu() }
                    Btn("Look at the board", Modifier.fillMaxWidth()) { ui.sheet = null }
                }
            }
        }
    }
}



// ---------- compact cards: pieces of the real card, laid out for small screens ----------
// Regions of a card scan (fractions of its height): header (name, value, icon) and the three command boxes.
private val RH = 0f to 0.205f
private val RZ = mapOf("top" to (0.205f to 0.455f), "middle" to (0.455f to 0.715f), "bottom" to (0.715f to 0.97f))

private fun texts(id: String) = Store.textOf(id).let { listOf("top" to it.top, "middle" to it.middle, "bottom" to it.bottom) }

// The visible commands: covered cards only show their top command.
private fun shownZones(id: String, covered: Boolean) = texts(id).filter { it.second.isNotEmpty() && (!covered || it.first == "top") }

// Height of a compact card in card widths (used to size the board so the tallest stack fits).
fun compactRatio(c: C, covered: Boolean, style: String): Float {
    val head = 1050f / 750f * 0.205f
    val box = 1050f / 750f * 0.25f
    if (!c.up) return if (style == "tile" && !covered) 1f else head
    val z = shownZones(c.id, covered).size
    return when (style) {
        "strip" -> head
        "adaptive" -> head + z * box
        "native" -> head + z * 0.30f
        "line" -> head + z * 0.13f
        "tile" -> if (covered) head else 1f
        else -> 1.4f
    }
}

// One region of the scan, as wide as the card; the errata plates come along with it.
@Composable
private fun Crop(scan: androidx.compose.ui.graphics.ImageBitmap, id: String?, y0: Float, y1: Float, x0: Float = 0f, x1: Float = 1f, ratio: Float = 1050f / 750f, extra: @Composable BoxScope.() -> Unit = {}) {
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio((x1 - x0) / ((y1 - y0) * ratio)).clipToBounds().background(Color.Black)) {
        val fw = maxWidth / (x1 - x0)
        val fh = fw * ratio
        Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offset(x = -fw * x0, y = -fh * y0).size(fw, fh)) {
            Image(scan, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            if (id != null) ErrataPlates(id, fw, fh)
        }
        extra()
    }
}

@Composable
private fun ZoneRing(z: String, isSrc: Boolean, src: io.github.knightofgemini.recompile.engine.Src?, zoneGlow: String?, glow: Float): Modifier {
    val lit = isSrc && src?.zone == z
    val g = zoneGlow == z && glow > 0f
    return if (lit || g) Modifier.border(2.dp, K.zone(z).copy(alpha = if (lit) 1f else glow), RoundedCornerShape(4.dp)) else Modifier
}

// Dots for the commands a card has (lit = in play now)
@Composable
private fun ZoneDots(id: String, covered: Boolean, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for ((z, t) in texts(id)) if (t.isNotEmpty()) {
            val on = !covered || z == "top"
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (on) K.zone(z) else K.zone(z).copy(alpha = 0.25f)).border(0.5.dp, Color.Black, CircleShape))
        }
    }
}

@Composable
private fun CompactCard(c: C, covered: Boolean, style: String, scan: androidx.compose.ui.graphics.ImageBitmap, isSrc: Boolean, src: io.github.knightofgemini.recompile.engine.Src?, zoneGlow: String?, glow: Float) {
    val zones = shownZones(c.id, covered)
    Column(Modifier.fillMaxWidth().background(Color.Black)) {
        when (style) {
            // 1. Strip: only the header of the real card; dots tell which commands it has
            "strip" -> Crop(scan, null, RH.first, RH.second) {
                ZoneDots(c.id, covered, Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp))
                if (isSrc) Box(Modifier.matchParentSize().border(2.dp, K.zone(src?.zone ?: "middle"), RoundedCornerShape(4.dp)))
            }
            // 2. Fit: the header plus only the boxes that have text and are in play
            "adaptive" -> {
                Crop(scan, null, RH.first, RH.second)
                for ((z, _) in zones) Box(ZoneRing(z, isSrc, src, zoneGlow, glow)) { val r = RZ[z]!!; Crop(scan, c.id, r.first, r.second) }
            }
            // 3. Text: the real header, then the commands written by the app (readable at any size) on the card's own art
            "native" -> {
                Crop(scan, null, RH.first, RH.second)
                if (zones.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val fs = (maxWidth.value * 0.072f).coerceIn(8f, 15f)
                    Image(scan, null, Modifier.matchParentSize().alpha(0.35f), contentScale = ContentScale.Crop)
                    Column(Modifier.fillMaxWidth().padding(4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        for ((z, t) in zones) Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).background(Color(0xE60D1117))
                            .border(1.dp, K.zone(z).copy(alpha = 0.6f), RoundedCornerShape(4.dp)).then(ZoneRing(z, isSrc, src, zoneGlow, glow)).padding(horizontal = 5.dp, vertical = 3.dp)) {
                            Text(rich(t), color = Color.White, fontSize = fs.sp, lineHeight = (fs * 1.2f).sp)
                        }
                    }
                }
            }
            // 4. Line: the real header and one line per command (tap the card for the whole text)
            "line" -> {
                Crop(scan, null, RH.first, RH.second)
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val fs = (maxWidth.value * 0.068f).coerceIn(8f, 13f)
                    Column(Modifier.fillMaxWidth().background(Color(0xFF0D1117))) {
                        for ((z, t) in zones) Row(Modifier.fillMaxWidth().then(ZoneRing(z, isSrc, src, zoneGlow, glow)).padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.width(3.dp).height((fs * 1.3f).dp).background(K.zone(z)))
                            Text(rich(t), color = Color.White, fontSize = fs.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            // 5. Tile: a square of the card's art with its name and value; covered ones shrink to the header
            "tile" -> if (covered) Crop(scan, null, RH.first, RH.second) { ZoneDots(c.id, true, Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp)) }
            else Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                Crop(scan, null, 0.25f, 0.25f + 750f / 1050f * 1f - 0.175f * 0f)
                Box(Modifier.align(Alignment.TopCenter)) { Crop(scan, null, RH.first, RH.second) }
                ZoneDots(c.id, false, Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp))
                if (isSrc) Box(Modifier.matchParentSize().border(2.dp, K.zone(src?.zone ?: "middle"), RoundedCornerShape(4.dp)))
            }
        }
    }
}

// Face-down card in the compact styles: a band of the real back, its value, and (on your side) which card it is.
@Composable
private fun CompactBack(g: GameController, p: Int, c: C, covered: Boolean, style: String, back: androidx.compose.ui.graphics.ImageBitmap, v: Int) {
    g.version
    val tile = style == "tile" && !covered
    val y0 = if (tile) 0.15f else 0.68f
    val y1 = if (tile) 0.15f + 744f / 1039f else 0.68f + 0.205f
    Crop(back, null, y0, y1, ratio = 1039f / 744f) {
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.55f)))
        Badge(if (v != 2) "= $v" else "2", if (v != 2) K.hot else K.dim, Modifier.align(Alignment.CenterStart).padding(4.dp))
        if (p == g.me) Text("↓ " + Cards.name(c.id), Modifier.align(Alignment.CenterEnd).padding(3.dp)
            .clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 4.dp, vertical = 1.dp), color = K.ink, fontSize = 9.sp, maxLines = 1)
    }
}
