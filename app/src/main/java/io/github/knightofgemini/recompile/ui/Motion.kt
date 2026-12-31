package io.github.knightofgemini.recompile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import io.github.knightofgemini.recompile.engine.Ev
import io.github.knightofgemini.recompile.engine.Play
import io.github.knightofgemini.recompile.engine.S
import io.github.knightofgemini.recompile.data.Store
import io.github.knightofgemini.recompile.game.Pace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val EASE = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

// Card motion: every card reports where it is drawn; when the game moves on, cards that changed
// place glide from their old place (cards played, shifted, returned, drawn), cards that left the
// board become "ghosts" that shatter or fly to the opponent's hand, flips turn the card in 3D.
class Motion {
    // local: the place inside the board (before the 3D view); n: cards in its stack; v: its value as shown
    class Snap(val rect: Rect, val id: String, val up: Boolean, val p: Int, val l: Int = -1, val covered: Boolean = false, val n: Int = 1, val v: Int = 0, val local: Rect? = null)
    class Ghost(val key: Int, val snap: Snap, val kind: String, val to: Rect?, val delay: Int)
    class Move(val dx: Float, val dy: Float, val sx: Float, val sy: Float, val fade: Boolean, val delay: Int) {
        val t = Animatable(1f)
    }
    class Drag(val uid: Int, val start: Rect, val grab: Offset) {
        var offset by mutableStateOf(Offset.Zero)
        var over by mutableStateOf<Int?>(null)
        var overUp by mutableStateOf(true) // over the upper half of the line (face-up) or the lower one (face-down)
    }

    var root = Offset.Zero
    private val board = HashMap<Int, Snap>()
    private val hand = HashMap<Int, Rect>()
    private var prevBoard = HashMap<Int, Snap>()
    private var prevHand = HashMap<Int, Rect>()
    private val handled = HashSet<Int>()
    var opRect = Rect.Zero
    // where the deck and hand counters of each side are ("deck0", "hand1"...): drawn cards leave the deck from there
    val spots = HashMap<String, Rect>()
    val colRects = HashMap<Int, Rect>()
    val moves = mutableStateMapOf<Int, Move>()
    // cards just arrived in a new place whose move hasn't begun: not drawn, or they would flash there for a frame
    val waiting = mutableStateMapOf<Int, Boolean>()
    val ghosts = mutableStateListOf<Ghost>()
    val flipTokens = mutableStateMapOf<Int, Int>()
    val glowTokens = mutableStateMapOf<Int, Pair<Int, String>>()
    val colFlash = mutableStateMapOf<Int, Pair<Int, Boolean>>() // key p*3+l -> (token, isDelete)
    // the lines being compiled now (line -> effect): empty when nothing is being compiled
    val compileFlash = mutableStateMapOf<Int, CompileFx>()
    private var compiling: Ev? = null // compiled, but its cards are still on the table (Speed 2 is choosing where to go)
    private var fxKey = 0
    // the bar that says whose turn begins (null when it is not on screen)
    var turnBar by mutableStateOf<TurnFx?>(null)
    // the two halves of each line inside the board, before the 3D view (key p*3+l)
    val lanes = mutableStateMapOf<Int, Rect>()
    var boardCoords: LayoutCoordinates? = null
    var toast by mutableStateOf<Triple<Int, String, Boolean>?>(null) // token, text, mine
    private var lastEv = 0
    private var version = -1
    private var ghostKey = 0
    var drag by mutableStateOf<Drag?>(null)
    var dragFrom: Pair<Int, Rect>? = null
    var me = 0
    private var newOpp = HashSet<Int>()
    private var newMine = HashSet<Int>()
    private var drawn = HashSet<Int>()
    var tick by mutableIntStateOf(0)
    var screenScope: CoroutineScope? = null
    val story = Story()
    var boardRect by mutableStateOf(Rect.Zero)
    // the opponent's moves play slower: 1 = normal, bigger = slower
    var slow = 1f

    fun rectOf(uid: Int): Rect? = board[uid]?.rect

    fun reset() { story.reset(); resetMotion() }
    // a saved game was just rebuilt: what happened before is not animated again
    fun catchUp(s: S) { lastEv = maxOf(lastEv, s.events.lastOrNull()?.id ?: 0); story.catchUp(s) }
    // a turn replay: events up to id are the past, the ones after it are shown
    fun catchUpTo(id: Int) { lastEv = maxOf(lastEv, id); story.catchUpTo(id) }
    private fun resetMotion() { board.clear(); hand.clear(); prevBoard.clear(); prevHand.clear(); moves.clear(); waiting.clear(); ghosts.clear(); compileFlash.clear(); compiling = null; turnBar = null; lastEv = 0; version = -1 }

    // the place of something on the board, inside the board itself: the 3D view doesn't change it
    fun inBoard(c: LayoutCoordinates): Rect? = boardCoords?.takeIf { it.isAttached && c.isAttached }?.localBoundingBoxOf(c)

