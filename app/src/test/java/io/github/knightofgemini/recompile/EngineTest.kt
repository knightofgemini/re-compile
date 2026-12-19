package io.github.knightofgemini.recompile

import io.github.knightofgemini.recompile.engine.*
import io.github.knightofgemini.recompile.game.GameController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.random.Random

class EngineTest {
    private fun <T> runSync(block: suspend () -> T): T {
        var res: Result<T>? = null
        block.startCoroutine(Continuation(EmptyCoroutineContext) { res = it })
        return res!!.getOrThrow()
    }

    private fun protos(r: Random): List<List<String>> { val a = Cards.protocols.shuffled(r); return listOf(a.take(3), a.subList(3, 6)) }

    private fun play(seed: Int, ai0: Boolean, ai1: Boolean, control: Boolean = true, record: MutableList<String>? = null, replay: List<String>? = null): S {
        val r = Random(seed)
        val s = S.newGame(seed, protos(r), seed % 2, listOf("A", "B"), control)
        var steps = 0
        var k = 0
        val e = Engine(s) { req ->
            check(++steps < 20000) { "too many steps" }
            val ans = when {
                replay != null -> if (req is Req.Reveal) true else GameController.decode(req, replay[k++])
                (req.player == 0 && ai0) || (req.player == 1 && ai1) -> Ai.choose(s, req)
                else -> Ai.random(s, req, r)
            }
            if (record != null && req !is Req.Reveal) record.add(GameController.encode(req, ans))
            val all = ArrayList<C>(s.limbo)
            for (pl in s.players) { all += pl.deck; all += pl.hand; all += pl.trash; pl.lines.forEach { all += it } }
            assertEquals("every card stays in the game", 36, all.size)
            assertEquals("no duplicates", 36, all.map { it.uid }.toSet().size)
            if (!control) assertTrue(s.control == null)
            ans
        }
        runSync { e.game() }
        return s
    }

    @Test fun cards() { assertEquals(72, Cards.list.size); assertEquals(12, Cards.protocols.size) }

    @Test fun randomGames() { for (i in 1..1000) assertTrue(play(i * 7919, false, false).winner != null) }

    @Test fun controlOff() { for (i in 1..200) play(i * 31, false, false, control = false) }

    @Test fun aiBeatsRandom() {
        var wins = 0
        for (i in 1..40) if (play(i * 104729, true, false).winner == 0) wins++
        assertTrue("AI won $wins/40", wins >= 36)
    }

    // Online play sends only the answers: replaying them on a fresh game must give the same game.
    @Test fun replayIsIdentical() {
        for (i in 1..50) {
            val rec = ArrayList<String>()
            val a = play(i * 977, false, false, record = rec)
            val b = play(i * 977, false, false, replay = rec)
            assertEquals(a.winner, b.winner); assertEquals(a.turn, b.turn); assertEquals(a.log, b.log)
        }
    }
}
