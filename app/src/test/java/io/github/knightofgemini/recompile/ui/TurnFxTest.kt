package io.github.knightofgemini.recompile.ui

import io.github.knightofgemini.recompile.engine.S
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// The bar at each change of turn: the right words for each player, once, after a compile if there is one.
class TurnFxTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined + Job().also { it.cancel() })
    private fun game() = S.newGame(5, listOf(listOf("Death", "Gravity", "Water"), listOf("Life", "Light", "Metal")), 0, listOf("You", "AI"), false)

    @Test fun saysWhoseTurn() {
        for (me in 0..1) for (p in 0..1) {
            val s = game(); val m = Motion().also { it.me = me }
            s.emit("turn", p = p)
            m.step(s, 1, scope, false)
            assertEquals(if (p == me) "YOUR TURN" else "ENEMY TURN", m.turnBar!!.text)
            assertNull("the old message is gone", m.toast)
        }
    }

    @Test fun oncePerTurn() {
        val s = game(); val m = Motion()
        s.emit("turn", p = 0); m.step(s, 1, scope, false)
        val first = m.turnBar
        m.step(s, 2, scope, false)
        assertSame("a later step of the same turn doesn't start it again", first, m.turnBar)
        s.emit("turn", p = 1); m.step(s, 3, scope, false)
        val second = m.turnBar!!
        assertEquals("ENEMY TURN", second.text)
        m.endTurn(first!!); assertSame("the old bar can't remove the new one", second, m.turnBar)
        m.endTurn(second); assertNull(m.turnBar)
        // a game opened again: the turn already begun isn't announced
        val m2 = Motion(); m2.catchUp(s); m2.step(s, 1, scope, false)
        assertNull(m2.turnBar)
    }

    @Test fun waitsForTheCompile() {
        val s = game(); val m = Motion()
        s.emit("compile", p = 0, l = 1); s.emit("turn", p = 1)
        m.step(s, 1, scope, false)
        assertNotNull(m.compileFlash[1])
        assertEquals(m.compileFlash[1]!!.end, m.turnBar!!.start)
        // also when the turn begins in a later step, with the line still lit
        val s2 = game(); val m2 = Motion()
        s2.emit("compile", p = 0, l = 1); m2.step(s2, 1, scope, false)
        s2.emit("turn", p = 1); m2.step(s2, 2, scope, false)
        assertEquals(m2.compileFlash[1]!!.end, m2.turnBar!!.start)
    }

    @Test fun endsByTheClock() {
        val fx = TurnFx(1, true, start = 1_000_000_000L)
        fx.tick(500_000_000L); assertEquals("not yet", 0f, fx.alpha, 0f)
        fx.tick(1_500_000_000L); assertEquals(1f, fx.alpha, 0f); assertEquals(1f, fx.open, 0f)
        assertTrue(!fx.over(2_099_000_000L)); assertTrue(fx.over(2_101_000_000L))
        fx.tick(2_100_000_000L); assertEquals(0f, fx.alpha, 0f)
    }
}
