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
import io.github.knightofgemini.recompile.engine.Play
import io.github.knightofgemini.recompile.engine.S
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val EASE = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

// Card motion: every card reports where it is drawn; when the game moves on, cards that changed
// place glide from their old place (cards played, shifted, returned, drawn), cards that left the
// board become "ghosts" that shatter or fly to the opponent's hand, flips turn the card in 3D.
class Motion {
    class Snap(val rect: Rect, val id: String, val up: Boolean, val p: Int)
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
    val colRects = HashMap<Int, Rect>()
    val moves = mutableStateMapOf<Int, Move>()
    val ghosts = mutableStateListOf<Ghost>()
    val flipTokens = mutableStateMapOf<Int, Int>()
    val glowTokens = mutableStateMapOf<Int, Pair<Int, String>>()
    val colFlash = mutableStateMapOf<Int, Pair<Int, Boolean>>() // key p*3+l -> (token, isDelete)
    val compileFlash = mutableStateMapOf<Int, Int>()
    var toast by mutableStateOf<Triple<Int, String, Boolean>?>(null) // token, text, mine
    private var lastEv = 0
    private var version = -1
    private var ghostKey = 0
    var drag by mutableStateOf<Drag?>(null)
    var dragFrom: Pair<Int, Rect>? = null
    var me = 0
    private var newOpp = HashSet<Int>()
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
    private fun resetMotion() { board.clear(); hand.clear(); prevBoard.clear(); prevHand.clear(); moves.clear(); ghosts.clear(); lastEv = 0; version = -1 }

    // Called once per game step, before the new board is laid out.
    fun step(s: S, v: Int, scope: CoroutineScope, reduced: Boolean) {
        if (v == version) return
        version = v
        story.me = me
        story.feed(s)
        slow = if (s.current != me && s.winner == null) 2.6f else 1f
        moves.clear()
        prevBoard = HashMap(board); prevHand = HashMap(hand)
        dragFrom?.let { prevHand[it.first] = it.second }
        dragFrom = null
        handled.clear()
        newOpp.clear(); drawn.clear()
        val evs = s.events.filter { it.id > lastEv }
        if (s.events.isNotEmpty()) lastEv = s.events.last().id
        val curBoard = s.field().associate { it.c.uid to it }
        val myHand = s.players[me].hand.map { it.uid }.toSet()
        val oppHand = s.players[1 - me].hand.map { it.uid }.toSet()
        if (reduced) { prevBoard.clear(); prevHand.clear() }
        var d = 0
        for ((uid, snap) in prevBoard) {
            if (curBoard.containsKey(uid) || uid in myHand) continue
            val kind = if (uid in oppHand) "fly" else "shatter"
            val g = Ghost(ghostKey++, snap, kind, if (kind == "fly") opRect else null, (d++ % 6) * 45)
            ghosts.add(g)
            scope.launch { delay((900L * slow).toLong() + g.delay); ghosts.remove(g) }
        }
        for (uid in curBoard.keys) if (!prevBoard.containsKey(uid) && !prevHand.containsKey(uid) && curBoard[uid]!!.p != me) newOpp.add(uid)
        for (uid in myHand) if (!prevHand.containsKey(uid) && !prevBoard.containsKey(uid) && prevHand.isNotEmpty()) drawn.add(uid)
        var k = 0
        for (e in evs) {
            when (e.t) {
                "flip" -> { flipTokens[e.uid] = (flipTokens[e.uid] ?: 0) + 1; Sfx.once("flip") }
                "play" -> Sfx.once("play")
                "draw", "discard" -> Sfx.once("draw")
                "shift" -> Sfx.once("move")
                "activate" -> glowTokens[e.uid] = Pair((glowTokens[e.uid]?.first ?: 0) + 1, e.zone)
                "delete", "return" -> {
                    Sfx.once(if (e.t == "delete") "delete" else "move")
                    val ps = if (e.p == -1) listOf(0, 1) else listOf(e.p)
                    for (p in ps) { val key = p * 3 + e.l; colFlash[key] = Pair((colFlash[key]?.first ?: 0) + 1, e.t == "delete") }
                }
                "compile" -> { Sfx.once("compile"); compileFlash[e.l] = (compileFlash[e.l] ?: 0) + 1; toast = Triple(++k + v * 10, if (e.p == me) "COMPILED!" else "OPPONENT COMPILED", e.p == me) }
                "turn" -> if (evs.none { it.t == "compile" }) {
                    if (e.p == me) Sfx.once("turn")
                    toast = Triple(++k + v * 10, if (e.p == me) "YOUR TURN" else "OPPONENT'S TURN", e.p == me)
                }
                "control" -> { Sfx.once("control"); toast = Triple(++k + v * 10, if (e.p == me) "CONTROL: YOU" else "CONTROL: OPPONENT", e.p == me) }
            }
        }
        Sfx.flush()
        board.keys.retainAll(curBoard.keys)
        hand.keys.retainAll(myHand)
        tick++
    }

    // A board card reports its place on screen.
    fun placeBoard(uid: Int, r: Rect, id: String, up: Boolean, p: Int, scope: CoroutineScope) {
        board[uid] = Snap(r, id, up, p)
        if (!handled.add(uid)) return
        val from = prevBoard[uid]?.rect ?: prevHand[uid]
        when {
            from != null -> startMove(uid, from, r, false, 0, scope)
            uid in newOpp && opRect != Rect.Zero -> startMove(uid, Rect(opRect.center.x - 30f, opRect.top, opRect.center.x + 30f, opRect.top + 20f), r, true, 0, scope)
        }
    }

    fun placeHand(uid: Int, r: Rect, scope: CoroutineScope) {
        hand[uid] = r
        if (!handled.add(-uid - 1)) return
        val from = prevHand[uid] ?: prevBoard[uid]?.rect
        if (from != null) startMove(uid, from, r, false, 0, scope)
        else if (uid in drawn) startMove(uid, Rect(r.left, r.top + 120f, r.right, r.bottom + 120f), r, true, 0, scope)
    }

    private fun startMove(uid: Int, from: Rect, to: Rect, fade: Boolean, delayMs: Int, scope: CoroutineScope) {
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
                m.t.animateTo(0f, tween((440 * slow).toInt(), easing = EASE))
            } finally {
                if (moves[uid] === m) moves.remove(uid)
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