    // the screen is opened again: effects that ended meanwhile are gone before anything is drawn
    fun expire() {
        compileFlash.values.filter { it.over() }.forEach { endCompile(it) }
        turnBar?.takeIf { it.over() }?.let { endTurn(it) }
    }

    fun endCompile(fx: CompileFx) { if (compileFlash[fx.line] === fx) compileFlash.remove(fx.line) }

    fun endTurn(fx: TurnFx) { if (turnBar === fx) turnBar = null }

    // Called once per game step, before the new board is laid out.
    fun step(s: S, v: Int, scope: CoroutineScope, reduced: Boolean) {
        if (v == version) return
        val opening = version < 0
        version = v
        story.me = me
        story.feed(s)
        slow = Pace.anim(s.winner == null && Pace.oppActs(s, me), Store.fxSpeed)
        moves.clear(); waiting.clear()
        prevBoard = HashMap(board); prevHand = HashMap(hand)
        dragFrom?.let { prevHand[it.first] = it.second }
        dragFrom = null
        handled.clear()
        newOpp.clear(); newMine.clear(); drawn.clear()
        val evs = s.events.filter { it.id > lastEv }
        if (s.events.isNotEmpty()) lastEv = s.events.last().id
        val curBoard = s.field().associate { it.c.uid to it }
        val myHand = s.players[me].hand.map { it.uid }.toSet()
        val oppHand = s.players[1 - me].hand.map { it.uid }.toSet()
        // cards on their way to the table while what they cover resolves: they left their place but aren't gone
        val moving = s.limbo.map { it.uid }.toSet()
        if (reduced) { prevBoard.clear(); prevHand.clear() }
        // a line compiled: the effect starts when its cards leave the table, and takes them along (no ghosts for them)
        evs.lastOrNull { it.t == "compile" }?.let { compiling = it }
        val done = compiling?.takeIf { e -> prevBoard.none { (uid, snap) -> snap.l == e.l && curBoard[uid]?.l == e.l } }
        val gone = HashSet<Int>()
        if (done != null) {
            compiling = null
            val cards = ArrayList<CompileFx.Card>()
            for ((uid, snap) in prevBoard) {
                if (snap.l != done.l || curBoard.containsKey(uid) || uid in myHand) continue
                gone.add(uid)
                val r = snap.local ?: continue
                val lane = lanes[snap.p * 3 + snap.l] ?: continue
                cards.add(CompileFx.Card(snap, Offset(r.center.x - lane.center.x, r.top - (if (snap.p == me) lane.top else lane.bottom))))
            }
            // front cards last, so stacks overlap as on the table
            compileFlash[done.l] = CompileFx(++fxKey, done.l, done.p == me, cards.sortedBy { it.snap.rect.top })
            Sfx.once("compile")
        }
        var d = 0
        for ((uid, snap) in prevBoard) {
            if (curBoard.containsKey(uid) || uid in myHand || uid in gone || uid in moving) continue
            val kind = if (uid in oppHand) "fly" else "shatter"
            val g = Ghost(ghostKey++, snap, kind, if (kind == "fly") opRect else null, (d++ % 6) * 45)
            ghosts.add(g)
            scope.launch { delay((900L * slow).toLong() + g.delay); ghosts.remove(g) }
        }
        for (uid in curBoard.keys) if (!prevBoard.containsKey(uid) && !prevHand.containsKey(uid) && curBoard[uid]!!.p != me) newOpp.add(uid)
        for (uid in curBoard.keys) if (!opening && !prevBoard.containsKey(uid) && !prevHand.containsKey(uid) && curBoard[uid]!!.p == me) newMine.add(uid)
        for (uid in myHand) if (!opening && !prevHand.containsKey(uid) && !prevBoard.containsKey(uid)) drawn.add(uid)
        for ((uid, f) in curBoard) if (uid in newOpp || uid in newMine || (!prevBoard.containsKey(uid) && prevHand.containsKey(uid)) || prevBoard[uid]?.let { it.l != f.l || it.p != f.p } == true) waiting[uid] = true
        for (uid in myHand) if (uid in drawn || (!prevHand.containsKey(uid) && prevBoard.containsKey(uid))) waiting[uid] = true
        var k = 0
        for (e in evs) {
            when (e.t) {
                "flip" -> { flipTokens[e.uid] = (flipTokens[e.uid] ?: 0) + 1; Sfx.once("flip") }
                "play" -> Sfx.once("play")
                "card" -> { Sfx.once("draw"); if (e.p != me && !opening) oppDraw(scope) }
                "discard" -> Sfx.once("draw")
                "shift" -> Sfx.once("move")
                "activate" -> glowTokens[e.uid] = Pair((glowTokens[e.uid]?.first ?: 0) + 1, e.zone)
                "delete", "return" -> {
                    Sfx.once(if (e.t == "delete") "delete" else "move")
                    val ps = if (e.p == -1) listOf(0, 1) else listOf(e.p)
                    for (p in ps) { val key = p * 3 + e.l; colFlash[key] = Pair((colFlash[key]?.first ?: 0) + 1, e.t == "delete") }
                }
                "turn" -> {
                    if (done == null && e.p == me) Sfx.once("turn")
                    // one bar at a time, for the turn that begins last; it waits for the lines still being compiled
                    val now = System.nanoTime()
                    turnBar = TurnFx(++fxKey, e.p == me, maxOf(now, compileFlash.values.maxOfOrNull { it.end } ?: now))
                }
                "control" -> { Sfx.once("control"); toast = Triple(++k + v * 10, if (e.p == me) "CONTROL: YOU" else "CONTROL: OPPONENT", e.p == me) }
            }
        }
        Sfx.flush()
        board.keys.retainAll(curBoard.keys + moving)
        hand.keys.retainAll(myHand + moving)
        tick++
    }

