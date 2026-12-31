package io.github.knightofgemini.recompile.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import io.github.knightofgemini.recompile.engine.Ai
import io.github.knightofgemini.recompile.engine.C
import io.github.knightofgemini.recompile.engine.Engine
import io.github.knightofgemini.recompile.engine.Req
import io.github.knightofgemini.recompile.engine.S
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.random.Random

// The compile effect follows the real engine: one line, once, with exactly the cards that leave it.
class CompileFxTest {
    private class Stop : RuntimeException()
    // no frame clock in a unit test: the card moves are asked for but never run
    private val scope = CoroutineScope(Dispatchers.Unconfined + Job().also { it.cancel() })

    // the screen's part: every card and line reports its place
    private fun layout(m: Motion, s: S) {
        for (p in 0..1) for (l in 0..2) {
            m.lanes[p * 3 + l] = Rect(Offset(l * 100f, if (p == m.me) 400f else 0f), Size(94f, 300f))
            s.players[p].lines[l].forEachIndexed { i, c ->
                val r = Rect(Offset(l * 100f + 2f, (if (p == m.me) 400f else 0f) + i * 40f), Size(90f, 38f))
                m.placeBoard(c.uid, Motion.Snap(r, c.id, c.up, p, l, i < s.players[p].lines[l].size - 1, s.players[p].lines[l].size, s.cardValue(p, l, c), r), scope)
            }
        }
    }

    private fun game(line: Int, by: Int, extra: String? = null): S {
        val s = S.newGame(5, listOf(listOf("Death", "Gravity", "Water"), listOf("Life", "Light", "Metal")), by, listOf("You", "AI"), false)
        fun add(p: Int, l: Int, id: String, up: Boolean) = s.players[p].lines[l].add(C(s.uidN++, id, p, up))
        for (l in 0..2) { add(1 - by, l, "water-5", false); add(by, l, "water-4", false) }
        add(by, line, "death-5", true); add(by, line, "water-5", true)
        if (extra != null) s.players[by].lines[line].add(1, C(s.uidN++, extra, by, true))
        return s
    }

    // plays until `asks` requests were shown on screen; calls `seen` after each one
    private fun play(s: S, m: Motion, asks: Int, seen: (Int, Req) -> Unit) {
        var v = 0
        m.step(s, v, scope, false); layout(m, s)
        val r = Random(1)
        try {
            suspend {
                Engine(s) { req ->
                    m.step(s, ++v, scope, false); seen(v, req); layout(m, s)
                    if (v >= asks) throw Stop()
                    Ai.random(s, req, r)
                }.game()
            }.startCoroutine(Continuation(EmptyCoroutineContext) { it.getOrThrow() })
        } catch (_: Stop) {}
    }

    @Test fun oneLineEachSide() {
        for (me in 0..1) for (by in 0..1) for (line in 0..2) {
            val s = game(line, by); val m = Motion().also { it.me = me }
            val left = (0..1).flatMap { p -> s.players[p].lines[line].map { it.id to p } }.sortedBy { it.toString() }
            play(s, m, 1) { _, _ -> }
            assertEquals(setOf(line), m.compileFlash.keys.toSet())
            val fx = m.compileFlash[line]!!
            assertEquals(by == me, fx.mine)
            assertEquals(left, fx.cards.map { it.snap.id to it.snap.p }.sortedBy { it.toString() })
            assertTrue("cards must leave once", m.ghosts.isEmpty())
            assertTrue(m.toast?.second?.contains("COMPILED") != true)
        }
    }

    @Test fun placedFromTheProtocol() {
        val s = game(1, 0); val m = Motion()
        play(s, m, 1) { _, _ -> }
        for (c in m.compileFlash[1]!!.cards) {
            assertEquals(0f, c.at.x, 0.01f)
            val edge = if (c.snap.p == 0) 400f else 300f
            assertEquals(c.snap.rect.top, edge + c.at.y, 0.01f)
        }
    }

    @Test fun waitsForSpeed2() {
        for (by in 0..1) {
            val s = game(0, by, "speed-2"); val m = Motion()
            val uid = s.players[by].lines[0].first { it.id == "speed-2" }.uid
            var starts = 0
            play(s, m, 2) { v, req ->
                if (v == 1) { assertTrue(req is Req.Line); assertTrue("cards are still on the table", m.compileFlash.isEmpty()) }
                else { starts++; assertEquals(setOf(0), m.compileFlash.keys.toSet()) }
            }
            assertEquals(1, starts)
            if (by == 1) assertTrue("the escape is in the turn summary", m.story.recap.any { it.card == "speed-2" })
            assertTrue(m.compileFlash[0]!!.cards.none { it.snap.id == "speed-2" })
            assertTrue(s.find(uid)!!.l != 0)
            assertTrue(m.ghosts.isEmpty())
        }
    }

    @Test fun nothingLeftBehind() {
        val s = game(2, 0); val m = Motion()
        play(s, m, 1) { _, _ -> }
        val fx = m.compileFlash[2]!!
        m.endCompile(fx)
        assertTrue(m.compileFlash.isEmpty())
        m.step(s, 99, scope, false) // a later step doesn't start it again
        assertTrue(m.compileFlash.isEmpty())
        val m2 = Motion(); play(game(2, 0), m2, 1) { _, _ -> }
        m2.reset()
        assertNull(m2.compileFlash[2])
        // a game opened again (or a replay): what happened before isn't shown
        val m3 = Motion(); m3.catchUp(s); m3.step(s, 1, scope, false)
        assertTrue(m3.compileFlash.isEmpty())
    }

    @Test fun endsByTheClock() {
        val fx = CompileFx(1, 0, true, emptyList(), start = 0L)
        assertTrue(!fx.over(2_399_000_000L)); assertTrue(fx.over(2_400_000_000L))
        // the cards are whole and COMPILED can already be read
        fx.tick(800_000_000L); assertEquals(0f, fx.broken, 0f); assertEquals(1f, fx.light, 0f); assertEquals(1f, fx.hud, 0f)
        // the cards are gone, COMPILED is still there
        fx.tick(2_000_000_000L); assertEquals(1f, fx.broken, 0f); assertEquals(1f, fx.light, 0f); assertEquals(1f, fx.hud, 0f)
        fx.tick(2_400_000_000L)
        for (v in listOf(fx.light, fx.hud, fx.proto)) assertEquals(0f, v, 0f)
        assertEquals(1f, fx.broken, 0f)
    }
}