    // the opponent draws a card: a card back goes from its deck to its hand
    private fun oppDraw(scope: CoroutineScope) {
        val from = spots["deck1"] ?: return
        val g = Ghost(ghostKey++, Snap(from, "", false, 1 - me), "draw", spots["hand1"] ?: return, 0)
        ghosts.add(g)
        scope.launch { delay(Pace.CARD_MS + 60L); ghosts.remove(g) }
    }

    // my deck's counter, as a small card: where the cards I draw come from
    private fun myDeck(): Rect? = spots["deck0"]?.let { r -> val h = r.height; Rect(r.left, r.center.y - h, r.left + h * 1.43f, r.center.y + h) }

    // A board card was drawn again: how it looks now (a flip may change its face and not its place).
    fun look(uid: Int, up: Boolean, covered: Boolean, n: Int, v: Int) {
        val o = board[uid] ?: return
        if (o.up != up || o.covered != covered || o.n != n || o.v != v) board[uid] = Snap(o.rect, o.id, up, o.p, o.l, covered, n, v, o.local)
    }

    // A board card reports its place on screen.
    fun placeBoard(uid: Int, snap: Snap, scope: CoroutineScope) {
        val r = snap.rect
        board[uid] = snap
        if (!handled.add(uid)) return
        val from = prevBoard[uid]?.rect ?: prevHand[uid]
        when {
            from != null -> startMove(uid, from, r, false, 0, scope)
            uid in newOpp && opRect != Rect.Zero -> startMove(uid, Rect(opRect.center.x - 30f, opRect.top, opRect.center.x + 30f, opRect.top + 20f), r, true, 0, scope)
            uid in newMine -> myDeck()?.let { startMove(uid, it, r, true, 0, scope) }
        }
        if (!moves.containsKey(uid)) waiting.remove(uid)
    }

    fun placeHand(uid: Int, r: Rect, scope: CoroutineScope) {
        hand[uid] = r
        if (!handled.add(-uid - 1)) return
        val from = prevHand[uid] ?: prevBoard[uid]?.rect
        // cards already in hand make room in the time one card takes to arrive
        if (from != null) startMove(uid, from, r, false, 0, scope, if (prevHand.containsKey(uid)) Pace.CARD_MS else (440 * slow).toInt())
        else if (uid in drawn) startMove(uid, myDeck() ?: Rect(r.left, r.top + 120f, r.right, r.bottom + 120f), r, true, 0, scope, Pace.CARD_MS)
        if (!moves.containsKey(uid)) waiting.remove(uid)
    }

    private fun startMove(uid: Int, from: Rect, to: Rect, fade: Boolean, delayMs: Int, scope: CoroutineScope, ms: Int = (440 * slow).toInt()) {
        if (to.width <= 0f || from.width <= 0f) return
        val dx = from.left - to.left; val dy = from.top - to.top
        val sx = from.width / to.width; val sy = from.height / to.height
        if (kotlin.math.abs(dx) + kotlin.math.abs(dy) < 2f && kotlin.math.abs(sx - 1f) < 0.04f && !fade) return
        val m = Move(dx, dy, sx, sy, fade, delayMs)
        moves[uid] = m
        // runs in the game screen's scope, so a card leaving the screen can't leave a half-finished move behind
        (screenScope ?: scope).launch {
            try {
                delay(delayMs.toLong())
                m.t.animateTo(0f, tween(ms, easing = EASE))
            } finally {
                if (moves[uid] === m) { waiting.remove(uid); moves.remove(uid) }
            }
        }
    }

    fun dropLine(): Int? {
        val d = drag ?: return null
        val c = d.start.topLeft + d.grab + d.offset
        return colRects.entries.firstOrNull { it.value.contains(c) }?.key
    }

    // upper half of the line under the finger = face-up, lower half = face-down; null when not over a line
    fun dropUp(): Boolean? {
        val d = drag ?: return null
        val c = d.start.topLeft + d.grab + d.offset
        val r = colRects.values.firstOrNull { it.contains(c) } ?: return null
        return c.y < r.center.y
    }

    fun forgetHand(keep: Set<Int>) { hand.keys.retainAll(keep) }
    fun forgetBoard(keep: Set<Int>) { board.keys.retainAll(keep) }

    fun dropPlay(plays: List<Play>, uid: Int, up: Boolean): Play? {
        val l = dropLine() ?: return null
        return plays.firstOrNull { it.uid == uid && it.line == l && it.up == up }
    }
}
